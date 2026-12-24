package io.opacly.app.ui.scanner

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.opacly.app.data.security.GateCodeDecoder
import java.lang.ref.WeakReference
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun GateCameraPreview(onDecoded: (String) -> Unit, canScan: () -> Boolean, onFailure: () -> Unit) {
    val context = LocalContext.current
    val view = remember(context) {
        try {
            PreviewView(context)
        } catch (_: RuntimeException) {
            null
        }
    }
    if (view == null) {
        LaunchedEffect(Unit) { onFailure() }
        return
    }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
    GateCameraLifecycle(onDecoded, canScan, onFailure) { session, owner, main ->
        val provider = ProcessCameraProvider.getInstance(context)
        // The process-wide future can outlive a screen. Do not let its pending
        // listener hold onto that screen, and never cancel another client's future.
        val pending = WeakReference(session)
        val lifecycle = WeakReference(owner)
        val surface = WeakReference(view)
        provider.addListener({
            pending.get()?.bind {
                CameraXBinding(provider.get(), checkNotNull(lifecycle.get()), checkNotNull(surface.get()))
            }
        }, main)
    }
}

@Composable
internal fun GateCameraLifecycle(
    onDecoded: (String) -> Unit,
    canScan: () -> Boolean,
    onFailure: () -> Unit,
    start: (GateCameraSession, LifecycleOwner, Executor) -> Unit
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latestDecoded by rememberUpdatedState(onDecoded)
    val latestCheck by rememberUpdatedState(canScan)
    val latestFailure by rememberUpdatedState(onFailure)
    val enabled = remember { AtomicBoolean() }
    val allowed = canScan()
    SideEffect { enabled.set(allowed) }

    LifecycleResumeEffect(context, lifecycleOwner = owner) {
        val main = ContextCompat.getMainExecutor(context)
        val session = GateCameraSession(
            main, enabled,
            onDecoded = { code ->
                if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && latestCheck()) {
                    latestDecoded(code)
                }
            },
            onFailure = { latestFailure() }
        )
        try {
            start(session, owner, main)
        } catch (_: Exception) {
            session.fail()
        }
        onPauseOrDispose { session.close() }
    }
}

internal interface GateCameraBinding {
    fun attach(worker: Executor, analyzer: ImageAnalysis.Analyzer, onFailure: () -> Unit)
    fun clearAnalyzer()
    fun unbind()
}

// A single resume owns its use cases, reader and executor. All lifecycle callbacks
// run on main. The analyzer only reads atomic flags, never Compose state.
internal class GateCameraSession(
    private val main: Executor,
    private val enabled: AtomicBoolean,
    private val onDecoded: (String) -> Unit,
    private val onFailure: () -> Unit,
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
) : AutoCloseable {
    private var binding: GateCameraBinding? = null
    private val reader = GateCodeDecoder.createReader()
    private val posted = AtomicBoolean(false)
    @Volatile private var closed = false

    fun bind(acquire: () -> GateCameraBinding) {
        if (closed || binding != null) return
        try {
            val camera = acquire()
            binding = camera
            val analyzer = ImageAnalysis.Analyzer { frame ->
                processCameraFrame(frame, reader, { !closed && enabled.get() && !posted.get() }, ::deliver)
            }
            camera.attach(worker, analyzer, ::fail)
        } catch (_: Exception) {
            fail()
        }
    }

    internal fun deliver(code: String) {
        if (closed || !posted.compareAndSet(false, true)) return
        main.execute {
            try {
                if (!closed && enabled.get()) onDecoded(code)
            } finally {
                posted.set(false)
            }
        }
    }

    fun fail() {
        if (closed) return
        close()
        onFailure()
    }

    override fun close() {
        if (closed) return
        closed = true
        // Drain accepted tasks so each queued ImageProxy still reaches its finally.
        runCatching { binding?.clearAnalyzer() }
        runCatching { binding?.unbind() }
        binding = null
        worker.shutdown()
    }
}

private class CameraXBinding(
    private val provider: ProcessCameraProvider,
    private val owner: LifecycleOwner,
    private val view: PreviewView
) : GateCameraBinding, DisplayManager.DisplayListener {
    private val preview = Preview.Builder().build()
    private val analysis = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()
    private val displays = view.context.getSystemService(DisplayManager::class.java)
    private var removeObserver: (() -> Unit)? = null
    private var displayFailure: (() -> Unit)? = null

    override fun attach(worker: Executor, analyzer: ImageAnalysis.Analyzer, onFailure: () -> Unit) {
        // Permission can change while waiting for the provider.
        check(ContextCompat.checkSelfPermission(view.context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED)
        val selector = when {
            provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
            provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
            else -> error("No usable camera")
        }
        preview.setSurfaceProvider(view.surfaceProvider)
        analysis.setAnalyzer(worker, analyzer)
        displayFailure = onFailure
        displays?.registerDisplayListener(this, null)
        updateRotation()
        val camera = provider.bindToLifecycle(owner, selector, preview, analysis)
        val state = camera.cameraInfo.cameraState
        val observer = Observer<CameraState> { if (it.error != null) onFailure() }
        removeObserver = { state.removeObserver(observer) }
        state.observe(owner, observer)
    }

    // A half-turn need not recreate the activity or change the layout.
    private fun updateRotation() {
        val rotation = view.display?.rotation ?: return
        preview.setTargetRotation(rotation)
        analysis.setTargetRotation(rotation)
    }

    override fun onDisplayChanged(displayId: Int) {
        val fail = displayFailure ?: return
        if (displayId != view.display?.displayId) return
        try {
            updateRotation()
        } catch (_: RuntimeException) {
            fail()
        }
    }

    override fun onDisplayAdded(displayId: Int) = Unit
    override fun onDisplayRemoved(displayId: Int) = Unit

    override fun clearAnalyzer() = analysis.clearAnalyzer()

    override fun unbind() {
        displayFailure = null
        runCatching { displays?.unregisterDisplayListener(this) }
        runCatching { removeObserver?.invoke() }
        removeObserver = null
        provider.unbind(preview, analysis)
    }
}

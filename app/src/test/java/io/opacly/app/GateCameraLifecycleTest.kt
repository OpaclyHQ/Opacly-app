package io.opacly.app

import android.app.Application
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.opacly.app.ui.scanner.GateCameraBinding
import io.opacly.app.ui.scanner.GateCameraLifecycle
import io.opacly.app.ui.scanner.GateCameraSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GateCameraLifecycleTest {
    @get:Rule val compose = createComposeRule()

    private class Camera(private val bindFails: Boolean = false) : GateCameraBinding {
        lateinit var executor: ExecutorService
        lateinit var analyzer: ImageAnalysis.Analyzer
        lateinit var reportError: () -> Unit
        val events = mutableListOf<String>()
        override fun attach(worker: Executor, analyzer: ImageAnalysis.Analyzer, onFailure: () -> Unit) {
            executor = worker as ExecutorService
            this.analyzer = analyzer
            reportError = onFailure
            events += "analyzer"
            check(!bindFails)
        }

        override fun clearAnalyzer() { events += "clear" }
        override fun unbind() { events += "unbind" }

        fun assertClosed() {
            assertEquals(listOf("analyzer", "clear", "unbind"), events)
            assertTrue(executor.isShutdown)
        }
    }

    @Test fun pauseResumeAndLeavingCompositionReleaseEachOwnedCameraAndExecutor() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        val visible = mutableStateOf(true)
        val cameras = mutableListOf<Camera>()
        var failures = 0
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                if (visible.value) {
                    GateCameraLifecycle({}, { true }, { failures++ }) { session, _, _ ->
                        session.bind { Camera().also { cameras.add(it) } }
                    }
                }
            }
        }
        compose.runOnIdle {
            assertTrue(cameras.isEmpty())
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            val initial = cameras.single()
            assertFalse(initial.executor.isShutdown)
            owner.lifecycle.currentState = Lifecycle.State.STARTED
            initial.assertClosed()
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            assertEquals(2, cameras.size)
            assertNotSame(initial.executor, cameras.last().executor)
            initial.reportError()
            assertEquals(0, failures)
            visible.value = false
        }
        compose.runOnIdle {
            cameras.forEach { it.assertClosed() }
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            assertEquals(2, cameras.size)
        }
    }

    @Test fun providerFailureBindFailureAndAsyncErrorsReleaseResourcesAndReportOnce() {
        repeat(3) { phase ->
            val worker = Executors.newSingleThreadExecutor()
            val camera = Camera(bindFails = phase == 1)
            var failures = 0
            val session = GateCameraSession(Executor { it.run() }, AtomicBoolean(true), {}, { failures++ }, worker)
            session.bind {
                if (phase == 0) throw SecurityException()
                camera
            }
            if (phase == 2) camera.reportError()
            assertTrue(worker.isShutdown)
            session.fail()
            session.close()
            assertEquals(1, failures)
            if (phase == 0) assertTrue(camera.events.isEmpty()) else camera.assertClosed()
        }
    }

    @Test fun deliveryIsBoundedAndDropsDisabledAndDisposedResultsAndLateProviders() {
        val main = ArrayDeque<Runnable>()
        val enabled = AtomicBoolean(true)
        val submissions = mutableListOf<String>()
        val session = GateCameraSession(Executor { main.add(it) }, enabled, { submissions.add(it) }, { error("stale") })
        session.deliver("0123")
        session.deliver("0123")
        assertEquals(1, main.size)
        enabled.set(false)
        main.removeFirst().run()
        enabled.set(true)
        session.deliver("1234")
        main.removeFirst().run()
        session.deliver("4321")
        session.close()
        main.removeFirst().run()
        var acquired = false
        session.bind { acquired = true; Camera() }
        assertFalse(acquired)
        assertEquals(listOf("1234"), submissions)
    }

    @Test fun disposalDrainsAnAlreadyQueuedFrameWithoutReadingOrDeliveringIt() {
        val closes = AtomicInteger()
        val reads = AtomicInteger()
        val frame = Proxy.newProxyInstance(
            ImageProxy::class.java.classLoader, arrayOf(ImageProxy::class.java)
        ) { _, method, _ ->
            if (method.name == "close") closes.incrementAndGet() else reads.incrementAndGet()
            null
        } as ImageProxy
        val camera = Camera()
        val session = GateCameraSession(Executor { it.run() }, AtomicBoolean(true), { error("stale") }, {})
        session.bind { camera }
        val release = CountDownLatch(1)
        try {
            camera.executor.execute { release.await() }
            camera.executor.execute { camera.analyzer.analyze(frame) }
        } finally {
            session.close()
            release.countDown()
        }
        assertTrue(camera.executor.awaitTermination(5, TimeUnit.SECONDS))
        camera.assertClosed()
        assertEquals(1, closes.get())
        assertEquals(0, reads.get())
    }
}

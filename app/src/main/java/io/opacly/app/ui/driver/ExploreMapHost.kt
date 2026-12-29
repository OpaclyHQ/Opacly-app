package io.opacly.app.ui.driver

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.opacly.app.ui.theme.InterFontFamily
import io.opacly.app.ui.theme.OpaclyTheme
import kotlinx.coroutines.delay

internal interface ExploreMapSurface {
    val view: View
    fun create(onReady: () -> Unit, onFailure: () -> Unit, onSelect: (String?) -> Unit)
    fun start()
    fun resume()
    fun pause()
    fun stop()
    fun destroy()
    fun lowMemory()
    fun markers(pins: List<FacilityPin>)
    fun move(point: MapPoint)
}

@Composable
internal fun ExploreMapHost(
    configured: Boolean,
    pins: List<FacilityPin>,
    focus: MapFocus?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    factory: (Context) -> ExploreMapSurface = ::createPlatformMapSurface
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val colors = OpaclyTheme.colors
    var attempt by remember { mutableIntStateOf(0) }
    val select by rememberUpdatedState(onSelect)
    key(configured, owner, context, attempt) {
        val session = remember { MapSession(context.applicationContext, owner.lifecycle) }
        Box(modifier, contentAlignment = Alignment.Center) {
            if (!configured || session.failed) {
                Column(
                    Modifier.padding(8.dp).testTag("explore_map_unavailable"),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "Map unavailable. Search the facility list.",
                        color = colors.textSecondary,
                        fontFamily = InterFontFamily
                    )
                    if (configured) {
                        TextButton(onClick = { attempt++ }, modifier = Modifier.testTag("retry_map")) {
                            Text("Retry map", color = colors.interactiveDefault, fontFamily = InterFontFamily)
                        }
                    }
                }
                return@Box
            }
            AndroidView(
                factory = { ctx -> session.create(ctx, factory) { select(it) } },
                modifier = Modifier.fillMaxSize().testTag("explore_map_view")
            )
            DisposableEffect(session) {
                session.observe()
                onDispose { session.close() }
            }
            if (!session.ready) {
                Text(
                    "Loading map…", Modifier.testTag("explore_map_loading"),
                    color = colors.textPrimary, fontFamily = InterFontFamily
                )
                if (session.resumed) {
                    LaunchedEffect(session) {
                        delay(15_000)
                        if (!session.ready) session.fail()
                    }
                }
            } else if (session.resumed) {
                LaunchedEffect(session, pins, focus) { session.update(pins, focus) }
            }
        }
    }
}

// One session per AndroidView. Lifecycle observers catch up when Explore opens
// in an already resumed activity. Tab changes require the same teardown as exit.
private class MapSession(
    private val app: Context,
    private val lifecycle: Lifecycle
) : LifecycleEventObserver, ComponentCallbacks2 {
    var ready by mutableStateOf(false)
        private set
    var resumed by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var closed = false
    private var started = false
    private var surface: ExploreMapSurface? = null
    private var displayed: List<FacilityPin>? = null
    private var lastFocus: MapFocus? = null
    private var anchor: MapPoint? = null

    fun create(context: Context, factory: (Context) -> ExploreMapSurface, select: (String?) -> Unit): View {
        try {
            val map = factory(context)
            surface = map
            map.create(
                onReady = { if (!closed && !failed) ready = true },
                onFailure = ::fail,
                onSelect = { id ->
                    if (!closed && !failed && resumed && ready &&
                        (id == null || displayed?.any { it.id == id } == true)
                    ) select(id)
                }
            )
            return map.view
        } catch (_: Exception) {
            fail()
        } catch (_: LinkageError) {
            fail()
        }
        return View(context)
    }

    fun observe() {
        if (lifecycle.currentState == Lifecycle.State.DESTROYED) return close()
        app.registerComponentCallbacks(this)
        lifecycle.addObserver(this)
    }

    fun fail() {
        if (!closed) failed = true
    }

    private inline fun applyToMap(action: ExploreMapSurface.() -> Unit) {
        try {
            surface?.action()
        } catch (_: Exception) {
            fail()
        } catch (_: LinkageError) {
            fail()
        }
    }

    fun update(pins: List<FacilityPin>, focus: MapFocus?) {
        if (closed || failed || !resumed || !ready) return
        if (displayed != pins) {
            applyToMap { markers(pins) }
            displayed = pins
        }
        if (failed) return
        // Do not reset the user's pan on every recomposition or reordering.
        val point = when {
            focus != null -> focus.point.takeIf { focus !== lastFocus }
            lastFocus != null || pins.none { it.point == anchor } -> pins.firstOrNull()?.point
            else -> null
        }
        lastFocus = focus
        if (point != null && point.valid) {
            applyToMap { move(point) }
            anchor = point
        }
    }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (closed) return
        when (event) {
            Lifecycle.Event.ON_START -> if (!failed) {
                started = true
                applyToMap { start() }
            }
            Lifecycle.Event.ON_RESUME -> if (!failed) {
                resumed = true
                applyToMap { resume() }
            }
            Lifecycle.Event.ON_PAUSE -> if (resumed) {
                resumed = false
                applyToMap { pause() }
            }
            Lifecycle.Event.ON_STOP -> if (started) {
                started = false
                applyToMap { stop() }
            }
            Lifecycle.Event.ON_DESTROY -> close()
            else -> Unit
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit
    @Deprecated("Android 14 and later use onTrimMemory instead")
    override fun onLowMemory() = releaseMemory()
    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) releaseMemory()
    }

    private fun releaseMemory() {
        if (!closed) applyToMap { lowMemory() }
    }

    fun close() {
        if (closed) return
        closed = true
        lifecycle.removeObserver(this)
        app.unregisterComponentCallbacks(this)
        if (resumed) applyToMap { pause() }
        if (started) applyToMap { stop() }
        applyToMap { destroy() }
        surface = null
    }
}

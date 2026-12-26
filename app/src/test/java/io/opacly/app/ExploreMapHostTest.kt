package io.opacly.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.ui.driver.ExploreMapHost
import io.opacly.app.ui.driver.ExploreMapSurface
import io.opacly.app.ui.driver.FacilityPin
import io.opacly.app.ui.driver.MapFocus
import io.opacly.app.ui.driver.MapPoint
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

internal class RecordingExploreMap(context: Context) : ExploreMapSurface {
    override val view = View(context)
    val events = mutableListOf<String>()
    val renders = mutableListOf<List<FacilityPin>>()
    val moves = mutableListOf<MapPoint>()
    lateinit var ready: () -> Unit
    lateinit var fail: () -> Unit
    lateinit var tap: (String?) -> Unit

    override fun create(onReady: () -> Unit, onFailure: () -> Unit, onSelect: (String?) -> Unit) {
        events += "create"
        ready = onReady
        fail = onFailure
        tap = onSelect
    }

    override fun start() { events += "start" }
    override fun resume() { events += "resume" }
    override fun pause() { events += "pause" }
    override fun stop() { events += "stop" }
    override fun destroy() { events += "destroy" }
    override fun lowMemory() { events += "lowMemory" }
    override fun markers(pins: List<FacilityPin>) { renders += pins }
    override fun move(point: MapPoint) { moves += point }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ExploreMapHostTest {
    @get:Rule val compose = createComposeRule()
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
    private val a = FacilityPin("a", "North", MapPoint(28.61, 77.21))
    private val b = FacilityPin("b", "South", MapPoint(28.55, 77.22))
    private val pins = mutableStateOf(listOf(a, b))
    private val focus = mutableStateOf<MapFocus?>(null)
    private val visible = mutableStateOf(true)
    private val selected = mutableListOf<String?>()
    private lateinit var map: RecordingExploreMap

    private fun show(configured: Boolean = true, factory: (Context) -> RecordingExploreMap = ::RecordingExploreMap) {
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    if (visible.value) {
                        ExploreMapHost(
                            configured, pins.value, focus.value, { selected += it },
                            Modifier.fillMaxWidth().height(200.dp)
                        ) { context -> factory(context).also { map = it } }
                    }
                }
            }
        }
    }

    @Test fun noLicenseSkipsMapConstructionAndShowsFallback() {
        var calls = 0
        show(configured = false) {
            calls++
            RecordingExploreMap(it)
        }
        compose.onNodeWithTag("explore_map_unavailable").assertIsDisplayed()
        compose.onNodeWithTag("explore_map_view").assertDoesNotExist()
        compose.onNodeWithTag("retry_map").assertDoesNotExist()
        assertEquals(0, calls)
    }

    @Test fun nativeLoadFailureAndSdkErrorOfferNewSessionWithNoStaleCallbacks() {
        var calls = 0
        show { if (++calls == 1) throw UnsatisfiedLinkError() else RecordingExploreMap(it) }
        compose.onNodeWithTag("retry_map").performClick()
        compose.onNodeWithTag("explore_map_loading").assertIsDisplayed()
        val old = compose.runOnIdle { map.also { it.fail() } }
        compose.onNodeWithTag("explore_map_unavailable").assertIsDisplayed()
        assertEquals(listOf("create", "start", "resume", "pause", "stop", "destroy"), old.events)
        compose.onNodeWithTag("retry_map").performClick()
        compose.runOnIdle {
            map.ready()
            old.fail()
            old.ready()
            old.tap(a.id)
        }
        compose.onNodeWithTag("explore_map_view").assertIsDisplayed()
        compose.onNodeWithTag("explore_map_loading").assertDoesNotExist()
        assertTrue(selected.isEmpty())
        assertEquals(3, calls)
    }

    @Test fun readinessTimeoutDisposesStalledSurface() {
        show()
        compose.onNodeWithTag("explore_map_loading").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(16_000)
        compose.onNodeWithTag("explore_map_unavailable").assertIsDisplayed()
        assertEquals("destroy", map.events.last())
    }

    @Test fun readyMapTracksFilteredPinsRejectsOldIdsAndHonorsRepeatedFocusRequests() {
        show()
        compose.runOnIdle {
            assertTrue(map.renders.isEmpty())
            map.ready()
        }
        compose.runOnIdle {
            map.tap(a.id)
            pins.value = listOf(b)
        }
        val location = MapPoint(28.67, 77.15)
        compose.runOnIdle {
            map.tap(a.id)
            map.tap(b.id)
            map.tap(null)
            focus.value = MapFocus(location)
        }
        compose.runOnIdle { pins.value = emptyList() }
        compose.runOnIdle { focus.value = MapFocus(location) }
        compose.runOnIdle {
            assertEquals(listOf(a.id, b.id, null), selected)
            assertEquals(listOf(listOf(a, b), listOf(b), emptyList()), map.renders)
            assertEquals(listOf(a.point, b.point, location, location), map.moves)
        }
    }

    @Test fun backgroundingAndTabExitPauseAndReleaseMapAndIgnoreLateEvents() {
        show()
        val app = ApplicationProvider.getApplicationContext<Application>()
        compose.runOnIdle { map.ready() }
        compose.runOnIdle {
            app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
            owner.lifecycle.currentState = Lifecycle.State.CREATED
            map.tap(a.id)
        }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.runOnIdle { visible.value = false }
        compose.runOnIdle {
            app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            map.tap(a.id)
            assertTrue(selected.isEmpty())
            assertEquals(
                listOf("create", "start", "resume", "lowMemory", "pause", "stop",
                    "start", "resume", "pause", "stop", "destroy"),
                map.events
            )
            assertEquals(1, map.renders.size)
            assertEquals(listOf(a.point), map.moves)
        }
    }

    @Test fun activityDestructionBeforeTabDisposalClosesSurfaceExactlyOnce() {
        show()
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.DESTROYED }
        compose.runOnIdle { visible.value = false }
        compose.runOnIdle {
            map.ready()
            map.tap(a.id)
            assertTrue(selected.isEmpty())
            assertEquals(listOf("create", "start", "resume", "pause", "stop", "destroy"), map.events)
        }
    }
}

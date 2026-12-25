package io.opacly.app

import android.app.Application
import android.location.Location
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.opacly.app.ui.driver.ExploreLocationRow
import io.opacly.app.ui.driver.ExploreLocationSource
import io.opacly.app.ui.driver.ExploreLocator
import io.opacly.app.ui.driver.LocateState
import io.opacly.app.ui.driver.LocationGrant
import io.opacly.app.ui.driver.MapPoint
import io.opacly.app.ui.theme.OpaclyAppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val NOW_NANOS = 80_000_000_000L

private fun fix() = Location("test").apply {
    latitude = 22.57
    longitude = 88.36
    elapsedRealtimeNanos = NOW_NANOS
}

private class TestLocationSource : ExploreLocationSource {
    var access = LocationGrant.PRECISE
    var services = true
    var calls = 0
    var locateFix: suspend () -> Location? = { fix() }

    override fun grant() = access
    override fun enabled() = services
    override suspend fun locate(): Location? {
        calls++
        return locateFix()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ExploreLocationTest {
    private val source = TestLocationSource()
    private val targets = mutableListOf<MapPoint>()
    private val settings = mutableListOf<Boolean>()
    private var prompts = 0

    private fun locator(scope: CoroutineScope) =
        ExploreLocator(source, scope, { targets.add(it) }, { NOW_NANOS }).also { it.resume() }

    private fun ExploreLocator.click() = request({ prompts++ }, { settings.add(it) })

    @Test fun preciseGrantDeliversOnlyTheRealFixAndIgnoresDuplicateRequests() = runTest {
        val locator = locator(this)
        locator.click()
        locator.click()
        assertEquals(LocateState.LOADING, locator.state.value)
        runCurrent()
        assertEquals(0, prompts)
        assertEquals(1, source.calls)
        assertEquals(LocateState.PRECISE, locator.state.value)
        assertEquals(listOf(MapPoint(22.57, 88.36)), targets)
    }

    @Test fun approximateGrantFromPausedPermissionDialogWaitsForResume() = runTest {
        source.access = LocationGrant.NONE
        val locator = locator(this)
        locator.click()
        locator.click()
        assertEquals(1, prompts)
        locator.pause()
        source.access = LocationGrant.APPROXIMATE
        locator.permissionResult(showRationale = false)
        runCurrent()
        assertEquals(0, source.calls)
        locator.resume()
        runCurrent()
        assertEquals(LocateState.APPROXIMATE, locator.state.value)
        assertEquals(listOf(MapPoint(22.57, 88.36)), targets)
    }

    @Test fun denialOffersRetryThenAppSettingsWithoutCallingProvider() = runTest {
        source.access = LocationGrant.NONE
        val locator = locator(this)
        locator.click()
        locator.permissionResult(showRationale = true)
        assertEquals(LocateState.DENIED, locator.state.value)
        locator.click()
        locator.permissionResult(showRationale = false)
        assertEquals(LocateState.BLOCKED, locator.state.value)
        locator.click()
        assertEquals(2, prompts)
        assertEquals(listOf(true), settings)
        assertEquals(0, source.calls)
        assertTrue(targets.isEmpty())
    }

    @Test fun disabledServicesOfferLocationSettingsAndRecoverOnRetry() = runTest {
        source.services = false
        val locator = locator(this)
        locator.click()
        runCurrent()
        assertEquals(LocateState.DISABLED, locator.state.value)
        locator.click()
        assertEquals(listOf(false), settings)
        assertEquals(0, source.calls)
        locator.pause()
        source.services = true
        locator.resume()
        locator.click()
        runCurrent()
        assertEquals(1, targets.size)
    }

    @Test fun invalidStaleFutureAndMissingFixesNeverMoveTheCamera() = runTest {
        val locator = locator(this)
        val fixes = listOf(
            null,
            fix().apply { latitude = Double.NaN },
            fix().apply { longitude = 181.0 },
            fix().apply { elapsedRealtimeNanos = NOW_NANOS - 31_000_000_000L },
            fix().apply { elapsedRealtimeNanos = NOW_NANOS + 1 }
        )
        for (invalid in fixes) {
            source.locateFix = { invalid }
            locator.click()
            runCurrent()
            assertEquals(LocateState.UNAVAILABLE, locator.state.value)
        }
        assertTrue(targets.isEmpty())
    }

    @Test fun permissionChangeWhileLocatingDiscardsHigherPrecisionResult() = runTest {
        source.locateFix = { source.access = LocationGrant.APPROXIMATE; fix() }
        val locator = locator(this)
        locator.click()
        runCurrent()
        assertEquals(LocateState.DENIED, locator.state.value)
        assertTrue(targets.isEmpty())
    }

    @Test fun securityAndProviderFailuresAreRetryableWithoutFabricatingAFix() = runTest {
        val locator = locator(this)
        source.locateFix = { throw SecurityException() }
        locator.click()
        runCurrent()
        assertEquals(LocateState.DENIED, locator.state.value)
        source.locateFix = { throw IllegalStateException() }
        locator.click()
        runCurrent()
        assertEquals(LocateState.UNAVAILABLE, locator.state.value)
        assertTrue(targets.isEmpty())
    }

    @Test fun timeoutCancelsTheProviderAndAllowsRetry() = runTest {
        var cancelled = false
        source.locateFix = { try { awaitCancellation() } finally { cancelled = true } }
        val locator = locator(this)
        locator.click()
        advanceTimeBy(13_000)
        assertTrue(cancelled)
        assertEquals(LocateState.TIMEOUT, locator.state.value)
        assertTrue(targets.isEmpty())
        source.locateFix = { fix() }
        locator.click()
        runCurrent()
        assertEquals(1, targets.size)
    }

    @Test fun pauseCancelsLocationAndResumeDoesNotReissueTheRequest() = runTest {
        var cancelled = false
        source.locateFix = { try { awaitCancellation() } finally { cancelled = true } }
        val locator = locator(this)
        locator.click()
        runCurrent()
        locator.pause()
        locator.resume()
        runCurrent()
        assertTrue(cancelled)
        assertEquals(LocateState.IDLE, locator.state.value)
        assertEquals(1, source.calls)
        assertTrue(targets.isEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ExploreLocationUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun recenterRequestsPermissionAndShowsRetryOrSettingsOnDenial() {
        val source = TestLocationSource().apply { access = LocationGrant.NONE }
        var prompts = 0
        var appSettings = false
        lateinit var locator: ExploreLocator
        compose.setContent {
            val scope = rememberCoroutineScope()
            locator = remember { ExploreLocator(source, scope, { error("Unexpected camera move") }) }
            OpaclyAppTheme(darkTheme = false) {
                ExploreLocationRow(locator, { prompts++ }, { appSettings = it })
            }
        }
        compose.runOnIdle { locator.resume() }
        compose.onNodeWithContentDescription("Current Location").performClick()
        compose.onNodeWithTag("location_fab").assertIsNotEnabled()
        compose.runOnIdle { locator.permissionResult(showRationale = true) }
        compose.onNodeWithText(LocateState.DENIED.message).assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { locator.permissionResult(showRationale = false) }
        compose.onNodeWithText(LocateState.BLOCKED.message).assertIsDisplayed()
        compose.onNodeWithText("Settings").performClick()
        compose.runOnIdle {
            assertEquals(2, prompts)
            assertTrue(appSettings)
            assertEquals(0, source.calls)
        }
    }
}

package io.opacly.app

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.ui.scanner.*
import io.opacly.app.ui.theme.OpaclyAppTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w420dp-h900dp")
class QrScannerComposeTest {
    @get:Rule val compose = createComposeRule()
    private val visible = mutableStateOf(true)
    private val access = mutableStateOf(CameraAccess.GRANTED)
    private var elapsed = 0L
    private var permissionRequests = 0
    private var confirmations = 0
    private var backs = 0
    private val attempts = mutableListOf<String>()
    private lateinit var back: OnBackPressedDispatcher
    private lateinit var scan: (String) -> Unit
    private lateinit var bindFailed: () -> Unit
    private val field get() = compose.onNodeWithTag("gate_otp_input")
    private val submit get() = compose.onNodeWithText("Verify Gate Code")

    private fun show(result: suspend () -> String? = { "Rejected by server" }) {
        compose.setContent {
            val dispatcher = requireNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            SideEffect { back = dispatcher }
            OpaclyAppTheme(darkTheme = false) {
                if (visible.value) {
                    QrScannerScreen(
                        guard = remember { GateSubmissionGuard { elapsed } },
                        verify = { code -> attempts.add(code); result() },
                        onVerified = { confirmations++; visible.value = false },
                        onBack = { backs++; visible.value = false },
                        permission = CameraPermission(access.value) { permissionRequests++ },
                        preview = { onDecoded, _, onFailure ->
                            SideEffect {
                                scan = onDecoded
                                bindFailed = onFailure
                            }
                        }
                    )
                }
            }
        }
    }

    private fun enter(text: String) {
        field.performScrollTo().assertIsEnabled().performTextReplacement(text)
        submit.performScrollTo().assertIsEnabled().performClick()
    }

    @Test fun manualVerificationWorksWithoutCameraThroughAllPermissionAndFailureStates() {
        access.value = CameraAccess.NO_CAMERA
        show()
        compose.onNodeWithText("No camera detected").assertExists()
        enter("0001")
        for ((index, state) in listOf(CameraAccess.REQUEST, CameraAccess.RATIONALE, CameraAccess.SETTINGS).withIndex()) {
            compose.runOnIdle { access.value = state }
            val action = if (state == CameraAccess.SETTINGS) "Open Settings" else "Grant Camera Access"
            compose.onNodeWithText(action).performScrollTo().performClick()
            enter("000${index + 2}")
        }
        compose.runOnIdle { access.value = CameraAccess.GRANTED }
        enter("0005")
        compose.runOnIdle { bindFailed() }
        compose.onNodeWithText("Retry Camera").assertExists()
        enter("0006")
        compose.onNodeWithText("Retry Camera").performScrollTo().performClick()
        compose.onNodeWithText("Retry Camera").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(3, permissionRequests)
            assertEquals(listOf("0001", "0002", "0003", "0004", "0005", "0006"), attempts)
            assertEquals(0, confirmations)
        }
    }

    @Test fun permissionDecisionDistinguishesRationaleAndSettingsAndGrantTakesPriority() {
        assertEquals(CameraAccess.NO_CAMERA, cameraAccess(false, true, false, false))
        assertEquals(CameraAccess.REQUEST, cameraAccess(true, false, false, false))
        assertEquals(CameraAccess.RATIONALE, cameraAccess(true, false, true, true))
        assertEquals(CameraAccess.SETTINGS, cameraAccess(true, false, true, false))
        assertEquals(CameraAccess.GRANTED, cameraAccess(true, true, true, false))
    }

    @Test fun resumeRechecksTheActualPermissionAfterSettingsOrRevocation() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        var observed: CameraAccess? = null
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                val permission = rememberCameraPermission()
                SideEffect { observed = permission.access }
            }
        }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.runOnIdle {
            assertEquals(CameraAccess.GRANTED, observed)
            owner.lifecycle.currentState = Lifecycle.State.STARTED
            shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        }
        compose.runOnIdle {
            assertEquals(CameraAccess.PAUSED, observed)
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        compose.runOnIdle {
            assertTrue(observed == CameraAccess.REQUEST || observed == CameraAccess.RATIONALE)
            owner.lifecycle.currentState = Lifecycle.State.STARTED
            shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        compose.runOnIdle { assertEquals(CameraAccess.GRANTED, observed) }
    }

    @Test fun manualInputNeverTruncatesOrConvertsInvalidPastesAndSuppressesCameraWhileEditing() {
        show { null }
        for (text in listOf("12", "01234", "x0123", "１２３４")) enter(text)
        field.performTextReplacement("0123")
        compose.runOnIdle {
            scan("0456")
            assertTrue(attempts.isEmpty())
        }
        submit.performScrollTo().performClick()
        field.assertDoesNotExist()
        assertEquals(listOf("0123"), attempts)
        assertEquals(1, confirmations)
    }

    @Test fun consecutiveFramesAndManualClicksCannotRacePendingVerificationOrReplayRejection() {
        val result = CompletableDeferred<String?>()
        show { result.await() }
        compose.runOnIdle {
            scan("not a code")
            scan("0123")
            scan("0123")
            scan("0456")
        }
        field.assertIsNotEnabled()
        compose.onNodeWithText("Verifying...").assertIsNotEnabled()
        compose.runOnIdle { result.complete("Expired. Get a fresh code.") }
        compose.onNodeWithText("Expired. Get a fresh code.").assertExists()
        compose.runOnIdle {
            scan("0123")
            elapsed = 5_000
            scan("0123")
            assertEquals(listOf("0123"), attempts)
            scan("0456")
            assertEquals(listOf("0123", "0456"), attempts)
        }
        compose.onNodeWithTag("retry_gate_scan").performScrollTo().performClick()
        compose.runOnIdle {
            scan("0456")
            assertEquals(2, attempts.size)
            elapsed += 1_500
            scan("0456")
            assertEquals(listOf("0123", "0456", "0456"), attempts)
            assertEquals(0, confirmations)
        }
    }

    @Test fun cameraAndManualRetriesShareOneVerifierAndOnlySuccessClosesTheScanner() {
        show { if (attempts.size == 1) "Connection interrupted" else null }
        compose.runOnIdle { scan("PKV-AB1299") }
        compose.onNodeWithText("Connection interrupted").assertExists()
        enter("0456")
        field.assertDoesNotExist()
        assertEquals(listOf("PKV-AB1299", "0456"), attempts)
        assertEquals(1, confirmations)
        assertEquals(0, backs)
    }

    @Test fun systemBackDuringVerificationIgnoresLateSuccessAndReopenGetsFreshControls() {
        val deferred = CompletableDeferred<String?>()
        show { deferred.await() }
        compose.runOnIdle { scan("0123") }
        field.assertIsNotEnabled()
        compose.runOnIdle { back.onBackPressed() }
        field.assertDoesNotExist()
        compose.runOnIdle {
            deferred.complete(null)
            scan("0456")
            visible.value = true
        }
        field.assertIsEnabled()
        compose.onNodeWithTag("scanner_back_button").performClick()
        field.assertDoesNotExist()
        assertEquals(2, backs)
        assertEquals(0, confirmations)
        assertEquals(listOf("0123"), attempts)
    }
}

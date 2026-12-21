package io.opacly.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.opacly.app.data.security.BiometricGate
import io.opacly.app.data.security.BiometricResult
import io.opacly.app.data.security.BiometricVerifier
import io.opacly.app.ui.driver.BiometricLockSwitch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BiometricLockInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private val gate = BiometricGate()
    private val replies = Channel<BiometricResult>(Channel.UNLIMITED)
    private val writes = mutableListOf<Boolean>()
    private val toggle get() = compose.onNodeWithTag("biometric_lock_switch")

    @Before
    fun showSwitch() {
        compose.runOnUiThread { gate.bind("driver@example.test", false) }
        compose.setContent {
            val state by gate.state.collectAsState()
            val scope = rememberCoroutineScope()
            LaunchedEffect(gate) {
                gate.serve(BiometricVerifier { _, _ -> replies.receive() })
            }
            BiometricLockSwitch(checked = state.enabled, enabled = !state.busy) { enabled ->
                scope.launch { gate.change(enabled) { writes.add(it) } }
            }
        }
    }

    private fun requestChange(result: BiometricResult) {
        val before = gate.state.value.enabled
        toggle.performClick()
        compose.waitUntil(5_000) { gate.state.value.busy }
        toggle.assertIsNotEnabled()
        if (before) toggle.assertIsOn() else toggle.assertIsOff()
        check(replies.trySend(result).isSuccess)
        compose.waitUntil(5_000) { !gate.state.value.busy }
    }

    @Test
    fun unsupportedUnenrolledOrRejectedPromptsLeaveLockOff() {
        for (result in listOf(
            BiometricResult.NO_HARDWARE, BiometricResult.UNAVAILABLE, BiometricResult.NOT_ENROLLED,
            BiometricResult.CANCELLED, BiometricResult.FAILED, BiometricResult.LOCKED_OUT
        )) {
            requestChange(result)
            toggle.assertIsOff()
            assertEquals(result, gate.state.value.error)
            compose.runOnIdle { assertEquals(emptyList<Boolean>(), writes) }
        }
    }

    @Test
    fun eachSwitchChangeRequiresItsOwnSuccessfulVerification() {
        requestChange(BiometricResult.VERIFIED)
        toggle.assertIsOn()
        requestChange(BiometricResult.CANCELLED)
        toggle.assertIsOn()
        compose.runOnIdle { assertEquals(listOf(true), writes) }
        requestChange(BiometricResult.VERIFIED)
        toggle.assertIsOff()
        compose.runOnIdle { assertEquals(listOf(true, false), writes) }
    }
}

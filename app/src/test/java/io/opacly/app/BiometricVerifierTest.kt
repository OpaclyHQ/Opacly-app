package io.opacly.app

import android.app.Application
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import io.opacly.app.data.security.BiometricGate
import io.opacly.app.data.security.BiometricResult
import io.opacly.app.data.security.BiometricVerifier
import io.opacly.app.data.security.biometricCapabilityError
import io.opacly.app.data.security.biometricPromptError
import io.opacly.app.data.security.completeBiometricProof
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.crypto.Cipher
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BiometricVerifierTest {
    @Test
    fun onlyStrongCapabilitySuccessMayProceedToPrompt() {
        assertNull(biometricCapabilityError(BiometricManager.BIOMETRIC_SUCCESS))
        assertEquals(BiometricResult.NO_HARDWARE, biometricCapabilityError(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE))
        assertEquals(BiometricResult.NOT_ENROLLED, biometricCapabilityError(BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED))
        assertEquals(BiometricResult.UNAVAILABLE, biometricCapabilityError(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE))
        assertEquals(BiometricResult.UNAVAILABLE, biometricCapabilityError(BiometricManager.BIOMETRIC_STATUS_UNKNOWN))
        assertEquals(BiometricResult.CANCELLED, biometricPromptError(BiometricPrompt.ERROR_NEGATIVE_BUTTON))
        assertEquals(BiometricResult.LOCKED_OUT, biometricPromptError(BiometricPrompt.ERROR_LOCKOUT))
        assertEquals(BiometricResult.LOCKED_OUT, biometricPromptError(BiometricPrompt.ERROR_LOCKOUT_PERMANENT))
    }

    @Test
    fun callbackNeedsTheOriginalCipherAndSuccessfulOperation() {
        val expected = Cipher.getInstance("AES/GCM/NoPadding")
        assertEquals(BiometricResult.FAILED, completeBiometricProof(expected, null))
        assertEquals(BiometricResult.KEY_ERROR, completeBiometricProof(expected, expected))
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        expected.init(Cipher.ENCRYPT_MODE, key)
        val other = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        assertEquals(BiometricResult.FAILED, completeBiometricProof(expected, other))
        assertEquals(BiometricResult.VERIFIED, completeBiometricProof(expected, expected))
    }

    @Test
    fun permanentInvalidationBlocksAccessAndOffersVerifiedRecovery() = runBlocking {
        val gate = BiometricGate()
        gate.bind("driver", true)
        val host = launch { gate.serve(BiometricVerifier { _, _ -> throw KeyPermanentlyInvalidatedException() }) }
        try {
            withTimeout(5_000) { gate.unlock() }
            assertEquals(BiometricResult.INVALIDATED, gate.state.value.error)
            assertTrue(gate.state.value.canRecover)
            assertTrue(gate.state.value.locked)
            assertFalse(gate.authorizeAction())
        } finally {
            host.cancelAndJoin()
        }
    }

    @Test
    fun backgroundingBetweenPromptAndApprovalDiscardsTheResult() = runBlocking {
        val gate = BiometricGate()
        gate.bind("driver", true)
        val started = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<BiometricResult>()
        val host = launch {
            gate.serve(BiometricVerifier { _, _ ->
                started.complete(Unit)
                answer.await()
            })
        }
        try {
            val unlock = async { gate.unlock() }
            withTimeout(5_000) { started.await() }
            gate.onBackground()
            answer.complete(BiometricResult.VERIFIED)
            withTimeout(5_000) { unlock.await() }
            assertFalse(gate.state.value.busy)
            assertTrue(gate.state.value.locked)
        } finally {
            host.cancelAndJoin()
        }
    }
}

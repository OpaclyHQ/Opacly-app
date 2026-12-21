package io.opacly.app.data.security

import android.os.Build
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.coroutines.resume

internal fun biometricCapabilityError(status: Int): BiometricResult? = when (status) {
    BiometricManager.BIOMETRIC_SUCCESS -> null
    BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricResult.NO_HARDWARE
    BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricResult.NOT_ENROLLED
    else -> BiometricResult.UNAVAILABLE
}

internal fun biometricPromptError(code: Int): BiometricResult = when (code) {
    BiometricPrompt.ERROR_CANCELED, BiometricPrompt.ERROR_USER_CANCELED,
    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> BiometricResult.CANCELLED
    BiometricPrompt.ERROR_LOCKOUT, BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> BiometricResult.LOCKED_OUT
    BiometricPrompt.ERROR_NO_BIOMETRICS, BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> BiometricResult.NOT_ENROLLED
    BiometricPrompt.ERROR_HW_NOT_PRESENT -> BiometricResult.NO_HARDWARE
    BiometricPrompt.ERROR_HW_UNAVAILABLE, BiometricPrompt.ERROR_SECURITY_UPDATE_REQUIRED -> BiometricResult.UNAVAILABLE
    else -> BiometricResult.FAILED
}

private fun keyFailure(error: Throwable): BiometricResult {
    val invalidated = generateSequence(error) { it.cause }.take(8).any {
        it is KeyPermanentlyInvalidatedException || it is UnrecoverableKeyException
    }
    return if (invalidated) BiometricResult.INVALIDATED else BiometricResult.KEY_ERROR
}

// A callback alone is insufficient. The exact per-use operation must complete in the Keystore.
internal fun completeBiometricProof(expected: Cipher, authenticated: Cipher?): BiometricResult {
    if (authenticated !== expected) return BiometricResult.FAILED
    return try {
        val challenge = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val proof = expected.doFinal(challenge)
        if (proof.size > challenge.size) BiometricResult.VERIFIED else BiometricResult.KEY_ERROR
    } catch (error: Exception) {
        keyFailure(error)
    }
}

internal class AndroidBiometricVerifier(private val activity: FragmentActivity) : BiometricVerifier {
    override suspend fun verify(accountId: String, purpose: BiometricPurpose): BiometricResult {
        val capability = try {
            BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG)
        } catch (_: RuntimeException) {
            return BiometricResult.UNAVAILABLE
        } catch (_: LinkageError) {
            return BiometricResult.UNAVAILABLE
        }
        biometricCapabilityError(capability)?.let { return it }
        return try {
            val cipher = withContext(Dispatchers.IO) {
                biometricCipher(accountId, create = purpose == BiometricPurpose.ENABLE)
            }
            val result = withContext(Dispatchers.Main.immediate) { prompt(purpose, cipher) }
            result.error ?: withContext(Dispatchers.IO) { completeBiometricProof(cipher, result.cipher) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            keyFailure(error)
        } catch (_: LinkageError) {
            BiometricResult.KEY_ERROR
        }
    }

    private data class Outcome(val cipher: Cipher? = null, val error: BiometricResult? = null)

    private suspend fun prompt(purpose: BiometricPurpose, cipher: Cipher): Outcome {
        if (activity.isFinishing || activity.isDestroyed || activity.supportFragmentManager.isStateSaved ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) return Outcome(error = BiometricResult.CANCELLED)

        val title = when (purpose) {
            BiometricPurpose.ENABLE -> "Enable Biometric Lock"
            BiometricPurpose.DISABLE -> "Disable Biometric Lock"
            BiometricPurpose.UNLOCK -> "Unlock OPACLY"
            BiometricPurpose.SENSITIVE -> "Confirm this action"
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setNegativeButtonText("Cancel")
            .build()
        val executor = ContextCompat.getMainExecutor(activity)
        return suspendCancellableCoroutine { continuation ->
            lateinit var prompt: BiometricPrompt
            fun cancel() {
                try {
                    if (!activity.isDestroyed) prompt.cancelAuthentication()
                } catch (_: IllegalStateException) {
                    // The fragment host detached after the request had already been rejected.
                }
            }
            // Callbacks are serialized on main. Ignore a late result from a stopped host.
            prompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (continuation.isActive) continuation.resume(Outcome(cipher = result.cryptoObject?.cipher))
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (continuation.isActive) continuation.resume(Outcome(error = biometricPromptError(errorCode)))
                }

                override fun onAuthenticationFailed() {
                    if (!continuation.isActive) return
                    continuation.resume(Outcome(error = BiometricResult.FAILED))
                    cancel()
                }
            })
            continuation.invokeOnCancellation {
                if (Looper.myLooper() == Looper.getMainLooper()) cancel() else executor.execute { cancel() }
            }
            if (continuation.isActive) prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        }
    }
}

// Distinct from the session token key. A missing alias on unlock is a recovery event.
private const val STORE = "AndroidKeyStore"
private val keyLock = Any()

private fun biometricAlias(accountId: String): String {
    require(accountId.isNotBlank())
    val digest = MessageDigest.getInstance("SHA-256").digest(accountId.toByteArray(Charsets.UTF_8))
    return "opacly_biometric_" + Base64.encodeToString(digest, Base64.NO_WRAP or Base64.URL_SAFE)
}

private fun biometricCipher(accountId: String, create: Boolean): Cipher = synchronized(keyLock) {
    val alias = biometricAlias(accountId)
    val key = if (create) {
        // ENABLE is only offered while the policy is off. Replace any orphaned key left
        // by a cancelled enrollment, which may since have been invalidated.
        generateKey(alias)
    } else {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        store.getKey(alias, null) as? SecretKey
            ?: throw KeyPermanentlyInvalidatedException()
    }
    Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
}

private fun generateKey(alias: String): SecretKey {
    val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setUserAuthenticationRequired(true)
        .setInvalidatedByBiometricEnrollment(true) // API 24 is the app minimum.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
    } else {
        @Suppress("DEPRECATION")
        spec.setUserAuthenticationValidityDurationSeconds(-1)
    }
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
        init(spec.build())
        generateKey()
    }
}

internal suspend fun deleteBiometricKey(accountId: String): Unit = withContext(Dispatchers.IO) {
    try {
        synchronized(keyLock) {
            val store = KeyStore.getInstance(STORE).apply { load(null) }
            val alias = biometricAlias(accountId)
            if (store.containsAlias(alias)) store.deleteEntry(alias)
        }
    } catch (_: Exception) {
        throw IllegalStateException("Could not remove the biometric key.")
    } catch (_: LinkageError) {
        throw IllegalStateException("Could not remove the biometric key.")
    }
}

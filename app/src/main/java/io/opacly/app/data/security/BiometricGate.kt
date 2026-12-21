package io.opacly.app.data.security

import android.security.keystore.KeyPermanentlyInvalidatedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest

internal enum class BiometricPurpose { ENABLE, DISABLE, UNLOCK, SENSITIVE }
internal enum class BiometricResult {
    VERIFIED, NO_HARDWARE, UNAVAILABLE, NOT_ENROLLED, CANCELLED, FAILED, LOCKED_OUT, INVALIDATED, KEY_ERROR
}

internal fun interface BiometricVerifier {
    suspend fun verify(accountId: String, purpose: BiometricPurpose): BiometricResult
}

internal data class BiometricState(
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val busy: Boolean = false,
    val error: BiometricResult? = null
) {
    val canRecover: Boolean get() = locked && !busy && when (error) {
        BiometricResult.NO_HARDWARE, BiometricResult.NOT_ENROLLED,
        BiometricResult.INVALIDATED, BiometricResult.KEY_ERROR -> true
        else -> false
    }
}

// Main-thread policy. The activity owns the prompt. Neither a host nor an authentication
// grant is retained in the ViewModel, and every request has its own one-shot answer.
internal class BiometricGate {
    private class Request(val account: String, val purpose: BiometricPurpose) {
        val answer = CompletableDeferred<BiometricResult>()
    }

    private val request = MutableStateFlow<Request?>(null)
    private val current = MutableStateFlow(BiometricState())
    val state = current.asStateFlow()
    private var account: String? = null
    private var session = 0L
    private var background = 0L

    fun bind(accountId: String?, enabled: Boolean) {
        session++
        cancelRequest()
        account = accountId
        current.value = BiometricState(enabled = enabled, locked = enabled)
    }

    fun onBackground() {
        background++
        cancelRequest()
        val state = current.value
        current.value = state.copy(locked = state.enabled)
    }

    private fun cancelRequest() {
        val pending = request.value ?: return
        request.value = null
        current.value = current.value.copy(busy = false)
        pending.answer.complete(BiometricResult.CANCELLED)
    }

    suspend fun serve(verifier: BiometricVerifier) {
        request.collectLatest { pending ->
            if (pending == null) return@collectLatest
            val result = try {
                verifier.verify(pending.account, pending.purpose)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: KeyPermanentlyInvalidatedException) {
                BiometricResult.INVALIDATED
            } catch (_: Exception) {
                BiometricResult.KEY_ERROR
            }
            if (request.value === pending) pending.answer.complete(result)
        }
    }

    private suspend fun verify(
        purpose: BiometricPurpose,
        persist: (suspend (Boolean) -> Unit)? = null
    ): Boolean {
        val pending = Request(account ?: return false, purpose)
        val initial = current.value
        if (initial.busy) return false
        current.value = initial.copy(busy = true, error = null)
        request.value = pending
        try {
            val result = pending.answer.await()
            // A response already queued on main may outlive logout or a background transition.
            if (request.value !== pending) return false
            request.value = null
            if (result != BiometricResult.VERIFIED) {
                val lostAccess = when (result) {
                    BiometricResult.INVALIDATED, BiometricResult.KEY_ERROR, BiometricResult.LOCKED_OUT,
                    BiometricResult.NOT_ENROLLED, BiometricResult.NO_HARDWARE -> true
                    else -> false
                }
                current.value = initial.copy(error = result, locked = initial.locked || (initial.enabled && lostAccess))
                return false
            }

            if (persist != null) {
                val owner = session
                val started = background
                val enabled = purpose == BiometricPurpose.ENABLE
                try {
                    persist(enabled)
                    currentCoroutineContext().ensureActive()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (owner == session) current.value = initial.copy(locked = initial.enabled, error = BiometricResult.KEY_ERROR)
                    return false
                }
                if (owner != session) return false
                current.value = BiometricState(enabled, locked = enabled && started != background)
            } else {
                current.value = initial.copy(locked = false, error = null)
            }
            return true
        } finally {
            if (request.value === pending) cancelRequest()
        }
    }

    suspend fun unlock() {
        if (current.value.locked) verify(BiometricPurpose.UNLOCK)
    }

    suspend fun authorizeAction(): Boolean {
        val state = current.value
        if (account == null || state.locked || state.busy) return false
        return !state.enabled || verify(BiometricPurpose.SENSITIVE)
    }

    suspend fun change(enabled: Boolean, persist: suspend (Boolean) -> Unit) {
        val state = current.value
        if (state.locked || state.enabled == enabled) return
        verify(if (enabled) BiometricPurpose.ENABLE else BiometricPurpose.DISABLE, persist)
    }
}

package io.opacly.app.ui.scanner

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Main-thread only. This guard lives with the in-memory gate target, never in a
// saved-state Bundle. A camera left pointing at a rejected QR must not retry it.
internal class GateSubmissionGuard(private val now: () -> Long = SystemClock::elapsedRealtime) {
    var busy by mutableStateOf(false)
        private set
    var canRetry by mutableStateOf(false)
        private set
    private var lastCode: String? = null
    private var retryAfter = 0L

    fun tryStart(code: String, manual: Boolean = false): Boolean {
        if (busy) return false
        // Typing a new OTP is an explicit user action. Only camera frames can replay silently.
        if (!manual && code == lastCode && (canRetry || now() < retryAfter)) return false
        busy = true
        canRetry = false
        lastCode = code
        return true
    }

    fun complete() {
        retryAfter = now() + 1_500L
        canRetry = true
        busy = false
    }

    fun retry() {
        if (!busy) canRetry = false
    }
}

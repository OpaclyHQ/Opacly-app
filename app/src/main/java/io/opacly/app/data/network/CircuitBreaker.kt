package io.opacly.app.data.network

/**
 * Thread-safe circuit breaker (CLOSED -> OPEN -> HALF_OPEN) to protect external
 * and upstream APIs (pricing recommendations, geocoding) from cascading failures.
 */
class CircuitBreaker(
    private val failureThreshold: Int = 4,
    private val openDurationMs: Long = 30_000L,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    enum class State { CLOSED, OPEN, HALF_OPEN }

    private var state: State = State.CLOSED
    private var consecutiveFailures: Int = 0
    private var openedAtMs: Long = 0L
    private var halfOpenInFlight: Boolean = false

    @Synchronized
    fun currentState(): State {
        if (state == State.OPEN && nowMs() - openedAtMs >= openDurationMs) {
            state = State.HALF_OPEN
            halfOpenInFlight = false
        }
        return state
    }

    @Synchronized
    fun allowRequest(): Boolean {
        return when (currentState()) {
            State.CLOSED -> true
            State.OPEN -> false
            State.HALF_OPEN -> {
                if (halfOpenInFlight) false
                else {
                    halfOpenInFlight = true
                    true
                }
            }
        }
    }

    @Synchronized
    fun recordSuccess() {
        consecutiveFailures = 0
        openedAtMs = 0L
        halfOpenInFlight = false
        state = State.CLOSED
    }

    @Synchronized
    fun recordFailure() {
        halfOpenInFlight = false
        consecutiveFailures++
        if (state == State.HALF_OPEN || consecutiveFailures >= failureThreshold) {
            state = State.OPEN
            openedAtMs = nowMs()
        }
    }

    @Synchronized
    internal fun reset() {
        consecutiveFailures = 0
        openedAtMs = 0L
        halfOpenInFlight = false
        state = State.CLOSED
    }
}

package io.opacly.app

import io.opacly.app.data.network.CircuitBreaker
import io.opacly.app.data.network.NetworkTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResilienceAndTelemetryTest {

    @Test
    fun circuitBreakerOpensAfterThresholdAndRecoversViaHalfOpen() {
        var now = 1_000L
        val breaker = CircuitBreaker(failureThreshold = 2, openDurationMs = 5_000L, nowMs = { now })

        assertEquals(CircuitBreaker.State.CLOSED, breaker.currentState())
        assertTrue(breaker.allowRequest())
        breaker.recordFailure()
        assertEquals(CircuitBreaker.State.CLOSED, breaker.currentState())

        assertTrue(breaker.allowRequest())
        breaker.recordFailure()
        assertEquals(CircuitBreaker.State.OPEN, breaker.currentState())
        assertFalse(breaker.allowRequest())

        // After cooldown, exactly one probe request is permitted in HALF_OPEN.
        now += 5_000L
        assertEquals(CircuitBreaker.State.HALF_OPEN, breaker.currentState())
        assertTrue(breaker.allowRequest())
        assertFalse(breaker.allowRequest())

        breaker.recordSuccess()
        assertEquals(CircuitBreaker.State.CLOSED, breaker.currentState())
        assertTrue(breaker.allowRequest())
    }

    @Test
    fun telemetryGeneratesValidW3cTraceparentAndRedactsSecrets() {
        val trace = NetworkTelemetry.newTraceContext()
        assertEquals(32, trace.traceId.length)
        assertEquals(16, trace.spanId.length)
        assertTrue(trace.traceparent.matches(Regex("^00-[0-9a-f]{32}-[0-9a-f]{16}-01$")))
        assertTrue(trace.startEpochNs > 0L)

        val json = NetworkTelemetry.formatJson(
            level = "INFO",
            event = "test_event",
            fields = mapOf(
                "authorization" to "Bearer secret-jwt",
                "email" to "driver@example.test",
                "status" to 200,
                "path" to "/api/v1/spots"
            )
        )
        assertFalse(json.contains("secret-jwt"))
        assertFalse(json.contains("driver@example.test"))
        assertTrue(json.contains("\"[REDACTED]\""))
        assertTrue(json.contains("\"status\":200"))
        assertTrue(json.contains("\"path\":\"/api/v1/spots\""))
    }

    @Test
    fun latencySnapshotComputesPercentiles() {
        NetworkTelemetry.reset()
        for (ms in 1L..20L) {
            NetworkTelemetry.recordLatency(ms * 10L)
        }
        val snapshot = NetworkTelemetry.latencySnapshot()
        assertEquals(20, snapshot.sampleCount)
        assertEquals(100L, snapshot.p50Ms)
        assertEquals(190L, snapshot.p95Ms)
    }

    @Test
    fun cacheTelemetryTracksBackendRedisAndMemoryHits() {
        NetworkTelemetry.reset()
        NetworkTelemetry.recordCacheStatus("HIT (redis-rest)")
        NetworkTelemetry.recordCacheStatus("HIT (redis-rest)")
        NetworkTelemetry.recordCacheStatus("HIT (memory-ttl)")
        NetworkTelemetry.recordCacheStatus("MISS")
        NetworkTelemetry.recordCacheStatus(null)

        val cache = NetworkTelemetry.cacheSnapshot()
        assertEquals(2L, cache.redisHits)
        assertEquals(1L, cache.memoryHits)
        assertEquals(1L, cache.misses)
    }
}

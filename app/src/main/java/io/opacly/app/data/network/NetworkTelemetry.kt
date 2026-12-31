package io.opacly.app.data.network

import android.util.Log
import java.security.SecureRandom

/**
 * Pure-Kotlin structured JSON logger, W3C Trace Context generator (traceId/spanId/epochNs),
 * and rolling p50/p95 API latency tracker. Safe in both Android runtime and pure JVM unit tests.
 */
object NetworkTelemetry {
    private const val TAG = "OPACLY_TELEMETRY"
    private const val MAX_SAMPLES = 200
    private val HEX = "0123456789abcdef".toCharArray()
    private val REDACTED_KEYS = setOf("authorization", "cookie", "token", "password", "email", "otp", "secret")

    private val random = SecureRandom()
    private val durationsMs = LongArray(MAX_SAMPLES)
    private var sampleCount = 0
    private var writeIndex = 0
    private var redisHits = 0L
    private var memoryHits = 0L
    private var cacheMisses = 0L

    data class TraceContext(
        val traceId: String,
        val spanId: String,
        val traceparent: String,
        val startEpochNs: Long
    )

    data class LatencySnapshot(
        val sampleCount: Int,
        val p50Ms: Long,
        val p95Ms: Long
    )

    data class CacheSnapshot(
        val redisHits: Long,
        val memoryHits: Long,
        val misses: Long
    )

    fun newTraceContext(): TraceContext {
        val traceId = randomHex(16)
        val spanId = randomHex(8)
        val startEpochNs = System.currentTimeMillis() * 1_000_000L
        return TraceContext(
            traceId = traceId,
            spanId = spanId,
            traceparent = "00-$traceId-$spanId-01",
            startEpochNs = startEpochNs
        )
    }

    @Synchronized
    fun recordLatency(durationMs: Long) {
        val safeMs = if (durationMs < 0L) 0L else durationMs
        durationsMs[writeIndex] = safeMs
        writeIndex = (writeIndex + 1) % MAX_SAMPLES
        if (sampleCount < MAX_SAMPLES) sampleCount++
    }

    @Synchronized
    fun recordCacheStatus(headerValue: String?) {
        val raw = headerValue?.trim()?.lowercase().orEmpty()
        if (raw.isEmpty()) return
        when {
            raw.startsWith("hit") && "redis" in raw -> redisHits++
            raw.startsWith("hit") -> memoryHits++
            raw.startsWith("miss") -> cacheMisses++
        }
    }

    @Synchronized
    fun cacheSnapshot(): CacheSnapshot = CacheSnapshot(
        redisHits = redisHits,
        memoryHits = memoryHits,
        misses = cacheMisses
    )

    @Synchronized
    internal fun reset() {
        sampleCount = 0
        writeIndex = 0
        durationsMs.fill(0L)
        redisHits = 0L
        memoryHits = 0L
        cacheMisses = 0L
    }

    @Synchronized
    fun latencySnapshot(): LatencySnapshot {
        if (sampleCount == 0) return LatencySnapshot(0, 0L, 0L)
        val snapshot = durationsMs.copyOf(sampleCount)
        snapshot.sort()
        val p50Index = ((sampleCount - 1) * 50) / 100
        val p95Index = ((sampleCount - 1) * 95) / 100
        return LatencySnapshot(
            sampleCount = sampleCount,
            p50Ms = snapshot[p50Index],
            p95Ms = snapshot[p95Index]
        )
    }

    fun formatJson(level: String, event: String, fields: Map<String, Any?> = emptyMap()): String {
        val sb = StringBuilder(128)
        sb.append('{')
        appendPair(sb, "ts_epoch_ns", System.currentTimeMillis() * 1_000_000L, first = true)
        appendPair(sb, "level", level)
        appendPair(sb, "event", event)
        for ((key, value) in fields) {
            if (key.lowercase() in REDACTED_KEYS) {
                appendPair(sb, key, "[REDACTED]")
            } else {
                appendPair(sb, key, value)
            }
        }
        sb.append('}')
        return sb.toString()
    }

    fun logJson(level: String, event: String, fields: Map<String, Any?> = emptyMap()) {
        val payload = formatJson(level, event, fields)
        try {
            when (level.uppercase()) {
                "ERROR" -> Log.e(TAG, payload)
                "WARN" -> Log.w(TAG, payload)
                else -> Log.i(TAG, payload)
            }
        } catch (_: Throwable) {
            // Pure JVM unit tests do not mock android.util.Log.
        }
    }

    private fun randomHex(byteLength: Int): String {
        val bytes = ByteArray(byteLength)
        random.nextBytes(bytes)
        val chars = CharArray(byteLength * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX[v ushr 4]
            chars[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(chars)
    }

    private fun appendPair(sb: StringBuilder, key: String, value: Any?, first: Boolean = false) {
        if (!first) sb.append(',')
        appendJsonString(sb, key)
        sb.append(':')
        when (value) {
            null -> sb.append("null")
            is Boolean, is Int, is Long, is Short, is Byte -> sb.append(value.toString())
            is Double -> sb.append(if (value.isFinite()) value.toString() else "null")
            is Float -> sb.append(if (value.isFinite()) value.toString() else "null")
            else -> appendJsonString(sb, value.toString())
        }
    }

    private fun appendJsonString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') {
                    sb.append("\\u")
                    val hex = ch.code.toString(16).padStart(4, '0')
                    sb.append(hex)
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }
}

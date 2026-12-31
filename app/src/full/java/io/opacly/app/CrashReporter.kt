package io.opacly.app

import android.app.Application
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid

/**
 * DSN-gated Sentry crash & performance reporting for the `full` distribution flavor.
 *
 * - Activates ONLY when `BuildConfig.SENTRY_DSN` is non-blank (supplied via CI secret / env).
 * - Disables default PII, screenshots, view hierarchy, and auto session tracking for DPDP Act 2023 alignment.
 * - Scrubs user identity and sensitive keys from every outgoing event before transmission.
 */
object CrashReporter {
    private val SENSITIVE_KEYS = setOf(
        "authorization", "cookie", "set-cookie", "token", "password",
        "email", "otp", "secret", "phone", "vehicle", "plate"
    )

    @Volatile
    var isActive: Boolean = false
        private set

    fun initialize(application: Application) {
        val dsn = BuildConfig.SENTRY_DSN.trim()
        if (dsn.isEmpty() || isActive) return
        try {
            SentryAndroid.init(application) { options ->
                options.dsn = dsn
                options.environment = if (BuildConfig.DEBUG) "debug" else BuildConfig.BUILD_TYPE
                options.release = "${BuildConfig.APPLICATION_ID}@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}"
                options.tracesSampleRate = if (BuildConfig.DEBUG) 1.0 else 0.2
                options.isSendDefaultPii = false
                options.isEnableAutoSessionTracking = false
                options.isAttachScreenshot = false
                options.isAttachViewHierarchy = false
                options.beforeSend = SentryOptions.BeforeSendCallback { event, _ ->
                    scrubEvent(event)
                }
            }
            isActive = true
        } catch (_: Throwable) {
            isActive = false
        }
    }

    internal fun scrubEvent(event: SentryEvent): SentryEvent {
        event.user = null
        event.request?.let { req ->
            req.cookies = null
            req.headers = req.headers
                ?.filterKeys { key -> key.lowercase() !in SENSITIVE_KEYS }
                ?.toMutableMap()
            req.data = null
        }
        event.extras?.keys?.toList()?.forEach { key ->
            if (SENSITIVE_KEYS.any { key.contains(it, ignoreCase = true) }) {
                event.setExtra(key, "[REDACTED]")
            }
        }
        event.tags?.keys?.toList()?.forEach { key ->
            if (SENSITIVE_KEYS.any { key.contains(it, ignoreCase = true) }) {
                event.removeTag(key)
            }
        }
        return event
    }

    fun captureException(throwable: Throwable) {
        if (!isActive) return
        try {
            Sentry.captureException(throwable)
        } catch (_: Throwable) {
            // Never mask or replace original failures during crash reporting.
        }
    }

    fun captureMessage(event: String, level: String = "INFO") {
        if (!isActive) return
        try {
            val sentryLevel = when (level.uppercase()) {
                "ERROR" -> SentryLevel.ERROR
                "WARN", "WARNING" -> SentryLevel.WARNING
                else -> SentryLevel.INFO
            }
            Sentry.captureMessage(event, sentryLevel)
        } catch (_: Throwable) {
            // Non-fatal telemetry failure.
        }
    }
}

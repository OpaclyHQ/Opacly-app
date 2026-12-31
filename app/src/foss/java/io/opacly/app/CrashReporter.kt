package io.opacly.app

import android.app.Application

/**
 * FOSS flavor stub: excludes the Sentry SDK completely so F-Droid builds contain zero
 * third-party crash-reporting or telemetry dependencies.
 */
object CrashReporter {
    val isActive: Boolean = false

    fun initialize(@Suppress("UNUSED_PARAMETER") application: Application) = Unit

    fun captureException(@Suppress("UNUSED_PARAMETER") throwable: Throwable) = Unit

    fun captureMessage(
        @Suppress("UNUSED_PARAMETER") event: String,
        @Suppress("UNUSED_PARAMETER") level: String = "INFO"
    ) = Unit
}

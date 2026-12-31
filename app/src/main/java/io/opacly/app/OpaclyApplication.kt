package io.opacly.app

import android.app.Application
import android.content.Context
import io.opacly.app.data.network.NetworkTelemetry
import io.opacly.app.data.network.TlsSecurityConfig

/**
 * Application entrypoint that installs bundled Conscrypt as the highest-priority
 * cryptographic provider before any networking or Keystore consumers initialize.
 */
class OpaclyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.initialize(this)
        installCrashSafeModeGuard()
        TlsSecurityConfig.installConscryptProvider()
        MapplsInitializer.initialize(this)
    }

    private fun installCrashSafeModeGuard() {
        val prefs = getSharedPreferences("opacly_crash_prefs", Context.MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                // Record only class name & timestamp (never sensitive exception messages or tokens).
                prefs.edit()
                    .putString("last_crash_type", throwable::class.java.simpleName)
                    .putLong("last_crash_ts", System.currentTimeMillis())
                    .commit()
                NetworkTelemetry.logJson(
                    level = "ERROR",
                    event = "uncaught_exception",
                    fields = mapOf(
                        "thread" to thread.name,
                        "exception_type" to throwable::class.java.simpleName
                    )
                )
                CrashReporter.captureException(throwable)
            } catch (_: Throwable) {
                // Never mask the original exception while writing crash metadata.
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }
}

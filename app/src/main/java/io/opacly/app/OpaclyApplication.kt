package io.opacly.app

import android.app.Application
import android.content.Context
import com.mappls.sdk.maps.Mappls
import io.opacly.app.data.network.NetworkTelemetry
import io.opacly.app.data.network.TlsSecurityConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks Mappls SDK readiness explicitly instead of swallowing initialization failures silently.
 */
object MapplsInitializer {
    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    fun initialize(application: Application): Boolean {
        if (!BuildConfig.MAPPLS_CONFIGURED) return false
        if (_isReady.value) return true
        return try {
            Mappls.getInstance(application.applicationContext)
            _isReady.value = true
            true
        } catch (_: Throwable) {
            _isReady.value = false
            false
        }
    }
}

/**
 * Application entrypoint that installs bundled Conscrypt as the highest-priority
 * cryptographic provider before any networking or Keystore consumers initialize.
 */
class OpaclyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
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
            } catch (_: Throwable) {
                // Never mask the original exception while writing crash metadata.
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }
}

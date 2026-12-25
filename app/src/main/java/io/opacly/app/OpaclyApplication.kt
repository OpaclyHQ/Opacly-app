package io.opacly.app

import android.app.Application
import com.mappls.sdk.maps.Mappls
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
        TlsSecurityConfig.installConscryptProvider()
        MapplsInitializer.initialize(this)
    }
}

package io.opacly.app

import android.app.Application
import com.mappls.sdk.maps.Mappls
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks Mappls SDK readiness explicitly in the `full` flavor.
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

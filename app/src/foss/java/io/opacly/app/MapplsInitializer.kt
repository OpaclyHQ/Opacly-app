package io.opacly.app

import android.app.Application
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * FOSS flavor stub: excludes the proprietary Mappls SDK completely.
 * Users still get full Photon geocoding search, facility listing, coordinate copy, and directions.
 */
object MapplsInitializer {
    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    fun initialize(@Suppress("UNUSED_PARAMETER") application: Application): Boolean = false
}

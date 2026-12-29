package io.opacly.app.ui.driver

import android.content.Context
import android.view.View

/**
 * FOSS flavor map surface: cleanly signals unavailability so ExploreMapHost displays
 * the facility list, Photon geocoding search, Copy Coords, and Directions actions.
 */
internal fun createPlatformMapSurface(context: Context): ExploreMapSurface = FossUnavailableMapSurface(context)

private class FossUnavailableMapSurface(context: Context) : ExploreMapSurface {
    override val view: View = View(context)

    override fun create(onReady: () -> Unit, onFailure: () -> Unit, onSelect: (String?) -> Unit) {
        onFailure()
    }

    override fun start() = Unit
    override fun resume() = Unit
    override fun pause() = Unit
    override fun stop() = Unit
    override fun destroy() = Unit
    override fun lowMemory() = Unit
    override fun markers(pins: List<FacilityPin>) = Unit
    override fun move(point: MapPoint) = Unit
}

package io.opacly.app.ui.driver

import io.opacly.app.data.ParkingListing
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal data class MapPoint(val latitude: Double, val longitude: Double) {
    val valid get() = latitude in -90.0..90.0 && longitude in -180.0..180.0

    fun distanceKm(other: MapPoint): Double {
        val dLat = Math.toRadians(other.latitude - latitude)
        val dLon = Math.toRadians(other.longitude - longitude)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(latitude)) * cos(Math.toRadians(other.latitude)) * sin(dLon / 2).pow(2)
        return 2 * 6371.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}

// A new request can target the same coordinates after the driver has panned.
internal class MapFocus(val point: MapPoint)

internal data class FacilityPin(val id: String, val name: String, val point: MapPoint)

internal fun ParkingListing.pin(): FacilityPin? {
    val point = MapPoint(latitude, longitude)
    // A missing facility position must not create a marker at Null Island.
    if (!point.valid || (latitude == 0.0 && longitude == 0.0)) return null
    return FacilityPin(id, name, point)
}

internal fun ParkingListing.distanceLabel(origin: MapPoint?): String {
    val point = pin()?.point ?: return ""
    return if (origin == null) "" else String.format(Locale.US, " • %.1f km", origin.distanceKm(point))
}

internal fun matchingFacilities(
    listings: List<ParkingListing>,
    available: Set<String>,
    query: String,
    origin: MapPoint?
): List<ParkingListing> {
    val text = query.trim()
    val matches = listings.filter {
        it.id in available && (text.isEmpty() || it.name.contains(text, ignoreCase = true) ||
            it.address.contains(text, ignoreCase = true))
    }
    if (origin == null) return matches
    return matches.sortedBy { it.pin()?.point?.let(origin::distanceKm) ?: Double.POSITIVE_INFINITY }
}

package io.opacly.app

import com.mappls.sdk.geojson.Point
import io.opacly.app.data.ParkingListing
import io.opacly.app.ui.driver.facilityId
import io.opacly.app.ui.driver.feature
import io.opacly.app.ui.driver.pin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MapplsGeoJsonTest {
    private val north = ParkingListing("a", "North", "Lake Road", 28.69, 77.21, 40.0, 10, 4)
    private val south = ParkingListing("b", "South", "Hill Road", 28.51, 77.19, 70.0, 20, 3)

    @Test
    fun geoJsonKeepsLongitudeLatitudeOrderAndRemoteIdsRegardlessOfInputOrder() {
        val first = listOf(north, south).map { requireNotNull(it.pin()).feature() }
        val point = first[1].geometry() as Point
        assertEquals(south.longitude, point.longitude(), 0.000001)
        assertEquals(south.latitude, point.latitude(), 0.000001)
        assertEquals("a", first.facilityId())
        assertEquals("b", first.reversed().facilityId())
        assertNull(first.take(0).facilityId())
    }
}

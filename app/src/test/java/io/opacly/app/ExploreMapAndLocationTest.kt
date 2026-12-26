package io.opacly.app

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.mappls.sdk.geojson.Point
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.network.GeocodePlace
import io.opacly.app.ui.FacilityState
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.driver.ExploreContent
import io.opacly.app.ui.driver.MapPoint
import io.opacly.app.ui.driver.facilityId
import io.opacly.app.ui.driver.feature
import io.opacly.app.ui.driver.matchingFacilities
import io.opacly.app.ui.driver.pin
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w420dp-h900dp")
class ExploreMapAndLocationTest {
    @get:Rule val compose = createComposeRule()
    private val north = ParkingListing("a", "North", "Lake Road", 28.69, 77.21, 40.0, 10, 4)
    private val south = ParkingListing("b", "South", "Hill Road", 28.51, 77.19, 70.0, 20, 3)
    private val place = GeocodePlace("Museum", "Delhi", 28.52, 77.19)
    private val device = MapPoint(28.49, 77.18)
    private val listings = mutableStateOf(listOf(north, south))
    private val query = mutableStateOf("")
    private val account = mutableStateOf("first")
    private val booked = mutableListOf<ParkingListing>()
    private lateinit var map: RecordingExploreMap

    private fun show(configured: Boolean = true, offline: Boolean = false) {
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                // Same account boundary as DriverPortal.
                key(account.value) {
                    ExploreContent(
                        listings = listings.value,
                        facilities = FacilityState(confirmed = true, available = setOf("a", "b")),
                        policy = FeaturePolicy(maintenance = false),
                        searchQuery = query.value,
                        geocodeResults = if (offline) emptyList() else listOf(place),
                        geocodeFailed = offline && query.value.length >= 3,
                        configured = configured,
                        onQuery = { query.value = it },
                        onRefresh = {},
                        onBookListing = { booked.add(it) },
                        mapFactory = { context -> RecordingExploreMap(context).also { map = it } },
                        locationControl = { locate ->
                            TextButton(onClick = { locate(device) }) { Text("Use fix") }
                        }
                    )
                }
            }
        }
        if (configured) {
            compose.runOnIdle { map.ready() }
            compose.waitForIdle()
        }
    }

    @Test fun geoJsonKeepsLongitudeLatitudeOrderAndRemoteIdsRegardlessOfInputOrder() {
        val first = listOf(north, south).map { requireNotNull(it.pin()).feature() }
        val point = first[1].geometry() as Point
        assertEquals(south.longitude, point.longitude(), 0.000001)
        assertEquals(south.latitude, point.latitude(), 0.000001)
        assertEquals("a", first.facilityId())
        assertEquals("b", first.reversed().facilityId())
        assertNull(first.take(0).facilityId())
    }

    @Test fun invalidCoordinatesStaySearchableWithoutPinsOrFictitiousDistances() {
        val invalid = listOf(
            north.copy(latitude = Double.NaN), north.copy(longitude = Double.POSITIVE_INFINITY),
            north.copy(latitude = -91.0), north.copy(longitude = 181.0),
            north.copy(latitude = 0.0, longitude = 0.0)
        )
        assertTrue(invalid.all { it.pin() == null })
        val matches = matchingFacilities(
            listOf(invalid.first(), south, north.copy(id = "inactive")), setOf("a", "b"), " road ", device
        )
        assertEquals(listOf(south, invalid.first()), matches)
    }

    @Test fun markerSelectsCurrentServerRowAfterReorderAndBackgroundDismissesDetails() {
        show()
        val updated = south.copy(ratePerHour = 85.0)
        compose.runOnIdle { listings.value = listOf(updated, north) }
        compose.runOnIdle {
            assertEquals(listOf(updated.pin(), north.pin()), map.renders.last())
            map.tap("b")
        }
        compose.onNodeWithTag("listing_detail_panel").assertIsDisplayed()
        compose.runOnIdle { assertEquals(updated.pin()?.point, map.moves.last()) }
        compose.onNodeWithTag("reserve_slot_button").assertIsEnabled().performClick()
        assertEquals(listOf(updated), booked)
        compose.runOnIdle { map.tap(null) }
        compose.onNodeWithTag("listing_detail_panel").assertDoesNotExist()
    }

    @Test fun selectionTracksSoldOutAndRemovedRowsAndDoesNotReviveOnReappearance() {
        show()
        compose.runOnIdle { map.tap("a") }
        compose.onNodeWithTag("reserve_slot_button").assertIsEnabled()
        compose.runOnIdle { listings.value = listOf(north.copy(availableSlots = 0), south) }
        compose.onNodeWithTag("reserve_slot_button").assertIsNotEnabled()
        compose.runOnIdle { listings.value = listOf(south) }
        compose.onNodeWithTag("listing_detail_panel").assertDoesNotExist()
        compose.runOnIdle { listings.value = listOf(north, south) }
        compose.onNodeWithTag("listing_detail_panel").assertDoesNotExist()
        assertTrue(booked.isEmpty())
    }

    @Test fun permissionFreeSearchAndBookingStillWorkWithoutSdkOrPhoton() {
        show(configured = false, offline = true)
        compose.onNodeWithTag("explore_map_unavailable").assertIsDisplayed()
        compose.onNodeWithTag("map_search_field").performTextReplacement("absent")
        compose.onNodeWithText("No matching facilities.").assertIsDisplayed()
        compose.onNodeWithText("Place search unavailable.", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("map_search_field").performTextReplacement("hill")
        compose.onNodeWithTag("facility_a").assertDoesNotExist()
        compose.onNodeWithTag("facility_b").performClick()
        compose.onNodeWithTag("reserve_slot_button").performClick()
        assertEquals(listOf(south), booked)
    }

    @Test fun filteringDropsStaleSelectionAndReprojectsOnlyMatchingFacilities() {
        show()
        compose.runOnIdle { map.tap("a") }
        compose.onNodeWithTag("listing_detail_panel").assertIsDisplayed()
        compose.onNodeWithTag("map_search_field").performTextReplacement("hill")
        compose.onNodeWithTag("listing_detail_panel").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(south.pin()), map.renders.last())
            assertEquals(south.pin()?.point, map.moves.last())
            map.tap("a")
        }
        compose.onNodeWithTag("listing_detail_panel").assertDoesNotExist()
    }

    @Test fun placeSearchMovesCameraAndSortsWithoutRequiringLiteralFacilityNameMatch() {
        show()
        compose.onNodeWithTag("map_search_field").performTextReplacement("mus")
        compose.onNodeWithText("Museum").performClick()
        compose.onNodeWithText("By distance from Museum").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("", query.value)
            assertEquals(MapPoint(place.latitude, place.longitude), map.moves.last())
            assertEquals(listOf("b", "a"), map.renders.last().map { it.id })
        }
    }

    @Test fun deviceFixRecentersEvenWhenRepeatedAndAccountSwitchDiscardsOldFocusAndCallbacks() {
        show()
        repeat(2) { compose.onNodeWithText("Use fix").performClick() }
        val old = compose.runOnIdle {
            assertEquals(listOf(device, device), map.moves.takeLast(2))
            map.tap("b")
            map
        }
        compose.onNodeWithTag("listing_detail_panel").assertIsDisplayed()
        compose.runOnIdle { account.value = "next" }
        compose.runOnIdle {
            assertEquals("destroy", old.events.last())
            map.ready()
            old.tap("b")
        }
        compose.onNodeWithTag("listing_detail_panel").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(north.pin()?.point), map.moves) }
    }
}

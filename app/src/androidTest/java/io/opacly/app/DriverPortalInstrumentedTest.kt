package io.opacly.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.opacly.app.data.ParkingListing
import io.opacly.app.ui.FacilityState
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.driver.ExploreContent
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriverPortalInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun offlineExploreFiltersAndSelectsTheActualFacilityWithoutLocationOrMapCredentials() {
        val lot = ParkingListing("7", "North", "Lake Road", 28.69, 77.21, 40.0, 10, 4)
        val selections = mutableListOf<ParkingListing>()
        compose.setContent {
            var query by remember { mutableStateOf("") }
            OpaclyAppTheme(darkTheme = false) {
                ExploreContent(
                    listings = listOf(lot, lot.copy(id = "8", name = "South")),
                    facilities = FacilityState(confirmed = true, available = setOf("7", "8")),
                    policy = FeaturePolicy(maintenance = false),
                    searchQuery = query,
                    geocodeResults = emptyList(),
                    geocodeFailed = true,
                    configured = false,
                    onQuery = { query = it },
                    onRefresh = {},
                    onBookListing = { selections.add(it) },
                    locationControl = {}
                )
            }
        }
        compose.onNodeWithTag("map_search_field").performTextReplacement("North")
        val results = compose.onNodeWithTag("explore_results")
        results.performScrollToNode(hasTestTag("facility_7"))
        compose.onNodeWithTag("facility_8").assertDoesNotExist()
        compose.onNodeWithTag("facility_7").performClick()
        results.performScrollToNode(hasTestTag("reserve_slot_button"))
        compose.onNodeWithTag("reserve_slot_button").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(lot), selections) }
    }
}

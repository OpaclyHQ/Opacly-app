package io.opacly.app

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import io.opacly.app.data.RegisteredVehicle
import io.opacly.app.data.Vehicle
import io.opacly.app.data.VehicleSnapshot
import io.opacly.app.ui.VehicleState
import io.opacly.app.ui.driver.BookingVehiclePicker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VehicleSelectionComposeTest {
    @get:Rule val compose = createComposeRule()

    private val car = RegisteredVehicle("v1", 7, Vehicle("DL01AB1234", "Car", "driver@example.test"))
    private val bike = RegisteredVehicle("v2", 7, Vehicle("KA02XY5678", "Bike", "driver@example.test"))
    private val both = VehicleSnapshot(listOf(car, bike), bookingSupported = true)
    private var state by mutableStateOf(VehicleState().reconcile(both))
    private var enabled by mutableStateOf(true)
    private val selections = mutableListOf<String>()
    private var refreshes = 0

    private fun render() {
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(260.dp)) {
                    BookingVehiclePicker(
                        state = state, enabled = enabled,
                        onSelect = { id ->
                            selections.add(id)
                            state = state.select(id)
                        },
                        onRefresh = { refreshes++ }
                    )
                    Button(onClick = {}, enabled = enabled && state.canBook) { Text("Confirm") }
                }
            }
        }
    }

    @Test fun emptyInventoryShowsProfileGuidanceAndFirstRefreshSelectsFirstVehicle() {
        state = VehicleState().reconcile(VehicleSnapshot(emptyList(), bookingSupported = true))
        render()
        compose.onNodeWithText("No registered vehicles.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.runOnIdle { state = state.reconcile(both) }
        compose.onNodeWithText(car.vehicle.licensePlate).assertIsSelected()
        compose.onNodeWithText(bike.vehicle.licensePlate).assertIsNotSelected()
        compose.onNodeWithText("Confirm").assertIsEnabled()
    }

    @Test fun plateAndRadioTapsSelectExactlyOnceUsingStableIds() {
        render()
        compose.onNodeWithText(bike.vehicle.licensePlate).performClick().assertIsSelected()
        compose.onNodeWithTag("vehicle-radio-v1", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithText(car.vehicle.licensePlate).assertIsSelected()
        compose.onNodeWithText(bike.vehicle.licensePlate).assertIsNotSelected()
        compose.runOnIdle { assertEquals(listOf("v2", "v1"), selections) }
    }

    @Test fun remoteDeletionClearsSelectionAndRequiresNewChoiceBeforeConfirmation() {
        render()
        compose.onNodeWithText(bike.vehicle.licensePlate).performClick()
        compose.runOnIdle { state = state.reconcile(both.copy(items = listOf(car))) }
        compose.onNodeWithText(bike.vehicle.licensePlate).assertDoesNotExist()
        compose.onNodeWithText(car.vehicle.licensePlate).assertIsNotSelected()
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.runOnIdle { assertNull(state.selected) }
        compose.onNodeWithText(car.vehicle.licensePlate).performClick()
        compose.onNodeWithText("Confirm").assertIsEnabled()
    }

    @Test fun busyOrDisabledPickerCannotChangeTheSelection() {
        state = state.copy(loading = true)
        render()
        compose.onNodeWithText("Checking vehicles…").assertIsDisplayed()
        compose.onNodeWithText(bike.vehicle.licensePlate).assertIsNotEnabled()
        compose.onNodeWithText("Refresh").assertIsNotEnabled()
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.runOnIdle {
            state = state.copy(loading = false)
            enabled = false
        }
        compose.onNodeWithText(bike.vehicle.licensePlate).assertIsNotEnabled()
        compose.onNodeWithText("Refresh").assertIsNotEnabled()
    }

    @Test fun failedVerificationOffersRetryWithoutEnablingCachedRows() {
        state = state.copy(confirmed = false, error = "Vehicle check failed.")
        render()
        compose.onNodeWithText("Vehicle check failed.").assertIsDisplayed()
        compose.onNodeWithText(car.vehicle.licensePlate).assertIsNotEnabled()
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test fun unboundBookingContractBlocksSelectionAndConfirmation() {
        state = state.reconcile(both.copy(bookingSupported = false))
        render()
        compose.onNodeWithText("The server cannot verify vehicles for booking yet.").assertIsDisplayed()
        compose.onNodeWithText(car.vehicle.licensePlate).assertIsNotEnabled()
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
    }
}

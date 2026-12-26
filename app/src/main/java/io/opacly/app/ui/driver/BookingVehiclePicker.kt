package io.opacly.app.ui.driver

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.opacly.app.ui.VehicleState
import io.opacly.app.ui.theme.InterFontFamily
import io.opacly.app.ui.theme.JetBrainsMonoFontFamily

@Composable
internal fun BookingVehiclePicker(
    state: VehicleState,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    onRefresh: () -> Unit
) {
    val ready = enabled && !state.busy
    val selectable = ready && state.confirmed && state.bookingSupported
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (state.loading) "Checking vehicles…" else "Registered vehicles",
                modifier = Modifier.weight(1f),
                fontFamily = InterFontFamily
            )
            TextButton(onClick = onRefresh, enabled = ready) {
                Text(if (state.error != null) "Retry" else "Refresh", fontFamily = InterFontFamily)
            }
        }
        val message = when {
            state.busy -> null
            state.error != null -> state.error
            !state.confirmed -> "Refresh to verify your registered vehicles."
            state.items.isEmpty() -> "No registered vehicles. Add a vehicle in your profile."
            !state.bookingSupported -> "The server cannot verify vehicles for booking yet."
            state.selected == null -> "Select a vehicle before confirming."
            else -> null
        }
        if (message != null) {
            Text(
                message, fontFamily = InterFontFamily, style = MaterialTheme.typography.bodySmall,
                color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(Modifier.selectableGroup()) {
            state.items.forEach { item ->
                key(item.id) {
                    val selected = state.confirmed && item == state.selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = selected, enabled = selectable, role = Role.RadioButton,
                                onClick = { onSelect(item.id) }
                            )
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // One accessible target handles taps on the plate, radio and rest of the row.
                        RadioButton(
                            selected = selected, onClick = null, enabled = selectable,
                            modifier = Modifier.padding(horizontal = 12.dp).testTag("vehicle-radio-${item.id}")
                        )
                        Column(Modifier.weight(1f)) {
                            Text(item.vehicle.licensePlate, fontFamily = JetBrainsMonoFontFamily)
                            Text(item.vehicle.type, fontFamily = InterFontFamily, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

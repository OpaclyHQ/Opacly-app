package io.opacly.app.ui.driver

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import io.opacly.app.data.vehicleTypes
import io.opacly.app.ui.SessionStatus

internal val reservationHours = listOf(1, 2, 4, 8, 12)

// Only these UI choices may cross process death. Session verification happens in AppNavigation.
internal class DriverNavigation(val scope: String = "") {
    var tab by mutableIntStateOf(0)
    var search by mutableStateOf("")
    var selectedId by mutableStateOf<String?>(null)
    var setupId by mutableStateOf<String?>(null)
        private set
    var hours by mutableIntStateOf(2)
    var mode by mutableStateOf("low_latency")
    var vehicleType by mutableStateOf("Car")

    // Keep map focus between tabs, but never serialize a location or a price approval.
    var origin by mutableStateOf<MapFocus?>(null)
    var placeName by mutableStateOf<String?>(null)
    var initialRate: Double? = null
        private set

    fun startSetup(id: String, rate: Double) {
        initialRate = rate
        hours = 2
        setupId = id
    }

    fun dismissSetup() {
        setupId = null
        initialRate = null
        hours = 2
    }

    companion object {
        val saver = listSaver<DriverNavigation, Any>(
            save = {
                listOf(it.scope, it.tab, it.search.take(512), it.selectedId.orEmpty(),
                    it.setupId.orEmpty(), it.hours, it.mode, it.vehicleType)
            },
            restore = { values ->
                DriverNavigation(values[0] as String).apply {
                    tab = (values[1] as Int).takeIf { it in 0..4 } ?: 0
                    search = values[2] as String
                    selectedId = (values[3] as String).takeIf { it.isNotEmpty() }
                    setupId = (values[4] as String).takeIf { it.isNotEmpty() && tab == 0 }
                    hours = (values[5] as Int).takeIf { it in reservationHours } ?: 2
                    if (values[6] == "high_thinking") mode = "high_thinking"
                    vehicleType = (values[7] as String).takeIf { it in vehicleTypes } ?: "Car"
                }
            }
        )
    }
}

internal val LocalDriverNavigation = staticCompositionLocalOf<DriverNavigation?> { null }

@Composable
internal fun driverNavigation(): DriverNavigation =
    LocalDriverNavigation.current ?: remember { DriverNavigation() }

// Stay above the lock and revalidation branches. Neither can expose the saved route.
@Composable
internal fun rememberDriverNavigation(session: SessionStatus, scope: String): DriverNavigation {
    var saved by rememberSaveable(stateSaver = DriverNavigation.saver) {
        mutableStateOf(DriverNavigation())
    }
    val expected = when (session) {
        SessionStatus.Restoring, SessionStatus.Locked -> return saved
        is SessionStatus.Verified -> if (session.profile.role == "DRIVER") scope else ""
        else -> ""
    }
    if (saved.scope == expected) return saved
    val fresh = remember(expected) { DriverNavigation(expected) }
    SideEffect { saved = fresh }
    return fresh
}

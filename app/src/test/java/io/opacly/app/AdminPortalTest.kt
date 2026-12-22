package io.opacly.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.ui.admin.AdminDeleteUser
import io.opacly.app.ui.admin.AdminFlagSwitch
import io.opacly.app.ui.admin.AdminSectionStatus
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AdminPortalTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun switchShowsOnlyConfirmedValueAndBlocksProtectedOrPendingChanges() {
        var flag by mutableStateOf(FeatureFlag("maintenance_mode", false, is_protected = true))
        var pending by mutableStateOf(false)
        val requests = mutableListOf<Boolean>()
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                AdminFlagSwitch(flag, pending) { requests.add(it) }
            }
        }
        val toggle = compose.onNodeWithContentDescription("maintenance_mode")
        toggle.assertIsOff().assertIsNotEnabled()
        compose.runOnIdle { flag = flag.copy(is_protected = false) }
        toggle.assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(listOf(true), requests)
            pending = true
        }
        toggle.assertIsOff().assertIsNotEnabled()
        compose.runOnIdle {
            flag = flag.copy(value = true)
            pending = false
        }
        toggle.assertIsOn().assertIsEnabled()
    }

    @Test
    fun deletingRequiresConfirmationAndCancellationNeverSubmits() {
        var user by mutableStateOf(AdminUserItem("driver@example.test", "Driver", "DRIVER", is_protected = true))
        var pending by mutableStateOf(false)
        var requests = 0
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                AdminDeleteUser(user, pending) {
                    requests++
                    pending = true
                }
            }
        }
        val delete = compose.onNodeWithContentDescription("Delete Driver")
        delete.assertIsNotEnabled()
        compose.runOnIdle { user = user.copy(is_protected = false) }
        delete.performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Delete user?").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, requests) }
        delete.performClick()
        compose.onNodeWithText("Delete").performClick()
        delete.assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test
    fun failedLoadOffersRetryWithoutShowingAnEmptyResultUntilSuccess() {
        var loading by mutableStateOf(false)
        var error by mutableStateOf<String?>("Directory unavailable.")
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                AdminSectionStatus(loading, error, "No registered users.") { loading = true }
            }
        }
        compose.onNodeWithText("Directory unavailable.").assertExists()
        compose.onNodeWithText("Retry").performClick()
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.onNodeWithText("No registered users.").assertDoesNotExist()
        compose.runOnIdle {
            error = null
            loading = false
        }
        compose.onNodeWithText("No registered users.").assertExists()
    }
}

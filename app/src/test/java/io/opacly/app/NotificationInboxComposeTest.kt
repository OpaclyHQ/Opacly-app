package io.opacly.app

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.opacly.app.data.NotificationItem
import io.opacly.app.ui.InboxState
import io.opacly.app.ui.InboxStatus
import io.opacly.app.ui.InboxStatusBanner
import io.opacly.app.ui.NotificationInboxButton
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w420dp-h850dp")
class NotificationInboxComposeTest {
    @get:Rule val compose = createComposeRule()
    private val server = NotificationItem(7, "Update", "Details", timestamp = 1, serverId = "n-1")
    private val rows = mutableStateOf(listOf(server))
    private val state = mutableStateOf(InboxState(status = InboxStatus.SYNCED))
    private val read = mutableListOf<Long>()
    private var refreshes = 0
    private var batches = 0
    private val refresh get() = compose.onNodeWithContentDescription("Refresh notifications")
    private val all get() = compose.onNodeWithText("Mark all read")

    private fun show() {
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                NotificationInboxButton(
                    rows.value, state.value, onRefresh = { refreshes++ },
                    onMarkRead = { read.add(it) }, onMarkAll = { batches++ }
                )
            }
        }
    }

    @Test
    fun bannerSeparatesDeviceConnectionServerAndInboxFailuresFromConfirmedSync() {
        compose.setContent {
            OpaclyAppTheme(darkTheme = true) { InboxStatusBanner(state.value) { refreshes++ } }
        }
        for ((status, label) in listOf(
            InboxStatus.UNKNOWN to "Cannot check the network",
            InboxStatus.OFFLINE to "Offline. Live actions need a connection.",
            InboxStatus.CHECKING to "Checking the connection…",
            InboxStatus.UNSUPPORTED to "Online. Server does not support inbox sync.",
            InboxStatus.UNREACHABLE to "Internet connected. Server unavailable.",
            InboxStatus.FAILED to "Online. Inbox sync failed.",
            InboxStatus.SYNCED to "Online. Inbox synced."
        )) {
            compose.runOnIdle { state.value = InboxState(status = status) }
            compose.onNodeWithText(label).assertIsDisplayed()
            val retry = compose.onNodeWithText("Retry sync")
            if (status == InboxStatus.FAILED || status == InboxStatus.UNREACHABLE) retry.performClick()
            else retry.assertDoesNotExist()
        }
        compose.runOnIdle { assertEquals(2, refreshes) }
    }

    @Test
    fun bellShowsLiveUnreadCountAndPendingReadDisablesFurtherActionsUntilConfirmed() {
        show()
        val badge = compose.onNodeWithText("1", useUnmergedTree = true)
        badge.assertIsDisplayed()
        compose.onNodeWithTag("notifications_inbox_btn").performClick()
        compose.onNodeWithText("1 unread").assertExists()
        compose.onNodeWithText("From server").assertExists()
        compose.onNodeWithText("Mark read").performClick()
        compose.runOnIdle {
            assertEquals(listOf(7L), read)
            state.value = state.value.copy(pending = setOf(7L))
        }
        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        all.assertIsNotEnabled()
        refresh.assertIsNotEnabled()
        compose.runOnIdle {
            rows.value = listOf(server.copy(isRead = true))
            state.value = InboxState(status = InboxStatus.SYNCED)
        }
        compose.onNodeWithText("0 unread").assertExists()
        compose.onNodeWithText("Read").assertIsNotEnabled()
        all.assertIsNotEnabled()
        compose.onNodeWithText("Close").performClick()
        badge.assertDoesNotExist()
    }

    @Test
    fun offlineAndUnsupportedServerLeaveCachedRowsVisibleAndDeviceOnlyRowsActionable() {
        state.value = InboxState(status = InboxStatus.OFFLINE)
        show()
        compose.onNodeWithTag("notifications_inbox_btn").performClick()
        refresh.assertIsNotEnabled()
        compose.onNodeWithText("Unread").assertIsNotEnabled()
        all.assertIsNotEnabled()
        compose.runOnIdle { state.value = InboxState(status = InboxStatus.UNSUPPORTED) }
        compose.onNodeWithText("Unread").assertIsNotEnabled()
        all.assertIsNotEnabled()
        compose.runOnIdle {
            state.value = InboxState(status = InboxStatus.OFFLINE)
            rows.value = listOf(server.copy(id = 8, serverId = null))
        }
        compose.onNodeWithText("Device only").assertExists()
        compose.onNodeWithText("Mark read").performClick()
        compose.runOnIdle { assertEquals(listOf(8L), read) }
    }

    @Test
    fun markAllFailureKeepsUnreadItemsAndRefreshDistinguishesCachedFromConfirmedEmpty() {
        show()
        compose.onNodeWithTag("notifications_inbox_btn").performClick()
        all.performClick()
        compose.runOnIdle {
            assertEquals(1, batches)
            state.value = InboxState(status = InboxStatus.FAILED, error = "Read status was not confirmed.")
        }
        compose.onNodeWithText("Read status was not confirmed.").assertExists()
        compose.onNodeWithText("1 unread").assertExists()
        all.assertIsEnabled()
        refresh.performClick()
        compose.runOnIdle {
            assertEquals(1, refreshes)
            state.value = InboxState(status = InboxStatus.CHECKING, refreshing = true)
        }
        refresh.assertIsNotEnabled()
        all.assertIsNotEnabled()
        compose.runOnIdle {
            rows.value = emptyList()
            state.value = InboxState(status = InboxStatus.UNREACHABLE)
        }
        compose.onNodeWithText("No cached notifications.").assertExists()
        compose.onNodeWithText("No notifications yet.").assertDoesNotExist()
        compose.runOnIdle { state.value = InboxState(status = InboxStatus.SYNCED) }
        compose.onNodeWithText("No notifications yet.").assertExists()
    }
}

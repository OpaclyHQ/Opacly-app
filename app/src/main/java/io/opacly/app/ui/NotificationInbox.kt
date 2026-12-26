package io.opacly.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.NotificationItem
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.theme.*
import java.text.DateFormat
import java.util.Date

private val InboxState.label: String
    get() = when {
        refreshing -> "Refreshing inbox…"
        pending.isNotEmpty() && status == InboxStatus.SYNCED -> "Updating read status…"
        else -> when (status) {
            InboxStatus.UNKNOWN -> "Cannot check the network"
            InboxStatus.OFFLINE -> "Offline. Live actions need a connection."
            InboxStatus.CHECKING -> "Checking the connection…"
            InboxStatus.UNREACHABLE -> "Internet connected. Server unavailable."
            InboxStatus.UNSUPPORTED -> "Online. Server does not support inbox sync."
            InboxStatus.FAILED -> "Online. Inbox sync failed."
            InboxStatus.SYNCED -> "Online. Inbox synced."
        }
    }

@Composable
internal fun InboxStatusBanner(state: InboxState, onRefresh: () -> Unit) {
    val colors = OpaclyTheme.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            state.label,
            Modifier.weight(1f).padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.textPrimary, fontFamily = InterFontFamily, fontSize = 12.sp
        )
        if (state.status == InboxStatus.UNREACHABLE || state.status == InboxStatus.FAILED) {
            TextButton(onClick = onRefresh, enabled = !state.busy) { Text("Retry sync") }
        }
    }
}

@Composable
internal fun NotificationInbox(viewModel: ParkingViewModel, accountId: String) {
    key(accountId) {
        val rows by viewModel.notifications.collectAsStateWithLifecycle()
        val state by viewModel.inboxState.collectAsStateWithLifecycle()
        NotificationInboxButton(
            rows.filter { it.accountId == accountId }, state,
            viewModel::refreshNotifications, viewModel::markNotificationRead, viewModel::markAllNotificationsRead
        )
    }
}

@Composable
internal fun NotificationInboxButton(
    items: List<NotificationItem>,
    state: InboxState,
    onRefresh: () -> Unit,
    onMarkRead: (Long) -> Unit,
    onMarkAll: () -> Unit
) {
    val colors = OpaclyTheme.colors
    val unread = items.count { !it.isRead }
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = Modifier.testTag("notifications_inbox_btn")) {
        BadgedBox(badge = {
            if (unread > 0) {
                Badge(containerColor = colors.sysError, contentColor = Color.White) {
                    Text("$unread", fontFamily = GeistFontFamily, fontSize = 10.sp)
                }
            }
        }) {
            Icon(Icons.Default.Notifications, "Notifications", tint = colors.textPrimary)
        }
    }
    if (!open) return

    val canRefresh = !state.busy && state.status != InboxStatus.OFFLINE && state.status != InboxStatus.UNKNOWN
    val remoteEnabled = state.status == InboxStatus.SYNCED || state.status == InboxStatus.FAILED
    val canReadAll = !state.busy && unread > 0 && (remoteEnabled || items.none { !it.isRead && it.serverId != null })
    AlertDialog(
        onDismissRequest = { open = false },
        containerColor = colors.surfaceDefault,
        shape = OpaclyShapes.CardShapeLarge,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Notifications", Modifier.weight(1f), fontFamily = GeistFontFamily, color = colors.textPrimary)
                IconButton(onClick = onRefresh, enabled = canRefresh) {
                    Icon(Icons.Default.Refresh, "Refresh notifications")
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$unread unread", fontFamily = GeistFontFamily, color = colors.textPrimary)
                Text(state.label, color = colors.textSecondary, fontFamily = InterFontFamily)
                state.error?.let {
                    Text(
                        it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = colors.sysError, fontFamily = InterFontFamily
                    )
                }
                if (items.isEmpty() && !state.refreshing) {
                    Text(
                        if (state.status == InboxStatus.SYNCED) "No notifications yet." else "No cached notifications.",
                        color = colors.textSecondary, fontFamily = InterFontFamily
                    )
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 360.dp)) {
                    items(items, key = { it.id }) { row ->
                        NotificationCard(
                            row, pending = row.id in state.pending,
                            enabled = !row.isRead && !state.busy && (row.serverId == null || remoteEnabled),
                            onMarkRead = { onMarkRead(row.id) }
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onMarkAll, enabled = canReadAll) { Text("Mark all read") }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } }
    )
}

@Composable
private fun NotificationCard(row: NotificationItem, pending: Boolean, enabled: Boolean, onMarkRead: () -> Unit) {
    val colors = OpaclyTheme.colors
    val source = if (row.serverId == null) "Device only" else "From server"
    val action = when {
        pending -> "Saving…"
        row.isRead -> "Read"
        enabled -> "Mark read"
        else -> "Unread"
    }
    GlassCard(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClickLabel = "Mark read", onClick = onMarkRead)
    ) {
        Text(
            row.title, fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold,
            color = if (row.isRead) colors.textSecondary else colors.textPrimary
        )
        Text(row.message, fontFamily = InterFontFamily, fontSize = 13.sp, color = colors.textSecondary)
        Text(
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(row.timestamp)),
            fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = colors.textSecondary
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(source, Modifier.weight(1f), fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
            Text(action, fontFamily = InterFontFamily, fontSize = 12.sp, color = if (enabled) colors.interactiveDefault else colors.textSecondary)
        }
    }
}

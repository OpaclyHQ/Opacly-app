package io.opacly.app.ui

import io.opacly.app.data.InboxAccessDenied
import io.opacly.app.data.InboxUnavailable
import io.opacly.app.data.InboxUnsupported
import java.io.IOException

internal enum class InboxStatus {
    UNKNOWN, OFFLINE, CHECKING, UNREACHABLE, UNSUPPORTED, FAILED, SYNCED
}

internal data class InboxState(
    val status: InboxStatus = InboxStatus.CHECKING,
    val refreshing: Boolean = false,
    val pending: Set<Long> = emptySet(),
    val error: String? = null
) {
    val busy get() = refreshing || pending.isNotEmpty()

    fun failed(cause: Exception): InboxState {
        val (status, reason) = when (cause) {
            is InboxUnavailable, is IOException ->
                InboxStatus.UNREACHABLE to "Can't reach the service. Check your connection and retry."
            is InboxUnsupported ->
                InboxStatus.UNSUPPORTED to "The server does not support this inbox request."
            is InboxAccessDenied ->
                InboxStatus.FAILED to "Inbox access could not be verified. Sign in again."
            else -> InboxStatus.FAILED to "Inbox update failed. Refresh and try again."
        }
        val detail = when {
            pending.size > 1 -> "Some items may still be unread. "
            pending.isNotEmpty() -> "Read status was not confirmed. "
            else -> ""
        }
        return InboxState(status, error = detail + reason)
    }
}

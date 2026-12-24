package io.opacly.app.data

import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.NotificationApi
import io.opacly.app.data.network.NotificationDto
import io.opacly.app.data.network.verifiedIdentity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import retrofit2.Response

internal class InboxUnavailable : Exception()
internal class InboxUnsupported : Exception()
internal class InboxAccessDenied : Exception()

private fun Response<*>.requireConfirmation() {
    when (code()) {
        200 -> return
        401, 403 -> throw InboxAccessDenied()
        404, 405, 501 -> throw InboxUnsupported()
        else -> error("Inbox request rejected")
    }
}

// Server summaries must be safe for an announcement. Never persist raw gate
// proofs, contact details or structured payloads accidentally included in text.
private val privateContent = Regex(
    """(?i)\b(otp|pin|code|qr|token|bearer|password|secret|proof|passcode)\b|[0-9]{4,}|@|://|[{}\[\]\p{Cc}]"""
)
private val notificationId = Regex("[a-zA-Z0-9_-]{1,128}")

private fun NotificationDto.toRow(account: String): NotificationItem {
    require(notificationId.matches(id) && title.isNotBlank() && message.isNotBlank())
    val created = instant(requireNotNull(created_at))
    if (read_at != null) require(instant(read_at) >= created)
    val hide = title.length > 120 || message.length > 500 ||
        privateContent.containsMatchIn(title) || privateContent.containsMatchIn(message)
    return NotificationItem(
        accountId = account, serverId = id, timestamp = created, isRead = read_at != null,
        title = if (hide) "Account update" else title,
        message = if (hide) "Open your account to review this update." else message
    )
}

internal class NotificationSync(
    private val repository: ParkingRepository,
    private val api: NotificationApi,
    private val verifySession: suspend () -> Response<AuthMeResponse>?,
    private val role: String,
    private val authorized: () -> Boolean
) {
    private val lock = repository.database.notificationSyncLock

    private suspend fun checkAccess() {
        currentCoroutineContext().ensureActive()
        if (!authorized()) throw InboxAccessDenied()
    }

    private suspend fun verifyAccount() {
        checkAccess()
        val response = verifySession() ?: throw InboxUnavailable()
        if (response.code() == 401 || response.code() == 403) throw InboxAccessDenied()
        if (response.code() != 200) throw InboxUnavailable()
        if (response.body()?.verifiedIdentity(repository.accountId)?.role != role) throw InboxAccessDenied()
        checkAccess()
    }

    // Serialize fetch through commit across activities, without holding a DB
    // transaction during HTTP. Only a complete snapshot can remove old rows.
    suspend fun refresh() = lock.withLock {
        checkAccess()
        val readiness = api.getHealth()
        if (readiness.code() != 200 || readiness.body()?.status != "ready") throw InboxUnavailable()
        verifyAccount()
        val rows = linkedMapOf<String, NotificationItem>()
        val cursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            checkAccess()
            val response = api.getNotifications(cursor)
            checkAccess()
            response.requireConfirmation()
            val page = requireNotNull(response.body())
            require(page.success)
            for (dto in requireNotNull(page.items)) {
                val row = dto.toRow(repository.accountId)
                val previous = rows[dto.id]
                // Adjacent pages may overlap. Never accept conflicting event data.
                if (previous != null) require(previous.copy(isRead = row.isRead) == row)
                rows[dto.id] = if (previous?.isRead == true) previous else row
            }
            cursor = page.next_cursor
            if (cursor != null) {
                require(cursor.isNotBlank() && cursor.length <= 2048 && cursors.add(cursor) && cursors.size < 100)
            }
        } while (cursor != null)
        checkAccess()
        repository.replaceRemoteNotifications(rows.values.toList())
    }

    // No bulk endpoint. Mark just the requested snapshot, committing each
    // acknowledgement independently so retry skips already confirmed IDs.
    suspend fun markRead(ids: Set<Long>) = lock.withLock {
        checkAccess()
        val unread = repository.notifications.first().filter { it.id in ids && !it.isRead }
        val remote = unread.mapNotNull { it.serverId }
        if (remote.isNotEmpty()) verifyAccount()
        for (id in remote) {
            checkAccess()
            val response = api.markNotificationRead(id)
            checkAccess()
            response.requireConfirmation()
            require(response.body()?.success == true)
            repository.confirmNotificationRead(id)
        }
        for (item in unread) {
            if (item.serverId == null) {
                checkAccess()
                repository.markNotificationRead(item.id)
            }
        }
    }
}

package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.NotificationItem
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.*
import io.opacly.app.ui.InboxState
import io.opacly.app.ui.InboxStatus
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionStatus
import io.opacly.app.ui.SessionTokens
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class NotificationInboxAndOfflineStatusTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val email = "driver@example.test"
    private val first = NotificationDto("event-a", "Booking", "Confirmed", "2026-01-01T00:00:00Z")
    private val second = first.copy(id = "event-b", created_at = "2026-01-01T05:31:00.123456+05:30")
    private val read = "2026-01-01T00:03:00Z"
    private val device = MutableStateFlow(DeviceConnection.ONLINE)
    private val cursors = CopyOnWriteArrayList<String?>()
    private val writes = CopyOnWriteArrayList<String>()
    private lateinit var model: ParkingViewModel
    private lateinit var repo: ParkingRepository

    private fun page(vararg items: NotificationDto, next: String? = null) =
        Response.success(NotificationsResponse(true, items.toList(), next))

    private fun <T> rejected(code: Int): Response<T> = Response.error(code, "private".toResponseBody())

    @Volatile private var health: suspend () -> Response<HealthStatusResponse> = {
        Response.success(HealthStatusResponse("ready"))
    }
    @Volatile private var list: suspend (String?) -> Response<NotificationsResponse> = { page(first) }
    @Volatile private var patch: suspend (String) -> Response<SimpleSuccessResponse> = {
        Response.success(SimpleSuccessResponse(true))
    }
    @Volatile private var principal = email

    private val api = object : NotificationApi, OpaclyApi {
        override suspend fun login(email: String, password: String) =
            Response.success(TokenResponse("tok-$email", "bearer", email, "Driver", "DRIVER", wallet_balance = 0.0))
        override suspend fun getFeatureFlags() = Response.success(emptyList<FeatureFlag>())
        override suspend fun register(request: RegisterRequest) = error("unused")
        override suspend fun getUsers() = error("unused")
        override suspend fun deleteUser(email: String) = error("unused")
        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest) = error("unused")
        override suspend fun getHealth() = health()
        override suspend fun getNotifications(cursor: String?): Response<NotificationsResponse> {
            cursors.add(cursor)
            return list(cursor)
        }
        override suspend fun markNotificationRead(id: String, request: MarkNotificationReadRequest): Response<SimpleSuccessResponse> {
            assertTrue(request.is_read)
            writes.add(id)
            return patch(id)
        }
    }

    private val tokens = object : SessionTokens {
        private var value: String? = null
        override fun get() = value
        override fun save(token: String) { value = token }
        override fun clear() { value = null }
    }

    private suspend fun login(account: String) {
        principal = account
        val done = CompletableDeferred<UserProfile?>()
        model.loginUser(account, "Pass123!") { done.complete(it) }
        assertEquals(account, done.await()?.email)
    }

    private suspend fun await(status: InboxStatus) =
        model.inboxState.first { !it.busy && it.status == status }

    private suspend fun refresh(status: InboxStatus = InboxStatus.SYNCED) {
        model.refreshNotifications()
        assertTrue(model.inboxState.value.refreshing)
        await(status)
    }

    private fun scenario(block: suspend () -> Unit) {
        app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    repo = ParkingRepository(db, email)
                    model = ParkingViewModel(
                        app, db, { api }, tokens, notificationApiFactory = { api }, connectivity = device,
                        verifySession = {
                            Response.success(AuthMeResponse(true, AccountIdentity(17, principal, "DRIVER", true)))
                        }, chat = { _, _, _ -> "" }
                    )
                    try {
                        withTimeout(15_000) {
                            model.sessionStatus.first { it == SessionStatus.SignedOut }
                            login(email)
                            await(InboxStatus.SYNCED)
                            model.notifications.first { it.size == 1 }
                            model.unreadNotificationCount.first { it == 1 }
                            block()
                        }
                    } finally {
                        model.viewModelScope.coroutineContext.job.cancelAndJoin()
                        db.close()
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    @Test fun fullSnapshotMergesOverlappingPagesKeepsReadsAndExpiresMissingEvents() = scenario {
        val original = model.notifications.value.single()
        list = { cursor ->
            if (cursor == null) page(first, next = "more") else page(first.copy(read_at = read), second)
        }
        refresh()
        val rows = model.notifications.first { it.size == 2 }
        assertEquals(listOf(null, null, "more"), cursors.toList())
        assertEquals(60_123L, rows.first().timestamp - rows.last().timestamp)
        assertEquals(original.copy(isRead = true), rows.last())
        list = { page(first) }
        repeat(2) { refresh() }
        assertEquals(original.copy(isRead = true), repo.notifications.first().single())
        model.unreadNotificationCount.first { it == 0 }
        list = { page() }
        refresh()
        assertTrue(model.notifications.first { it.isEmpty() }.isEmpty())
    }

    @Test fun failedSecondPageInvalidTimeAndMissingItemsNeverEraseConfirmedRows() = scenario {
        val before = repo.notifications.first()
        list = { if (it == null) page(second, next = "more") else rejected(500) }
        refresh(InboxStatus.FAILED)
        assertEquals(before, repo.notifications.first())
        list = { page(second, next = "cycle") }
        refresh(InboxStatus.FAILED)
        assertEquals(before, repo.notifications.first())
        for (invalid in listOf(
            NotificationsResponse(true), NotificationsResponse(false, emptyList()),
            NotificationsResponse(true, listOf(first.copy(created_at = "bad"))),
            NotificationsResponse(true, listOf(first.copy(read_at = "bad"))),
            NotificationsResponse(true, listOf(first.copy(id = "../wrong"))),
            NotificationsResponse(true, listOf(first, first.copy(title = "Conflict")))
        )) {
            list = { Response.success(invalid) }
            refresh(InboxStatus.FAILED)
            assertEquals(before, repo.notifications.first())
        }
    }

    @Test fun untrustedProofsAndPrivateMessagesAreNotCachedOrAnnounced() = scenario {
        list = { page(first.copy(title = "Entry OTP", message = "0123"), second.copy(message = "me@example.test")) }
        refresh()
        val items = model.notifications.first { it.size == 2 }
        assertTrue(items.all { it.title == "Account update" && "0123" !in it.message && "@" !in it.message })
        assertEquals(items, repo.notifications.first())
    }

    @Test fun offlineAndUnknownKeepCacheWhileReconnectRequiresReadinessAndASuccessfulList() = scenario {
        val cached = model.notifications.value.single()
        for ((connection, expected) in listOf(
            DeviceConnection.UNKNOWN to InboxStatus.UNKNOWN, DeviceConnection.OFFLINE to InboxStatus.OFFLINE
        )) {
            device.value = connection
            await(expected)
            model.markNotificationRead(cached.id)
            model.markAllNotificationsRead()
            model.refreshNotifications()
            assertEquals(expected, model.inboxState.value.status)
            assertEquals(listOf(cached), repo.notifications.first())
            assertTrue(writes.isEmpty())
        }
        health = { rejected(503) }
        device.value = DeviceConnection.ONLINE
        await(InboxStatus.UNREACHABLE)
        health = { Response.success(HealthStatusResponse("ok")) }
        refresh(InboxStatus.UNREACHABLE)
        assertEquals(1, cursors.size)
        health = { Response.success(HealthStatusResponse("ready")) }
        list = { rejected(404) }
        refresh(InboxStatus.UNSUPPORTED)
        list = { throw SocketTimeoutException("private") }
        refresh(InboxStatus.UNREACHABLE)
        assertFalse(model.inboxState.value.error.orEmpty().contains("private"))
        assertEquals(listOf(cached), repo.notifications.first())
        device.value = DeviceConnection.OFFLINE
        await(InboxStatus.OFFLINE)
        list = { page(second) }
        device.value = DeviceConnection.ONLINE
        await(InboxStatus.SYNCED)
        assertEquals(second.id, repo.notifications.first().single().serverId)
    }

    @Test fun readWaitsForServerAndOverlappingSubmissionsCannotRaceIt() = scenario {
        val item = model.notifications.value.single()
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        patch = {
            entered.complete(Unit)
            release.await()
            Response.success(SimpleSuccessResponse(true))
        }
        model.markNotificationRead(item.id)
        entered.await()
        try {
            model.markNotificationRead(item.id)
            model.markAllNotificationsRead()
            model.refreshNotifications()
            assertEquals(setOf(item.id), model.inboxState.value.pending)
            assertEquals(listOf(first.id), writes.toList())
            assertEquals(1, cursors.size)
            assertFalse(repo.notifications.first().single().isRead)
        } finally {
            release.complete(Unit)
        }
        await(InboxStatus.SYNCED)
        model.unreadNotificationCount.first { it == 0 }
        model.markAllNotificationsRead()
        refresh()
        assertTrue(repo.notifications.first().single().isRead)
        assertEquals(listOf(first.id), writes.toList())
    }

    @Test fun readAndBulkFailuresNeverCommitAnUnconfirmedAcknowledgement() = scenario {
        val item = model.notifications.value.single()
        for ((code, expected) in listOf(
            401 to InboxStatus.FAILED, 403 to InboxStatus.FAILED, 405 to InboxStatus.UNSUPPORTED,
            500 to InboxStatus.FAILED, 200 to InboxStatus.FAILED, 0 to InboxStatus.UNREACHABLE
        )) {
            for (bulk in listOf(false, true)) {
                patch = {
                    when (code) {
                        0 -> throw SocketTimeoutException("private")
                        200 -> Response.success(SimpleSuccessResponse(false))
                        else -> rejected(code)
                    }
                }
                if (bulk) model.markAllNotificationsRead() else model.markNotificationRead(item.id)
                val failed = await(expected)
                assertTrue(failed.pending.isEmpty())
                assertFalse(requireNotNull(failed.error).contains("private"))
                assertEquals(listOf(item), repo.notifications.first())
                assertEquals(1, model.unreadNotificationCount.value)
                refresh()
            }
        }
        assertEquals(12, writes.size)
    }

    @Test fun partialBulkRetrySkipsConfirmedIdsAndNeverSendsDeviceRowIds() = scenario {
        list = { page(first, second) }
        refresh()
        repo.database.notificationDao().insert(NotificationItem(title = "Local", message = "Device", accountId = email))
        model.notifications.first { it.size == 3 }
        patch = { if (it == first.id) rejected(500) else Response.success(SimpleSuccessResponse(true)) }
        model.markAllNotificationsRead()
        await(InboxStatus.FAILED)
        assertEquals(listOf(second.id, first.id), writes.toList())
        assertEquals(second.id, repo.notifications.first().single { it.isRead }.serverId)
        patch = { Response.success(SimpleSuccessResponse(true)) }
        model.markAllNotificationsRead()
        await(InboxStatus.SYNCED)
        assertEquals(listOf(second.id, first.id, first.id), writes.toList())
        assertEquals(3, repo.notifications.first().count { it.isRead })
        model.unreadNotificationCount.first { it == 0 }
    }

    @Test fun offlineLocalReadCannotPatchOrAcknowledgeServerRow() = scenario {
        device.value = DeviceConnection.OFFLINE
        await(InboxStatus.OFFLINE)
        repo.database.notificationDao().insert(NotificationItem(title = "Local", message = "Device", accountId = email))
        val rows = model.notifications.first { it.size == 2 }
        model.markNotificationRead(rows.single { it.serverId == null }.id)
        await(InboxStatus.OFFLINE)
        assertTrue(repo.notifications.first().single { it.serverId == null }.isRead)
        assertFalse(repo.notifications.first().single { it.serverId != null }.isRead)
        assertTrue(writes.isEmpty())
    }

    @Test fun differentVerifiedAccountCannotRefreshOrAcknowledgeTheActiveInbox() = scenario {
        principal = "other@example.test"
        val cached = model.notifications.value.single()
        model.markNotificationRead(cached.id)
        await(InboxStatus.FAILED)
        refresh(InboxStatus.FAILED)
        assertTrue(writes.isEmpty())
        assertEquals(1, cursors.size)
        assertEquals(listOf(cached), repo.notifications.first())
    }

    @Test fun logoutCancelsPendingReadAndNewUserSeesNoPreviousRowsOrErrors() = scenario {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        patch = {
            entered.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        model.markAllNotificationsRead()
        entered.await()
        assertTrue(model.inboxState.value.busy)
        val signedOut = CompletableDeferred<Unit>()
        model.logOut { signedOut.complete(Unit) }
        assertEquals(InboxState(), model.inboxState.value)
        assertTrue(model.notifications.value.isEmpty())
        assertEquals(0, model.unreadNotificationCount.value)
        cancelled.await()
        signedOut.await()
        list = { rejected(404) }
        login("second@example.test")
        await(InboxStatus.UNSUPPORTED)
        assertTrue(model.notifications.value.isEmpty())
        assertEquals(0, model.unreadNotificationCount.value)
        assertFalse(repo.notifications.first().single().isRead)
        list = { page(first.copy(message = "Second account")) }
        refresh()
        val current = model.notifications.first { it.isNotEmpty() }.single()
        assertEquals("second@example.test", current.accountId)
        assertEquals("Second account", current.message)
        assertEquals("Confirmed", repo.notifications.first().single().message)
        assertNull(model.inboxState.value.error)
    }

    @Test fun networkLossCancelsRefreshAndReconnectPullsAgainWithoutAutoAcknowledgement() = scenario {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        list = {
            entered.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        model.refreshNotifications()
        entered.await()
        device.value = DeviceConnection.OFFLINE
        await(InboxStatus.OFFLINE)
        cancelled.await()
        assertEquals(first.id, repo.notifications.first().single().serverId)
        list = { page(second) }
        device.value = DeviceConnection.ONLINE
        await(InboxStatus.SYNCED)
        assertEquals(second.id, repo.notifications.first().single().serverId)
        assertTrue(writes.isEmpty())
    }

    @Test fun biometricLockCancelsPendingWorkAndBlocksReconnectAndReadActions() = scenario {
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        patch = {
            entered.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }
        model.markAllNotificationsRead()
        entered.await()
        repo.updateBiometric(true)
        model.biometricState.first { it.locked }
        cancelled.await()
        device.value = DeviceConnection.OFFLINE
        model.isOnline.first { !it }
        device.value = DeviceConnection.ONLINE
        model.isOnline.first { it }
        model.refreshNotifications()
        model.markAllNotificationsRead()
        assertEquals(1, writes.size)
        assertEquals(1, cursors.size)
        assertFalse(repo.notifications.first().single().isRead)
        assertFalse(model.inboxState.value.busy)
    }
}

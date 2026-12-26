package io.opacly.app

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.SimpleSuccessResponse
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.ui.AdminControls
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class AdminActionsAndFeatureFlagsTest {
    private val admin = "admin@example.test"
    private val driver = "driver@example.test"
    private val pricing = FeatureFlag("ai_pricing_enabled", false)
    private val announcements = FeatureFlag("announcements_enabled", false)
    private val protectedFlag = FeatureFlag("escrow_system_enabled", true, is_protected = true)
    private val flags = listOf(pricing, announcements, protectedFlag)
    private val target = AdminUserItem(driver, "Driver", "DRIVER")
    private val protectedUser = AdminUserItem("protected@example.test", "Administrator", "ADMIN", is_protected = true)
    private val users = listOf(target, protectedUser)
    private lateinit var model: ParkingViewModel

    private val tokens = object : SessionTokens {
        private var value: String? = null
        override fun get() = value
        override fun save(token: String) { value = token }
        override fun clear() { value = null }
    }

    // Wait for the actual request, then control when it returns without sleeps.
    private class Barrier {
        val started = CompletableDeferred<Job>()
        val release = CompletableDeferred<Unit>()
        suspend fun pause() {
            started.complete(currentCoroutineContext().job)
            release.await()
        }
    }

    private val api = object : OpaclyApi {
        var directoryLoads = 0
        val puts = mutableListOf<Pair<String, Boolean>>()
        val deletes = mutableListOf<String>()
        var loadUsers: suspend () -> Response<List<AdminUserItem>> = { Response.success(users) }
        var loadFlags: suspend () -> Response<List<FeatureFlag>> = { Response.success(flags) }
        var update: suspend (String, Boolean) -> Response<FeatureFlag> = { name, value ->
            Response.success(FeatureFlag(name, value, "Confirmed"))
        }
        var delete: suspend () -> Response<Unit> = { Response.success(Unit) }

        override suspend fun login(email: String, password: String): Response<TokenResponse> {
            val role = if (email == admin) "ADMIN" else "DRIVER"
            return Response.success(TokenResponse("session-$email", "bearer", email, email, role))
        }

        override suspend fun getFeatureFlags() = loadFlags()
        override suspend fun getUsers(): Response<List<AdminUserItem>> {
            directoryLoads++
            return loadUsers()
        }

        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest): Response<FeatureFlag> {
            puts.add(name to request.value)
            return update(name, request.value)
        }

        override suspend fun deleteUser(email: String): Response<Unit> {
            deletes.add(email)
            return delete()
        }

        override suspend fun register(request: RegisterRequest): Nothing = error("Unexpected registration")
    }

    private fun scenario(test: suspend () -> Unit) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    val app = ApplicationProvider.getApplicationContext<Application>()
                    val database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    model = ParkingViewModel(app, database, { api }, tokens, verifySession = {
                        if (tokens.get() == "session-$driver") verifiedCustomer(driver) else null
                    }) { _, _, _ -> "" }
                    try {
                        withTimeout(20_000) {
                            model.featureFlags.first { it == flags }
                            test()
                        }
                    } finally {
                        model.viewModelScope.coroutineContext.job.cancelAndJoin()
                        database.close()
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private suspend fun login(email: String = admin) {
        val signedIn = CompletableDeferred<UserProfile?>()
        model.loginUser(email, "fixture") { signedIn.complete(it) }
        assertEquals(email, signedIn.await()?.email)
        model.featureFlags.first { it == flags }
        if (email == admin) model.adminState.first { it.authorized && !it.loadingUsers && !it.loadingFlags }
    }

    private fun toggle(flag: FeatureFlag = pricing) = CompletableDeferred<Boolean>().also { result ->
        model.updateFeatureFlag(flag.name, !flag.value) { result.complete(it) }
    }

    private fun delete(user: AdminUserItem = target) = CompletableDeferred<Boolean>().also { result ->
        model.deleteAdminUser(user.email) { success, _ -> result.complete(success) }
    }

    private fun assertIdle() {
        assertTrue(model.adminState.value.pendingFlags.isEmpty())
        assertTrue(model.adminState.value.pendingUsers.isEmpty())
    }

    @Test
    fun signedOutAndNonAdminSessionsCannotLoadOrWriteEvenAfterLocalRoleChange() = scenario {
        suspend fun assertDenied() {
            assertFalse(model.adminState.value.authorized)
            model.fetchAdminUsers()
            assertFalse(toggle().await())
            assertFalse(delete().await())
            assertTrue(model.adminUsersList.value.isEmpty())
            assertIdle()
        }
        assertDenied()
        login(driver)
        assertDenied()
        assertFalse(model.switchRole("ADMIN"))
        assertEquals("DRIVER", model.userProfile.value?.role)
        assertDenied()
        model.retrySession()
        model.userProfile.first { it?.role == "DRIVER" }
        model.featureFlags.first { it == flags }
        assertDenied()
        assertEquals(0, api.directoryLoads)
        assertTrue(api.puts.isEmpty() && api.deletes.isEmpty())
    }

    @Test
    fun cachedAdminRoleAloneCannotReopenTheDirectory() = scenario {
        login()
        model.adminUsersList.first { it == users }
        model.retrySession()
        model.sessionStatus.first { it == io.opacly.app.ui.SessionStatus.SignedOut }
        assertNull(model.userProfile.value)
        assertTrue(model.allowedRoles.value.isEmpty())
        model.featureFlags.first { it == flags }
        model.fetchAdminUsers()
        assertFalse(model.adminState.value.authorized)
        assertFalse(toggle().await())
        assertTrue(model.adminUsersList.value.isEmpty())
        assertEquals(1, api.directoryLoads)
    }

    @Test
    fun facilityDeletionRequiresPositiveAcknowledgementAndRejectsDuplicates() = scenario {
        val controls = AdminControls({ model.viewModelScope }, { true }, { api }, { false })
        controls.setAuthorized(true)
        var removed = 0
        fun submit(send: suspend () -> Response<SimpleSuccessResponse>) = CompletableDeferred<Boolean>().also { done ->
            controls.deleteListing("lot", send, { removed++ }) { success, _ -> done.complete(success) }
        }
        assertFalse(submit { reject(404) }.await())
        assertFalse(submit { reject(409) }.await())
        assertFalse(submit { throw IOException() }.await())
        assertFalse(submit { Response.success(SimpleSuccessResponse(false)) }.await())
        val barrier = Barrier()
        val accepted = submit { barrier.pause(); Response.success(SimpleSuccessResponse(true)) }
        barrier.started.await()
        assertFalse(submit { error("Duplicate request") }.await())
        assertEquals(0, removed)
        assertEquals(setOf("lot"), controls.state.value.pendingListings)
        barrier.release.complete(Unit)
        assertTrue(accepted.await())
        assertEquals(1, removed)
        assertTrue(controls.state.value.pendingListings.isEmpty())
        controls.reset()
    }

    @Test
    fun failedDirectoryHasNoFixturesAndRetryDistinguishesEmptyFromFailure() = scenario {
        api.loadUsers = { throw IOException("offline") }
        login()
        model.adminState.first { !it.userError.isNullOrBlank() }
        assertTrue(model.adminUsersList.value.isEmpty())
        api.loadUsers = { Response.success(emptyList()) }
        model.fetchAdminUsers()
        model.adminState.first { !it.loadingUsers && it.userError == null }
        assertTrue(model.adminUsersList.value.isEmpty())
        api.loadUsers = { Response.success(users) }
        model.fetchAdminUsers()
        model.adminUsersList.first { it == users }
        assertEquals(3, api.directoryLoads)
    }

    @Test
    fun protectedRowsRejectDirectMutationWithoutNetworkAccess() = scenario {
        login()
        model.adminUsersList.first { it == users }
        assertFalse(toggle(protectedFlag).await())
        assertFalse(delete(protectedUser).await())
        val self = AdminUserItem(admin, "Signed-in administrator", "ADMIN")
        api.loadUsers = { Response.success(users + self) }
        model.fetchAdminUsers()
        model.adminUsersList.first { self in it }
        assertFalse(delete(self).await())
        assertTrue(api.puts.isEmpty() && api.deletes.isEmpty())
        assertEquals(flags, model.featureFlags.value)
        assertEquals(users + self, model.adminUsersList.value)
        assertIdle()
    }

    @Test
    fun pendingTargetsIgnoreDuplicatesAndCommitOnlyAcknowledgedResults() = scenario {
        login()
        model.adminUsersList.first { it == users }
        val put = Barrier()
        val removal = Barrier()
        val confirmed = pricing.copy(value = true, description = "Server revision", is_protected = true)
        api.update = { _, _ -> put.pause(); Response.success(confirmed) }
        api.delete = { removal.pause(); Response.success(Unit) }
        val updated = toggle()
        val deleted = delete()
        put.started.await()
        removal.started.await()
        toggle()
        delete()
        assertEquals(setOf(pricing.name), model.adminState.value.pendingFlags)
        assertEquals(setOf(driver), model.adminState.value.pendingUsers)
        assertEquals(flags, model.featureFlags.value)
        assertEquals(users, model.adminUsersList.value)
        removal.release.complete(Unit)
        assertTrue(deleted.await())
        assertEquals(listOf(protectedUser), model.adminUsersList.value)
        assertEquals(flags, model.featureFlags.value)
        put.release.complete(Unit)
        assertTrue(updated.await())
        assertEquals(confirmed, model.featureFlags.value.single { it.name == pricing.name })
        assertEquals(listOf(pricing.name to true), api.puts)
        assertEquals(listOf(driver), api.deletes)
        assertIdle()
    }

    private fun <T> reject(code: Int): Response<T> = when (code) {
        -1 -> throw SocketTimeoutException("private diagnostics")
        -2 -> throw IOException("private diagnostics")
        -3 -> throw CancellationException("private diagnostics")
        else -> Response.error(code, "private diagnostics".toResponseBody())
    }

    @Test
    fun httpAndNetworkFailuresRetainTheLastConfirmedRowsAndReportErrors() = scenario {
        login()
        model.adminUsersList.first { it == users }
        val failures = listOf(401, 403, 409, 500, -1, -2, -3)
        for (code in failures) {
            api.update = { _, _ -> reject(code) }
            api.delete = { reject(code) }
            assertFalse(toggle().await())
            val flagError = model.adminState.value.flagError
            assertFalse(flagError.isNullOrBlank())
            assertFalse(flagError.orEmpty().contains("private diagnostics"))
            assertFalse(delete().await())
            val userError = model.adminState.value.userError
            assertFalse(userError.isNullOrBlank())
            assertFalse(userError.orEmpty().contains("private diagnostics"))
            assertEquals(flags, model.featureFlags.value)
            assertEquals(users, model.adminUsersList.value)
            assertIdle()
        }
        assertEquals(failures.size, api.puts.size)
        assertEquals(failures.size, api.deletes.size)
    }

    @Test
    fun successfulHttpStatusWithoutMatchingAcknowledgementCannotEnablePricing() = scenario {
        login()
        for (wrong in listOf(announcements.copy(value = true), pricing, null)) {
            api.update = { _, _ -> Response.success<FeatureFlag>(wrong) }
            assertFalse(toggle().await())
            assertFalse(model.adminState.value.flagError.isNullOrBlank())
            assertFalse(model.featurePolicy.value.pricing)
            assertEquals(flags, model.featureFlags.value)
            assertIdle()
        }
        api.update = { _, _ -> Response.success(pricing.copy(value = true)) }
        assertTrue(toggle().await())
        assertTrue(model.featurePolicy.value.pricing)
        assertNull(model.adminState.value.flagError)
        assertIdle()
    }

    @Test
    fun reverseOrderResponsesUpdateOnlyTheirOwnFlags() = scenario {
        login()
        val first = Barrier()
        api.update = { name, value ->
            if (name == pricing.name) first.pause()
            Response.success(FeatureFlag(name, value))
        }
        val earlier = toggle()
        first.started.await()
        assertTrue(toggle(announcements).await())
        assertEquals(setOf(pricing.name), model.adminState.value.pendingFlags)
        first.release.complete(Unit)
        assertTrue(earlier.await())
        assertEquals(listOf(pricing.copy(value = true), announcements.copy(value = true), protectedFlag), model.featureFlags.value)
        assertIdle()
    }

    @Test
    fun lateRefreshCannotUndoConfirmedChanges() = scenario {
        login()
        model.adminUsersList.first { it == users }
        val staleFlags = Barrier()
        val staleUsers = Barrier()
        api.loadFlags = { staleFlags.pause(); Response.success(flags) }
        api.loadUsers = { staleUsers.pause(); Response.success(users) }
        model.fetchFeatureFlags()
        model.fetchAdminUsers()
        val flagsJob = staleFlags.started.await()
        val usersJob = staleUsers.started.await()
        assertTrue(toggle().await())
        assertTrue(delete().await())
        staleFlags.release.complete(Unit)
        staleUsers.release.complete(Unit)
        flagsJob.join()
        usersJob.join()
        assertTrue(model.featureFlags.value.single { it.name == pricing.name }.value)
        assertEquals(listOf(protectedUser), model.adminUsersList.value)
        assertFalse(model.adminState.value.loadingFlags || model.adminState.value.loadingUsers)
        assertIdle()
    }

    @Test
    fun logoutAndAccountChangeDiscardLateAdminCompletions() = scenario {
        login()
        model.adminUsersList.first { it == users }
        val late = Barrier()
        api.update = { _, _ ->
            late.started.complete(currentCoroutineContext().job)
            withContext(NonCancellable) { late.release.await() }
            Response.success(pricing.copy(value = true))
        }
        val lateResult = toggle()
        val oldSession = late.started.await()
        try {
            val loggedOut = CompletableDeferred<Unit>()
            model.logOut { loggedOut.complete(Unit) }
            loggedOut.await()
            assertTrue(model.featureFlags.value.isEmpty())
            assertTrue(model.adminUsersList.value.isEmpty())
            assertIdle()
            login(driver)
        } finally {
            late.release.complete(Unit)
        }
        oldSession.join()
        assertFalse(lateResult.isCompleted)
        assertFalse(model.adminState.value.authorized)
        assertTrue(model.adminUsersList.value.isEmpty())
        assertEquals(flags, model.featureFlags.value)
        assertNull(model.adminState.value.flagError)
        assertIdle()
    }
}

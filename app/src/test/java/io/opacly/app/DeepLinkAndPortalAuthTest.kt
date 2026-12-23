package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionStatus
import io.opacly.app.ui.SessionTokens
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DeepLinkAndPortalAuthTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val email = "principal@example.test"
    private val roles = listOf("DRIVER", "OWNER", "ADMIN")
    private lateinit var db: AppDatabase
    private lateinit var vm: ParkingViewModel
    private val tokens = object : SessionTokens {
        @Volatile private var value: String? = null
        override fun get() = value
        override fun save(token: String) { value = token }
        override fun clear() { value = null }
    }
    private val adminCalls = AtomicInteger()
    private val checks = AtomicInteger()
    private var verify: suspend () -> Response<AuthMeResponse> = { verifiedCustomer(email) }
    private var loginRole = "DRIVER"
    private val api = object : OpaclyApi {
        override suspend fun login(email: String, password: String) =
            Response.success(TokenResponse("test-session", "bearer", email, "Account", loginRole))

        override suspend fun register(request: RegisterRequest) = error("Unexpected registration")
        override suspend fun getFeatureFlags() = Response.success(listOf(FeatureFlag("maintenance_mode", false)))
        override suspend fun getUsers(): Response<List<AdminUserItem>> {
            adminCalls.incrementAndGet()
            return Response.success(emptyList())
        }

        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest): Response<FeatureFlag> {
            adminCalls.incrementAndGet()
            return Response.success(FeatureFlag(name, request.value))
        }

        override suspend fun deleteUser(email: String): Response<Unit> {
            adminCalls.incrementAndGet()
            return Response.success(Unit)
        }
    }

    private fun start() {
        vm = ParkingViewModel(
            app, db, { api }, tokens,
            verifySession = { checks.incrementAndGet(); verify() },
            chat = { _, _, _ -> "" }
        )
    }

    private fun scenario(test: suspend () -> Unit) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
                    db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    try {
                        withTimeout(20_000) {
                            start()
                            vm.sessionStatus.first { it == SessionStatus.SignedOut }
                            test()
                        }
                    } finally {
                        if (this@DeepLinkAndPortalAuthTest::vm.isInitialized) {
                            vm.viewModelScope.coroutineContext.job.cancelAndJoin()
                        }
                        db.close()
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private suspend fun login(role: String = "DRIVER") {
        loginRole = role
        val result = CompletableDeferred<UserProfile?>()
        vm.loginUser(email, "fixture") { result.complete(it) }
        assertEquals(role, result.await()?.role)
    }

    private fun assertBlocked() {
        for (role in roles) {
            assertFalse(vm.canAccessPortal(role))
            assertFalse(vm.switchRole(role))
        }
    }

    private suspend fun assertNoAdminAccess() {
        val before = adminCalls.get()
        vm.fetchAdminUsers()
        val toggle = CompletableDeferred<Boolean>()
        vm.updateFeatureFlag("maintenance_mode", true) { toggle.complete(it) }
        assertFalse(toggle.await())
        val deletion = CompletableDeferred<Boolean>()
        vm.deleteAdminUser("other@example.test") { ok, _ -> deletion.complete(ok) }
        assertFalse(deletion.await())
        assertEquals(before, adminCalls.get())
    }

    @Test
    fun signedOutAndNonAdminSessionsDenyElevationBeforePrivilegedWork() = scenario {
        vm.revalidateSession()
        assertBlocked()
        assertNoAdminAccess()
        login()
        assertTrue(vm.switchRole("DRIVER"))
        assertTrue(vm.switchRole("customer"))
        for (role in listOf("OWNER", "vendor", "ADMIN", "", "unknown")) {
            assertFalse(vm.switchRole(role))
        }
        val listing = CompletableDeferred<Boolean>()
        vm.addListing("Lot", "Delhi", 10.0, 2, 28.6, 77.2) { ok, _ -> listing.complete(ok) }
        assertFalse(listing.await())
        assertTrue(vm.parkingListings.value.isEmpty())
        assertNoAdminAccess()
        login("OWNER")
        assertTrue(vm.switchRole("vendor"))
        assertTrue(vm.switchRole("OWNER"))
        assertFalse(vm.switchRole("ADMIN"))
        assertFalse(vm.switchRole("DRIVER"))
        assertNoAdminAccess()
        assertEquals(0, checks.get())
        assertEquals(0, adminCalls.get())
    }

    @Test
    fun repeatedRoomEmissionsCannotPromoteTheVerifiedSession() = scenario {
        login()
        val dao = db.userProfileDao()
        for (role in listOf("OWNER", "ADMIN")) {
            val name = "Local $role"
            dao.saveProfile(requireNotNull(dao.getProfile(email)).copy(name = name, role = role))
            val visible = vm.userProfile.first { it?.name == name }
            assertEquals("DRIVER", visible?.role)
            val state = vm.sessionStatus.first { it is SessionStatus.Verified && it.profile.name == name }
            assertEquals("DRIVER", (state as SessionStatus.Verified).profile.role)
            assertEquals(setOf("DRIVER"), vm.allowedRoles.value)
            assertFalse(vm.switchRole(role))
            assertTrue(vm.canAccessPortal("DRIVER"))
            assertNoAdminAccess()
        }
    }

    @Test
    fun coldRestoreWaitsForCurrentIdentityEvenWhenTheCacheSaysAdmin() = scenario {
        login()
        vm.viewModelScope.coroutineContext.job.cancelAndJoin()
        val dao = db.userProfileDao()
        dao.saveProfile(requireNotNull(dao.getProfile(email)).copy(role = "ADMIN"))
        val response = CompletableDeferred<Response<AuthMeResponse>>()
        val started = CompletableDeferred<Unit>()
        verify = {
            started.complete(Unit)
            response.await()
        }
        start()
        started.await()
        assertEquals(SessionStatus.Restoring, vm.sessionStatus.value)
        assertNull(vm.userProfile.value)
        assertBlocked()
        assertNoAdminAccess()
        response.complete(verifiedCustomer(email))
        val state = vm.sessionStatus.first { it is SessionStatus.Verified } as SessionStatus.Verified
        assertEquals("DRIVER", state.profile.role)
        assertEquals(setOf("DRIVER"), state.allowedRoles)
        assertEquals(0, adminCalls.get())
    }

    @Test
    fun missingCredentialCannotRestoreACachedAdmin() = scenario {
        login("ADMIN")
        vm.viewModelScope.coroutineContext.job.cancelAndJoin()
        tokens.clear()
        assertEquals("ADMIN", db.userProfileDao().getProfile(email)?.role)
        start()
        vm.sessionStatus.first { it == SessionStatus.SignedOut }
        assertBlocked()
        assertNull(vm.userProfile.value)
        assertEquals(0, checks.get())
    }

    @Test
    fun warmRevalidationSuspendsPrivilegesAndAppliesServerDowngrade() = scenario {
        login("ADMIN")
        vm.adminState.first { it.authorized && !it.loadingUsers }
        assertTrue(vm.switchRole("ADMIN"))
        val response = CompletableDeferred<Response<AuthMeResponse>>()
        verify = { response.await() }
        vm.revalidateSession()
        assertBlocked()
        assertNoAdminAccess()
        response.complete(verifiedCustomer(email))
        vm.sessionStatus.first { it is SessionStatus.Verified && it.profile.role == "DRIVER" }
        assertEquals(setOf("DRIVER"), vm.allowedRoles.value)
        assertFalse(vm.adminState.value.authorized)
        assertFalse(vm.switchRole("ADMIN"))
        assertNoAdminAccess()
        assertEquals(1, checks.get())
    }

    @Test
    fun expiredAndRevokedCredentialsInvalidateTheActiveSession() = scenario {
        for (status in listOf(401, 403)) {
            login("OWNER")
            verify = { Response.error(status, "{}".toResponseBody()) }
            vm.revalidateSession()
            vm.sessionStatus.first { it == SessionStatus.SignedOut }
            assertBlocked()
            assertNull(tokens.get())
            assertNull(vm.userProfile.value)
            assertTrue(vm.allowedRoles.value.isEmpty())
        }
    }

    @Test
    fun deactivatedMismatchedAndUnknownAccountsCannotKeepTheOldGrant() = scenario {
        for (account in listOf(
            AccountIdentity(1, email, "admin", false),
            AccountIdentity(2, "another@example.test", "admin", true),
            AccountIdentity(1, email, "unknown", true)
        )) {
            login("OWNER")
            verify = { Response.success(AuthMeResponse(true, account)) }
            vm.revalidateSession()
            vm.sessionStatus.first { it == SessionStatus.SignedOut }
            assertBlocked()
            assertNull(vm.userProfile.value)
            assertTrue(vm.allowedRoles.value.isEmpty())
        }
    }

    @Test
    fun logoutCancelsPendingLinkEvenWhenTheServerRespondsLate() = scenario {
        login()
        val pending = CompletableDeferred<Job>()
        val release = CompletableDeferred<Unit>()
        verify = {
            pending.complete(currentCoroutineContext().job)
            withContext(NonCancellable) { release.await() }
            Response.success(AuthMeResponse(true, AccountIdentity(1, email, "admin", true)))
        }
        vm.revalidateSession()
        try {
            pending.await()
            val cleared = CompletableDeferred<Unit>()
            vm.logOut { cleared.complete(Unit) }
            cleared.await()
            vm.revalidateSession()
        } finally {
            release.complete(Unit)
        }
        pending.await().join()
        assertEquals(1, checks.get())
        assertEquals(SessionStatus.SignedOut, vm.sessionStatus.value)
        assertNull(vm.userProfile.value)
        assertNull(tokens.get())
        assertBlocked()
        assertEquals(0, adminCalls.get())
    }

    @Test
    fun verifiedLinkWhileBiometricLockedNeverGrantsPortalAccess() = scenario {
        db.userProfileDao().saveProfile(UserProfile(email, "Account", "DRIVER", isBiometricEnabled = true))
        login()
        assertEquals(SessionStatus.Locked, vm.sessionStatus.value)
        val checked = CompletableDeferred<Unit>()
        verify = {
            checked.complete(Unit)
            verifiedCustomer(email)
        }
        vm.revalidateSession()
        assertBlocked()
        checked.await()
        vm.sessionStatus.first { it == SessionStatus.Locked }
        assertTrue(vm.biometricState.value.locked)
        assertBlocked()
    }
}

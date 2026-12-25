package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.AiChatRequest
import io.opacly.app.data.network.AiChatResponse
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.BookingActionResponse
import io.opacly.app.data.network.BookingsResponse
import io.opacly.app.data.network.CreateBookingRequest
import io.opacly.app.data.network.CreateListingRequest
import io.opacly.app.data.network.CreateUpiOrderRequest
import io.opacly.app.data.network.CreateVehicleRequest
import io.opacly.app.data.network.CustomerAuthResponse
import io.opacly.app.data.network.CustomerLoginRequest
import io.opacly.app.data.network.CustomerSignupRequest
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.GateVerifyRequest
import io.opacly.app.data.network.HealthStatusResponse
import io.opacly.app.data.network.ListingActionResponse
import io.opacly.app.data.network.MarkNotificationReadRequest
import io.opacly.app.data.network.NotificationsResponse
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.OpaclyPlatformApi
import io.opacly.app.data.network.PasswordResetRequest
import io.opacly.app.data.network.PasswordResetResponse
import io.opacly.app.data.network.PricingRecommendationResponse
import io.opacly.app.data.network.PrivacyConsentRequest
import io.opacly.app.data.network.PrivacyConsentResponse
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.SimpleSuccessResponse
import io.opacly.app.data.network.SpotsResponse
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.data.network.UpdateListingRequest
import io.opacly.app.data.network.UpiOrderResponse
import io.opacly.app.data.network.VehicleDto
import io.opacly.app.data.network.VehiclesResponse
import io.opacly.app.data.network.WalletBalanceResponse
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionStatus
import io.opacly.app.ui.SessionTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class AuthAndPolicySecurityTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private class MemoryTokens : SessionTokens {
        var value: String? = null
        override fun get(): String? = value
        override fun save(token: String) { value = token }
        override fun clear() { value = null }
    }

    private open class StubPlatformApi : OpaclyPlatformApi {
        override suspend fun loginCustomer(request: CustomerLoginRequest): Response<CustomerAuthResponse> =
            Response.error(401, "{}".toResponseBody())
        override suspend fun signupCustomer(request: CustomerSignupRequest): Response<CustomerAuthResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun logoutCustomer(): Response<SimpleSuccessResponse> =
            Response.success(SimpleSuccessResponse(true))
        override suspend fun getMe(): Response<AuthMeResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun requestPasswordReset(request: PasswordResetRequest): Response<PasswordResetResponse> =
            Response.success(PasswordResetResponse(true))
        override suspend fun forgotPassword(request: PasswordResetRequest): Response<PasswordResetResponse> =
            Response.success(PasswordResetResponse(true))
        override suspend fun getWalletBalance(): Response<WalletBalanceResponse> =
            Response.success(WalletBalanceResponse(true))
        override suspend fun createUpiOrder(idempotencyKey: String, request: CreateUpiOrderRequest): Response<UpiOrderResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun getUpiOrderStatus(orderNo: String): Response<UpiOrderResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun getSpots(page: Int?, limit: Int?): Response<SpotsResponse> =
            Response.success(SpotsResponse(true))
        override suspend fun getListings(query: String?, page: Int?, limit: Int?): Response<SpotsResponse> =
            Response.success(SpotsResponse(true))
        override suspend fun getOwnerListings(page: Int?, limit: Int?): Response<SpotsResponse> =
            Response.success(SpotsResponse(true))
        override suspend fun createListing(request: CreateListingRequest): Response<ListingActionResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun updateListing(id: String, request: UpdateListingRequest): Response<ListingActionResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun deleteListing(id: String): Response<SimpleSuccessResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun getBookings(page: Int?, limit: Int?): Response<BookingsResponse> =
            Response.success(BookingsResponse(true))
        override suspend fun createBooking(idempotencyKey: String, request: CreateBookingRequest): Response<BookingActionResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun cancelBooking(bookingId: String): Response<BookingActionResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun checkInBooking(bookingId: String, request: GateVerifyRequest): Response<BookingActionResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun checkoutBooking(bookingId: String, request: GateVerifyRequest): Response<BookingActionResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun getVehicles(): Response<VehiclesResponse> =
            Response.success(VehiclesResponse(true))
        override suspend fun addVehicle(request: CreateVehicleRequest): Response<VehicleDto> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun deleteVehicle(id: String): Response<Unit> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun getNotifications(page: Int?, limit: Int?): Response<NotificationsResponse> =
            Response.success(NotificationsResponse(true))
        override suspend fun markNotificationRead(id: String, request: MarkNotificationReadRequest): Response<SimpleSuccessResponse> =
            Response.success(SimpleSuccessResponse(true))
        override suspend fun aiChat(request: AiChatRequest): Response<AiChatResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun getPricingRecommendation(listingId: String): Response<PricingRecommendationResponse> =
            Response.error(404, "{}".toResponseBody())
        override suspend fun recordPrivacyConsent(request: PrivacyConsentRequest): Response<PrivacyConsentResponse> =
            Response.success(PrivacyConsentResponse(true))
        override suspend fun getHealth(): Response<HealthStatusResponse> =
            Response.success(HealthStatusResponse("ok", "healthy"))
    }

    private fun scenario(
        api: OpaclyApi,
        platformApi: OpaclyPlatformApi = StubPlatformApi(),
        tokens: MemoryTokens = MemoryTokens(),
        block: suspend (ParkingViewModel, AppDatabase, MemoryTokens) -> Unit
    ) {
        app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("opacly_ui_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    val vm = ParkingViewModel(
                        application = app,
                        database = db,
                        apiFactory = { api },
                        tokens = tokens,
                        platformApiFactory = { platformApi },
                        chat = { _, _, _ -> "ok" }
                    )
                    try {
                        withTimeout(15_000) {
                            vm.featureFlags.first { flags -> flags.isNotEmpty() }
                            block(vm, db, tokens)
                        }
                    } finally {
                        vm.viewModelScope.coroutineContext.job.cancelAndJoin()
                        db.close()
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    @Test
    fun failedSeedLoginNeverFallsBackToOfflineMockAccount() {
        val rejectingApi = object : OpaclyApi {
            override suspend fun login(email: String, password: String): Response<TokenResponse> =
                Response.error(401, "{}".toResponseBody())
            override suspend fun register(request: RegisterRequest): Response<io.opacly.app.data.network.RegisterResponse> =
                Response.error(400, "{}".toResponseBody())
            override suspend fun getFeatureFlags(): Response<List<FeatureFlag>> =
                Response.success(listOf(FeatureFlag("maintenance_mode", false)))
            override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest): Response<FeatureFlag> =
                Response.error(403, "{}".toResponseBody())
            override suspend fun getUsers(): Response<List<AdminUserItem>> =
                Response.error(403, "{}".toResponseBody())
            override suspend fun deleteUser(email: String): Response<Unit> =
                Response.error(403, "{}".toResponseBody())
        }

        scenario(rejectingApi) { vm, _, tokens ->
            val result = CompletableDeferred<UserProfile?>()
            vm.loginUser("customer@demo.io", "wrong-pass") { result.complete(it) }
            assertNull(result.await())
            assertNull(vm.userProfile.value)
            assertNull(tokens.get())
            assertFalse(vm.isUsingMockBackend.value)
            assertNotNull(vm.authError.value)
        }
    }

    @Test
    fun driverCannotEscalateToAdminOrOwnerWhenUnauthorized() {
        var nextRole = "DRIVER"
        val driverApi = object : OpaclyApi {
            override suspend fun login(email: String, password: String) =
                Response.success(TokenResponse("tok-$email", "bearer", email, "Driver", nextRole))
            override suspend fun register(request: RegisterRequest) = error("unused")
            override suspend fun getFeatureFlags() = Response.success(
                listOf(
                    FeatureFlag("maintenance_mode", false),
                    FeatureFlag("ai_pricing_enabled", true),
                    FeatureFlag("biometrics_enabled", true, is_protected = true)
                )
            )
            override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest) =
                Response.error<FeatureFlag>(500, "{}".toResponseBody())
            override suspend fun getUsers() = Response.error<List<AdminUserItem>>(403, "{}".toResponseBody())
            override suspend fun deleteUser(email: String) = Response.error<Unit>(403, "{}".toResponseBody())
        }
        val platformWithRoles = object : StubPlatformApi() {
            override suspend fun getMe(): Response<AuthMeResponse> =
                Response.success(
                    AuthMeResponse(
                        success = true,
                        email = "driver@example.test",
                        role = "DRIVER",
                        allowed_roles = listOf("DRIVER")
                    )
                )
        }

        scenario(driverApi, platformWithRoles) { vm, _, _ ->
            val login = CompletableDeferred<UserProfile?>()
            vm.loginUser("driver@example.test", "Secret123!") { login.complete(it) }
            assertNotNull(login.await())
            assertEquals(setOf("DRIVER"), vm.allowedRoles.value)

            assertFalse(vm.switchRole("ADMIN"))
            assertFalse(vm.switchRole("OWNER"))
            assertEquals("DRIVER", vm.userProfile.value?.role)
            assertNotNull(vm.mutationError.value)

            val flagOutcome = CompletableDeferred<Boolean>()
            vm.updateFeatureFlag("maintenance_mode", true) { flagOutcome.complete(it) }
            assertFalse(flagOutcome.await())
            assertFalse(vm.featureFlags.value.first { it.name == "maintenance_mode" }.value)
        }
    }

    @Test
    fun adminPolicyRollbackAndNoMockAdminUsersOnServerFailure() {
        var failUpdate = true
        val adminApi = object : OpaclyApi {
            override suspend fun login(email: String, password: String) =
                Response.success(TokenResponse("tok-admin", "bearer", email, "Admin", "ADMIN"))
            override suspend fun register(request: RegisterRequest) = error("unused")
            override suspend fun getFeatureFlags() = Response.success(
                listOf(
                    FeatureFlag("maintenance_mode", false, "Maintenance"),
                    FeatureFlag("biometrics_enabled", true, "Protected", is_protected = true)
                )
            )
            override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest): Response<FeatureFlag> =
                if (failUpdate) Response.error(500, "{}".toResponseBody())
                else Response.success(FeatureFlag(name, request.value, "Maintenance"))
            override suspend fun getUsers(): Response<List<AdminUserItem>> =
                throw IOException("directory offline")
            override suspend fun deleteUser(email: String): Response<Unit> =
                Response.error(500, "{}".toResponseBody())
        }

        scenario(adminApi) { vm, _, _ ->
            val login = CompletableDeferred<UserProfile?>()
            vm.loginUser("admin@example.test", "Pass123!") { login.complete(it) }
            assertNotNull(login.await())

            // No fabricated admin list on network outage
            vm.adminUsersLoading.first { !it }
            assertTrue(vm.adminUsersList.value.isEmpty())
            assertNotNull(vm.adminUsersError.value)

            // Protected flag cannot be toggled
            val protectedRes = CompletableDeferred<Boolean>()
            vm.updateFeatureFlag("biometrics_enabled", false) { protectedRes.complete(it) }
            assertFalse(protectedRes.await())
            assertTrue(vm.featureFlags.value.first { it.name == "biometrics_enabled" }.value)

            // Failed server update rolls back optimistic state
            val rollbackRes = CompletableDeferred<Boolean>()
            vm.updateFeatureFlag("maintenance_mode", true) { rollbackRes.complete(it) }
            assertFalse(rollbackRes.await())
            assertFalse(vm.featureFlags.value.first { it.name == "maintenance_mode" }.value)

            // Working server update succeeds
            failUpdate = false
            val okRes = CompletableDeferred<Boolean>()
            vm.updateFeatureFlag("maintenance_mode", true) { okRes.complete(it) }
            assertTrue(okRes.await())
            assertTrue(vm.featureFlags.value.first { it.name == "maintenance_mode" }.value)
        }
    }

    @Test
    fun unauthorizedSavedSessionIsClearedOnStartupAndPasswordResetValidatesEmail() {
        val tokens = MemoryTokens()
        tokens.save("expired-jwt-token")
        val api = object : OpaclyApi {
            override suspend fun login(email: String, password: String) = error("unused")
            override suspend fun register(request: RegisterRequest) = error("unused")
            override suspend fun getFeatureFlags() = Response.success(emptyList<FeatureFlag>())
            override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest) = error("unused")
            override suspend fun getUsers() = error("unused")
            override suspend fun deleteUser(email: String) = error("unused")
        }
        var getMeCalls = 0
        val unauthPlatform = object : StubPlatformApi() {
            override suspend fun getMe(): Response<AuthMeResponse> {
                getMeCalls++
                return Response.error(401, "{}".toResponseBody())
            }
        }

        val sessionKey = android.util.Base64.encodeToString(
            java.security.MessageDigest.getInstance("SHA-256").digest("expired-jwt-token".toByteArray()),
            android.util.Base64.NO_WRAP
        )
        app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .putString(sessionKey, "stale@example.test")
            .commit()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    val repo = ParkingRepository(db, "stale@example.test")
                    repo.saveProfile(UserProfile("stale@example.test", "Stale", "DRIVER", 500.0))

                    val vm = ParkingViewModel(
                        application = app,
                        database = db,
                        apiFactory = { api },
                        tokens = tokens,
                        platformApiFactory = { unauthPlatform },
                        chat = { _, _, _ -> "" }
                    )
                    try {
                        withTimeout(15_000) {
                            vm.sessionStatus.first { it is SessionStatus.SignedOut }
                            assertEquals(1, getMeCalls)
                            assertNull(tokens.get())
                            assertNull(vm.userProfile.value)

                            val badReset = CompletableDeferred<Pair<Boolean, String>>()
                            vm.requestPasswordReset("not-an-email") { ok, msg -> badReset.complete(ok to msg) }
                            assertFalse(badReset.await().first)

                            val goodReset = CompletableDeferred<Pair<Boolean, String>>()
                            vm.requestPasswordReset("User@Example.com") { ok, msg -> goodReset.complete(ok to msg) }
                            assertTrue(goodReset.await().first)
                        }
                    } finally {
                        vm.viewModelScope.coroutineContext.job.cancelAndJoin()
                        db.close()
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }
}

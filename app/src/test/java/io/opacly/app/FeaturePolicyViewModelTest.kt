package io.opacly.app

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.PricingSuggestion
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.VehicleDto
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.data.security.BiometricResult
import io.opacly.app.data.security.BiometricVerifier
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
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
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class FeaturePolicyViewModelTest {
    private val email = "driver@example.test"
    private lateinit var model: ParkingViewModel
    private lateinit var account: ParkingRepository
    private var snapshot: List<FeatureFlag>? = null
    private val pricingRequests = mutableListOf<String>()
    private val started = CompletableDeferred<Unit>()
    private val reply = CompletableDeferred<Double>()

    private val tokens = object : SessionTokens {
        var value: String? = null
        override fun get() = value
        override fun save(token: String) { value = token }
        override fun clear() { value = null }
    }

    private fun api(role: String) = object : OpaclyApi {
        override suspend fun login(email: String, password: String) =
            Response.success(TokenResponse("session-$email", "bearer", email, email, role))
        override suspend fun getFeatureFlags() = Response.success(snapshot ?: throw IOException("offline"))
        override suspend fun getUsers(): Nothing = error("Unexpected user list")
        override suspend fun register(request: RegisterRequest): Nothing = error("Unexpected registration")
        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest): Nothing =
            error("Unexpected flag update")
        override suspend fun deleteUser(email: String): Nothing = error("Unexpected deletion")
    }

    private fun scenario(vararg flags: FeatureFlag, role: String = "DRIVER", test: suspend () -> Unit) {
        snapshot = flags.takeIf { it.isNotEmpty() }?.toList()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    val app = ApplicationProvider.getApplicationContext<Application>()
                    val database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    account = ParkingRepository(database, email)
                    val bookingApi = FixtureBookingApi()
                    val facilities = FixtureFacilityApi()
                    model = ParkingViewModel(
                        app, database, { api(role) }, tokens,
                        bookingApiFactory = { bookingApi },
                        facilityApiFactory = if (role == "OWNER") ({ facilities }) else null,
                        vehicleApiFactory = if (role == "DRIVER") ({
                            FixtureVehicleApi(listOf(VehicleDto("42", "CAR1", "Car", 17, true)))
                        }) else null,
                        verifySession = {
                            val id = if (role == "DRIVER") 17L else 10L
                            Response.success(AuthMeResponse(true, AccountIdentity(id, email, role, true)))
                        },
                        nowMillis = { AI_NOW },
                        requestPricing = { listing, _ ->
                            pricingRequests.add(listing.id)
                            started.complete(Unit)
                            fixturePrice(minor = (reply.await() * 100).toLong())
                        }
                    ) { _, _, _ -> error("Unexpected chat request") }
                    try {
                        withTimeout(20_000) {
                            val login = CompletableDeferred<UserProfile?>()
                            model.loginUser(email, "fixture") { login.complete(it) }
                            assertEquals(email, login.await()?.email)
                            model.adminState.first { !it.loadingFlags }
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

    private suspend fun refresh(vararg flags: FeatureFlag) {
        snapshot = flags.toList()
        model.fetchFeatureFlags()
        assertNull(model.adminState.first { !it.loadingFlags }.flagError)
    }

    private suspend fun addLot() {
        account.addListing(ParkingListing("lot", "Lot", "Road", 1.0, 1.0, 20.0, 1, 1))
        model.parkingListings.first { it.any { row -> row.id == "lot" } }
    }

    private suspend fun prepareBooking() {
        model.bookingsRefreshing.first { !it }
        account.addListing(ParkingListing("1", "Lot", "Road", 1.0, 1.0, 20.0, 1, 1))
        model.vehicleState.first { it.canBook }
        model.parkingListings.first { it.any { row -> row.id == "1" } }
        model.vehicles.first { it.any { row -> row.licensePlate == "CAR1" } }
    }

    @Test
    fun offlineFirstFetchKeepsCapabilitiesClosedUntilSuccessfulRetry() = scenario {
        assertFalse(model.adminState.value.flagError.isNullOrBlank())
        assertTrue(model.featureFlags.value.isEmpty())
        assertEquals(FeaturePolicy(), model.featurePolicy.value)
        assertFalse(model.featurePolicy.value.canReserve)
        refresh(FeatureFlag("maintenance_mode", false), FeatureFlag("seed_accounts_quickfill_enabled", true))
        assertTrue(model.featurePolicy.value.canReserve)
        assertTrue(model.featurePolicy.value.quickFill)
        assertFalse(model.featurePolicy.value.pricing)
    }

    @Test
    fun maintenanceAndEscrowBlockNewBookingsButNeverPreventCancellation() = scenario(
        FeatureFlag("maintenance_mode", true), FeatureFlag("escrow_system_enabled", true)
    ) {
        prepareBooking()
        val booked = CompletableDeferred<Long>()
        fun reserve(escrow: Boolean) {
            model.clearMutationError()
            model.reserveSlot("1", "CAR1", 1, 20.0, isEscrow = escrow) { booked.complete(it) }
        }
        reserve(true)
        assertTrue(model.mutationError.first { it != null }.orEmpty().contains("paused"))
        refresh(FeatureFlag("maintenance_mode", false), FeatureFlag("escrow_system_enabled", false))
        reserve(true)
        assertTrue(model.mutationError.first { it != null }.orEmpty().contains("Escrow"))
        assertFalse(booked.isCompleted)
        assertTrue(account.bookings.first().isEmpty())
        assertTrue(account.walletTransactions.first().isEmpty())

        refresh(FeatureFlag("maintenance_mode", false), FeatureFlag("escrow_system_enabled", true))
        reserve(true)
        val bookingId = booked.await()
        assertTrue(account.bookings.first().single().isEscrow)
        assertEquals(980.0, requireNotNull(account.getProfile()).walletBalance, 0.0)
        refresh(FeatureFlag("maintenance_mode", true))
        model.cancelBooking(bookingId)
        model.bookings.first { it.singleOrNull()?.status == "CANCELLED" }
        assertEquals(1000.0, requireNotNull(account.getProfile()).walletBalance, 0.0)
        assertEquals(1, account.parkingListings.first().single().availableSlots)
    }

    @Test
    fun directPaymentWithoutEscrowStillAllowsCheckoutDuringMaintenance() = scenario(
        FeatureFlag("escrow_system_enabled", false)
    ) {
        prepareBooking()
        val booked = CompletableDeferred<Long>()
        model.reserveSlot("1", "CAR1", 1, 20.0, isEscrow = false) { booked.complete(it) }
        val bookingId = booked.await()
        val booking = account.bookings.first().single()
        assertFalse(booking.isEscrow)
        assertTrue(booking.entryOtp.isEmpty() && booking.exitOtp.isEmpty())
        assertTrue(model.checkInVehicle(bookingId, "0123"))
        refresh(FeatureFlag("maintenance_mode", true), FeatureFlag("escrow_system_enabled", false))
        assertTrue(model.checkOutVehicle(bookingId, "0456"))
        assertEquals(1, account.parkingListings.first().single().availableSlots)
    }

    @Test
    fun disabledEnrollmentNeverRequestsAuthentication() = scenario(FeatureFlag("biometrics_enabled", false)) {
        var prompts = 0
        model.viewModelScope.launch {
            model.serveBiometrics(BiometricVerifier { _, _ ->
                prompts++
                BiometricResult.CANCELLED
            })
        }
        model.updateBiometric(true)
        yield() // Run queued Main work before checking that no prompt is waiting.
        assertFalse(model.biometricState.value.busy)
        assertFalse(requireNotNull(account.getProfile()).isBiometricEnabled)
        assertEquals(0, prompts)
    }

    @Test
    fun enabledPricingDoesNotGrantDriverAccessToOperatorActions() = scenario(FeatureFlag("ai_pricing_enabled", true)) {
        addLot()
        assertTrue(model.featurePolicy.value.pricing)
        val denied = CompletableDeferred<PricingSuggestion>()
        model.getAiPricingRecommendation("lot") { denied.complete(it) }
        assertFalse(denied.await().success)
        val saved = CompletableDeferred<Boolean>()
        model.saveDynamicPricing("lot", "rec-1") { ok, _ -> saved.complete(ok) }
        assertFalse(saved.await())
        assertTrue(pricingRequests.isEmpty())
        assertEquals(20.0, account.parkingListings.first().single().ratePerHour, 0.0)
    }

    @Test
    fun pricingGuardsBothRecommendationAndSave() = scenario(FeatureFlag("ai_pricing_enabled", false), role = "OWNER") {
        model.parkingListings.first { it.singleOrNull()?.id == "1" }
        model.facilities.first { !it.loading }
        val rate = CompletableDeferred<Double>()
        val denied = CompletableDeferred<PricingSuggestion>()
        model.getAiPricingRecommendation("1") { denied.complete(it) }
        assertFalse(denied.await().success)
        val savedWhileDisabled = CompletableDeferred<Boolean>()
        model.saveDynamicPricing("1", "rec-1") { success, _ -> savedWhileDisabled.complete(success) }
        assertFalse(savedWhileDisabled.await())
        yield()
        assertTrue(pricingRequests.isEmpty())
        assertFalse(account.facilityCatalog("OWNER").first().single().multiplier > 1.0)

        refresh(FeatureFlag("ai_pricing_enabled", true))
        reply.complete(31.0)
        model.getAiPricingRecommendation("1") { rate.complete(requireNotNull(it.recommendedRateInr)) }
        assertEquals(31.0, rate.await(), 0.0)
        assertEquals(listOf("1"), pricingRequests)
        model.saveDynamicPricing("1", "rec-1")
        val saved = model.parkingListings.first { it.single().isAiPricingEnabled }.single()
        assertEquals(31.0, saved.ratePerHour, 0.0)
    }

    @Test
    fun maintenanceSuppressesRecommendationAlreadyInFlight() = scenario(
        FeatureFlag("ai_pricing_enabled", true), role = "OWNER"
    ) {
        model.parkingListings.first { it.singleOrNull()?.id == "1" }
        var delivered = false
        model.getAiPricingRecommendation("1") { delivered = true }
        started.await()
        refresh(FeatureFlag("maintenance_mode", true), FeatureFlag("ai_pricing_enabled", true))
        reply.complete(42.0)
        model.pricingLoadingIds.first { it.isEmpty() }
        assertFalse(delivered)
    }

    @Test
    fun hidingAnnouncementsPreservesHistoryAndLogoutResetsBoth() = scenario(FeatureFlag("announcements_enabled", true)) {
        prepareBooking()
        val booked = CompletableDeferred<Long>()
        model.reserveSlot("1", "CAR1", 1, 20.0, isEscrow = false) { booked.complete(it) }
        booked.await()
        val history = account.notifications.first()
        model.notifications.first { it == history }
        val visible = history.first { !it.isRead }
        assertEquals(visible, model.announcement.first { it == visible })
        refresh(FeatureFlag("announcements_enabled", false))
        model.announcement.first { it == null }
        assertEquals(history, model.notifications.value)

        refresh(FeatureFlag("announcements_enabled", true))
        assertEquals(visible, model.announcement.first { it != null })
        val logout = CompletableDeferred<Unit>()
        model.logOut { logout.complete(Unit) }
        logout.await()
        assertNull(model.announcement.value)
        assertTrue(model.notifications.value.isEmpty())
        assertTrue(model.featureFlags.value.isEmpty())
        assertEquals(FeaturePolicy(), model.featurePolicy.value)
    }
}

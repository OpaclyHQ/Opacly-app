package io.opacly.app

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.VehicleDto
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.data.security.BiometricPurpose
import io.opacly.app.data.security.BiometricResult
import io.opacly.app.data.security.BiometricVerifier
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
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

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class BiometricLockTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val driver = "driver@example.test"
    private val other = "other@example.test"
    private lateinit var database: AppDatabase
    private lateinit var model: ParkingViewModel
    private val account get() = ParkingRepository(database, driver)
    private val deleted = mutableListOf<String>()
    private var rollout = true
    private var acceptLogin = true

    private val tokens = object : SessionTokens {
        var value: String? = null
        override fun get() = value
        override fun save(token: String) { value = token }
        override fun clear() { value = null }
    }

    private val api = object : OpaclyApi {
        override suspend fun login(email: String, password: String): Response<TokenResponse> {
            val token = if (acceptLogin) "session-$email" else ""
            return Response.success(TokenResponse(token, "bearer", email, email, "DRIVER"))
        }

        override suspend fun getFeatureFlags() = Response.success(listOf(FeatureFlag("biometrics_enabled", rollout)))
        override suspend fun getUsers(): Nothing = error("Unexpected user list")
        override suspend fun register(request: RegisterRequest): Nothing = error("Unexpected registration")
        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest): Nothing =
            error("Unexpected flag change")
        override suspend fun deleteUser(email: String): Nothing = error("Unexpected deletion")
    }

    private class Prompt(val account: String, val purpose: BiometricPurpose) {
        val result = CompletableDeferred<BiometricResult>()
    }

    private val prompts = Channel<Prompt>(Channel.UNLIMITED)

    private fun start(bookingApi: FixtureBookingApi? = null) {
        model = ParkingViewModel(
            app, database, { api }, tokens, removeBiometricKey = { deleted.add(it) },
            verifySession = {
                if (bookingApi == null) verifiedCustomer(driver)
                else Response.success(AuthMeResponse(true, AccountIdentity(17, driver, "DRIVER", true)))
            },
            vehicleApiFactory = bookingApi?.let {
                { FixtureVehicleApi(listOf(VehicleDto("42", "CAR1", "Car", 17, true))) }
            },
            bookingApiFactory = bookingApi?.let { service -> { service } },
            walletApiFactory = bookingApi?.let { service -> { service } }
        ) { _, _, _ -> "" }
        model.viewModelScope.launch {
            model.serveBiometrics(BiometricVerifier { accountId, purpose ->
                val prompt = Prompt(accountId, purpose)
                prompts.send(prompt)
                prompt.result.await()
            })
        }
    }

    private fun scenario(bookingApi: FixtureBookingApi? = null, test: suspend () -> Unit) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    start(bookingApi)
                    try {
                        withTimeout(20_000) {
                            assertEquals(driver, login()?.email)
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

    private suspend fun login(email: String = driver): UserProfile? {
        val result = CompletableDeferred<UserProfile?>()
        model.loginUser(email, "fixture") { result.complete(it) }
        return result.await()
    }

    private suspend fun prompt(purpose: BiometricPurpose, email: String = driver): Prompt =
        prompts.receive().also {
            assertEquals(email, it.account)
            assertEquals(purpose, it.purpose)
            assertTrue(model.biometricState.value.busy)
        }

    private suspend fun Prompt.answer(result: BiometricResult) {
        assertTrue(this.result.complete(result))
        model.biometricState.first { !it.busy }
    }

    private suspend fun enable() {
        model.updateBiometric(true)
        val request = prompt(BiometricPurpose.ENABLE)
        assertFalse(model.biometricState.value.enabled)
        assertFalse(requireNotNull(account.getProfile()).isBiometricEnabled)
        request.answer(BiometricResult.VERIFIED)
        model.biometricState.first { it.enabled && !it.busy }
        model.userProfile.first { it?.isBiometricEnabled == true }
        assertTrue(requireNotNull(account.getProfile()).isBiometricEnabled)
    }

    @Test
    fun capabilityAndPromptFailuresLeaveTheSwitchOff() = scenario {
        for (failure in listOf(
            BiometricResult.NO_HARDWARE, BiometricResult.UNAVAILABLE, BiometricResult.NOT_ENROLLED,
            BiometricResult.CANCELLED, BiometricResult.FAILED, BiometricResult.LOCKED_OUT
        )) {
            model.updateBiometric(true)
            prompt(BiometricPurpose.ENABLE).answer(failure)
            val state = model.biometricState.first { it.error == failure }
            assertFalse(state.enabled)
            assertFalse(requireNotNull(account.getProfile()).isBiometricEnabled)
        }
    }

    @Test
    fun bothToggleDirectionsRequireIndependentCryptoSuccess() = scenario {
        enable()
        model.updateBiometric(false)
        prompt(BiometricPurpose.DISABLE).answer(BiometricResult.CANCELLED)
        assertTrue(model.biometricState.value.enabled)
        assertTrue(requireNotNull(account.getProfile()).isBiometricEnabled)
        assertTrue(deleted.isEmpty())
        model.updateBiometric(false)
        prompt(BiometricPurpose.DISABLE).answer(BiometricResult.VERIFIED)
        model.biometricState.first { !it.enabled && !it.busy }
        model.userProfile.first { it?.isBiometricEnabled == false }
        assertEquals(listOf(driver), deleted)
        model.onBackground()
        assertFalse(model.biometricState.value.locked)
    }

    @Test
    fun recreationAndBackgroundReturnRequireFreshUnlockEvenWithRolloutDisabled() = scenario {
        enable()
        rollout = false
        model.viewModelScope.coroutineContext.job.cancelAndJoin()
        start()
        model.userProfile.first { it?.email == driver }
        model.featureFlags.first { flags -> flags.any { it.name == "biometrics_enabled" && !it.value } }
        assertTrue(model.biometricState.value.locked)
        for (failure in listOf(BiometricResult.CANCELLED, BiometricResult.FAILED, BiometricResult.LOCKED_OUT)) {
            model.unlockBiometric()
            prompt(BiometricPurpose.UNLOCK).answer(failure)
            assertTrue(model.biometricState.value.locked)
            assertEquals(failure, model.biometricState.value.error)
        }
        model.unlockBiometric()
        prompt(BiometricPurpose.UNLOCK).answer(BiometricResult.VERIFIED)
        assertFalse(model.biometricState.value.locked)
        model.onBackground()
        assertTrue(model.biometricState.value.locked)
        model.unlockBiometric()
        prompt(BiometricPurpose.UNLOCK).answer(BiometricResult.VERIFIED)
        assertFalse(model.biometricState.value.locked)
    }

    @Test
    fun profileRefreshAndNormalLoginCannotOverwriteDevicePolicy() = scenario {
        val stale = requireNotNull(account.getProfile())
        enable()
        account.saveProfile(stale.copy(name = "Refreshed"))
        assertTrue(requireNotNull(account.getProfile()).isBiometricEnabled)
        assertTrue(requireNotNull(model.userProfile.first { it?.name == "Refreshed" }).isBiometricEnabled)
        assertEquals(driver, login()?.email)
        assertTrue(model.biometricState.value.locked)
        assertTrue(model.biometricState.value.enabled)
    }

    @Test
    fun enablingInAnotherSessionClosesTheGateOnProfileRefresh() = scenario {
        account.updateBiometric(true)
        model.biometricState.first { it.locked }
        assertTrue(model.biometricState.value.enabled)
        model.startUpiWalletTopup("30")
        model.unlockBiometric()
        prompt(BiometricPurpose.UNLOCK).answer(BiometricResult.VERIFIED)
        assertTrue(account.walletTransactions.first().isEmpty())
    }

    @Test
    fun keyErrorAndLockedSessionNeverAuthorizeAnOperation() = scenario {
        enable()
        model.onBackground()
        model.startUpiWalletTopup("30")
        model.unlockBiometric()
        prompt(BiometricPurpose.UNLOCK).answer(BiometricResult.KEY_ERROR)
        assertEquals(BiometricResult.KEY_ERROR, model.biometricState.value.error)
        assertTrue(model.biometricState.value.locked)
        assertTrue(requireNotNull(account.getProfile()).isBiometricEnabled)
        assertTrue(account.walletTransactions.first().isEmpty())
    }

    @Test
    fun cancelledWalletAndBookingPromptsNeverCommitAndOneApprovalRunsOnce() {
        val server = FixtureBookingApi(balanceBeforeBooking = 1030.0)
        scenario(bookingApi = server) {
            model.bookingsRefreshing.first { !it }
            model.walletRefreshing.first { !it }
            enable()
            account.addListing(ParkingListing("1", "Lot", "Road", 1.0, 1.0, 20.0, 1, 1))
            model.vehicleState.first { it.canBook }
            model.parkingListings.first { it.any { listing -> listing.id == "1" } }
            model.vehicles.first { it.any { vehicle -> vehicle.licensePlate == "CAR1" } }
            var reservations = 0
            val booked = CompletableDeferred<Unit>()
            fun reload() = model.startUpiWalletTopup("30")
            fun reserve() = model.reserveSlot("1", "CAR1", 1, 20.0, isEscrow = false) {
                reservations++
                booked.complete(Unit)
            }
            reload()
            prompt(BiometricPurpose.SENSITIVE).answer(BiometricResult.CANCELLED)
            model.mutationPending.first { !it }
            reserve()
            prompt(BiometricPurpose.SENSITIVE).answer(BiometricResult.CANCELLED)
            model.mutationPending.first { !it }
            assertTrue(account.walletTransactions.first().isEmpty())
            assertTrue(account.bookings.first().isEmpty())
            assertEquals(1000.0, requireNotNull(account.getProfile()).walletBalance, 0.0)
            assertEquals(1, account.parkingListings.first().single().availableSlots)
            assertEquals(0, server.orders + reservations)

            reload()
            val approval = prompt(BiometricPurpose.SENSITIVE)
            reload()
            approval.answer(BiometricResult.VERIFIED)
            model.upiCheckout.first { it?.status == "pending" }
            assertTrue(account.walletTransactions.first().isEmpty())
            model.refreshRemoteWalletBalance()
            model.upiCheckout.first { it?.status == "paid" }
            reserve()
            prompt(BiometricPurpose.SENSITIVE).answer(BiometricResult.VERIFIED)
            booked.await()
            assertEquals(1, server.orders)
            assertEquals(1, account.walletTransactions.first().count { it.type == "CREDIT" })
            assertEquals(1, reservations)
            assertEquals(1, account.bookings.first().size)
            assertEquals(2, account.walletTransactions.first().size)
            assertEquals(1010.0, requireNotNull(account.getProfile()).walletBalance, 0.0)
        }
    }

    @Test
    fun logoutDiscardsPendingApprovalAndAnotherAccountDoesNotInheritTheLock() = scenario {
        enable()
        model.startUpiWalletTopup("30")
        val stale = prompt(BiometricPurpose.SENSITIVE)
        val logout = CompletableDeferred<Unit>()
        model.logOut { logout.complete(Unit) }
        logout.await()
        assertNull(model.userProfile.value)
        assertNull(tokens.value)
        assertFalse(model.biometricState.value.enabled)
        assertEquals(other, login(other)?.email)
        stale.result.complete(BiometricResult.VERIFIED)
        assertFalse(model.biometricState.value.locked)
        assertFalse(model.biometricState.value.enabled)
        model.updateBiometric(true)
        prompt(BiometricPurpose.ENABLE, other).answer(BiometricResult.CANCELLED)
        assertTrue(account.walletTransactions.first().isEmpty())
        assertTrue(ParkingRepository(database, other).walletTransactions.first().isEmpty())
        assertEquals(driver, login()?.email)
        assertTrue(model.biometricState.value.locked)
        assertTrue(requireNotNull(account.getProfile()).isBiometricEnabled)
    }

    @Test
    fun invalidationRequiresExplicitRecoveryAndFreshBackendAuthentication() = scenario {
        enable()
        model.onBackground()
        model.unlockBiometric()
        prompt(BiometricPurpose.UNLOCK).answer(BiometricResult.INVALIDATED)
        assertTrue(model.biometricState.value.locked)
        assertEquals(BiometricResult.INVALIDATED, model.biometricState.value.error)
        model.recoverBiometrics()
        model.userProfile.first { it == null }
        acceptLogin = false
        assertNull(login())
        assertTrue(requireNotNull(account.getProfile()).isBiometricEnabled)
        acceptLogin = true
        assertEquals(driver, login()?.email)
        assertFalse(model.biometricState.value.enabled)
        assertFalse(model.biometricState.value.locked)
        assertFalse(requireNotNull(account.getProfile()).isBiometricEnabled)
        assertEquals(listOf(driver), deleted)
    }
}

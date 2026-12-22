package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.Vehicle
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.AddFundsRequest
import io.opacly.app.data.network.CheckoutResponse
import io.opacly.app.data.network.WalletApi
import io.opacly.app.data.network.WalletResponse
import io.opacly.app.data.network.BookingApi
import io.opacly.app.data.network.BookingDto
import io.opacly.app.data.network.CreateBookingRequest
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.net.SocketTimeoutException
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class BookingWalletVehicleNotificationTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun testScenario(
        maintenanceMode: Boolean = false,
        bookingApi: BookingApi = FixtureBookingApi(hourlyRate = 50.0, capacity = 5),
        walletApi: WalletApi? = null,
        chatImpl: suspend (String, String, String) -> String = { _, _, _ -> "ok" },
        block: suspend (ParkingViewModel, AppDatabase) -> Unit
    ) {
        app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("opacly_ui_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val tokens = object : SessionTokens {
            var value: String? = null
            override fun get() = value
            override fun save(token: String) { value = token }
            override fun clear() { value = null }
        }
        val api = object : OpaclyApi {
            override suspend fun login(email: String, password: String) =
                Response.success(TokenResponse("tok-$email", "bearer", email, "Driver", "DRIVER", wallet_balance = 1000.0))
            override suspend fun register(request: RegisterRequest) = error("unused")
            override suspend fun getFeatureFlags() = Response.success(
                listOf(FeatureFlag("maintenance_mode", maintenanceMode))
            )
            override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest) = error("unused")
            override suspend fun getUsers() = Response.success(emptyList<AdminUserItem>())
            override suspend fun deleteUser(email: String) = error("unused")
        }

        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    val vm = ParkingViewModel(
                        app, db, { api }, tokens,
                        bookingApiFactory = { bookingApi },
                        walletApiFactory = walletApi?.let { service -> { service } }, chat = chatImpl
                    )
                    try {
                        withTimeout(15_000) {
                            val signedIn = CompletableDeferred<UserProfile?>()
                            vm.loginUser("driver@example.test", "Pass123!") { signedIn.complete(it) }
                            assertNotNull(signedIn.await())
                            vm.featureFlags.first { flags ->
                                flags.any { it.name == "maintenance_mode" && it.value == maintenanceMode }
                            }
                            vm.bookingsRefreshing.first { !it }
                            vm.walletRefreshing.first { !it }
                            block(vm, db)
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

    private suspend fun prepareReservation(db: AppDatabase): ParkingRepository {
        val repo = ParkingRepository(db, "driver@example.test")
        repo.addListing(ParkingListing("2", "CP Lot", "Central Delhi", 28.63, 77.21, 50.0, 5, 5))
        repo.addVehicle(Vehicle("DL01AB1234", "Car"))
        return repo
    }

    @Test
    fun offlineAndHttpErrorsExposeRetryWithoutChangingSpendableFunds() {
        val server = FixtureBookingApi()
        var failure = 0
        val api = object : WalletApi by server {
            override suspend fun getWallet(): Response<WalletResponse> = when (failure) {
                0 -> server.getWallet()
                -1 -> throw SocketTimeoutException("private provider data")
                else -> Response.error(failure, "private provider data".toResponseBody())
            }
            override suspend fun addFunds(key: String, request: AddFundsRequest): Response<CheckoutResponse> =
                throw SocketTimeoutException("private provider data")
        }
        testScenario(walletApi = api) { vm, db ->
            val verified = requireNotNull(vm.wallet.first { it != null })
            for (status in listOf(-1, 401, 403, 500)) {
                failure = status
                vm.refreshRemoteWalletBalance()
                vm.walletRefreshing.first { !it }
                assertTrue(!vm.walletError.value.isNullOrBlank())
                assertFalse(vm.walletError.value.orEmpty().contains("private"))
                assertEquals(verified, vm.wallet.value)
            }
            failure = 0
            vm.refreshRemoteWalletBalance()
            vm.walletRefreshing.first { !it }
            assertTrue(vm.walletError.value == null)
            vm.startUpiWalletTopup("15.12")
            val status = requireNotNull(vm.upiCheckout.first { it?.status == "unknown" })
            assertFalse(status.error.isNullOrBlank())
            assertFalse(status.error.orEmpty().contains("private"))
            assertEquals(verified, vm.wallet.value)
            assertTrue(db.walletDao().entries(verified.accountId).isEmpty())
        }
    }

    @Test
    fun pendingPaymentCannotBeDismissedOrResubmittedAndLogoutClearsSessionState() {
        val server = FixtureBookingApi(balanceBeforeBooking = 1015.12)
        testScenario(walletApi = server) { vm, db ->
            val wallet = requireNotNull(vm.wallet.first { it != null })
            vm.startUpiWalletTopup("15.12")
            vm.upiCheckout.first { it?.status == "pending" }
            vm.dismissUpiCheckout()
            vm.startUpiWalletTopup("20.00")
            yield()
            assertEquals("pending", vm.upiCheckout.value?.status)
            assertEquals(1, server.orders)
            assertEquals(wallet, db.walletDao().account(wallet.accountId))
            val signedOut = CompletableDeferred<Unit>()
            vm.logOut { signedOut.complete(Unit) }
            signedOut.await()
            assertTrue(vm.wallet.value == null)
            assertTrue(vm.upiCheckout.value == null)
            assertTrue(vm.walletError.value == null)
            assertTrue(vm.walletTransactions.value.isEmpty())
            assertFalse(vm.walletRefreshing.value)
        }
    }

    @Test
    fun duplicateTapsWhileAwaitingFastApiSubmitOnlyOneRequest() {
        val server = FixtureBookingApi(hourlyRate = 50.0, capacity = 5)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val api = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                calls++
                started.complete(Unit)
                release.await()
                return server.createBooking(key, request)
            }
        }
        testScenario(bookingApi = api) { vm, db ->
            val repo = prepareReservation(db)
            val id = CompletableDeferred<Long>()
            vm.reserveSlot("2", "DL01AB1234", 1, 50.0) { id.complete(it) }
            started.await()
            assertTrue(vm.mutationPending.value)
            var duplicateSuccess = false
            vm.reserveSlot("2", "DL01AB1234", 1, 50.0) { duplicateSuccess = true }
            yield()
            assertTrue(repo.bookings.first().isEmpty())
            release.complete(Unit)
            assertEquals(id.await(), repo.bookings.first().single().id)
            assertFalse(duplicateSuccess)
            assertFalse(vm.mutationPending.value)
            assertEquals(1, calls)
            assertEquals(1, repo.walletTransactions.first().count { it.type == "DEBIT" })
        }
    }

    @Test
    fun interruptedConfirmationSurfacesAnErrorAndRefreshRecoversExactlyOnce() {
        val server = FixtureBookingApi(hourlyRate = 50.0, capacity = 5)
        val api = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                server.createBooking(key, request)
                throw SocketTimeoutException("private response details")
            }
        }
        testScenario(bookingApi = api) { vm, db ->
            val repo = prepareReservation(db)
            val failure = CompletableDeferred<String>()
            vm.reserveSlot("2", "DL01AB1234", 1, 50.0, onError = { failure.complete(it) }) {
                error("Unconfirmed booking must not show success")
            }
            assertTrue(failure.await().contains("Refresh"))
            assertFalse(failure.await().contains("private response details"))
            assertTrue(repo.bookings.first().isEmpty())
            assertTrue(repo.walletTransactions.first().none { it.type == "DEBIT" })
            assertNotNull(db.bookingDao().attempt("driver@example.test", "create"))
            repeat(2) {
                vm.refreshBookings()
                vm.bookingsRefreshing.first { !it }
                assertTrue(vm.bookingSyncError.value == null)
            }
            assertTrue(db.bookingDao().attempt("driver@example.test", "create") == null)
            assertEquals(41L, repo.bookings.first().single().serverId)
            assertEquals(1, repo.walletTransactions.first().count { it.type == "DEBIT" })
            assertEquals(1, repo.notifications.first().count { it.title == "Booking updated" })
            assertEquals(950.0, requireNotNull(repo.getProfile()).walletBalance, 0.0)
        }
    }

    @Test
    fun bookingBlockedUnderMaintenanceModeAndZeroSlots() = testScenario(maintenanceMode = true) { vm, db ->
        val repo = ParkingRepository(db, "driver@example.test")
        repo.addListing(ParkingListing("1", "Lot 1", "Connaught Place", 28.63, 77.21, 50.0, 5, 5))
        repo.addVehicle(Vehicle("DL01AB1234", "Car"))
        vm.parkingListings.first { it.any { lot -> lot.id == "1" } }
        vm.vehicles.first { it.any { vehicle -> vehicle.licensePlate == "DL01AB1234" } }

        val errorMsg = CompletableDeferred<String>()
        vm.reserveSlot("1", "DL01AB1234", 2, 100.0, isEscrow = false, onError = { errorMsg.complete(it) }) {
            error("Reservation must not succeed during maintenance mode")
        }
        assertTrue(errorMsg.await().contains("maintenance", ignoreCase = true))
    }

    @Test
    fun notificationsHideEntryOtpAndTrackUnreadReadState() = testScenario { vm, db ->
        val repo = ParkingRepository(db, "driver@example.test")
        repo.addListing(ParkingListing("2", "CP Lot", "Central Delhi", 28.63, 77.21, 50.0, 5, 5))
        repo.addVehicle(Vehicle("DL01AB1234", "Car"))
        vm.parkingListings.first { it.any { lot -> lot.id == "2" } }
        vm.vehicles.first { it.any { vehicle -> vehicle.licensePlate == "DL01AB1234" } }

        // Adding the fixture lot also generates an unread notification.
        val setupAlert = vm.notifications.first { it.size == 1 }.single()
        vm.markNotificationRead(setupAlert.id)
        vm.notifications.first { it.singleOrNull()?.isRead == true }
        vm.unreadNotificationCount.first { it == 0 }

        val bookingId = CompletableDeferred<Long>()
        vm.reserveSlot("2", "DL01AB1234", 1, 50.0, isEscrow = false) { bookingId.complete(it) }
        val id = bookingId.await()

        val booking = requireNotNull(db.bookingDao().getById(id, "driver@example.test"))
        val notifications = vm.notifications.first { it.size == 2 }
        assertTrue(booking.entryOtp.isEmpty() && booking.exitOtp.isEmpty())
        val sensitive = Regex("""(?i)\b(otp|gate proof|entry code|exit code|0123|0456)\b""")
        assertTrue(notifications.none { sensitive.containsMatchIn(it.title + " " + it.message) })
        val bookingAlert = notifications.single { !it.isRead }
        assertTrue(bookingAlert.id != setupAlert.id)
        vm.unreadNotificationCount.first { it == 1 }
        assertEquals(1, vm.unreadNotificationCount.value)

        vm.markNotificationRead(bookingAlert.id)
        vm.unreadNotificationCount.first { it == 0 }
        assertTrue(vm.notifications.value.all { it.isRead })
    }

    @Test
    fun vehicleValidationRejectsInvalidDuplicateAndInUseDeletion() = testScenario(
        bookingApi = FixtureBookingApi(hourlyRate = 40.0, capacity = 2)
    ) { vm, db ->
        val repo = ParkingRepository(db, "driver@example.test")
        repo.addListing(ParkingListing("3", "Metro Lot", "Sector 18", 28.57, 77.32, 40.0, 2, 2))
        vm.parkingListings.first { it.any { lot -> lot.id == "3" } }

        assertFalse(vm.addVehicle("AB", "Car"))
        assertTrue(vm.addVehicle(" dl01ab1234 ", "Car"))
        vm.vehicles.first { list -> list.any { it.licensePlate == "DL01AB1234" } }
        assertFalse(vm.addVehicle("DL01AB1234", "SUV"))

        val bookingId = CompletableDeferred<Long>()
        vm.reserveSlot("3", "DL01AB1234", 1, 40.0, isEscrow = false) { bookingId.complete(it) }
        val id = bookingId.await()

        val blocked = CompletableDeferred<Boolean>()
        vm.deleteVehicle(Vehicle(licensePlate = "DL01AB1234", type = "Car", accountId = "driver@example.test")) { ok, _ ->
            blocked.complete(ok)
        }
        assertFalse(blocked.await())

        val cancelled = CompletableDeferred<Boolean>()
        vm.cancelBooking(id) { ok, _ -> cancelled.complete(ok) }
        assertTrue(cancelled.await())

        val deleted = CompletableDeferred<Boolean>()
        vm.deleteVehicle(Vehicle(licensePlate = "DL01AB1234", type = "Car", accountId = "driver@example.test")) { ok, _ ->
            deleted.complete(ok)
        }
        assertTrue(deleted.await())
    }

    @Test
    fun darkModePreferencePersistsAndAiChatUsesGenericNameAndSingleFlightGuard() {
        var chatCalls = 0
        val releaseChat = CompletableDeferred<Unit>()
        testScenario(
            chatImpl = { _, _, _ ->
                chatCalls++
                releaseChat.await()
                "Nearby bay costs ₹40/hr."
            }
        ) { vm, _ ->
            assertFalse(vm.isDarkMode.value)
            vm.setDarkMode(true)
            assertTrue(vm.isDarkMode.value)
            assertTrue(app.getSharedPreferences("opacly_ui_prefs", Context.MODE_PRIVATE).getBoolean("dark_mode", false))

            vm.clearChat()
            assertFalse(vm.chatMessages.value.first().text.contains("Dharmendra"))

            vm.askGemini("Find parking")
            vm.askGemini("Duplicate click while loading")
            assertEquals(true, vm.isChatLoading.value)

            releaseChat.complete(Unit)
            vm.isChatLoading.first { !it }
            assertEquals(1, chatCalls)
        }
    }
}

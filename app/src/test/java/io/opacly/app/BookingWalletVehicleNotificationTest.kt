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
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.VehicleDto
import io.opacly.app.ui.VehicleState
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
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
import org.junit.Assert.assertNull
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
    private val car = VehicleDto("42", "DL01AB1234", "Car", 17, true)

    private fun testScenario(
        maintenanceMode: Boolean = false,
        bookingApi: BookingApi = FixtureBookingApi(hourlyRate = 50.0, capacity = 5),
        walletApi: WalletApi? = null,
        vehicleApi: FixtureVehicleApi = FixtureVehicleApi(listOf(car)),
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
                listOf(FeatureFlag("maintenance_mode", maintenanceMode), FeatureFlag("copilot_enabled", true))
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
                        vehicleApiFactory = { vehicleApi },
                        verifySession = {
                            val email = requireNotNull(tokens.get()).removePrefix("tok-")
                            Response.success(AuthMeResponse(true, AccountIdentity(vehicleApi.userId, email, "DRIVER", true)))
                        },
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
                            vm.vehicleState.first { !it.busy }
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
        bookingApi = FixtureBookingApi(hourlyRate = 40.0, capacity = 2), vehicleApi = FixtureVehicleApi()
    ) { vm, db ->
        val repo = ParkingRepository(db, "driver@example.test")
        repo.addListing(ParkingListing("3", "Metro Lot", "Sector 18", 28.57, 77.32, 40.0, 2, 2))
        vm.parkingListings.first { it.any { lot -> lot.id == "3" } }

        assertFalse(result { vm.addVehicle("AB", "Car", it) }.await())
        assertTrue(result { vm.addVehicle(" dl01ab1234 ", "Car", it) }.await())
        vm.vehicles.first { list -> list.any { it.licensePlate == "DL01AB1234" } }
        assertFalse(result { vm.addVehicle("DL01AB1234", "SUV", it) }.await())
        val registered = requireNotNull(vm.vehicleState.value.selected)

        val bookingId = CompletableDeferred<Long>()
        vm.reserveSlot("3", "DL01AB1234", 1, 40.0, isEscrow = false) { bookingId.complete(it) }
        val id = bookingId.await()

        val blocked = CompletableDeferred<Boolean>()
        vm.deleteVehicle(registered) { ok, _ ->
            blocked.complete(ok)
        }
        assertFalse(blocked.await())

        val cancelled = CompletableDeferred<Boolean>()
        vm.cancelBooking(id) { ok, _ -> cancelled.complete(ok) }
        assertTrue(cancelled.await())

        val deleted = CompletableDeferred<Boolean>()
        vm.deleteVehicle(registered) { ok, _ ->
            deleted.complete(ok)
        }
        assertTrue(deleted.await())
    }

    private fun result(start: ((Boolean, String?) -> Unit) -> Unit) =
        CompletableDeferred<Boolean>().also { done ->
            start { ok, error ->
                if (!ok) assertFalse(error.isNullOrBlank())
                done.complete(ok)
            }
        }

    @Test
    fun registrationAndRemovalRejectDuplicateSubmissionsAndWaitForAcknowledgement() {
        val api = FixtureVehicleApi()
        testScenario(vehicleApi = api) { vm, db ->
            val repo = ParkingRepository(db, "driver@example.test")
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            api.beforeAdd = { started.complete(Unit); release.await() }
            val first = result { vm.addVehicle("dl 01 ab 1234", "Car", it) }
            started.await()
            assertTrue(vm.vehicleState.value.creating)
            assertFalse(result { vm.addVehicle("DL01AB1234", "Car", it) }.await())
            assertEquals(1, api.addCalls)
            assertTrue(repo.vehicles.first().isEmpty())
            release.complete(Unit)
            assertTrue(first.await())
            val row = requireNotNull(vm.vehicleState.value.selected)
            val deleteStarted = CompletableDeferred<Unit>()
            val deleteRelease = CompletableDeferred<Unit>()
            api.beforeDelete = { deleteStarted.complete(Unit); deleteRelease.await() }
            val deletion = result { vm.deleteVehicle(row, it) }
            deleteStarted.await()
            assertEquals(row.id, vm.vehicleState.value.deletingId)
            assertFalse(result { vm.deleteVehicle(row, it) }.await())
            assertEquals(1, api.deleteCalls)
            assertEquals(row.vehicle, repo.vehicles.first().single())
            deleteRelease.complete(Unit)
            assertTrue(deletion.await())
            assertNull(vm.vehicleState.value.selected)
            assertTrue(repo.vehicles.first().isEmpty())
        }
    }

    @Test
    fun ambiguousCreateRetriesUseTheSameKeyAndRejectedDeletionPreservesTheRow() {
        val api = FixtureVehicleApi()
        testScenario(vehicleApi = api) { vm, db ->
            api.beforeAdd = { throw SocketTimeoutException("private error") }
            assertFalse(result { vm.addVehicle("MH02CD5678", "Bike", it) }.await())
            assertFalse(requireNotNull(vm.vehicleState.value.error).contains("private error"))
            api.beforeAdd = {}
            assertTrue(result { vm.addVehicle("mh02-cd5678", "Bike", it) }.await())
            assertEquals(2, api.keys.size)
            assertEquals(1, api.keys.distinct().size)
            val row = requireNotNull(vm.vehicleState.value.selected)
            for (code in listOf(404, 409, 503)) {
                api.deleteStatus = code
                assertFalse(result { vm.deleteVehicle(row, it) }.await())
                assertFalse(vm.vehicleState.value.error.isNullOrBlank())
                assertEquals(row.vehicle, db.vehicleDao().getAll(row.vehicle.accountId).first().single())
                assertFalse(vm.vehicleState.value.busy)
            }
        }
    }

    private suspend fun rejectedBooking(vm: ParkingViewModel, id: String? = "42") {
        val failure = CompletableDeferred<String>()
        vm.reserveSlot("2", "DL01AB1234", 1, 50.0, vehicleId = id, onError = { failure.complete(it) }) {
            error("Unverified booking succeeded")
        }
        assertTrue(failure.await().isNotBlank())
    }

    @Test
    fun refreshedVehicleAndBindingAreRequiredBeforeTheFirstBookingWrite() {
        val api = FixtureVehicleApi(listOf(car))
        var writes = 0
        val bookings = object : BookingApi by FixtureBookingApi(hourlyRate = 50.0, capacity = 5) {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                writes++
                error("No booking request allowed")
            }
        }
        testScenario(bookingApi = bookings, vehicleApi = api) { vm, db ->
            val repo = prepareReservation(db)
            rejectedBooking(vm, null)
            rejectedBooking(vm, "other")
            suspend fun restore() {
                api.rows = listOf(car)
                api.listStatus = 200
                api.binding = true
                vm.refreshVehicles()
                vm.vehicleState.first { !it.busy }
                vm.selectVehicle(car.id)
                assertTrue(vm.vehicleState.value.canBook)
            }
            for (status in listOf(404, 403, 500)) {
                api.listStatus = status
                rejectedBooking(vm)
                assertFalse(vm.vehicleState.value.canBook)
                restore()
            }
            api.binding = false
            rejectedBooking(vm)
            restore()
            api.rows = listOf(car.copy(user_id = 99))
            rejectedBooking(vm)
            assertFalse(vm.vehicleState.value.canBook)
            restore()
            for (remote in listOf(emptyList(), listOf(car.copy(id = "77")),
                listOf(car.copy(type = "Bike")), listOf(car.copy(is_active = false)))) {
                api.rows = remote
                rejectedBooking(vm)
                assertNull(vm.vehicleState.value.selected)
                restore()
            }
            assertEquals(0, writes)
            assertTrue(repo.bookings.first().isEmpty())
            assertTrue(repo.walletTransactions.first().isEmpty())
            assertNull(db.bookingDao().attempt("driver@example.test", "create"))
        }
    }

    @Test
    fun unmountedGarageCannotPromoteLegacyRoomVehicleToBooking() {
        val api = FixtureVehicleApi().apply { listStatus = 404 }
        testScenario(vehicleApi = api) { vm, db ->
            val repo = prepareReservation(db)
            repo.addVehicle(Vehicle(car.license_plate, car.type))
            assertFalse(vm.vehicleState.value.confirmed)
            assertNull(vm.vehicleState.value.selected)
            rejectedBooking(vm)
            assertFalse(result { vm.addVehicle("MH02CD5678", "Bike", it) }.await())
            assertEquals(0, api.addCalls)
            assertEquals(car.license_plate, repo.vehicles.first().single().licensePlate)
            assertTrue(repo.bookings.first().isEmpty())
        }
    }

    @Test
    fun lateRegistrationCannotPublishIntoNextLogin() {
        val api = FixtureVehicleApi(listOf(car))
        testScenario(vehicleApi = api) { vm, db ->
            val started = CompletableDeferred<Job>()
            val release = CompletableDeferred<Unit>()
            api.beforeAdd = {
                started.complete(currentCoroutineContext().job)
                withContext(NonCancellable) { release.await() }
            }
            val late = result { vm.addVehicle("KA12XYZ9", "Bike", it) }
            started.await()
            val logout = CompletableDeferred<Unit>()
            vm.logOut { logout.complete(Unit) }
            logout.await()
            assertEquals(VehicleState(), vm.vehicleState.value)
            api.rows = emptyList()
            api.userId = 21L
            val signedIn = CompletableDeferred<UserProfile?>()
            vm.loginUser("next@example.test", "fixture") { signedIn.complete(it) }
            assertEquals("next@example.test", signedIn.await()?.email)
            release.complete(Unit)
            started.await().join()
            vm.vehicleState.first { !it.busy }
            assertFalse(late.isCompleted)
            assertFalse(vm.vehicleState.value.creating)
            assertNull(vm.vehicleState.value.selected)
            assertTrue(db.vehicleDao().getAll("next@example.test").first().isEmpty())
            assertEquals(1, db.vehicleDao().getAll("driver@example.test").first().size)
        }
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

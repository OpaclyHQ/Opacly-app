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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class BookingWalletVehicleNotificationTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun testScenario(
        maintenanceMode: Boolean = false,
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
                    val vm = ParkingViewModel(app, db, api, tokens, chatImpl)
                    try {
                        withTimeout(15_000) {
                            val signedIn = CompletableDeferred<UserProfile?>()
                            vm.loginUser("driver@example.test", "Pass123!") { signedIn.complete(it) }
                            assertNotNull(signedIn.await())
                            vm.featureFlags.first { flags ->
                                flags.any { it.name == "maintenance_mode" && it.value == maintenanceMode }
                            }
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

    @Test
    fun bookingBlockedUnderMaintenanceModeAndZeroSlots() = testScenario(maintenanceMode = true) { vm, db ->
        val repo = ParkingRepository(db, "driver@example.test")
        repo.addListing(ParkingListing("lot-1", "Lot 1", "Connaught Place", 28.63, 77.21, 50.0, 5, 5))

        val errorMsg = CompletableDeferred<String>()
        vm.reserveSlot("lot-1", "DL01AB1234", "Now", "+2 hrs", 100.0, onError = { errorMsg.complete(it) }) {
            error("Reservation must not succeed during maintenance mode")
        }
        assertTrue(errorMsg.await().contains("maintenance", ignoreCase = true))
    }

    @Test
    fun notificationsHideEntryOtpAndTrackUnreadReadState() = testScenario { vm, db ->
        val repo = ParkingRepository(db, "driver@example.test")
        repo.addListing(ParkingListing("lot-2", "CP Lot", "Central Delhi", 28.63, 77.21, 50.0, 5, 5))

        // Adding the fixture lot also generates an unread notification.
        val setupAlert = vm.notifications.first { it.size == 1 }.single()
        vm.markNotificationRead(setupAlert.id)
        vm.notifications.first { it.singleOrNull()?.isRead == true }
        vm.unreadNotificationCount.first { it == 0 }

        val bookingId = CompletableDeferred<Long>()
        vm.reserveSlot("lot-2", "DL01AB1234", "Now", "+1 hr", 50.0) { bookingId.complete(it) }
        val id = bookingId.await()

        val booking = requireNotNull(db.bookingDao().getById(id, "driver@example.test"))
        val notifications = vm.notifications.first { it.size == 2 }
        assertTrue(notifications.none { it.message.contains(booking.entryOtp) })
        val bookingAlert = notifications.single { !it.isRead }
        assertTrue(bookingAlert.id != setupAlert.id)
        vm.unreadNotificationCount.first { it == 1 }
        assertEquals(1, vm.unreadNotificationCount.value)

        vm.markNotificationRead(bookingAlert.id)
        vm.unreadNotificationCount.first { it == 0 }
        assertTrue(vm.notifications.value.all { it.isRead })
    }

    @Test
    fun vehicleValidationRejectsInvalidDuplicateAndInUseDeletion() = testScenario { vm, db ->
        val repo = ParkingRepository(db, "driver@example.test")
        repo.addListing(ParkingListing("lot-3", "Metro Lot", "Sector 18", 28.57, 77.32, 40.0, 2, 2))

        assertFalse(vm.addVehicle("AB", "Car"))
        assertTrue(vm.addVehicle(" dl01ab1234 ", "Car"))
        vm.vehicles.first { list -> list.any { it.licensePlate == "DL01AB1234" } }
        assertFalse(vm.addVehicle("DL01AB1234", "SUV"))

        val bookingId = CompletableDeferred<Long>()
        vm.reserveSlot("lot-3", "DL01AB1234", "Now", "+1 hr", 40.0) { bookingId.complete(it) }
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

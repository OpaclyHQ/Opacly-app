package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.BookingAction
import io.opacly.app.data.BookingFailure
import io.opacly.app.data.BookingSync
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.RegisteredVehicle
import io.opacly.app.data.Vehicle
import io.opacly.app.data.WalletSync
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
class LogoutIsolationTest {
    private val accountA = "admin@example.test"
    private val accountB = "driver@example.test"
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val session get() = app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE)
    private val databaseName = "logout-test.db"
    private lateinit var database: AppDatabase
    private lateinit var model: ParkingViewModel
    private val chatStarted = CompletableDeferred<Job>()
    private val releaseReply = CompletableDeferred<Unit>()

    private val tokens = object : SessionTokens {
        private var value: String? = null
        override fun get() = value
        override fun save(token: String) { value = token }
        override fun clear() { value = null }
    }

    private val api = object : OpaclyApi {
        override suspend fun login(email: String, password: String): Response<TokenResponse> {
            val role = if (email == accountA) "ADMIN" else "DRIVER"
            return Response.success(TokenResponse("session-$email", "bearer", email, email, role))
        }

        override suspend fun getFeatureFlags() =
            Response.success(listOf(FeatureFlag("flag-${tokens.get()}", true), FeatureFlag("copilot_enabled", true)))

        override suspend fun getUsers() =
            Response.success(listOf(AdminUserItem(accountA, "Private directory", "ADMIN")))

        override suspend fun register(request: RegisterRequest): Nothing = error("Unexpected registration")
        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest): Nothing =
            error("Unexpected flag change")
        override suspend fun deleteUser(email: String): Nothing = error("Unexpected deletion")
    }

    private fun start() {
        database = AppDatabase.open(app, databaseName)
        model = ParkingViewModel(app, database, { api }, tokens, verifySession = {
            assertEquals("session-$accountB", tokens.get())
            verifiedCustomer(accountB)
        }) { _, _, _ ->
            chatStarted.complete(currentCoroutineContext().job)
            // Simulate a service that completes even after its caller has been cancelled.
            withContext(NonCancellable) { releaseReply.await() }
            "Private late reply"
        }
    }

    private suspend fun stop() {
        releaseReply.complete(Unit)
        model.viewModelScope.coroutineContext.job.cancelAndJoin()
        database.close()
    }

    private fun scenario(test: suspend () -> Unit) {
        // Room uses real IO threads. Serialize VM work without sleeps or virtual-time races.
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    app.deleteDatabase(databaseName)
                    start()
                    try {
                        withTimeout(20_000) { test() }
                    } finally {
                        stop()
                        app.deleteDatabase(databaseName)
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private suspend fun login(email: String) {
        val result = CompletableDeferred<UserProfile?>()
        model.loginUser(email, "fixture") { result.complete(it) }
        assertEquals(email, result.await()?.email)
        model.userProfile.first { it?.email == email }
        model.featureFlags.first { flags -> flags.any { it.name == "flag-session-$email" } }
    }

    private fun assertPrivateStateCleared() {
        assertTrue(model.parkingListings.value.none { it.id == "7" || it.id == "lot" })
        assertTrue(model.bookings.value.isEmpty())
        assertTrue(model.vehicles.value.isEmpty())
        assertTrue(model.walletTransactions.value.isEmpty())
        assertNull(model.wallet.value)
        assertNull(model.upiCheckout.value)
        assertNull(model.walletError.value)
        assertTrue(model.notifications.value.isEmpty())
        assertTrue(model.adminUsersList.value.isEmpty())
        assertTrue(model.featureFlags.value.none { it.name.contains(accountA) })
        assertTrue(model.chatMessages.value.none { it.isUser || it.text.contains("Private") })
        assertFalse(model.isChatLoading.value)
    }

    @Test
    fun logoutIsolatesPrivateRowsAndRestartRestoresOnlyTheCurrentAccount() = scenario {
        login(accountA)
        model.adminUsersList.first { it.isNotEmpty() }
        val first = ParkingRepository(database, accountA)
        first.addVehicle(Vehicle("TEST01", "Car"))
        val listing = ParkingListing("7", "Private", "Address", 1.0, 1.0, 20.0, 2, 2)
        first.addListing(listing)
        database.parkingDao().insertAll(listOf(listing.copy(id = "shared", name = "Public", isPublic = true)))
        val server = FixtureBookingApi(capacity = 2)
        WalletSync(first, server).refresh()
        val selected = RegisteredVehicle("first-car", 17L, first.vehicles.first().single())
        val id = BookingSync(first, server).create("7", selected, 1, 20.0, true)
        val booking = model.bookings.first { it.isNotEmpty() }.single()
        assertEquals(id, booking.id)
        model.wallet.first {
            it != null && it.accountId == accountA && it.availableMinor == 98_000L && it.heldMinor == 2_000L
        }
        model.vehicles.first { it.isNotEmpty() }
        model.walletTransactions.first { it.isNotEmpty() }
        model.notifications.first { it.isNotEmpty() }
        assertTrue(session.all.values.any { it == accountA })

        val loggedOut = CompletableDeferred<Unit>()
        model.logOut { loggedOut.complete(Unit) }
        loggedOut.await()
        assertNull(tokens.get())
        assertTrue(session.all.isEmpty())
        assertNull(model.userProfile.value)
        assertPrivateStateCleared()

        login(accountB)
        assertPrivateStateCleared()
        val second = ParkingRepository(database, accountB)
        assertEquals("shared", second.parkingListings.first().single().id)
        assertTrue(second.bookings.first().isEmpty())
        assertTrue(second.vehicles.first().isEmpty())
        assertTrue(second.walletTransactions.first().isEmpty())
        assertNull(database.walletDao().account(accountB))
        assertEquals(98_000L, database.walletDao().account(accountA)?.availableMinor)
        assertTrue(second.notifications.first().isEmpty())
        val denied = runCatching {
            BookingSync(second, server).transition(booking.id, BookingAction.ENTRY, "0123")
        }.exceptionOrNull()
        assertTrue(denied is BookingFailure)
        second.addVehicle(Vehicle("TEST01", "Bike"))
        assertEquals("Car", first.vehicles.first().single().type)
        assertEquals("Bike", model.vehicles.first { it.isNotEmpty() }.single().type)

        stop()
        start()
        assertEquals(accountB, model.userProfile.first { it != null }?.email)
        assertEquals("Bike", model.vehicles.first { it.isNotEmpty() }.single().type)
        assertEquals("shared", model.parkingListings.first { it.isNotEmpty() }.single().id)
        assertTrue(model.bookings.value.isEmpty())
        assertTrue(model.walletTransactions.value.isEmpty())
        assertNull(model.wallet.value)
        assertTrue(model.notifications.value.isEmpty())
        assertTrue(model.adminUsersList.value.isEmpty())
        assertTrue(model.featureFlags.value.none { it.name.contains(accountA) })
    }

    @Test
    fun restartRejectsATokenThatDoesNotMatchTheSavedOwner() = scenario {
        login(accountA)
        stop()
        tokens.save("session-$accountB")
        start()
        model.featureFlags.first { flags -> flags.any { it.name == "flag-null" } }
        assertNull(tokens.get())
        assertTrue(session.all.isEmpty())
        assertNull(model.userProfile.value)
        assertPrivateStateCleared()
    }

    @Test
    fun directAccountSwitchCancelsChatAndDiscardsALateReply() = scenario {
        login(accountA)
        model.adminUsersList.first { it.isNotEmpty() }
        model.askGemini("Private question")
        val request = chatStarted.await()
        assertTrue(model.isChatLoading.value)
        assertTrue(model.chatMessages.value.any { it.isUser })

        login(accountB)
        assertTrue(request.isCancelled)
        assertFalse(session.all.values.any { it == accountA })
        assertPrivateStateCleared()
        releaseReply.complete(Unit)
        request.join()
        assertPrivateStateCleared()
        assertEquals(accountB, model.userProfile.value?.email)
    }
}

package io.opacly.app

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.network.DeviceConnection
import io.opacly.app.ui.AppNavigation
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionStatus
import io.opacly.app.ui.theme.OpaclyAppTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w440dp-h960dp")
class PortalWireTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val http = PortalHttpFixture()
    private lateinit var db: AppDatabase
    private lateinit var model: ParkingViewModel
    private val account = "portal@example.test"
    private val repo get() = ParkingRepository(db, account)

    private companion object {
        const val TOKEN = "POST /api/v1/auth/token"
        const val ME = "GET /api/v1/auth/me"
        const val FLAGS = "GET /api/v1/feature-flags"
        const val TOGGLE = "PUT /api/v1/feature-flags/maintenance_mode"
        const val USERS = "GET /api/v1/admin/users"
        const val DELETE = "DELETE /api/v1/admin/users/driver@example.test"
        const val BOOKINGS = "GET /api/v1/bookings"
        const val WALLET = "GET /api/v1/wallets/me"
        const val SPOTS = "GET /api/v1/spots"
        const val DETAIL = "GET /api/v1/spots/7"
        const val EDIT = "PUT /api/v1/spots/7"
        const val LOT = """{"id":7,"name":"Central","base_price":20.0,"total_capacity":4,"is_available":true,"available_slots":3,"latitude":28.63,"longitude":77.21,"owner_id":17}"""
        const val RESERVED = """{"success":true,"data":[{"id":41,"user_id":17,"spot_id":7,
            "start_time":"2026-08-10T08:00:00Z","end_time":"2026-08-10T09:00:00Z",
            "total_amount":20.0,"payment_status":"paid","booking_status":"reserved",
            "vehicle_number":"CAR1","payment_mode":"direct","available_slots":3,"version":1}]}"""
        const val STATEMENT = """{"success":true,"data":{"id":12,"user_id":17,"balance":980.0,
            "currency":"INR","version":2,"held_balance_minor":2000,"updated_at":"2026-08-10T08:00:00Z",
            "transactions":[{"id":100,"wallet_id":12,"transaction_type":"DEBIT","status":"SUCCESS",
            "amount":20.0,"timestamp":"2026-08-10T08:00:00Z","reference_id":"BOOKING_41",
            "kind":"ESCROW_HOLD","booking_id":41,"idempotency_key":"hold-41"}]}}"""
    }

    private fun await(condition: () -> Boolean) {
        // Drain main until the observable state changes. The timeout only bounds failures.
        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
    }

    private fun start(role: String, bookings: Boolean = false, wallet: Boolean = false) {
        app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        http.respond(TOKEN, """{"success":true,"data":{"access_token":"fixture-session","token_type":"bearer"}}""")
        http.respond(ME, """{"success":true,"data":{"id":17,"email":"$account","full_name":"Test","is_active":true,"role":"$role"}}""")
        http.respond(FLAGS, """[{"name":"maintenance_mode","value":false}]""")
        model = ParkingViewModel(
            app, db, { http.auth }, http,
            platformApiFactory = { http.platform },
            bookingApiFactory = if (bookings) ({ http.bookings }) else null,
            walletApiFactory = if (wallet) ({ http.wallet }) else null,
            facilityApiFactory = if (role == "vendor") ({ http.facilities }) else null,
            connectivity = flowOf(DeviceConnection.ONLINE),
            nowMillis = { 1_786_348_800_000L }
        )
        await { model.sessionStatus.value == SessionStatus.SignedOut && model.featureFlags.value.isNotEmpty() }
        compose.setContent { OpaclyAppTheme(darkTheme = false) { AppNavigation(model) } }
    }

    private fun submit() {
        compose.onNodeWithTag("email_input").performScrollTo().performTextReplacement(account)
        compose.onNodeWithTag("password_input").performScrollTo().performTextReplacement("Fixture01!")
        compose.onNodeWithTag("login_button").performScrollTo().performClick()
        await { !model.isAuthLoading.value && http.calls(TOKEN).isNotEmpty() }
    }

    private fun signIn(portal: String) {
        submit()
        assertTrue("Expected $portal, got ${model.sessionStatus.value}", model.canAccessPortal(portal))
        assertNull(http.calls(TOKEN).single().header("Authorization"))
        assertEquals("Bearer fixture-session", http.calls(ME).first().header("Authorization"))
        assertEquals(portal, runBlocking { repo.getProfile()?.role })
        assertNull(runBlocking { ParkingRepository(db, "other@example.test").getProfile() })
    }

    @After fun close() {
        try {
            if (::model.isInitialized) {
                val job = model.viewModelScope.coroutineContext.job
                job.cancel()
                await { job.isCompleted }
            }
        } finally {
            if (::db.isInitialized) db.close()
            http.close()
        }
    }

    private fun Request.json() = Buffer().also { requireNotNull(body).writeTo(it) }.readUtf8()

    @Test fun rejectedIdentityCannotOpenAPortalOrLeaveRoomOrSessionData() {
        start("admin")
        http.respond(ME, """{"detail":"private diagnostic"}""", 403)
        submit()
        compose.onNodeWithTag("auth_error_text").assertExists()
        compose.onNodeWithText("FACILITIES").assertDoesNotExist()
        assertFalse(model.authError.value.orEmpty().contains("private diagnostic"))
        assertEquals(SessionStatus.SignedOut, model.sessionStatus.value)
        assertNull(http.get())
        assertNull(runBlocking { repo.getProfile() })
        assertTrue(http.calls(USERS).isEmpty())
    }

    @Test fun driverRefreshRejectsBrokenSnapshotsAndReconcilesTheSameRoomBookingOnRetry() {
        http.respond(BOOKINGS, RESERVED)
        http.respond(DETAIL, """{"success":true,"data":$LOT}""")
        start("customer", bookings = true)
        signIn("DRIVER")
        await { !model.bookingsRefreshing.value }
        compose.onNodeWithTag("tab_bookings").performClick()
        await { http.calls(BOOKINGS).size >= 2 && !model.bookingsRefreshing.value }
        val row = runBlocking { repo.bookings.first().single() }
        assertEquals(41L, row.serverId)
        assertEquals("PENDING", row.status)
        compose.onNodeWithTag("booking_card_${row.id}").assertExists()

        fun refresh() {
            val count = http.calls(BOOKINGS).size
            compose.onNodeWithTag("refresh_bookings").performClick()
            await { http.calls(BOOKINGS).size > count && !model.bookingsRefreshing.value }
            assertEquals(count + 1, http.calls(BOOKINGS).size)
        }

        for (bad in listOf("", "{", """{"success":true,"data":[{}]}""")) {
            http.respond(BOOKINGS, bad)
            refresh()
            assertFalse(model.bookingSyncError.value.isNullOrBlank())
            compose.onNodeWithText("Showing saved bookings.").assertExists()
            assertEquals(listOf(row), runBlocking { repo.bookings.first() })
        }
        http.respond(BOOKINGS, RESERVED.replace("reserved", "active").replace("\"version\":1", "\"version\":2"))
        refresh()
        await { model.bookings.value.singleOrNull()?.status == "ACTIVE" }
        assertNull(model.bookingSyncError.value)
        val updated = runBlocking { repo.bookings.first().single() }
        assertEquals(row.id, updated.id)
        assertEquals("ACTIVE", updated.status)
        compose.onNodeWithText("Scan Exit QR").assertExists()
        assertTrue(http.calls(BOOKINGS).all { it.headers("Authorization") == listOf("Bearer fixture-session") })
    }

    @Test fun driverWalletRetainsExactlyOneConfirmedHoldAfterTimeoutAndReplay() {
        http.respond(WALLET, STATEMENT)
        start("customer", wallet = true)
        signIn("DRIVER")
        compose.onNodeWithTag("tab_wallet").performClick()
        compose.onNodeWithTag("tab_wallet").assertIsSelected()
        await { !model.walletRefreshing.value && model.wallet.value != null }
        val balance = runBlocking { db.walletDao().account(account) }
        val entries = runBlocking { db.walletDao().entries(account) }
        assertEquals(98_000L, requireNotNull(balance).availableMinor)
        assertEquals(2_000L, balance.heldMinor)
        assertEquals("ESCROW_HOLD", entries.single().type)

        http.disconnect(WALLET, SocketTimeoutException("sensitive timeout"))
        compose.runOnIdle { model.refreshRemoteWalletBalance() }
        await { !model.walletRefreshing.value && model.walletError.value != null }
        assertFalse(model.walletError.value.orEmpty().contains("sensitive timeout"))
        assertEquals(balance, runBlocking { db.walletDao().account(account) })
        assertEquals(entries, runBlocking { db.walletDao().entries(account) })

        http.respond(WALLET, STATEMENT)
        compose.runOnIdle { model.refreshRemoteWalletBalance() }
        await { !model.walletRefreshing.value && model.walletError.value == null }
        assertEquals(entries, runBlocking { db.walletDao().entries(account) })
        assertTrue(runBlocking { db.walletDao().entries("other@example.test").isEmpty() })
        assertTrue(http.calls(WALLET).all { it.header("Authorization") == "Bearer fixture-session" })
    }

    @Test fun ownerSeesOnlyOwnedRowsAndAnEtagConflictCannotOverwriteRoom() {
        val foreign = LOT.replace("\"id\":7", "\"id\":8").replace("\"owner_id\":17", "\"owner_id\":19")
        http.respond(SPOTS, """{"success":true,"data":[$LOT,$foreign]}""")
        http.respond(DETAIL, """{"success":true,"data":$LOT}""", etag = "\"v1\"")
        start("vendor")
        signIn("OWNER")
        compose.onNodeWithContentDescription("Add Parking Lot").assertExists()
        await { model.parkingListings.value.isNotEmpty() && !model.facilities.value.loading }
        fun current() = runBlocking { repo.facilityCatalog("OWNER").first().single() }
        val original = current()
        assertEquals(7L, original.serverId)
        assertEquals(20.0, original.basePrice, 0.0)
        assertTrue(http.calls(SPOTS).all { it.header("Authorization") == null })

        fun changeRate(): Boolean {
            val result = CompletableDeferred<Boolean>()
            compose.runOnIdle { model.setHourlyRate("7", 31.0) { ok, _ -> result.complete(ok) } }
            await { result.isCompleted }
            return runBlocking { result.await() }
        }
        http.respond(EDIT, """{"detail":"conflict"}""", 409)
        assertFalse(changeRate())
        assertEquals(original.basePrice, current().basePrice, 0.0)
        assertTrue(model.facilities.value.pending.isEmpty())
        val updated = LOT.replace("20.0", "31.0")
        http.respond(EDIT, """{"success":true,"data":$updated}""", etag = "\"v2\"")
        assertTrue(changeRate())
        await { model.parkingListings.value.singleOrNull()?.ratePerHour == 31.0 }
        assertEquals(31.0, current().basePrice, 0.0)
        assertEquals("\"v2\"", current().version)
        assertEquals(2, http.calls(EDIT).size)
        http.calls(EDIT).forEach {
            assertEquals("Bearer fixture-session", it.header("Authorization"))
            assertEquals("\"v1\"", it.header("If-Match"))
            assertTrue(it.json().contains("\"base_price\":31.0"))
        }
    }

    private fun admin() {
        http.respond(USERS, """[{"email":"driver@example.test","name":"Driver","role":"DRIVER"}]""")
        start("admin")
        signIn("ADMIN")
        compose.onNodeWithText("FACILITIES").assertExists()
        await {
            model.adminUsersList.value.isNotEmpty() && model.featureFlags.value.isNotEmpty() &&
                !model.adminState.value.loadingFlags && !model.adminState.value.loadingUsers
        }
    }

    private fun toggle(): Boolean {
        val result = CompletableDeferred<Boolean>()
        compose.runOnIdle { model.updateFeatureFlag("maintenance_mode", true) { result.complete(it) } }
        await { result.isCompleted }
        return runBlocking { result.await() }
    }

    private fun delete(): Boolean {
        val result = CompletableDeferred<Boolean>()
        compose.runOnIdle { model.deleteAdminUser("driver@example.test") { ok, _ -> result.complete(ok) } }
        await { result.isCompleted }
        return runBlocking { result.await() }
    }

    @Test fun adminMutationsRequireAuthenticatedMatchingAcknowledgements() {
        admin()
        val original = model.featureFlags.value
        for (payload in listOf("", "{", """{"name":"other","value":true}""")) {
            http.respond(TOGGLE, payload)
            assertFalse(toggle())
            assertEquals(original, model.featureFlags.value)
            assertTrue(model.adminState.value.pendingFlags.isEmpty())
        }
        http.respond(TOGGLE, """{"name":"maintenance_mode","value":true}""")
        assertTrue(toggle())
        assertTrue(model.featureFlags.value.single().value)
        http.respond(DELETE, code = 204)
        assertTrue(delete())
        assertTrue(model.adminUsersList.value.isEmpty())
        assertNull(http.calls(DELETE).single().body)
        assertEquals(4, http.calls(TOGGLE).size)
        http.calls(TOGGLE).forEach { assertEquals("""{"value":true}""", it.json()) }
        assertTrue(http.calls(FLAGS).all { it.header("Authorization") == null })
        for (route in listOf(TOGGLE, DELETE, USERS)) {
            http.calls(route).forEach { assertEquals(listOf("Bearer fixture-session"), it.headers("Authorization")) }
        }
    }

    @Test fun adminDenialsAndTransportFailuresPreserveBothConfirmedCollections() {
        admin()
        val flags = model.featureFlags.value
        val users = model.adminUsersList.value
        fun rejected() {
            assertFalse(toggle())
            assertFalse(delete())
            val state = model.adminState.value
            assertEquals(flags, model.featureFlags.value)
            assertEquals(users, model.adminUsersList.value)
            assertTrue(state.pendingFlags.isEmpty() && state.pendingUsers.isEmpty())
            for (message in listOf(state.userError, state.flagError)) {
                assertFalse(message.isNullOrBlank())
                assertFalse(message.orEmpty().contains("private diagnostic"))
            }
        }
        for (status in listOf(401, 403, 404, 409, 429, 500)) {
            for (route in listOf(TOGGLE, DELETE)) http.respond(route, """{"detail":"private diagnostic"}""", status)
            rejected()
        }
        for (route in listOf(TOGGLE, DELETE)) http.disconnect(route, IOException("private diagnostic"))
        rejected()
        assertEquals(7, http.calls(DELETE).size)
        assertEquals(7, http.calls(TOGGLE).size)
        assertEquals("ADMIN", runBlocking { repo.getProfile()?.role })
    }
}

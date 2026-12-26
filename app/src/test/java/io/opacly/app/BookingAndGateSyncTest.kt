package io.opacly.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.BookingAction
import io.opacly.app.data.BookingFailure
import io.opacly.app.data.BookingSync
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.RegisteredVehicle
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.Vehicle
import io.opacly.app.data.WalletSync
import io.opacly.app.data.network.BookingActionResponse
import io.opacly.app.data.network.BookingApi
import io.opacly.app.data.network.BookingDto
import io.opacly.app.data.network.BookingSpotResponse
import io.opacly.app.data.network.BookingsResponse
import io.opacly.app.data.network.CancelBookingRequest
import io.opacly.app.data.network.CreateBookingRequest
import io.opacly.app.data.network.GateVerifyRequest
import io.opacly.app.data.network.WalletApi
import io.opacly.app.data.network.WalletResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BookingAndGateSyncTest {
    private val email = "driver@example.test"
    private val server = FixtureBookingApi(capacity = 4)
    private lateinit var db: AppDatabase
    private lateinit var repo: ParkingRepository
    private var now = 1_704_067_200_000L // 2024-01-01 00:00 UTC

    private fun scenario(test: suspend () -> Unit) {
        runBlocking(Dispatchers.IO) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
            try {
                repo = ParkingRepository(db, email)
                repo.saveProfile(UserProfile(email, "Driver", "DRIVER", 1000.0))
                repo.addVehicle(Vehicle("CAR1", "Car"))
                val lot = ParkingListing("7", "Lot", "Road", 1.0, 1.0, 20.0, 4, 4, accountId = email)
                db.parkingDao().insertAll(listOf(lot))
                test()
            } finally {
                db.close()
            }
        }
    }

    private fun client(api: BookingApi = server) = BookingSync(repo, api) { now }

    private fun registered(plate: String) = RegisteredVehicle("id-$plate", 17L, Vehicle(plate, "Car", email))

    private suspend fun BookingSync.reserve(escrow: Boolean = false) =
        create("7", registered("CAR1"), 1, 20.0, escrow)

    // An unresolved request may leave replay metadata, but no confirmed table may change.
    private suspend fun snapshot() = listOf(
        repo.getProfile(), repo.bookings.first(), repo.parkingListings.first(),
        repo.walletTransactions.first(), repo.notifications.first()
    )

    private suspend fun rejected(action: suspend () -> Unit): Throwable {
        val before = snapshot()
        val error = runCatching { action() }.exceptionOrNull() ?: error("Unexpected success")
        assertTrue(error.toString(), error is BookingFailure || error is IOException)
        assertEquals(before, snapshot())
        return error
    }

    @Test
    fun concurrentRefreshCannotRestoreAStaleBalanceOrFundASecondSpend() = scenario {
        val finalSlot = FixtureBookingApi(capacity = 4, balanceBeforeBooking = 20.0)
        finalSlot.statement = finalSlot.statement.copy(balance = 20.0)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val delayed = object : WalletApi by finalSlot {
            override suspend fun getWallet(): Response<WalletResponse> {
                val result = finalSlot.getWallet()
                started.complete(Unit)
                release.await()
                return result
            }
        }
        coroutineScope {
            val refresh = async { WalletSync(repo, delayed).refresh() }
            started.await()
            val book = async(start = CoroutineStart.UNDISPATCHED) { client(finalSlot).reserve() }
            assertFalse(book.isCompleted)
            release.complete(Unit)
            refresh.await()
            book.await()
        }
        repo.addVehicle(Vehicle("CAR2", "Car"))
        rejected { client(finalSlot).create("7", registered("CAR2"), 1, 20.0, false) }
        assertEquals(0L, db.walletDao().account(email)?.availableMinor)
        assertEquals(1, db.walletDao().entries(email).size)
        assertEquals(1, repo.bookings.first().size)
    }

    @Test
    fun mismatchedEmbeddedWalletOperationRollsBackTheEntireBooking() = scenario {
        val api = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                val created = requireNotNull(server.createBooking(key, request).body())
                val wrong = server.statement.transactions.single().copy(booking_id = 99, reference_id = "BOOKING_99")
                return Response.success(created.copy(wallet = server.statement.copy(transactions = listOf(wrong))))
            }
        }
        rejected { client(api).reserve() }
        assertNull(db.walletDao().account(email))
    }

    @Test
    fun bookingStatusAndLegacyBalanceAloneCannotCreateWalletReceipts() = scenario {
        val withoutStatement = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                val reply = requireNotNull(server.createBooking(key, request).body())
                return Response.success(reply.copy(wallet = null, wallet_balance = 12.0))
            }
        }
        client(withoutStatement).reserve()
        assertTrue(repo.walletTransactions.first().isEmpty())
        assertNull(db.walletDao().account(email))
        assertEquals(1000.0, requireNotNull(repo.getProfile()).walletBalance, 0.0)
        WalletSync(repo, server).refresh()
        assertEquals(98000L, db.walletDao().account(email)?.availableMinor)
        assertEquals(41L, db.walletDao().entries(email).single().bookingId)
    }

    @Test
    fun acceptedBookingUsesServerIdentityUtcTimesAndAbsoluteTotals() = scenario {
        val api = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                val confirmed = requireNotNull(server.createBooking(key, request).body())
                return Response.success(confirmed.copy(
                    available_slots = 1, wallet_balance = 916.25, wallet = server.statement.copy(balance = 916.25)
                ))
            }
        }
        val localId = client(api).reserve()
        val row = repo.bookings.first().single()
        assertEquals(localId, row.id)
        assertEquals(41L, row.serverId)
        assertEquals(17L, row.serverUserId)
        assertEquals(1L, row.serverVersion)
        assertEquals("PENDING", row.status)
        assertEquals("paid", row.paymentStatus)
        assertEquals("2024-01-01T00:00:00.000Z", row.fromTime)
        assertEquals("2024-01-01T01:00:00.000Z", row.toTime)
        assertEquals(20.0, row.amount, 0.0)
        assertEquals(1, repo.parkingListings.first().single().availableSlots)
        assertEquals(916.25, requireNotNull(repo.getProfile()).walletBalance, 0.0)
        assertEquals("DEBIT", repo.walletTransactions.first().single().type)
        assertTrue(row.entryOtp.isEmpty() && row.exitOtp.isEmpty())
        assertNull(db.bookingDao().attempt(email, "create"))
    }

    @Test
    fun unavailableStaleOrUnregisteredSelectionsNeverReachCreate() = scenario {
        var full = false
        var submissions = 0
        val api = object : BookingApi by server {
            override suspend fun getBookingSpot(id: Long): Response<BookingSpotResponse> {
                val spot = requireNotNull(server.getBookingSpot(id).body()?.data)
                val live = if (full) spot.copy(available_slots = 0) else spot.copy(dynamic_multiplier = 1.5)
                return Response.success(BookingSpotResponse(true, live))
            }
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                submissions++
                return server.createBooking(key, request)
            }
        }
        val sync = client(api)
        rejected { sync.create("8", registered("CAR1"), 1, 20.0, false) }
        rejected { sync.create("7", registered("UNKNOWN"), 1, 20.0, false) }
        rejected { sync.reserve() }
        full = true
        rejected { sync.reserve() }
        assertEquals(0, submissions)
        assertNull(db.bookingDao().attempt(email, "create"))
    }

    @Test
    fun retryAfterCommittedTimeoutReusesOriginalKeyAndWindowAcrossRestart() = scenario {
        val sent = mutableListOf<Pair<String, CreateBookingRequest>>()
        val api = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                sent.add(key to request)
                if (sent.size == 1) {
                    server.createBooking(key, request)
                    throw SocketTimeoutException()
                }
                return Response.success(requireNotNull(server.getBookings().body()?.data).single())
            }
        }
        assertTrue(rejected { client(api).reserve() } is SocketTimeoutException)
        assertEquals(sent.single().first, db.bookingDao().attempt(email, "create")?.requestKey)
        now += 600_000L
        val retry = client(api)
        rejected { retry.create("7", registered("CAR1"), 2, 40.0, false) }
        retry.reserve()
        assertEquals(2, sent.size)
        assertEquals(sent.first(), sent.last())
        rejected { retry.reserve() }
        retry.refresh()
        assertEquals(1, repo.bookings.first().size)
        assertEquals(1, repo.walletTransactions.first().size)
        assertEquals(1, repo.notifications.first().size)
        assertEquals(3, repo.parkingListings.first().single().availableSlots)
        assertNull(db.bookingDao().attempt(email, "create"))
    }

    @Test
    fun failedRoomWriteAfterServerCommitRollsBackEverythingAndKeepsTheSameIntent() = scenario {
        val before = snapshot()
        val sql = db.openHelper.writableDatabase
        val api = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                val existing = requireNotNull(server.getBookings().body()?.data).singleOrNull()
                if (existing == null) return server.createBooking(key, request)
                assertEquals(existing.idempotency_key, key)
                return Response.success(existing)
            }
        }
        val sync = client(api)
        for (write in listOf(
            "INSERT ON bookings", "UPDATE ON parking_listings", "UPDATE ON user_profile",
            "INSERT ON wallet_transactions", "INSERT ON notifications", "DELETE ON booking_attempts"
        )) {
            sql.execSQL("CREATE TRIGGER fail_sync AFTER $write BEGIN SELECT RAISE(ABORT, 'injected'); END")
            try {
                assertTrue(write, runCatching { sync.reserve() }.isFailure)
                assertEquals(write, before, snapshot())
                assertTrue(db.bookingDao().attempt(email, "create") != null)
            } finally {
                sql.execSQL("DROP TRIGGER fail_sync")
            }
        }
        sync.reserve()
        assertNull(db.bookingDao().attempt(email, "create"))
        assertEquals(41L, repo.bookings.first().single().serverId)
        assertEquals(1, repo.walletTransactions.first().size)
        assertEquals(1, repo.notifications.first().size)
    }

    @Test
    fun unconfirmedRegistrationCannotBeReplayedAgainstAReplacementWithTheSamePlate() = scenario {
        var calls = 0
        val api = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                calls++
                assertEquals("id-CAR1", request.vehicle_id)
                val actual = requireNotNull(server.createBooking(key, request).body())
                return Response.success(actual.copy(vehicle_id = null))
            }
        }
        rejected { client(api).reserve() }
        val pending = requireNotNull(db.bookingDao().attempt(email, "create"))
        val replacement = registered("CAR1").copy(id = "new-car")
        rejected { client(api).create("7", replacement, 1, 20.0, false) }
        assertEquals(1, calls)
        assertEquals(pending, db.bookingDao().attempt(email, "create"))
        assertTrue(repo.bookings.first().isEmpty())
        val actual = requireNotNull(server.getBookings().body()?.data).single()
        val wrong = object : BookingApi by server {
            override suspend fun getBookings() =
                Response.success(BookingsResponse(true, listOf(actual.copy(vehicle_id = replacement.id))))
        }
        rejected { client(wrong).refresh() }
        client().refresh()
        assertEquals("CAR1", repo.bookings.first().single().vehicleNo)
        assertNull(db.bookingDao().attempt(email, "create"))
    }

    @Test
    fun changedServerPriceCannotConfirmButRefreshRecoversTheActualCharge() = scenario {
        lateinit var charged: BookingDto
        val api = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
                charged = requireNotNull(server.createBooking(key, request).body()).copy(
                    total_amount = 21.0, wallet_balance = 979.0, idempotency_key = null,
                    wallet = server.statement.copy(
                        balance = 979.0, transactions = server.statement.transactions.map { it.copy(amount = 21.0) }
                    )
                )
                return Response.success(charged)
            }
            override suspend fun getBookings() = Response.success(BookingsResponse(true, listOf(charged)))
        }
        rejected { client(api).reserve() }
        client(api).refresh()
        assertNull(db.bookingDao().attempt(email, "create"))
        assertEquals(21.0, repo.bookings.first().single().amount, 0.0)
        assertEquals(979.0, requireNotNull(repo.getProfile()).walletBalance, 0.0)
    }

    @Test
    fun cancellationIsAppliedOnceAndClosesTheGate() = scenario {
        val sync = client()
        val localId = sync.reserve(escrow = true)
        sync.transition(localId, BookingAction.CANCEL)
        assertEquals("CANCELLED", repo.bookings.first().single().status)
        assertEquals(4, repo.parkingListings.first().single().availableSlots)
        assertEquals(1000.0, requireNotNull(repo.getProfile()).walletBalance, 0.0)
        assertEquals(1, repo.walletTransactions.first().count { it.type == "REFUND" && it.direction == "CREDIT" })
        val settled = snapshot()
        rejected { sync.transition(localId, BookingAction.CANCEL) }
        rejected { sync.transition(localId, BookingAction.ENTRY, "0123") }
        sync.refresh()
        assertEquals(settled, snapshot())
    }

    @Test
    fun cancellationWithoutARefundConfirmationDoesNotInventACredit() = scenario {
        val api = object : BookingApi by server {
            override suspend fun cancelBooking(id: Long, key: String, request: CancelBookingRequest): Response<BookingActionResponse> {
                val reserved = requireNotNull(server.getBookings().body()?.data).single()
                val cancelled = reserved.copy(
                    booking_status = "cancelled", version = 2L, wallet_balance = null,
                    available_slots = null, idempotency_key = null, wallet = null
                )
                return Response.success(BookingActionResponse(true, cancelled))
            }
        }
        val sync = client(api)
        val id = sync.reserve()
        val ledger = repo.walletTransactions.first()
        sync.transition(id, BookingAction.CANCEL)
        assertEquals("CANCELLED", repo.bookings.first().single().status)
        assertEquals(980.0, requireNotNull(repo.getProfile()).walletBalance, 0.0)
        assertEquals(ledger, repo.walletTransactions.first())
    }

    @Test
    fun entryAndExitRequireOrderedExternalProofAndCannotSettleTwice() = scenario {
        val sync = client()
        val localId = sync.reserve(escrow = true)
        rejected { sync.transition(localId, BookingAction.EXIT, "0456") }
        rejected { sync.transition(localId, BookingAction.ENTRY, "") }
        sync.transition(localId, BookingAction.ENTRY, "0123")
        assertEquals("ACTIVE", repo.bookings.first().single().status)
        rejected { sync.transition(localId, BookingAction.ENTRY, "0123") }
        rejected { sync.transition(localId, BookingAction.CANCEL) }
        val sentKeys = mutableListOf<String>()
        val timedOut = object : BookingApi by server {
            override suspend fun checkoutBooking(id: Long, key: String, request: GateVerifyRequest): Response<BookingActionResponse> {
                sentKeys.add(key)
                if (sentKeys.size == 1) {
                    server.checkoutBooking(id, key, request)
                    throw SocketTimeoutException()
                }
                val result = requireNotNull(server.getBookings().body()?.data).single()
                return Response.success(BookingActionResponse(true, result))
            }
        }
        assertTrue(rejected { client(timedOut).transition(localId, BookingAction.EXIT, "0456") } is SocketTimeoutException)
        client(timedOut).transition(localId, BookingAction.EXIT, "0456")
        assertEquals(2, sentKeys.size)
        assertEquals(sentKeys.first(), sentKeys.last())
        assertEquals("COMPLETED", repo.bookings.first().single().status)
        assertEquals(4, repo.parkingListings.first().single().availableSlots)
        assertEquals(1, repo.walletTransactions.first().count { it.type == "ESCROW_RELEASE" })
        rejected { sync.transition(localId, BookingAction.EXIT, "0456") }
        val row = repo.bookings.first().single()
        assertTrue(row.entryOtp.isEmpty() && row.exitOtp.isEmpty())
        assertFalse(repo.notifications.first().any { "0123" in it.message || "0456" in it.message })
    }

    @Test
    fun offlineAndRejectedRequestsLeaveAllConfirmedTablesUntouched() = scenario {
        var code = 0
        fun <T> failure(): Response<T> {
            if (code == 0) throw IOException("offline")
            return Response.error(code, "private response".toResponseBody())
        }
        val rejectedApi = object : BookingApi by server {
            override suspend fun createBooking(key: String, request: CreateBookingRequest) = failure<BookingDto>()
            override suspend fun cancelBooking(id: Long, key: String, request: CancelBookingRequest) =
                failure<BookingActionResponse>()
            override suspend fun checkInBooking(id: Long, key: String, request: GateVerifyRequest) =
                failure<BookingActionResponse>()
            override suspend fun checkoutBooking(id: Long, key: String, request: GateVerifyRequest) =
                failure<BookingActionResponse>()
        }
        val failing = client(rejectedApi)
        suspend fun rejectAll(action: suspend () -> Unit) {
            for (status in listOf(0, 401, 403, 404, 409, 410, 429, 500)) {
                code = status
                val error = rejected(action)
                assertFalse(error.message.orEmpty().contains("private response"))
                if (status == 410) assertTrue(error.message.orEmpty().contains("expired"))
            }
        }
        rejectAll { failing.reserve() }
        val id = client().reserve()
        rejectAll { failing.transition(id, BookingAction.CANCEL) }
        rejectAll { failing.transition(id, BookingAction.ENTRY, "1234") }
        client().transition(id, BookingAction.ENTRY, "0123")
        rejectAll { failing.transition(id, BookingAction.EXIT, "1234") }
    }

    @Test
    fun aSuccessfulHttpStatusCannotAuthorizeMismatchedGateData() = scenario {
        val id = client().reserve()
        val reserved = requireNotNull(server.getBookings().body()?.data).single()
        val active = reserved.copy(booking_status = "active", version = 2L)
        for (wrong in listOf(
            active.copy(id = 42L), active.copy(user_id = 18L), active.copy(spot_id = 9L),
            active.copy(booking_status = "completed"), active.copy(payment_status = "failed")
        )) {
            val api = object : BookingApi by server {
                override suspend fun checkInBooking(id: Long, key: String, request: GateVerifyRequest) =
                    Response.success(BookingActionResponse(true, wrong.copy(idempotency_key = key)))
            }
            rejected { client(api).transition(id, BookingAction.ENTRY, "0123") }
        }
    }

    @Test
    fun refreshedSnapshotsFollowRemoteTransitionsAndAreAtomicAndAccountScoped() = scenario {
        val id = client().reserve()
        val reserved = requireNotNull(server.getBookings().body()?.data).single()
        var rows = listOf(reserved.copy(booking_status = "active", version = 2L))
        val api = object : BookingApi by server {
            override suspend fun getBookings() = Response.success(BookingsResponse(true, rows))
        }
        val restored = BookingSync(ParkingRepository(db, email), api)
        restored.refresh()
        assertEquals(id, repo.bookings.first().single().id)
        assertEquals("ACTIVE", repo.bookings.first().single().status)
        val other = ParkingRepository(db, "other@example.test")
        assertTrue(other.bookings.first().isEmpty())
        assertTrue(other.walletTransactions.first().isEmpty())
        assertTrue(other.notifications.first().isEmpty())
        other.saveProfile(UserProfile("other@example.test", "Other", "DRIVER"))
        rows = listOf(reserved.copy(id = 82L, user_id = 18L, spot_id = 9L, vehicle_number = "CAR2", wallet = null))
        BookingSync(other, api).refresh()
        assertEquals(82L, other.bookings.first().single().serverId)
        assertEquals(41L, repo.bookings.first().single().serverId)
        val completed = reserved.copy(booking_status = "completed", version = 3L, available_slots = 4)
        rows = listOf(completed, reserved.copy(id = 99L, user_id = 18L))
        rejected { restored.refresh() }
        // The second row fails validation after the first row has tentatively released its slot.
        rows = listOf(completed, reserved.copy(id = 99L, total_amount = -1.0))
        rejected { restored.refresh() }
        rows = listOf(reserved)
        rejected { restored.refresh() }
        rows = emptyList()
        restored.refresh()
        assertTrue(repo.bookings.first().isEmpty())
        assertEquals(82L, other.bookings.first().single().serverId)
        rejected { restored.transition(id, BookingAction.EXIT, "0456") }
    }
}

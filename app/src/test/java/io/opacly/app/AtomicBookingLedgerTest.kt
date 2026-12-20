package io.opacly.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.Booking
import io.opacly.app.data.LedgerConfirmation
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AtomicBookingLedgerTest {
    private val email = "driver@example.test"
    private val price = 20.0
    private lateinit var db: AppDatabase
    private lateinit var repo: ParkingRepository

    private fun scenario(balance: Double? = 100.0, available: Int = 2, test: suspend () -> Unit) {
        runBlocking(Dispatchers.IO) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
            try {
                repo = ParkingRepository(db, email)
                if (balance != null) repo.saveProfile(UserProfile(email, "Driver", "DRIVER", balance))
                val lot = ParkingListing("lot", "Lot", "Address", 1.0, 1.0, price, 2, available, accountId = email)
                db.parkingDao().insertAll(listOf(lot))
                test()
            } finally {
                db.close()
            }
        }
    }

    private suspend fun book(amount: Double = price, escrow: Boolean = true, plate: String = "CAR1") =
        repo.createBooking("lot", plate, "09:00", "10:00", amount, escrow)

    private suspend fun reserve(escrow: Boolean = true): Booking {
        val id = book(escrow = escrow).getOrThrow()
        return repo.bookings.first().single { it.id == id }
    }

    private suspend fun snapshot() = listOf(
        repo.getProfile(), repo.parkingListings.first(), repo.bookings.first(),
        repo.walletTransactions.first(), repo.notifications.first()
    )

    private suspend fun assertRejected(attempt: suspend () -> Boolean) {
        val before = snapshot()
        assertFalse(attempt())
        assertEquals(before, snapshot())
    }

    private suspend fun assertState(
        balance: Double, slots: Int, status: String, notices: Int, vararg ledger: String
    ) {
        assertEquals(balance, requireNotNull(repo.getProfile()).walletBalance, 0.0)
        assertEquals(slots, repo.parkingListings.first().single().availableSlots)
        assertEquals(status, repo.bookings.first().single().status)
        // Confirmations and local rows can share a timestamp. Assert exact effects independently of ordering.
        val entries = repo.walletTransactions.first().sortedBy { it.type }
        assertEquals(ledger.sorted().map { it to price }, entries.map { it.type to it.amount })
        assertEquals(notices, repo.notifications.first().size)
    }

    private suspend fun race(first: suspend () -> Boolean, second: suspend () -> Boolean) = coroutineScope {
        val start = CompletableDeferred<Unit>()
        // Both contenders reach the barrier before either can call the repository.
        val attempts = listOf(first, second).map { attempt ->
            async(start = CoroutineStart.UNDISPATCHED) {
                start.await()
                attempt()
            }
        }
        start.complete(Unit)
        assertEquals(1, attempts.awaitAll().count { it })
    }

    @Test
    fun insufficientFundsLeaveAllTablesUnchanged() = scenario(balance = price - 1) {
        assertRejected { book().isSuccess }
    }

    @Test
    fun fullLotLeavesAllTablesUnchanged() = scenario(available = 0) {
        assertRejected { book().isSuccess }
    }

    @Test
    fun missingProfileCannotReserveOrReload() = scenario(balance = null) {
        assertRejected { book().isSuccess }
        assertRejected { repo.addWalletFunds(price).isSuccess }
    }

    @Test
    fun invalidAmountsCannotDebitOrCredit() = scenario {
        for (amount in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertRejected { book(amount).isSuccess }
            assertRejected { repo.addWalletFunds(amount).isSuccess }
        }
    }

    @Test
    fun onlyOneReservationGetsTheLastSlot() = scenario(available = 1) {
        race({ book().isSuccess }, { book(plate = "CAR2").isSuccess })
        assertState(80.0, 0, "PENDING", 1, "ESCROW_HOLD")
    }

    @Test
    fun onlyOneReservationSpendsTheRemainingBalance() = scenario(balance = price) {
        race({ book().isSuccess }, { book(plate = "CAR2").isSuccess })
        assertState(0.0, 1, "PENDING", 1, "ESCROW_HOLD")
    }

    @Test
    fun entryAndCancellationCannotBothWin() = scenario {
        val booking = reserve()
        race(
            { repo.verifyVehicleEntry(booking.id, booking.entryOtp) },
            { repo.cancelBooking(booking.id).isSuccess }
        )
        if (repo.bookings.first().single().status == "ACTIVE") {
            assertState(80.0, 1, "ACTIVE", 2, "ESCROW_HOLD")
        } else {
            assertState(100.0, 2, "CANCELLED", 2, "ESCROW_HOLD", "CREDIT")
        }
    }

    @Test
    fun escrowSettlesAndReleasesCapacityExactlyOnce() = scenario {
        val booking = reserve()
        assertState(80.0, 1, "PENDING", 1, "ESCROW_HOLD")
        assertRejected { repo.verifyVehicleExit(booking.id, booking.exitOtp) }
        assertRejected { repo.verifyVehicleEntry(booking.id, "wrong") }
        assertTrue(repo.verifyVehicleEntry(booking.id, booking.entryOtp))
        assertState(80.0, 1, "ACTIVE", 2, "ESCROW_HOLD")
        assertRejected { repo.cancelBooking(booking.id).isSuccess }
        assertRejected { repo.verifyVehicleExit(booking.id, "wrong") }
        val exit: suspend () -> Boolean = { repo.verifyVehicleExit(booking.id, booking.exitOtp) }
        race(exit, exit)
        assertState(80.0, 2, "COMPLETED", 3, "ESCROW_HOLD", "ESCROW_RELEASE")
        assertRejected(exit)
    }

    @Test
    fun cancellationRefundsAndReleasesCapacityExactlyOnce() = scenario {
        val booking = reserve(escrow = false)
        assertState(80.0, 1, "PENDING", 1, "DEBIT")
        val cancel: suspend () -> Boolean = { repo.cancelBooking(booking.id).isSuccess }
        race(cancel, cancel)
        assertState(100.0, 2, "CANCELLED", 2, "DEBIT", "CREDIT")
        assertRejected(cancel)
        assertRejected { repo.verifyVehicleEntry(booking.id, booking.entryOtp) }
    }

    @Test
    fun directPaymentExitsWithoutAnEscrowRelease() = scenario {
        val booking = reserve(escrow = false)
        assertTrue(repo.verifyVehicleEntry(booking.id, booking.entryOtp))
        assertRejected { repo.checkOut(booking.id, booking.exitOtp, LedgerConfirmation(1L, 100.0, 2)).isSuccess }
        assertTrue(repo.verifyVehicleExit(booking.id, booking.exitOtp))
        assertState(80.0, 2, "COMPLETED", 3, "DEBIT")
    }

    @Test
    fun confirmedReservationAndRefundApplyServerTotalsOnlyOnce() = scenario {
        val hold = LedgerConfirmation(operationId = 71L, walletBalance = 75.0, availableSlots = 0)
        val refund = LedgerConfirmation(operationId = 72L, walletBalance = 98.0, availableSlots = 2)
        suspend fun submit() = repo.createBooking("lot", "CAR1", "09:00", "10:00", price, confirmation = hold)

        assertRollback("INSERT ON notifications") { submit().isSuccess }
        val id = submit().getOrThrow()
        assertState(75.0, 0, "PENDING", 1, "ESCROW_HOLD")
        repo.cancelBooking(id, refund).getOrThrow()
        assertState(98.0, 2, "CANCELLED", 2, "ESCROW_HOLD", "CREDIT")

        // Both funds and capacity are available again. A fresh repository must still reject replay.
        repo = ParkingRepository(db, email)
        assertRejected { submit().isSuccess }
        assertRejected { repo.cancelBooking(id, refund).isSuccess }
    }

    @Test
    fun repeatedConfirmationCannotOverwriteNewerBalanceOrInventory() = scenario {
        val booking = reserve()
        assertTrue(repo.verifyVehicleEntry(booking.id, booking.entryOtp))
        val exit = LedgerConfirmation(81L, 83.0, 2)
        repo.checkOut(booking.id, booking.exitOtp, exit).getOrThrow()
        assertEquals(83.0, requireNotNull(repo.getProfile()).walletBalance, 0.0)
        val reload = LedgerConfirmation(82L, 110.0)
        repo.addWalletFunds(price, reload).getOrThrow()
        reserve()
        assertEquals(90.0, requireNotNull(repo.getProfile()).walletBalance, 0.0)
        assertEquals(1, repo.parkingListings.first().single().availableSlots)
        assertRejected { repo.checkOut(booking.id, booking.exitOtp, exit).isSuccess }
        assertRejected { repo.addWalletFunds(price, reload).isSuccess }
    }

    @Test
    fun invalidConfirmationAndOutOfBoundsCapacityCannotCommit() = scenario {
        assertRejected { repo.addWalletFunds(price, LedgerConfirmation(0L, 120.0)).isSuccess }
        assertRejected { repo.addWalletFunds(price, LedgerConfirmation(1L, -1.0)).isSuccess }
        for (slots in listOf(null, -1, 2, 3)) {
            assertRejected {
                repo.createBooking("lot", "CAR1", "09:00", "10:00", price,
                    confirmation = LedgerConfirmation(2L, 80.0, slots)).isSuccess
            }
        }
        val booking = reserve()
        db.openHelper.writableDatabase.execSQL("UPDATE parking_listings SET availableSlots = totalSlots")
        assertRejected { repo.cancelBooking(booking.id).isSuccess }
        assertTrue(repo.verifyVehicleEntry(booking.id, booking.entryOtp))
        assertRejected { repo.verifyVehicleExit(booking.id, booking.exitOtp) }
    }

    private suspend fun assertRollback(vararg writes: String, attempt: suspend () -> Boolean) {
        val sql = db.openHelper.writableDatabase
        val before = snapshot()
        for (write in writes) {
            // ABORT undoes just this statement. Room must roll back all earlier writes.
            sql.execSQL("CREATE TRIGGER fail_write AFTER $write BEGIN SELECT RAISE(ABORT, 'injected'); END")
            try {
                assertFalse(write, attempt())
                assertEquals(write, before, snapshot())
            } finally {
                sql.execSQL("DROP TRIGGER fail_write")
            }
        }
    }

    @Test
    fun lostCapacityUpdateRollsBackTheBookingAndDebit() = scenario {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER skip_slots BEFORE UPDATE ON parking_listings BEGIN SELECT RAISE(IGNORE); END")
        try {
            assertRejected { book().isSuccess }
        } finally {
            sql.execSQL("DROP TRIGGER skip_slots")
        }
        reserve()
        assertState(80.0, 1, "PENDING", 1, "ESCROW_HOLD")
    }

    @Test
    fun reservationAndRefundRollBackAtEveryWrite() = scenario {
        val related = arrayOf(
            "UPDATE ON parking_listings", "UPDATE ON user_profile",
            "INSERT ON wallet_transactions", "INSERT ON notifications"
        )
        assertRollback("INSERT ON bookings", *related) { book().isSuccess }
        val booking = reserve()
        assertRollback("UPDATE ON bookings", *related) { repo.cancelBooking(booking.id).isSuccess }
        repo.cancelBooking(booking.id).getOrThrow()
    }

    @Test
    fun entryAndSettlementRollBackAtEveryWrite() = scenario {
        val booking = reserve()
        val enter: suspend () -> Boolean = { repo.verifyVehicleEntry(booking.id, booking.entryOtp) }
        val exit: suspend () -> Boolean = { repo.verifyVehicleExit(booking.id, booking.exitOtp) }
        assertRollback("UPDATE ON bookings", "INSERT ON notifications", attempt = enter)
        assertTrue(enter())
        assertRollback(
            "UPDATE ON bookings", "UPDATE ON parking_listings", "INSERT ON wallet_transactions",
            "INSERT ON notifications", attempt = exit
        )
        assertTrue(exit())
    }

    @Test
    fun reloadRollsBackAtEveryWriteThenCreditsOnce() = scenario {
        assertRollback("UPDATE ON user_profile", "INSERT ON wallet_transactions", "INSERT ON notifications") {
            repo.addWalletFunds(price).isSuccess
        }
        repo.addWalletFunds(price).getOrThrow()
        assertEquals(120.0, requireNotNull(repo.getProfile()).walletBalance, 0.0)
        val credit = repo.walletTransactions.first().single()
        assertEquals("CREDIT", credit.type)
        assertEquals(price, credit.amount, 0.0)
        assertEquals(1, repo.notifications.first().size)
    }
}

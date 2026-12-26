package io.opacly.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.WalletFailure
import io.opacly.app.data.WalletSync
import io.opacly.app.data.formatInr
import io.opacly.app.data.inrMinor
import io.opacly.app.data.network.AddFundsRequest
import io.opacly.app.data.network.CheckoutDto
import io.opacly.app.data.network.CheckoutResponse
import io.opacly.app.data.network.WalletApi
import io.opacly.app.data.network.WalletDto
import io.opacly.app.data.network.WalletResponse
import io.opacly.app.data.network.WalletTransactionDto
import io.opacly.app.data.parseTopUpMinor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WalletEscrowReconciliationTest {
    private val email = "driver@example.test"
    private val time = "2026-08-10T10:00:00Z"
    private val checkoutUrl = "https://checkout.razorpay.com/start"
    private val initial = WalletDto(
        id = 7, user_id = 17, currency = "INR", updated_at = time, transactions = emptyList(),
        balance = 100.0, held_balance_minor = 0L, version = 1L
    )
    private val credit = WalletTransactionDto(
        id = 21, wallet_id = 7, transaction_type = "CREDIT", status = "SUCCESS",
        timestamp = time, reference_id = "order_1", amount = 30.45
    )
    private val paid = initial.copy(version = 2, balance = 130.45, transactions = listOf(credit))
    private lateinit var database: AppDatabase
    private lateinit var repository: ParkingRepository
    private val walletDao get() = database.walletDao()
    private var wallet = initial
    private val sent = mutableListOf<Pair<String, AddFundsRequest>>()
    private val server = object : WalletApi {
        override suspend fun getWallet() = Response.success(WalletResponse(true, wallet))

        override suspend fun addFunds(key: String, request: AddFundsRequest): Response<CheckoutResponse> {
            sent.add(key to request)
            val checkout = CheckoutDto(
                checkout_session_id = "order_1", currency = "INR", amount = request.amount,
                payment_url = checkoutUrl, status = "pending", idempotency_key = key
            )
            return Response.success(CheckoutResponse(true, checkout))
        }
    }

    private fun scenario(test: suspend WalletSync.() -> Unit) {
        runBlocking(Dispatchers.IO) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
            try {
                repository = ParkingRepository(database, email)
                repository.saveProfile(UserProfile(email, "Driver", "DRIVER"))
                WalletSync(repository, server).test()
            } finally {
                database.close()
            }
        }
    }

    // Durable retry metadata may change on failure. Confirmed totals and ledger entries may not.
    private suspend fun snapshot() = listOf(walletDao.account(email), walletDao.entries(email), repository.getProfile())

    private suspend fun rejected(action: suspend () -> Unit) {
        val before = snapshot()
        val failure = runCatching { action() }.exceptionOrNull()
        assertTrue(
            "Expected a rejected wallet operation, got $failure",
            failure is WalletFailure || failure is IOException || failure is IllegalStateException
        )
        assertEquals(before, snapshot())
    }

    @Test
    fun amountsUseExactPaiseAndRejectSubPaiseOrOutOfBoundsValues() {
        assertEquals(100L, parseTopUpMinor("1"))
        assertEquals(105L, parseTopUpMinor(" 1.05 "))
        assertEquals(10_000_000L, parseTopUpMinor("100000.00"))
        for (raw in listOf("", "0.99", "-10", "1.005", "1e3", "NaN", "100000.01", "99999999999")) {
            assertNull(raw, parseTopUpMinor(raw))
        }
        assertNull(inrMinor(10.001))
        assertNull(inrMinor(Double.POSITIVE_INFINITY))
        assertEquals("₹0.05", formatInr(5))
        assertEquals("₹100000.00", formatInr(10_000_000))
    }

    @Test
    fun missingWalletAndInvalidTopUpsCannotInitiateCheckout() = scenario {
        wallet = initial.copy(balance = null)
        rejected { refresh() }
        assertNull(walletDao.account(email))
        rejected { start(3045L) }
        wallet = initial
        refresh()
        for (minor in listOf(0L, 99L, 10_000_001L, Long.MAX_VALUE)) rejected { start(minor) }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun delayedSettlementUpdatesOnePendingRowAndSurvivesSessionReplay() = scenario {
        refresh()
        val before = snapshot()
        val payment = start(3045L)
        assertEquals("pending", payment.status)
        assertEquals(checkoutUrl, payment.paymentUrl)
        assertEquals(before, snapshot())
        assertEquals(30.45, sent.single().second.amount, 0.0)
        assertEquals("order_1", walletDao.topUp(email)?.sessionId)
        assertEquals("pending", refresh()?.status)
        wallet = initial.copy(version = 2, transactions = listOf(credit.copy(status = "PENDING")))
        assertEquals("pending", refresh()?.status)
        val rowId = walletDao.entries(email).single().id
        assertEquals(10_000L, walletDao.account(email)?.availableMinor)
        val restored = WalletSync(ParkingRepository(database, email), server)
        wallet = paid.copy(version = 3)
        assertEquals("paid", restored.refresh()?.status)
        assertEquals(13_045L, walletDao.account(email)?.availableMinor)
        assertEquals(130.45, requireNotNull(repository.getProfile()).walletBalance, 0.0)
        val row = walletDao.entries(email).single()
        assertEquals(rowId, row.id)
        assertEquals(21L, row.serverId)
        assertEquals(3045L, row.amountMinor)
        assertEquals("SUCCESS", row.status)
        assertNull(walletDao.topUp(email))
        val settled = snapshot()
        refresh()
        restored.refresh()
        assertEquals(settled, snapshot())
        assertEquals(1, sent.size)
    }

    @Test
    fun failedCancelledAndExpiredTransactionsNeverCreditTheWallet() {
        for (state in listOf("FAILED", "CANCELLED", "EXPIRED")) {
            wallet = initial
            scenario {
                refresh()
                start(3045L)
                wallet = initial.copy(version = 2, transactions = listOf(credit.copy(status = state)))
                assertEquals(state.lowercase(), refresh()?.status)
                assertNull(walletDao.topUp(email))
                assertEquals(10_000L, walletDao.account(email)?.availableMinor)
                assertEquals(100.0, requireNotNull(repository.getProfile()).walletBalance, 0.0)
                assertFalse(walletDao.entries(email).any { it.status == "SUCCESS" })
            }
        }
    }

    @Test
    fun checkoutResponseAloneCannotSettleEvenWhenMarkedPaid() = scenario {
        refresh()
        val api = object : WalletApi by server {
            override suspend fun addFunds(key: String, request: AddFundsRequest): Response<CheckoutResponse> {
                val order = CheckoutDto("order_1", "INR", request.amount, status = "paid", idempotency_key = key)
                return Response.success(CheckoutResponse(true, order))
            }
        }
        val before = snapshot()
        val result = WalletSync(repository, api).start(3045L)
        assertEquals("pending", result.status)
        assertNull(result.paymentUrl)
        assertEquals(before, snapshot())
        assertEquals("pending", refresh()?.status)
        wallet = paid
        assertEquals("paid", refresh()?.status)
        assertEquals(13_045L, walletDao.account(email)?.availableMinor)
    }

    @Test
    fun simulatedOrUnsafeCheckoutCannotBeOpenedOrCredited() = scenario {
        refresh()
        var checkout = CheckoutDto("order_1", "INR", 30.45)
        val api = object : WalletApi by server {
            override suspend fun addFunds(key: String, request: AddFundsRequest): Response<CheckoutResponse> {
                val body = if (checkout.status == null) checkout else checkout.copy(idempotency_key = key)
                return Response.success(CheckoutResponse(true, body))
            }
        }
        val client = WalletSync(repository, api)
        rejected { client.start(3045L) }
        assertNull(walletDao.topUp(email))
        for (url in listOf(
            "http://checkout.razorpay.com/start", "https://checkout.razorpay.com.invalid/start",
            "https://checkout.razorpay.com:8080/start", "https://other@checkout.razorpay.com/start"
        )) {
            checkout = checkout.copy(status = "pending", payment_url = url)
            rejected { client.start(3045L, retry = walletDao.topUp(email) != null) }
        }
    }

    @Test
    fun timeoutAfterOrderCreationReplaysOriginalKeyAndAmountAcrossSessions() = scenario {
        refresh()
        val api = object : WalletApi by server {
            override suspend fun addFunds(key: String, request: AddFundsRequest): Response<CheckoutResponse> {
                val order = server.addFunds(key, request)
                if (sent.size == 1) throw SocketTimeoutException()
                return order
            }
        }
        rejected { WalletSync(repository, api).start(3045L) }
        val intent = requireNotNull(walletDao.topUp(email))
        assertTrue(intent.requestKey.isNotBlank())
        assertEquals(intent.requestKey, sent.single().first)
        val restored = WalletSync(ParkingRepository(database, email), api)
        rejected { restored.start(3045L) }
        rejected { restored.start(3046L, retry = true) }
        assertEquals("pending", restored.start(3045L, retry = true).status)
        assertEquals(2, sent.size)
        assertEquals(sent.first(), sent.last())
        wallet = paid.copy(transactions = listOf(credit.copy(idempotency_key = intent.requestKey)))
        assertEquals("paid", restored.refresh()?.status)
        rejected { restored.start(3045L, retry = true) }
        assertEquals(2, sent.size)
        assertEquals(1, walletDao.entries(email).size)
    }

    @Test
    fun ledgerCanResolveLostOrderResponseByIdempotencyKeyWithoutAnotherCheckout() = scenario {
        refresh()
        val api = object : WalletApi by server {
            override suspend fun addFunds(key: String, request: AddFundsRequest): Response<CheckoutResponse> {
                server.addFunds(key, request)
                throw SocketTimeoutException()
            }
        }
        rejected { WalletSync(repository, api).start(3045L) }
        assertEquals("unknown", refresh()?.status)
        val key = sent.single().first
        wallet = paid.copy(transactions = listOf(credit.copy(idempotency_key = key)))
        assertEquals("paid", refresh()?.status)
        assertNull(walletDao.topUp(email))
        assertEquals(1, sent.size)
        assertEquals(13_045L, walletDao.account(email)?.availableMinor)
    }

    @Test
    fun offlineAndRejectedReadsOrOrdersPreserveConfirmedFunds() = scenario {
        refresh()
        var code = 0
        var attempts = 0
        fun <T> fail(): Response<T> {
            attempts++
            if (code == 0) throw IOException("offline")
            return Response.error(code, "private error".toResponseBody())
        }
        val api = object : WalletApi {
            override suspend fun getWallet() = fail<WalletResponse>()
            override suspend fun addFunds(key: String, request: AddFundsRequest) = fail<CheckoutResponse>()
        }
        val client = WalletSync(repository, api)
        for (status in listOf(0, 401, 403, 409, 429, 500)) {
            code = status
            val before = attempts
            rejected { client.refresh() }
            rejected { client.start(3045L, retry = walletDao.topUp(email) != null) }
            assertEquals(before + 2, attempts)
        }
    }

    @Test
    fun mismatchedAmountOrDirectionCannotConfirmAPayment() = scenario {
        refresh()
        start(3045L)
        for (wrong in listOf(
            credit.copy(amount = 30.44), credit.copy(transaction_type = "DEBIT"),
            credit.copy(wallet_id = 8), credit.copy(kind = "PAYOUT", booking_id = 12),
            credit.copy(idempotency_key = "another-order-key")
        )) {
            wallet = paid.copy(transactions = listOf(wrong))
            rejected { refresh() }
            assertNotNull(walletDao.topUp(email))
        }
    }

    @Test
    fun aDifferentServerIdCannotReuseASettledTopUpKeyAfterRestart() = scenario {
        refresh()
        start(3045L)
        val original = credit.copy(idempotency_key = sent.single().first, kind = "TOP_UP")
        wallet = paid.copy(transactions = listOf(original))
        assertEquals("paid", refresh()?.status)
        assertNull(walletDao.topUp(email))
        val replay = original.copy(id = 22, reference_id = "another-order")
        wallet = paid.copy(version = 3, balance = 160.90, transactions = listOf(original, replay))
        rejected { WalletSync(ParkingRepository(database, email), server).refresh() }
        assertEquals(1, walletDao.entries(email).size)
    }

    @Test
    fun staleTruncatedOrMutatedHistoryCannotOverwriteConfirmedFunds() = scenario {
        wallet = paid
        refresh()
        for (invalid in listOf(
            initial, paid.copy(version = 3, transactions = emptyList()),
            paid.copy(version = 3, transactions = listOf(credit.copy(amount = 30.46))),
            paid.copy(version = 3, transactions = listOf(credit, credit)),
            paid.copy(version = 3, transactions = listOf(credit, credit.copy(id = 22))),
            paid.copy(version = 3, balance = 160.90),
            paid.copy(version = 3, updated_at = "2026-08-09T10:00:00Z")
        )) {
            wallet = invalid
            rejected { refresh() }
        }
    }

    @Test
    fun malformedTotalsAndConflictingIdentitiesAreRejectedAtomically() = scenario {
        refresh()
        for (invalid in listOf(
            paid.copy(currency = "USD"), paid.copy(balance = -0.01), paid.copy(balance = 130.455),
            paid.copy(balance_minor = 13044), paid.copy(held_balance_minor = -1),
            paid.copy(user_id = 18), paid.copy(id = 8), paid.copy(transactions = listOf(credit.copy(id = 0))),
            paid.copy(transactions = listOf(credit.copy(amount_minor = 3044))),
            paid.copy(transactions = listOf(credit.copy(transaction_type = "UNKNOWN"))),
            paid.copy(transactions = listOf(credit.copy(status = "PENDING")))
        )) {
            wallet = invalid
            rejected { refresh() }
        }
    }

    @Test
    fun refreshKeepsAccountsAndDurableIntentsSeparateEvenWithTheSameOperationId() = scenario {
        refresh()
        start(3045L)
        val original = snapshot()
        val attempt = requireNotNull(walletDao.topUp(email))
        val otherEmail = "second@example.test"
        val other = ParkingRepository(database, otherEmail)
        other.saveProfile(UserProfile(otherEmail, "Second", "DRIVER"))
        val second = WalletSync(other, server)
        rejected { second.refresh() }
        assertNull(walletDao.account(otherEmail))
        assertNull(walletDao.topUp(otherEmail))
        wallet = paid.copy(id = 8, user_id = 18, transactions = listOf(credit.copy(wallet_id = 8)))
        second.refresh()
        assertEquals(13_045L, walletDao.account(otherEmail)?.availableMinor)
        assertEquals(original, snapshot())
        assertEquals(attempt, walletDao.topUp(email))
        wallet = paid
        assertEquals("paid", refresh()?.status)
        assertEquals(email, walletDao.entries(email).single().accountId)
        assertEquals(otherEmail, walletDao.entries(otherEmail).single().accountId)
    }

    @Test
    fun escrowAndDirectChargesRemainAccountScopedAndReplayWithoutDuplicateReceipts() = scenario {
        val hold = credit.copy(
            id = 31, transaction_type = "DEBIT", kind = "ESCROW_HOLD",
            reference_id = "BOOKING_41", amount = 20.05
        )
        val release = hold.copy(id = 32, kind = "ESCROW_RELEASE")
        val direct = hold.copy(id = 33, kind = null, reference_id = "BOOKING_42")
        val refund = direct.copy(id = 34, transaction_type = "CREDIT", kind = "REFUND")
        val restored = WalletSync(ParkingRepository(database, email), server)
        refresh()
        val events = listOf(hold, release, direct, refund)
        val balances = listOf(7995L, 7995L, 5990L, 7995L)
        for ((index, event) in events.withIndex()) {
            val held = if (index == 0) 2005L else 0L
            wallet = initial.copy(
                version = index + 2L, balance = null, balance_minor = balances[index],
                held_balance_minor = held, transactions = events.take(index + 1)
            )
            refresh()
            val expected = snapshot()
            restored.refresh()
            assertEquals(expected, snapshot())
            assertEquals(index + 1, walletDao.entries(email).size)
            assertEquals(balances[index], walletDao.account(email)?.availableMinor)
            assertEquals(held, walletDao.account(email)?.heldMinor)
            wallet = wallet.copy(version = index + 3L, transactions = wallet.transactions + event.copy(id = 99))
            rejected { restored.refresh() }
        }
        val driver = walletDao.entries(email)
        assertEquals("DEBIT", driver.single { it.type == "ESCROW_RELEASE" }.direction)
        assertEquals(42L, driver.single { it.direction == "CREDIT" }.bookingId)
        val vendor = ParkingRepository(database, "operator@example.test")
        vendor.saveProfile(UserProfile(vendor.accountId, "Operator", "OWNER"))
        val payout = release.copy(wallet_id = 8, transaction_type = "CREDIT", kind = "PAYOUT", amount = 18.0)
        wallet = initial.copy(id = 8, user_id = 18, balance = 18.0, transactions = listOf(payout))
        WalletSync(vendor, server).refresh()
        val operatorSession = WalletSync(ParkingRepository(database, vendor.accountId), server)
        operatorSession.refresh()
        assertEquals("PAYOUT", walletDao.entries(vendor.accountId).single().type)
        wallet = wallet.copy(version = 2, balance = 36.0, transactions = listOf(payout, payout.copy(id = 99)))
        rejected { operatorSession.refresh() }
        assertEquals(1800L, walletDao.account(vendor.accountId)?.availableMinor)
        assertEquals(1, walletDao.entries(vendor.accountId).size)
        assertEquals(driver, walletDao.entries(email))
    }

    @Test
    fun rejectedRetryCannotEraseAnIssuedCheckoutOrPermitASecondCharge() = scenario {
        refresh()
        start(3045L)
        val pending = requireNotNull(walletDao.topUp(email))
        val unavailable = object : WalletApi by server {
            override suspend fun addFunds(key: String, request: AddFundsRequest): Response<CheckoutResponse> =
                Response.error(403, "unavailable".toResponseBody())
        }
        rejected { WalletSync(repository, unavailable).start(3045L, retry = true) }
        assertEquals(pending, walletDao.topUp(email))
        rejected { start(3045L) }
        wallet = paid
        assertEquals("paid", refresh()?.status)
        assertEquals(1, sent.size)
    }

    @Test
    fun oneBookingCannotFundBothDirectAndEscrowOrBothReleaseAndRefund() = scenario {
        refresh()
        val hold = credit.copy(
            transaction_type = "DEBIT", kind = "ESCROW_HOLD", reference_id = "BOOKING_41"
        )
        val direct = hold.copy(id = 22, kind = "DEBIT")
        val release = hold.copy(id = 23, kind = "ESCROW_RELEASE")
        val refund = hold.copy(id = 24, kind = "REFUND", transaction_type = "CREDIT")
        for (rows in listOf(listOf(hold, direct), listOf(hold, release, refund))) {
            wallet = initial.copy(version = 2, transactions = rows)
            rejected { refresh() }
        }
    }

    @Test
    fun interruptedDatabaseWriteRollsBackLedgerBalanceAndIntentTogether() = scenario {
        refresh()
        start(3045L)
        val attempt = requireNotNull(walletDao.topUp(email))
        val sql = database.openHelper.writableDatabase
        wallet = paid
        for (write in listOf("INSERT ON wallet_transactions", "UPDATE ON user_profile", "DELETE ON wallet_topups")) {
            sql.execSQL("CREATE TRIGGER fail_sync AFTER $write BEGIN SELECT RAISE(ABORT, 'injected'); END")
            try {
                rejected { refresh() }
                assertEquals(attempt, walletDao.topUp(email))
            } finally {
                sql.execSQL("DROP TRIGGER fail_sync")
            }
        }
        assertEquals("paid", refresh()?.status)
        assertNull(walletDao.topUp(email))
        assertEquals(1, walletDao.entries(email).size)
    }
}

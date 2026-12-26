package io.opacly.app

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.BookingAttempt
import io.opacly.app.data.UserProfile
import io.opacly.app.data.WalletAccount
import io.opacly.app.data.WalletTopUp
import io.opacly.app.data.WalletTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

// Wallet schema shared by v3 and v4. Room creates all unrelated tables.
internal fun SQLiteDatabase.recreateLegacyWalletTables() {
    execSQL("DROP TABLE wallet_accounts")
    execSQL("DROP TABLE wallet_topups")
    execSQL("DROP TABLE wallet_transactions")
    execSQL("""CREATE TABLE wallet_transactions (
        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, amount REAL NOT NULL,
        type TEXT NOT NULL, description TEXT NOT NULL, timestamp INTEGER NOT NULL,
        accountId TEXT NOT NULL DEFAULT '')""")
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WalletMigrationTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val name = "wallet-migration-${UUID.randomUUID()}.db"
    private val driver = "driver@example.test"
    private val other = "other@example.test"
    private val wallet = WalletAccount(driver, 9, 42, 12345, 500, "INR", 3, 100)
    private val attempt = WalletTopUp(driver, "original", 2999)

    @After
    fun cleanUp() {
        app.deleteDatabase(name)
    }

    private suspend fun withDatabase(block: suspend (AppDatabase) -> Unit) {
        val db = AppDatabase.open(app, name)
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    @Test
    fun upgradePreservesRowsWithoutPromotingLocalBalancesOrGuessingServerIds() = runBlocking(Dispatchers.IO) {
        val profile = UserProfile(driver, "Driver", "DRIVER", 500.75, isBiometricEnabled = true)
        val booking = BookingAttempt(driver, "entry:17", "gate-retry")
        withDatabase { db ->
            db.userProfileDao().saveProfile(profile)
            db.bookingDao().begin(booking)
        }
        app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            db.recreateLegacyWalletTables()
            db.recreateLegacyNotifications()
            db.execSQL("""INSERT INTO wallet_transactions VALUES
                (3, 77.75, 'CREDIT', 'Legacy', 21, ?),
                (-3, 3.50, 'DEBIT', 'Prior confirmation', 20, ?),
                (4, 12.25, 'ESCROW_HOLD', 'Reserve', 22, ?)""", arrayOf(driver, driver, other))
            db.version = 4
        }
        withDatabase { db ->
            assertEquals(7, db.openHelper.writableDatabase.version)
            assertEquals(profile, db.userProfileDao().getProfile(driver))
            assertEquals(booking, db.bookingDao().attempt(driver, booking.action))
            val dao = db.walletDao()
            for (email in listOf(driver, other)) {
                assertNull(dao.account(email))
                assertNull(dao.topUp(email))
                assertTrue(dao.entries(email).isEmpty())
            }
            assertEquals(
                listOf(
                    WalletTransaction(3, 77.75, "CREDIT", "Legacy", 21, driver),
                    WalletTransaction(-3, 3.50, "DEBIT", "Prior confirmation", 20, driver)
                ),
                dao.getAllTransactions(driver).first()
            )
            assertEquals(
                WalletTransaction(4, 12.25, "ESCROW_HOLD", "Reserve", 22, other),
                dao.getAllTransactions(other).first().single()
            )
            dao.saveAccount(wallet)
            dao.saveTopUp(attempt)
        }
        withDatabase { db ->
            val dao = db.walletDao()
            assertEquals(wallet, dao.observeAccount(driver).first())
            assertNull(dao.observeAccount(other).first())
            assertEquals(attempt, dao.topUp(driver))
            assertNull(dao.topUp(other))
            val initiated = attempt.copy(sessionId = "checkout-1")
            dao.saveTopUp(initiated)
            assertEquals(0, dao.clearTopUp(other, initiated.requestKey))
            assertEquals(0, dao.clearTopUp(driver, "stale-key"))
            assertEquals(initiated, dao.topUp(driver))
            assertEquals(1, dao.clearTopUp(driver, initiated.requestKey))
            assertNull(dao.topUp(driver))
        }
    }

    @Test
    fun stableOperationIdsAreUniquePerAccountAndWalletOwnershipCannotBeShared() = runBlocking(Dispatchers.IO) {
        withDatabase { db ->
            val dao = db.walletDao()
            dao.saveAccount(wallet)
            // An upsert can reject a unique collision or find no row to update.
            for (conflict in listOf(wallet.copy(userId = 43), wallet.copy(walletId = 10))) {
                try {
                    dao.saveAccount(conflict.copy(accountId = other))
                } catch (_: SQLiteConstraintException) {
                    // Check the durable state for either Room implementation.
                }
                assertNull(dao.account(other))
                assertEquals(wallet, dao.account(driver))
            }
            dao.saveAccount(wallet.copy(accountId = other, userId = 43, walletId = 10))
            val entry = WalletTransaction(
                amount = 2.25, type = "DEBIT", description = "Booking", timestamp = 17,
                accountId = driver, serverId = 71, amountMinor = 225, currency = "INR",
                direction = "DEBIT", bookingId = 13, reference = "BOOKING_13", status = "SUCCESS",
                operationKey = "intent"
            )
            dao.insertTransaction(entry)
            dao.insertTransaction(entry.copy(accountId = other))
            val duplicate = runCatching { dao.insertTransaction(entry) }.exceptionOrNull()
            assertTrue(duplicate is SQLiteConstraintException)
            assertEquals(entry, dao.entries(driver).single().copy(id = 0))
            assertEquals(entry.copy(accountId = other), dao.entries(other).single().copy(id = 0))
        }
    }
}

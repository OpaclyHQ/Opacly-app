package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.BookingAttempt
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BookingMigrationTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val name = "booking-migration-${UUID.randomUUID()}.db"

    private suspend fun withDatabase(block: suspend (AppDatabase) -> Unit) {
        val db = AppDatabase.open(app, name)
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    @Test
    fun upgradeScrubsProofsAndKeepsLocalIdsSeparateFromDurableServerBookings() = runBlocking(Dispatchers.IO) {
        val driver = UserProfile("driver@example.test", "Driver", "DRIVER", 120.0, isBiometricEnabled = true)
        val other = UserProfile("other@example.test", "Other", "DRIVER", 40.0)
        val attempt = BookingAttempt(
            driver.email, "create", "stable-request", spotId = 9, vehicle = "CAR1",
            startTime = "2026-04-15T09:00:00Z", endTime = "2026-04-15T10:00:00Z",
            durationHours = 1, paymentMode = "direct", amount = 30.0, quoteVersion = 5
        )
        try {
            withDatabase { db ->
                db.userProfileDao().saveProfile(driver)
                db.userProfileDao().saveProfile(other)
            }
            // Recreate the v3 tables modified by booking, wallet and notification migrations.
            app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.recreateLegacyWalletTables()
                db.recreateLegacyNotifications()
                db.execSQL("DROP TABLE booking_attempts")
                db.execSQL("DROP TABLE bookings")
                db.execSQL(
                    """CREATE TABLE bookings (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        parkingId TEXT NOT NULL, parkingName TEXT NOT NULL, vehicleNo TEXT NOT NULL,
                        fromTime TEXT NOT NULL, toTime TEXT NOT NULL, entryTime TEXT, exitTime TEXT,
                        amount REAL NOT NULL, status TEXT NOT NULL, entryOtp TEXT NOT NULL,
                        exitOtp TEXT NOT NULL, isEscrow INTEGER NOT NULL, dateStr TEXT NOT NULL,
                        accountId TEXT NOT NULL DEFAULT '')"""
                )
                db.execSQL(
                    """INSERT INTO bookings VALUES
                        (17, '9', 'Lot', 'CAR1', '09:00', '10:00', NULL, NULL, 30.0,
                        'PENDING', '1111', '2222', 0, '2026-04-15', ?)""",
                    arrayOf(driver.email)
                )
                db.execSQL(
                    """INSERT INTO notifications(title, message, timestamp, isRead, accountId)
                        VALUES('Booking Reserved!', 'Booking #17 confirmed at Lot. Check-in OTP is 1111.', 1, 0, ?)""",
                    arrayOf(driver.email)
                )
                db.version = 3
            }

            withDatabase { db ->
                assertEquals(driver, db.userProfileDao().getProfile(driver.email))
                assertEquals(other, db.userProfileDao().getProfile(other.email))
                val dao = db.bookingDao()
                val legacy = requireNotNull(dao.getById(17, driver.email))
                assertEquals("", legacy.entryOtp)
                assertEquals("", legacy.exitOtp)
                assertEquals("PENDING", legacy.status)
                assertEquals(30.0, legacy.amount, 0.0)
                assertNull(legacy.serverId)
                val repo = ParkingRepository(db, driver.email)
                assertFalse(repo.hasActiveBookingForVehicle("CAR1"))
                assertEquals("Booking #17 confirmed at Lot.", repo.notifications.first().single().message)
                assertNull(dao.getById(17, other.email))
                val confirmed = legacy.copy(
                    id = 0, serverId = 17, serverUserId = 100, serverVersion = 1, paymentStatus = "paid"
                )
                assertNotEquals(legacy.id, dao.insert(confirmed))
                dao.insert(confirmed.copy(accountId = other.email, serverUserId = 200))
                assertEquals(legacy, dao.getById(17, driver.email))
                dao.begin(attempt)
            }
            withDatabase { db ->
                val dao = db.bookingDao()
                assertEquals(100L, dao.confirmed(driver.email, 17)?.serverUserId)
                assertEquals(200L, dao.confirmed(other.email, 17)?.serverUserId)
                assertEquals(attempt, dao.attempt(driver.email, attempt.action))
                assertNull(dao.attempt(other.email, attempt.action))
                dao.finish(driver.email, attempt.action, attempt.requestKey)
                assertNull(dao.attempt(driver.email, attempt.action))
            }
        } finally {
            app.deleteDatabase(name)
        }
    }
}

package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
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

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RoomMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "room-migration-test.db"

    @After
    fun cleanUp() {
        context.deleteDatabase(name)
    }

    @Test
    fun upgradePreservesProfileAndQuarantinesUnattributedRecords() = runBlocking(Dispatchers.IO) {
        createPopulatedV2()
        val room = AppDatabase.open(context, name)
        try {
            // Opening via Room runs the production migration and generated schema validation.
            val db = room.openHelper.writableDatabase
            assertEquals(5, db.version)
            val owner = "owner@example.test"
            val next = "next@example.test"
            val profile = requireNotNull(room.userProfileDao().getProfile(owner))
            assertEquals("Legacy Owner", profile.name)
            assertEquals("OWNER", profile.role)
            assertEquals(321.25, profile.walletBalance, 0.0)
            assertTrue(profile.isBiometricEnabled)
            assertEquals("Independent", profile.vendorType)
            assertNull(room.userProfileDao().getProfile(next))

            // Even one remaining profile cannot identify who wrote the shared v2 rows.
            for (email in listOf(owner, next)) {
                assertTrue(room.parkingDao().getAll(email).first().isEmpty())
                assertTrue(room.bookingDao().getAll(email).first().isEmpty())
                assertTrue(room.vehicleDao().getAll(email).first().isEmpty())
                assertTrue(room.walletDao().getAllTransactions(email).first().isEmpty())
                assertNull(room.walletDao().account(email))
                assertNull(room.walletDao().topUp(email))
                assertTrue(room.notificationDao().getAll(email).first().isEmpty())
            }
            val retained = listOf(
                "SELECT id FROM parking_listings WHERE id='lot' AND availableSlots=3",
                "SELECT id FROM bookings WHERE id=7 AND status='PENDING' AND amount=40.5 " +
                    "AND entryOtp='' AND exitOtp='' AND serverId IS NULL",
                "SELECT licensePlate FROM vehicles WHERE licensePlate='TEST01' AND type='SUV'",
                "SELECT id FROM wallet_transactions WHERE id=8 AND type='ESCROW_HOLD' AND amount=40.5",
                "SELECT id FROM notifications WHERE id=9 AND message='Reserved' AND isRead=1"
            )
            for (query in retained) {
                db.query(query).use { assertEquals(query, 1, it.count) }
            }
        } finally {
            room.close()
        }
    }

    @Test
    fun missingMigrationFailsWithoutWipingExistingRows() = runBlocking(Dispatchers.IO) {
        createPopulatedV2()
        // Simulate an unsupported version using the same durable records.
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { it.version = 1 }
        val failure = runCatching {
            val room = AppDatabase.open(context, name)
            try {
                room.openHelper.writableDatabase
            } finally {
                room.close()
            }
        }.exceptionOrNull()
        val missingPath = generateSequence(failure) { it.cause }.any {
            it.message.orEmpty().contains("migration from 1 to 5", ignoreCase = true)
        }
        assertTrue("Expected a missing migration, got $failure", missingPath)
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            assertEquals(1, db.version)
            db.rawQuery("SELECT amount FROM bookings WHERE id=7", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(40.5, it.getDouble(0), 0.0)
            }
        }
    }

    // Version 2 shipped with schema export disabled. Keep this fixture independent of v3 entities.
    private fun createPopulatedV2() {
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("""CREATE TABLE user_profile (
                email TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, role TEXT NOT NULL,
                walletBalance REAL NOT NULL, isBiometricEnabled INTEGER NOT NULL, vendorType TEXT)""")
            db.execSQL("""CREATE TABLE parking_listings (
                id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, address TEXT NOT NULL,
                latitude REAL NOT NULL, longitude REAL NOT NULL, ratePerHour REAL NOT NULL,
                totalSlots INTEGER NOT NULL, availableSlots INTEGER NOT NULL,
                isAiPricingEnabled INTEGER NOT NULL, originalRate REAL NOT NULL)""")
            db.execSQL("""CREATE TABLE bookings (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, parkingId TEXT NOT NULL,
                parkingName TEXT NOT NULL, vehicleNo TEXT NOT NULL, fromTime TEXT NOT NULL,
                toTime TEXT NOT NULL, entryTime TEXT, exitTime TEXT, amount REAL NOT NULL,
                status TEXT NOT NULL, entryOtp TEXT NOT NULL, exitOtp TEXT NOT NULL,
                isEscrow INTEGER NOT NULL, dateStr TEXT NOT NULL)""")
            db.execSQL("CREATE TABLE vehicles (licensePlate TEXT NOT NULL PRIMARY KEY, type TEXT NOT NULL)")
            db.execSQL("""CREATE TABLE wallet_transactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, amount REAL NOT NULL,
                type TEXT NOT NULL, description TEXT NOT NULL, timestamp INTEGER NOT NULL)""")
            db.execSQL("""CREATE TABLE notifications (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL,
                message TEXT NOT NULL, timestamp INTEGER NOT NULL, isRead INTEGER NOT NULL)""")
            db.execSQL("""INSERT INTO user_profile VALUES
                ('owner@example.test', 'Legacy Owner', 'OWNER', 321.25, 1, 'Independent')""")
            db.execSQL("""INSERT INTO parking_listings VALUES
                ('lot', 'Lot', 'Address', 1, 2, 40.5, 4, 3, 0, 40.5)""")
            db.execSQL("""INSERT INTO bookings VALUES
                (7, 'lot', 'Lot', 'TEST01', '10:00', '11:00', NULL, NULL,
                 40.5, 'PENDING', 'entry', 'exit', 1, '2026-01-01')""")
            db.execSQL("INSERT INTO vehicles VALUES ('TEST01', 'SUV')")
            db.execSQL("INSERT INTO wallet_transactions VALUES (8, 40.5, 'ESCROW_HOLD', 'Hold', 10)")
            db.execSQL("INSERT INTO notifications VALUES (9, 'Booking', 'Reserved', 11, 1)")
            db.version = 2
        }
    }
}

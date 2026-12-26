package io.opacly.app

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.Booking
import io.opacly.app.data.FacilityRecord
import io.opacly.app.data.NotificationItem
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.WalletAccount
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

// Versions 3 through 6 shared the same device-only notification schema.
internal fun SQLiteDatabase.recreateLegacyNotifications() {
    execSQL("DROP TABLE notifications")
    execSQL("""CREATE TABLE notifications (
        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL,
        message TEXT NOT NULL, timestamp INTEGER NOT NULL, isRead INTEGER NOT NULL,
        accountId TEXT NOT NULL DEFAULT '')""")
}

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
            assertEquals(7, db.version)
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
            it.message.orEmpty().contains("migration from 1 to 7", ignoreCase = true)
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

    private suspend fun withDatabase(test: suspend (AppDatabase) -> Unit) {
        val db = AppDatabase.open(context, name)
        try {
            test(db)
        } finally {
            db.close()
        }
    }

    private val facility = FacilityRecord(
        accountId = "owner@example.test", role = "OWNER", serverId = 7, name = "Central",
        latitude = 28.65, longitude = 77.22, basePrice = 15.25, multiplier = 1.5,
        capacity = 9, availableSlots = 5, available = true, version = "\"r1\"",
        address = "Station Road", escrowSupported = true, ownerId = 2
    )

    @Test
    fun v5RowsSurviveWithoutPromotingLegacyListingsToConfirmedInventory() = runBlocking(Dispatchers.IO) {
        val owner = facility.accountId
        val listing = ParkingListing("7", "Legacy", "Road", 1.0, 2.0, 40.5, 4, 3, isPublic = true)
        val booking = Booking(
            id = 8, parkingId = listing.id, parkingName = listing.name, vehicleNo = "TEST01",
            fromTime = "10:00", toTime = "11:00", amount = 40.5, status = "ACTIVE",
            dateStr = "2026-01-01", accountId = owner, serverId = 33, serverVersion = 2
        )
        val balance = WalletAccount(owner, 9, 2, 32500, 4050, "INR", 3, 100)
        withDatabase { db ->
            db.parkingDao().insertAll(listOf(listing))
            db.bookingDao().insert(booking)
            db.walletDao().saveAccount(balance)
        }
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            db.recreateLegacyNotifications()
            db.execSQL("DROP TABLE facility_catalog")
            db.version = 5
        }
        withDatabase { db ->
            assertEquals(7, db.openHelper.writableDatabase.version)
            val repo = ParkingRepository(db, owner)
            for (role in listOf("DRIVER", "OWNER", "ADMIN")) {
                assertTrue(repo.facilityCatalog(role).first().isEmpty())
            }
            repo.saveFacility(facility)
        }
        withDatabase { db ->
            val repo = ParkingRepository(db, owner)
            assertEquals(facility, repo.facilityCatalog("OWNER").first().single())
            repo.removeFacility("OWNER", facility.serverId)
            assertTrue(repo.facilityCatalog("OWNER").first().isEmpty())
            assertEquals(listing, db.parkingDao().getById("7", owner))
            assertEquals(booking, db.bookingDao().confirmed(owner, 33))
            assertEquals(balance, db.walletDao().account(owner))
        }
    }

    @Test
    fun v6NoticesKeepLocalIdsAndReadStateWithoutClaimingServerIdentity() = runBlocking(Dispatchers.IO) {
        val owner = facility.accountId
        val local = listOf(
            NotificationItem(8, "Recent", "Confirmed", 200, true, owner),
            NotificationItem(7, "Earlier", "Cached", 100, false, owner)
        )
        withDatabase { it.facilityDao().save(listOf(facility)) }
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
            db.recreateLegacyNotifications()
            db.execSQL("""INSERT INTO notifications VALUES
                (7, 'Earlier', 'Cached', 100, 0, ?), (8, 'Recent', 'Confirmed', 200, 1, ?)""",
                arrayOf(owner, owner))
            db.version = 6
        }
        val remote = NotificationItem(title = "Server", message = "New", timestamp = 300,
            accountId = owner, serverId = "7")
        withDatabase { db ->
            assertEquals(7, db.openHelper.writableDatabase.version)
            val repo = ParkingRepository(db, owner)
            assertEquals(listOf(facility), repo.facilityCatalog("OWNER").first())
            assertEquals(local, repo.notifications.first())
            repo.replaceRemoteNotifications(listOf(remote))
            val duplicate = runCatching { db.notificationDao().insert(remote) }.exceptionOrNull()
            assertTrue(duplicate is SQLiteConstraintException)
            repo.confirmNotificationRead("7")
        }
        withDatabase { db ->
            val repo = ParkingRepository(db, owner)
            val restored = repo.notifications.first()
            assertEquals(remote.copy(isRead = true), restored.first().copy(id = 0))
            assertEquals(local, restored.drop(1))
            repo.replaceRemoteNotifications(emptyList())
            assertEquals(local, repo.notifications.first())
        }
    }

    @Test
    fun remoteSnapshotMaintainsAccountScopedReadsAndStableIdsAcrossRefreshes() = runBlocking(Dispatchers.IO) {
        withDatabase { db ->
            val owner = ParkingRepository(db, facility.accountId)
            val other = ParkingRepository(db, "second@example.test")
            val row = NotificationItem(title = "Account", message = "A", timestamp = 100,
                accountId = owner.accountId, serverId = "event-a")
            val second = row.copy(accountId = other.accountId, message = "B")
            val next = row.copy(serverId = "event-b", timestamp = 200)
            owner.replaceRemoteNotifications(listOf(next, row, row.copy(serverId = "expired")))
            other.replaceRemoteNotifications(listOf(second))
            val original = owner.notifications.first().single { it.serverId == "event-a" }
            owner.markNotificationRead(original.id)
            assertEquals(original, owner.notifications.first().single { it.id == original.id })
            owner.confirmNotificationRead("event-a")
            val updated = listOf(row.copy(title = "Revised"), next.copy(isRead = true))
            repeat(2) { owner.replaceRemoteNotifications(updated) }
            val current = owner.notifications.first()
            assertEquals(listOf("event-b", "event-a"), current.map { it.serverId })
            assertEquals(original.copy(title = "Revised", isRead = true), current.last())
            assertTrue(current.first().isRead)
            owner.replaceRemoteNotifications(emptyList())
            assertTrue(owner.notifications.first().isEmpty())
            assertEquals(second, other.notifications.first().single().copy(id = 0))
        }
    }

    @Test
    fun invalidAndInterruptedInboxSnapshotsLeaveEveryPriorRowIntact() = runBlocking(Dispatchers.IO) {
        withDatabase { db ->
            val repo = ParkingRepository(db, facility.accountId)
            val row = NotificationItem(title = "Account", message = "Cached", timestamp = 100,
                accountId = repo.accountId, serverId = "event")
            repo.replaceRemoteNotifications(listOf(row, row.copy(serverId = "keep")))
            val before = repo.notifications.first()
            for (bad in listOf(row, row.copy(serverId = null), row.copy(serverId = " "),
                row.copy(serverId = "other", accountId = "other@example.test"), row.copy(id = 1, serverId = "x"))) {
                val error = runCatching { repo.replaceRemoteNotifications(listOf(row, bad)) }.exceptionOrNull()
                assertTrue(error is IllegalArgumentException)
            }
            db.openHelper.writableDatabase.execSQL("""CREATE TRIGGER stop_inbox BEFORE INSERT ON notifications
                WHEN NEW.serverId = 'broken' BEGIN SELECT RAISE(ABORT, 'interrupted refresh'); END""")
            val partial = listOf(row.copy(isRead = true), row.copy(serverId = "new"), row.copy(serverId = "broken"))
            assertTrue(runCatching { repo.replaceRemoteNotifications(partial) }.isFailure)
            assertEquals(before, repo.notifications.first())
        }
    }

    @Test
    fun replacingCatalogEditsAndRemovesOnlyTheSpecifiedAccountAndRole() = runBlocking(Dispatchers.IO) {
        withDatabase { db ->
            val owner = ParkingRepository(db, facility.accountId)
            val other = ParkingRepository(db, "next@example.test")
            val privateRow = facility.copy(accountId = other.accountId, name = "Next", ownerId = 3)
            val adminRow = facility.copy(role = "ADMIN", availableSlots = null, version = null, ownerId = null)
            owner.replaceFacilities("OWNER", listOf(facility, facility.copy(serverId = 8)))
            other.saveFacility(privateRow)
            owner.saveFacility(adminRow)
            val updated = facility.copy(basePrice = 23.75, version = "\"r2\"", available = false)
            owner.replaceFacilities("OWNER", listOf(updated))
            assertEquals(listOf(updated), owner.facilityCatalog("OWNER").first())
            owner.replaceFacilities("OWNER", emptyList())
            assertTrue(owner.facilityCatalog("OWNER").first().isEmpty())
            assertEquals(listOf(privateRow), other.facilityCatalog("OWNER").first())
            assertEquals(listOf(adminRow), owner.facilityCatalog("ADMIN").first())
            assertTrue(owner.notifications.first().isEmpty())
        }
    }

    @Test
    fun malformedOrInterruptedSnapshotsCannotReplaceConfirmedRows() = runBlocking(Dispatchers.IO) {
        withDatabase { db ->
            val repo = ParkingRepository(db, facility.accountId)
            repo.saveFacility(facility)
            for (invalid in listOf(
                facility.copy(accountId = "other@example.test"),
                facility.copy(role = "ADMIN"),
                facility.copy(serverId = 0),
                facility.copy(name = "Duplicate ID")
            )) {
                val failure = runCatching { repo.replaceFacilities("OWNER", listOf(facility, invalid)) }
                assertTrue(failure.exceptionOrNull() is IllegalArgumentException)
            }
            db.openHelper.writableDatabase.execSQL("""CREATE TRIGGER stop_refresh BEFORE INSERT ON facility_catalog
                WHEN NEW.serverId = 9 BEGIN SELECT RAISE(ABORT, 'interrupted refresh'); END""")
            val partial = listOf(facility.copy(name = "Partial"), facility.copy(serverId = 9))
            assertTrue(runCatching { repo.replaceFacilities("OWNER", partial) }.isFailure)
            assertEquals(listOf(facility), repo.facilityCatalog("OWNER").first())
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

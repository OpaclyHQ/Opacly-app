package io.opacly.app.data

// [SPEC VERIFIED: /.app/app_data_models.md - User, ParkingSpot, Booking, Wallet/Transaction entities]
// [SPEC VERIFIED: /.app/app_loading_empty_offline.md - SQLite Room Database local persistence]
// [SPEC VERIFIED: /.app/app_booking.md - Booking Lifecycle states: PENDING, ACTIVE, COMPLETED, CANCELLED]
// [SPEC VERIFIED: /.app/app_payment_wallet_escrow.md - Escrow and Wallet transaction types]
import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex

@Entity(tableName = "parking_listings")
data class ParkingListing(
    @PrimaryKey val id: String,
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val ratePerHour: Double,
    val totalSlots: Int,
    val availableSlots: Int,
    val isAiPricingEnabled: Boolean = false,
    val originalRate: Double = ratePerHour,
    @ColumnInfo(defaultValue = "''") val accountId: String = "",
    @ColumnInfo(defaultValue = "0") val isPublic: Boolean = false
)

// Membership comes only from a confirmed catalog. A spot may belong to several different
// account views. Removing it here must never remove a booking or its historical listing.
@Entity(tableName = "facility_catalog", primaryKeys = ["accountId", "role", "serverId"])
data class FacilityRecord(
    val accountId: String,
    val role: String,
    val serverId: Long,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val basePrice: Double,
    val multiplier: Double,
    val capacity: Int,
    val availableSlots: Int?,
    val available: Boolean,
    val version: String? = null,
    val address: String = "",
    val escrowSupported: Boolean = false,
    val ownerId: Long? = null
)

@Entity(
    tableName = "bookings",
    indices = [Index(value = ["accountId", "serverId"], unique = true)]
)
data class Booking(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val parkingId: String,
    val parkingName: String,
    val vehicleNo: String,
    val fromTime: String,
    val toTime: String,
    val entryTime: String? = null,
    val exitTime: String? = null,
    val amount: Double,
    val status: String, // "PENDING", "ACTIVE", "COMPLETED", "CANCELLED"
    // Reserved for v3 compatibility. Never persist gate proofs.
    val entryOtp: String = "",
    val exitOtp: String = "",
    val isEscrow: Boolean = true,
    val dateStr: String,
    @ColumnInfo(defaultValue = "''") val accountId: String = "",
    val serverId: Long? = null,
    val serverUserId: Long? = null,
    val serverVersion: Long? = null,
    val paymentStatus: String? = null,
    @ColumnInfo(defaultValue = "1") val visible: Boolean = true
)

// Durable replay identity. A gate attempt stores only the operation and its random key.
@Entity(tableName = "booking_attempts", primaryKeys = ["accountId", "action"])
data class BookingAttempt(
    val accountId: String,
    val action: String,
    val requestKey: String,
    val spotId: Long? = null,
    val vehicle: String? = null,
    val startTime: String? = null,
    val endTime: String? = null,
    val durationHours: Int? = null,
    val paymentMode: String? = null,
    val amount: Double? = null,
    val quoteVersion: Long? = null
)

@Entity(tableName = "vehicles", primaryKeys = ["accountId", "licensePlate"])
data class Vehicle(
    val licensePlate: String,
    val type: String, // "Car", "SUV", "Bike"
    val accountId: String = ""
)

@Entity(
    tableName = "wallet_accounts",
    indices = [Index(value = ["walletId"], unique = true), Index(value = ["userId"], unique = true)]
)
data class WalletAccount(
    @PrimaryKey val accountId: String,
    val walletId: Long,
    val userId: Long,
    val availableMinor: Long,
    val heldMinor: Long?,
    val currency: String,
    val version: Long?,
    val updatedAt: Long
)

// Persist the unresolved intent across restarts, without a checkout URL or payment credentials.
@Entity(tableName = "wallet_topups")
data class WalletTopUp(
    @PrimaryKey val accountId: String,
    val requestKey: String,
    val amountMinor: Long,
    val sessionId: String? = null
)

@Entity(
    tableName = "wallet_transactions",
    indices = [Index(value = ["accountId", "serverId"], unique = true)]
)
data class WalletTransaction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Double,
    val type: String, // "CREDIT", "DEBIT", "ESCROW_HOLD", "ESCROW_RELEASE"
    val description: String,
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "''") val accountId: String = "",
    val serverId: Long? = null,
    val amountMinor: Long? = null,
    val currency: String? = null,
    val direction: String? = null,
    val bookingId: Long? = null,
    val reference: String? = null,
    val operationKey: String? = null,
    val status: String? = null
)

@Entity(
    tableName = "notifications",
    indices = [Index(value = ["accountId", "serverId"], unique = true)]
)
data class NotificationItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    @ColumnInfo(defaultValue = "''") val accountId: String = "",
    val serverId: String? = null
)

@Entity(tableName = "user_profile")
data class UserProfile(
    @PrimaryKey val email: String,
    val name: String,
    val role: String, // "DRIVER", "OWNER", "ADMIN"
    val walletBalance: Double = 0.0, // Legacy mirror. Only WalletAccount represents verified funds.
    val isBiometricEnabled: Boolean = false,
    val vendorType: String? = null // "Independent" or "Organization"
)

@Dao
interface ParkingDao {
    @Query("SELECT * FROM parking_listings WHERE isPublic = 1 OR accountId = :accountId")
    fun getAll(accountId: String): Flow<List<ParkingListing>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(listings: List<ParkingListing>)

    @Update
    suspend fun update(listing: ParkingListing): Int

    @Query("UPDATE parking_listings SET ratePerHour = :rate, isAiPricingEnabled = :enabled WHERE id = :id AND accountId = :accountId")
    suspend fun updateRate(id: String, accountId: String, rate: Double, enabled: Boolean)

    @Query("""UPDATE parking_listings SET availableSlots = :slots
        WHERE id = :id AND (isPublic = 1 OR accountId = :accountId)
        AND availableSlots = :expected AND :slots BETWEEN 0 AND totalSlots""")
    suspend fun updateSlots(id: String, accountId: String, expected: Int, slots: Int): Int

    @Query("SELECT * FROM parking_listings WHERE id = :id AND (isPublic = 1 OR accountId = :accountId)")
    suspend fun getById(id: String, accountId: String): ParkingListing?
    
    @Query("DELETE FROM parking_listings WHERE id = :id AND accountId = :accountId")
    suspend fun deleteById(id: String, accountId: String)
}

@Dao
interface FacilityDao {
    @Query("SELECT * FROM facility_catalog WHERE accountId = :accountId AND role = :role ORDER BY serverId")
    fun catalog(accountId: String, role: String): Flow<List<FacilityRecord>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(rows: List<FacilityRecord>)

    @Query("DELETE FROM facility_catalog WHERE accountId = :accountId AND role = :role")
    suspend fun clear(accountId: String, role: String)

    @Query("DELETE FROM facility_catalog WHERE accountId = :accountId AND role = :role AND serverId = :id")
    suspend fun remove(accountId: String, role: String, id: Long)
}

@Dao
interface BookingDao {
    @Query("SELECT * FROM bookings WHERE accountId = :accountId AND visible = 1 ORDER BY id DESC")
    fun getAll(accountId: String): Flow<List<Booking>>

    @Insert
    suspend fun insert(booking: Booking): Long

    @Update
    suspend fun update(booking: Booking): Int

    @Query("SELECT * FROM bookings WHERE accountId = :accountId AND serverId = :serverId")
    suspend fun confirmed(accountId: String, serverId: Long): Booking?

    @Query("""SELECT EXISTS(SELECT 1 FROM bookings WHERE accountId = :accountId AND visible = 1
        AND serverId IS NOT NULL AND vehicleNo = :vehicle AND parkingId = :spot
        AND status IN ('PENDING', 'ACTIVE'))""")
    suspend fun alreadyReserved(accountId: String, spot: String, vehicle: String): Boolean

    @Query("SELECT serverUserId FROM bookings WHERE accountId = :accountId AND serverUserId IS NOT NULL LIMIT 1")
    suspend fun serverOwner(accountId: String): Long?

    @Query("UPDATE bookings SET visible = 0 WHERE accountId = :accountId AND serverId IS NOT NULL")
    suspend fun hideSnapshot(accountId: String)

    @Query("SELECT * FROM booking_attempts WHERE accountId = :accountId AND action = :action")
    suspend fun attempt(accountId: String, action: String): BookingAttempt?

    @Insert
    suspend fun begin(attempt: BookingAttempt)

    @Query("DELETE FROM booking_attempts WHERE accountId = :accountId AND action = :action AND requestKey = :key")
    suspend fun finish(accountId: String, action: String, key: String)

    @Query("SELECT * FROM bookings WHERE id = :id AND accountId = :accountId")
    suspend fun getById(id: Long, accountId: String): Booking?
}

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles WHERE accountId = :accountId ORDER BY licensePlate")
    fun getAll(accountId: String): Flow<List<Vehicle>>

    @Query("DELETE FROM vehicles WHERE accountId = :accountId")
    suspend fun clear(accountId: String)

    @Insert
    suspend fun insertConfirmed(vehicles: List<Vehicle>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(vehicle: Vehicle)

    @Delete
    suspend fun delete(vehicle: Vehicle)
}

@Dao
interface WalletDao {
    @Query("SELECT * FROM wallet_accounts WHERE accountId = :accountId")
    suspend fun account(accountId: String): WalletAccount?

    @Query("SELECT * FROM wallet_accounts WHERE accountId = :accountId")
    fun observeAccount(accountId: String): Flow<WalletAccount?>

    @Upsert
    suspend fun saveAccount(account: WalletAccount)

    @Query("""SELECT * FROM wallet_transactions WHERE accountId = :accountId AND serverId IS NOT NULL
        ORDER BY timestamp DESC, serverId DESC""")
    suspend fun entries(accountId: String): List<WalletTransaction>

    @Update
    suspend fun updateTransaction(tx: WalletTransaction): Int

    @Query("SELECT * FROM wallet_topups WHERE accountId = :accountId")
    suspend fun topUp(accountId: String): WalletTopUp?

    @Upsert
    suspend fun saveTopUp(attempt: WalletTopUp)

    @Query("DELETE FROM wallet_topups WHERE accountId = :accountId AND requestKey = :requestKey")
    suspend fun clearTopUp(accountId: String, requestKey: String): Int

    @Query("SELECT * FROM wallet_transactions WHERE accountId = :accountId ORDER BY timestamp DESC, id DESC")
    fun getAllTransactions(accountId: String): Flow<List<WalletTransaction>>

    @Query("SELECT EXISTS(SELECT 1 FROM wallet_transactions WHERE accountId = :accountId AND id = :id)")
    suspend fun hasTransaction(accountId: String, id: Long): Boolean

    @Insert
    suspend fun insertTransaction(tx: WalletTransaction)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications WHERE accountId = :accountId ORDER BY timestamp DESC, id DESC")
    fun getAll(accountId: String): Flow<List<NotificationItem>>

    @Query("SELECT * FROM notifications WHERE accountId = :accountId AND serverId IS NOT NULL")
    suspend fun remote(accountId: String): List<NotificationItem>

    @Insert
    suspend fun insert(notification: NotificationItem)

    @Update
    suspend fun update(notification: NotificationItem)

    @Query("DELETE FROM notifications WHERE accountId = :accountId AND serverId = :serverId")
    suspend fun remove(accountId: String, serverId: String)

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id AND accountId = :accountId AND serverId IS NULL")
    suspend fun markAsRead(id: Long, accountId: String)

    @Query("UPDATE notifications SET isRead = 1 WHERE accountId = :accountId AND serverId = :serverId")
    suspend fun confirmRead(accountId: String, serverId: String): Int
}

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE email = :email")
    fun getProfileFlow(email: String): Flow<UserProfile?>

    @Query("SELECT * FROM user_profile WHERE email = :email")
    suspend fun getProfile(email: String): UserProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProfile(profile: UserProfile)

    @Query("""UPDATE user_profile SET walletBalance = :balance
        WHERE email = :email AND walletBalance = :expected AND :balance >= 0""")
    suspend fun updateBalance(email: String, expected: Double, balance: Double): Int

    @Query("UPDATE user_profile SET isBiometricEnabled = :enabled WHERE email = :email")
    suspend fun updateBiometric(email: String, enabled: Boolean): Int
}

@Database(
    entities = [
        ParkingListing::class,
        FacilityRecord::class,
        Booking::class,
        BookingAttempt::class,
        Vehicle::class,
        WalletAccount::class,
        WalletTopUp::class,
        WalletTransaction::class,
        NotificationItem::class,
        UserProfile::class
    ],
    version = 7,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    // Serialize refreshes and writes across activities. Network calls never hold a Room transaction.
    internal val bookingSyncLock = Mutex()
    internal val facilitySyncLock = Mutex()
    internal val vehicleSyncLock = Mutex()
    internal val notificationSyncLock = Mutex()

    companion object {
        // V2 had no owner for these rows, even when just one profile remains.
        // The empty account is reserved for unassigned data and cannot sign in.
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (table in listOf("parking_listings", "bookings", "wallet_transactions", "notifications")) {
                    db.execSQL("ALTER TABLE $table ADD COLUMN accountId TEXT NOT NULL DEFAULT ''")
                }
                db.execSQL("ALTER TABLE parking_listings ADD COLUMN isPublic INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """CREATE TABLE vehicles_new (
                        licensePlate TEXT NOT NULL, type TEXT NOT NULL, accountId TEXT NOT NULL,
                        PRIMARY KEY(accountId, licensePlate))"""
                )
                db.execSQL("INSERT INTO vehicles_new SELECT licensePlate, type, '' FROM vehicles")
                db.execSQL("DROP TABLE vehicles")
                db.execSQL("ALTER TABLE vehicles_new RENAME TO vehicles")
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE bookings SET entryOtp = '', exitOtp = ''")
                db.execSQL("""UPDATE notifications SET message = substr(message, 1, instr(message, ' Check-in OTP is ') - 1)
                    WHERE title = 'Booking Reserved!' AND instr(message, ' Check-in OTP is ') > 0""")
                db.execSQL("ALTER TABLE bookings ADD COLUMN serverId INTEGER")
                db.execSQL("ALTER TABLE bookings ADD COLUMN serverUserId INTEGER")
                db.execSQL("ALTER TABLE bookings ADD COLUMN serverVersion INTEGER")
                db.execSQL("ALTER TABLE bookings ADD COLUMN paymentStatus TEXT")
                db.execSQL("ALTER TABLE bookings ADD COLUMN visible INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE UNIQUE INDEX index_bookings_accountId_serverId ON bookings(accountId, serverId)")
                db.execSQL("""CREATE TABLE booking_attempts (
                    accountId TEXT NOT NULL, action TEXT NOT NULL, requestKey TEXT NOT NULL,
                    spotId INTEGER, vehicle TEXT, startTime TEXT, endTime TEXT,
                    durationHours INTEGER, paymentMode TEXT, amount REAL, quoteVersion INTEGER,
                    PRIMARY KEY(accountId, action))""")
            }
        }

        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Keep every legacy row. Client-generated IDs and balances cannot prove settlement.
                db.execSQL("ALTER TABLE wallet_transactions ADD COLUMN serverId INTEGER")
                db.execSQL("ALTER TABLE wallet_transactions ADD COLUMN amountMinor INTEGER")
                db.execSQL("ALTER TABLE wallet_transactions ADD COLUMN currency TEXT")
                db.execSQL("ALTER TABLE wallet_transactions ADD COLUMN direction TEXT")
                db.execSQL("ALTER TABLE wallet_transactions ADD COLUMN bookingId INTEGER")
                db.execSQL("ALTER TABLE wallet_transactions ADD COLUMN reference TEXT")
                db.execSQL("ALTER TABLE wallet_transactions ADD COLUMN operationKey TEXT")
                db.execSQL("ALTER TABLE wallet_transactions ADD COLUMN status TEXT")
                db.execSQL("""CREATE UNIQUE INDEX index_wallet_transactions_accountId_serverId
                    ON wallet_transactions(accountId, serverId)""")
                db.execSQL("""CREATE TABLE wallet_accounts (
                    accountId TEXT NOT NULL PRIMARY KEY, walletId INTEGER NOT NULL, userId INTEGER NOT NULL,
                    availableMinor INTEGER NOT NULL, heldMinor INTEGER, currency TEXT NOT NULL,
                    version INTEGER, updatedAt INTEGER NOT NULL)""")
                db.execSQL("CREATE UNIQUE INDEX index_wallet_accounts_walletId ON wallet_accounts(walletId)")
                db.execSQL("CREATE UNIQUE INDEX index_wallet_accounts_userId ON wallet_accounts(userId)")
                db.execSQL("""CREATE TABLE wallet_topups (
                    accountId TEXT NOT NULL PRIMARY KEY, requestKey TEXT NOT NULL,
                    amountMinor INTEGER NOT NULL, sessionId TEXT)""")
            }
        }

        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // v5 rows cannot prove ownership or server membership. Leave them intact
                // for booking history and start each verified catalog empty.
                db.execSQL("""CREATE TABLE IF NOT EXISTS facility_catalog (
                    accountId TEXT NOT NULL, role TEXT NOT NULL, serverId INTEGER NOT NULL,
                    name TEXT NOT NULL, latitude REAL NOT NULL, longitude REAL NOT NULL,
                    basePrice REAL NOT NULL, multiplier REAL NOT NULL, capacity INTEGER NOT NULL,
                    availableSlots INTEGER, available INTEGER NOT NULL, version TEXT,
                    address TEXT NOT NULL, escrowSupported INTEGER NOT NULL, ownerId INTEGER,
                    PRIMARY KEY(accountId, role, serverId))""")
            }
        }

        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Existing IDs are device-local. NULL keeps them out of remote refresh and PATCH.
                db.execSQL("ALTER TABLE notifications ADD COLUMN serverId TEXT")
                db.execSQL("""CREATE UNIQUE INDEX index_notifications_accountId_serverId
                    ON notifications(accountId, serverId)""")
            }
        }

        internal fun open(context: Context, name: String): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .build()

        @Volatile private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: open(context, "opacly_database").also { instance = it }
        }
    }

    abstract fun parkingDao(): ParkingDao
    abstract fun facilityDao(): FacilityDao
    abstract fun bookingDao(): BookingDao
    abstract fun vehicleDao(): VehicleDao
    abstract fun walletDao(): WalletDao
    abstract fun notificationDao(): NotificationDao
    abstract fun userProfileDao(): UserProfileDao
}

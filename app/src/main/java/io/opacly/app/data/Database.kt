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

@Entity(tableName = "wallet_transactions")
data class WalletTransaction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Double,
    val type: String, // "CREDIT", "DEBIT", "ESCROW_HOLD", "ESCROW_RELEASE"
    val description: String,
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "''") val accountId: String = ""
)

@Entity(tableName = "notifications")
data class NotificationItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    @ColumnInfo(defaultValue = "''") val accountId: String = ""
)

@Entity(tableName = "user_profile")
data class UserProfile(
    @PrimaryKey val email: String,
    val name: String,
    val role: String, // "DRIVER", "OWNER", "ADMIN"
    val walletBalance: Double = 1000.0,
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
    @Query("SELECT * FROM vehicles WHERE accountId = :accountId")
    fun getAll(accountId: String): Flow<List<Vehicle>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(vehicle: Vehicle)

    @Delete
    suspend fun delete(vehicle: Vehicle)
}

@Dao
interface WalletDao {
    @Query("SELECT * FROM wallet_transactions WHERE accountId = :accountId ORDER BY timestamp DESC, id DESC")
    fun getAllTransactions(accountId: String): Flow<List<WalletTransaction>>

    @Query("SELECT EXISTS(SELECT 1 FROM wallet_transactions WHERE accountId = :accountId AND id = :id)")
    suspend fun hasTransaction(accountId: String, id: Long): Boolean

    @Insert
    suspend fun insertTransaction(tx: WalletTransaction)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications WHERE accountId = :accountId ORDER BY id DESC")
    fun getAll(accountId: String): Flow<List<NotificationItem>>

    @Insert
    suspend fun insert(notification: NotificationItem)

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id AND accountId = :accountId")
    suspend fun markAsRead(id: Long, accountId: String)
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
        Booking::class,
        BookingAttempt::class,
        Vehicle::class,
        WalletTransaction::class,
        NotificationItem::class,
        UserProfile::class
    ],
    version = 4,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    // Serialize refreshes and writes across activities. Network calls never hold a Room transaction.
    internal val bookingSyncLock = Mutex()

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

        internal fun open(context: Context, name: String): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                .build()

        @Volatile private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: open(context, "opacly_database").also { instance = it }
        }
    }

    abstract fun parkingDao(): ParkingDao
    abstract fun bookingDao(): BookingDao
    abstract fun vehicleDao(): VehicleDao
    abstract fun walletDao(): WalletDao
    abstract fun notificationDao(): NotificationDao
    abstract fun userProfileDao(): UserProfileDao
}

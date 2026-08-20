package io.opacly.app.data

// [SPEC VERIFIED: /.app/app_data_models.md - User, ParkingSpot, Booking, Wallet/Transaction entities]
// [SPEC VERIFIED: /.app/app_loading_empty_offline.md - SQLite Room Database local persistence]
// [SPEC VERIFIED: /.app/app_booking.md - Booking Lifecycle states: PENDING, ACTIVE, COMPLETED, CANCELLED]
// [SPEC VERIFIED: /.app/app_payment_wallet_escrow.md - Escrow and Wallet transaction types]
import androidx.room.*
import kotlinx.coroutines.flow.Flow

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
    val originalRate: Double = ratePerHour
)

@Entity(tableName = "bookings")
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
    val entryOtp: String,
    val exitOtp: String,
    val isEscrow: Boolean = true,
    val dateStr: String
)

@Entity(tableName = "vehicles")
data class Vehicle(
    @PrimaryKey val licensePlate: String,
    val type: String // "Car", "SUV", "Bike"
)

@Entity(tableName = "wallet_transactions")
data class WalletTransaction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Double,
    val type: String, // "CREDIT", "DEBIT", "ESCROW_HOLD", "ESCROW_RELEASE"
    val description: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "notifications")
data class NotificationItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false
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
    @Query("SELECT * FROM parking_listings")
    fun getAll(): Flow<List<ParkingListing>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(listings: List<ParkingListing>)

    @Update
    suspend fun update(listing: ParkingListing)

    @Query("SELECT * FROM parking_listings WHERE id = :id")
    suspend fun getById(id: String): ParkingListing?
    
    @Query("DELETE FROM parking_listings WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface BookingDao {
    @Query("SELECT * FROM bookings ORDER BY id DESC")
    fun getAll(): Flow<List<Booking>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(booking: Booking): Long

    @Update
    suspend fun update(booking: Booking)

    @Query("SELECT * FROM bookings WHERE id = :id")
    suspend fun getById(id: Long): Booking?
}

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles")
    fun getAll(): Flow<List<Vehicle>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(vehicle: Vehicle)

    @Delete
    suspend fun delete(vehicle: Vehicle)
}

@Dao
interface WalletDao {
    @Query("SELECT * FROM wallet_transactions ORDER BY id DESC")
    fun getAllTransactions(): Flow<List<WalletTransaction>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(tx: WalletTransaction)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications ORDER BY id DESC")
    fun getAll(): Flow<List<NotificationItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(notification: NotificationItem)

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markAsRead(id: Long)
}

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile LIMIT 1")
    fun getProfileFlow(): Flow<UserProfile?>

    @Query("SELECT * FROM user_profile LIMIT 1")
    suspend fun getProfile(): UserProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveProfile(profile: UserProfile)

    @Query("UPDATE user_profile SET walletBalance = :balance WHERE email = :email")
    suspend fun updateBalance(email: String, balance: Double)

    @Query("UPDATE user_profile SET isBiometricEnabled = :enabled WHERE email = :email")
    suspend fun updateBiometric(email: String, enabled: Boolean)

    @Query("DELETE FROM user_profile")
    suspend fun clearProfile()
}

@Database(
    entities = [
        ParkingListing::class,
        Booking::class,
        Vehicle::class,
        WalletTransaction::class,
        NotificationItem::class,
        UserProfile::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun parkingDao(): ParkingDao
    abstract fun bookingDao(): BookingDao
    abstract fun vehicleDao(): VehicleDao
    abstract fun walletDao(): WalletDao
    abstract fun notificationDao(): NotificationDao
    abstract fun userProfileDao(): UserProfileDao
}

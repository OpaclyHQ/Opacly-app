package com.example.data

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

class ParkingRepository private constructor(context: Context) {

    private val database: AppDatabase = Room.databaseBuilder(
        context.applicationContext,
        AppDatabase::class.java,
        "opacly_database"
    ).fallbackToDestructiveMigration().build()

    val parkingListings: Flow<List<ParkingListing>> = database.parkingDao().getAll()
    val bookings: Flow<List<Booking>> = database.bookingDao().getAll()
    val vehicles: Flow<List<Vehicle>> = database.vehicleDao().getAll()
    val walletTransactions: Flow<List<WalletTransaction>> = database.walletDao().getAllTransactions()
    val notifications: Flow<List<NotificationItem>> = database.notificationDao().getAll()
    val userProfile: Flow<UserProfile?> = database.userProfileDao().getProfileFlow()

    companion object {
        @Volatile
        private var INSTANCE: ParkingRepository? = null

        fun getInstance(context: Context): ParkingRepository {
            return INSTANCE ?: synchronized(this) {
                val instance = ParkingRepository(context)
                INSTANCE = instance
                instance
            }
        }
    }

    init {
        // Seed database asynchronously on initialization
        CoroutineScope(Dispatchers.IO).launch {
            seedDatabase()
        }
    }

    private suspend fun seedDatabase() {
        val listingsFlow = database.parkingDao().getAll()
        val existingListings = listingsFlow.firstOrNull() ?: emptyList()
        if (existingListings.isEmpty()) {
            val defaultListings = listOf(
                ParkingListing("cp_delhi", "Connaught Place Block A", "Block A, Connaught Place, New Delhi, Delhi 110001", 28.6304, 77.2177, 40.0, 50, 32),
                ParkingListing("ind_blr", "Indiranagar Double Road", "Double Road, Indiranagar, Bengaluru, Karnataka 560038", 12.9716, 77.6412, 30.0, 30, 14),
                ParkingListing("phoenix_mum", "Phoenix Palladium Mall", "Senapati Bapat Marg, Lower Parel, Mumbai, Maharashtra 400013", 18.9926, 72.8247, 60.0, 120, 88),
                ParkingListing("hitech_hyd", "Hitech City Metro Station", "Hitech City, Madhapur, Hyderabad, Telangana 500081", 17.4483, 78.3741, 25.0, 80, 22),
                ParkingListing("apollo_chn", "Apollo Hospital Parking", "Greams Road, Thousand Lights, Chennai, Tamil Nadu 600006", 13.0601, 80.2520, 35.0, 40, 8),
                ParkingListing("amb_ggn", "Ambiance Mall", "NH 8, Ambience Island, Gurugram, Haryana 122002", 28.5034, 77.0978, 50.0, 150, 105)
            )
            database.parkingDao().insertAll(defaultListings)
        }

        val existingProfile = database.userProfileDao().getProfile()
        if (existingProfile == null) {
            val defaultProfile = UserProfile(
                email = "dharmendrakumar50072@gmail.com",
                name = "Dharmendra Kumar",
                role = "DRIVER",
                walletBalance = 1500.0,
                isBiometricEnabled = false
            )
            database.userProfileDao().saveProfile(defaultProfile)

            // Seed default vehicle
            database.vehicleDao().insert(Vehicle("DL-3C-CA-9988", "Car"))
            database.vehicleDao().insert(Vehicle("MH-12-PQ-4567", "SUV"))

            // Seed initial notifications
            database.notificationDao().insert(NotificationItem(
                title = "Welcome to OPACLY!",
                message = "Explore India's smart, AI-powered parking ecosystem. ₹1500 has been credited to your digital wallet."
            ))

            // Seed initial wallet transactions
            database.walletDao().insertTransaction(WalletTransaction(
                amount = 1500.0,
                type = "CREDIT",
                description = "Welcome Sign-up Bonus Credit"
            ))
        }
    }

    // --- User Profile Functions ---
    suspend fun saveProfile(profile: UserProfile) = withContext(Dispatchers.IO) {
        database.userProfileDao().saveProfile(profile)
    }

    suspend fun getProfile(): UserProfile? = withContext(Dispatchers.IO) {
        database.userProfileDao().getProfile()
    }

    suspend fun updateBiometric(email: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        database.userProfileDao().updateBiometric(email, enabled)
    }

    // --- Listing Functions ---
    suspend fun addListing(listing: ParkingListing) = withContext(Dispatchers.IO) {
        database.parkingDao().insertAll(listOf(listing))
        database.notificationDao().insert(NotificationItem(
            title = "New Listing Registered",
            message = "Your parking facility '${listing.name}' has been successfully registered on the OPACLY network."
        ))
    }

    suspend fun deleteListing(id: String) = withContext(Dispatchers.IO) {
        database.parkingDao().deleteById(id)
    }

    suspend fun updateListing(listing: ParkingListing) = withContext(Dispatchers.IO) {
        database.parkingDao().update(listing)
    }

    // --- Vehicle Functions ---
    suspend fun addVehicle(vehicle: Vehicle) = withContext(Dispatchers.IO) {
        database.vehicleDao().insert(vehicle)
    }

    suspend fun deleteVehicle(vehicle: Vehicle) = withContext(Dispatchers.IO) {
        database.vehicleDao().delete(vehicle)
    }

    // --- Booking Functions ---
    suspend fun createBooking(
        parkingId: String,
        vehicleNo: String,
        fromTime: String,
        toTime: String,
        amount: Double,
        isEscrow: Boolean = true
    ): Long = withContext(Dispatchers.IO) {
        val listing = database.parkingDao().getById(parkingId) ?: return@withContext -1L
        
        // Generate a 4-digit OTP
        val random = Random()
        val entryOtp = String.format("%04d", random.nextInt(10000))
        val exitOtp = String.format("%04d", random.nextInt(10000))
        
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val dateStr = dateFormat.format(Date())

        val booking = Booking(
            parkingId = parkingId,
            parkingName = listing.name,
            vehicleNo = vehicleNo,
            fromTime = fromTime,
            toTime = toTime,
            amount = amount,
            status = "PENDING",
            entryOtp = entryOtp,
            exitOtp = exitOtp,
            isEscrow = isEscrow,
            dateStr = dateStr
        )

        val bookingId = database.bookingDao().insert(booking)

        // Handle wallet transactions and escrow holds
        val profile = database.userProfileDao().getProfile()
        if (profile != null) {
            val newBalance = profile.walletBalance - amount
            database.userProfileDao().updateBalance(profile.email, newBalance)
            
            if (isEscrow) {
                database.walletDao().insertTransaction(WalletTransaction(
                    amount = amount,
                    type = "ESCROW_HOLD",
                    description = "Escrow Lock: Booking #${bookingId} at ${listing.name}"
                ))
            } else {
                database.walletDao().insertTransaction(WalletTransaction(
                    amount = amount,
                    type = "DEBIT",
                    description = "Direct Pay: Booking #${bookingId} at ${listing.name}"
                ))
            }
        }

        // Update slots
        if (listing.availableSlots > 0) {
            database.parkingDao().update(listing.copy(availableSlots = listing.availableSlots - 1))
        }

        // Trigger Notification
        database.notificationDao().insert(NotificationItem(
            title = "Booking Reserved!",
            message = "Booking #${bookingId} confirmed at ${listing.name}. Check-in OTP is ${entryOtp}."
        ))

        return@withContext bookingId
    }

    suspend fun verifyVehicleEntry(bookingId: Long, enteredOtp: String): Boolean = withContext(Dispatchers.IO) {
        val booking = database.bookingDao().getById(bookingId) ?: return@withContext false
        if (booking.status == "PENDING" && booking.entryOtp == enteredOtp) {
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            val currentTime = sdf.format(Date())
            
            val updatedBooking = booking.copy(
                status = "ACTIVE",
                entryTime = currentTime
            )
            database.bookingDao().update(updatedBooking)

            database.notificationDao().insert(NotificationItem(
                title = "Vehicle Checked In",
                message = "Vehicle ${booking.vehicleNo} successfully entered ${booking.parkingName} at ${currentTime}."
            ))
            return@withContext true
        }
        return@withContext false
    }

    suspend fun verifyVehicleExit(bookingId: Long, enteredOtp: String): Boolean = withContext(Dispatchers.IO) {
        val booking = database.bookingDao().getById(bookingId) ?: return@withContext false
        if (booking.status == "ACTIVE" && booking.exitOtp == enteredOtp) {
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            val currentTime = sdf.format(Date())
            
            val updatedBooking = booking.copy(
                status = "COMPLETED",
                exitTime = currentTime
            )
            database.bookingDao().update(updatedBooking)

            // Release escrow to owner
            if (booking.isEscrow) {
                database.walletDao().insertTransaction(WalletTransaction(
                    amount = booking.amount,
                    type = "ESCROW_RELEASE",
                    description = "Escrow Released: Booking #${bookingId} payment sent to operator"
                ))
            }

            // Free the slot
            val listing = database.parkingDao().getById(booking.parkingId)
            if (listing != null) {
                database.parkingDao().update(listing.copy(availableSlots = listing.availableSlots + 1))
            }

            database.notificationDao().insert(NotificationItem(
                title = "Vehicle Checked Out",
                message = "Vehicle ${booking.vehicleNo} exited ${booking.parkingName} at ${currentTime}. Transaction Completed!"
            ))
            return@withContext true
        }
        return@withContext false
    }

    suspend fun cancelBooking(bookingId: Long) = withContext(Dispatchers.IO) {
        val booking = database.bookingDao().getById(bookingId) ?: return@withContext
        if (booking.status == "PENDING") {
            val updatedBooking = booking.copy(status = "CANCELLED")
            database.bookingDao().update(updatedBooking)

            // Refund wallet
            val profile = database.userProfileDao().getProfile()
            if (profile != null) {
                val newBalance = profile.walletBalance + booking.amount
                database.userProfileDao().updateBalance(profile.email, newBalance)

                database.walletDao().insertTransaction(WalletTransaction(
                    amount = booking.amount,
                    type = "CREDIT",
                    description = "Refund: Cancelled Booking #${bookingId}"
                ))
            }

            // Free the slot
            val listing = database.parkingDao().getById(booking.parkingId)
            if (listing != null) {
                database.parkingDao().update(listing.copy(availableSlots = listing.availableSlots + 1))
            }

            database.notificationDao().insert(NotificationItem(
                title = "Booking Cancelled",
                message = "Your booking #${bookingId} has been cancelled and ₹${booking.amount} refunded to your wallet."
            ))
        }
    }

    // --- Wallet Functions ---
    suspend fun addWalletFunds(amount: Double) = withContext(Dispatchers.IO) {
        val profile = database.userProfileDao().getProfile()
        if (profile != null) {
            val newBalance = profile.walletBalance + amount
            database.userProfileDao().updateBalance(profile.email, newBalance)

            database.walletDao().insertTransaction(WalletTransaction(
                amount = amount,
                type = "CREDIT",
                description = "Self Wallet Reload"
            ))

            database.notificationDao().insert(NotificationItem(
                title = "Wallet Reloaded",
                message = "₹${amount} successfully credited to your OPACLY digital wallet."
            ))
        }
    }
}

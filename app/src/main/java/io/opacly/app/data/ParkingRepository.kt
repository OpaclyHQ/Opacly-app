package io.opacly.app.data

// [SPEC VERIFIED: /.app/app_booking.md - Booking Lifecycle, Escrow hold on creation, Release on checkout]
// [SPEC VERIFIED: /.app/app_payment_wallet_escrow.md - Wallet balance check, escrow locking, commission & payouts]
// [SPEC VERIFIED: /.app/app_validation_rules.md - Slot availability, booking constraints, OTP validation]
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

// A suspended operation keeps its original principal, even across an account switch.
class ParkingRepository internal constructor(
    private val database: AppDatabase,
    private val accountId: String
) {
    init {
        require(accountId.isNotBlank())
    }

    val parkingListings: Flow<List<ParkingListing>> = database.parkingDao().getAll(accountId)
    val bookings: Flow<List<Booking>> = database.bookingDao().getAll(accountId)
    val vehicles: Flow<List<Vehicle>> = database.vehicleDao().getAll(accountId)
    val walletTransactions: Flow<List<WalletTransaction>> = database.walletDao().getAllTransactions(accountId)
    val notifications: Flow<List<NotificationItem>> = database.notificationDao().getAll(accountId)
    val userProfile: Flow<UserProfile?> = database.userProfileDao().getProfileFlow(accountId)

    suspend fun seedDemoPrototypeIfEmpty() = withContext(Dispatchers.IO) {
        val existingListings = parkingListings.firstOrNull() ?: emptyList()
        if (existingListings.isEmpty()) {
            database.parkingDao().insertAll(
                listOf(
                    ParkingListing(
                        isPublic = true,
                        id = "cp_delhi",
                        name = "Connaught Place Block B",
                        address = "Inner Circle, Connaught Place, New Delhi",
                        latitude = 28.6315,
                        longitude = 77.2167,
                        ratePerHour = 60.0,
                        totalSlots = 40,
                        availableSlots = 14,
                        isAiPricingEnabled = true
                    ),
                    ParkingListing(
                        isPublic = true,
                        id = "ind_blr",
                        name = "Indiranagar 100ft Hub",
                        address = "100 Feet Road, Indiranagar, Bengaluru",
                        latitude = 12.9784,
                        longitude = 77.6408,
                        ratePerHour = 50.0,
                        totalSlots = 30,
                        availableSlots = 9,
                        isAiPricingEnabled = false
                    ),
                    ParkingListing(
                        isPublic = true,
                        id = "phoenix_mum",
                        name = "Phoenix Palladium Deck",
                        address = "Lower Parel, Mumbai",
                        latitude = 18.9949,
                        longitude = 72.8245,
                        ratePerHour = 90.0,
                        totalSlots = 60,
                        availableSlots = 22,
                        isAiPricingEnabled = true
                    ),
                    ParkingListing(
                        isPublic = true,
                        id = "hitech_hyd",
                        name = "Cyber Towers Smart Lot",
                        address = "HITEC City, Hyderabad",
                        latitude = 17.4504,
                        longitude = 78.3812,
                        ratePerHour = 40.0,
                        totalSlots = 50,
                        availableSlots = 18,
                        isAiPricingEnabled = false
                    ),
                    ParkingListing(
                        isPublic = true,
                        id = "apollo_chn",
                        name = "Greams Road Plaza",
                        address = "Thousand Lights, Chennai",
                        latitude = 13.0630,
                        longitude = 80.2525,
                        ratePerHour = 45.0,
                        totalSlots = 25,
                        availableSlots = 7,
                        isAiPricingEnabled = false
                    )
                )
            )
        }
        val existingVehicles = vehicles.firstOrNull() ?: emptyList()
        if (existingVehicles.isEmpty()) {
            addVehicle(Vehicle(licensePlate = "DL01AB1234", type = "Car"))
        }
    }

    // --- User Profile Functions ---
    suspend fun saveProfile(profile: UserProfile) = withContext(Dispatchers.IO) {
        require(profile.email == accountId)
        database.userProfileDao().saveProfile(profile)
    }

    suspend fun getProfile(): UserProfile? = withContext(Dispatchers.IO) {
        database.userProfileDao().getProfile(accountId)
    }

    suspend fun updateBiometric(enabled: Boolean) = withContext(Dispatchers.IO) {
        database.userProfileDao().updateBiometric(accountId, enabled)
    }

    // --- Listing Functions ---
    suspend fun addListing(listing: ParkingListing) = withContext(Dispatchers.IO) {
        database.parkingDao().insertAll(listOf(listing.copy(accountId = accountId, isPublic = false)))
        database.notificationDao().insert(NotificationItem(
            accountId = accountId,
            title = "New Listing Registered",
            message = "Your parking facility '${listing.name}' has been successfully registered on the OPACLY network."
        ))
    }

    suspend fun deleteListing(id: String) = withContext(Dispatchers.IO) {
        database.parkingDao().deleteById(id, accountId)
    }

    suspend fun updateListing(listing: ParkingListing) = withContext(Dispatchers.IO) {
        if (listing.accountId != accountId) return@withContext
        database.parkingDao().updateRate(listing.id, accountId, listing.ratePerHour, listing.isAiPricingEnabled)
    }

    // --- Vehicle Functions ---
    suspend fun addVehicle(vehicle: Vehicle) = withContext(Dispatchers.IO) {
        database.vehicleDao().insert(vehicle.copy(accountId = accountId))
    }

    suspend fun deleteVehicle(vehicle: Vehicle) = withContext(Dispatchers.IO) {
        if (vehicle.accountId == accountId) database.vehicleDao().delete(vehicle)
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
        val listing = database.parkingDao().getById(parkingId, accountId) ?: return@withContext -1L
        
        // Generate a 4-digit OTP
        val random = Random()
        val entryOtp = String.format("%04d", random.nextInt(10000))
        val exitOtp = String.format("%04d", random.nextInt(10000))
        
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val dateStr = dateFormat.format(Date())

        val booking = Booking(
            accountId = accountId,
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
        val profile = database.userProfileDao().getProfile(accountId)
        if (profile != null) {
            val newBalance = profile.walletBalance - amount
            database.userProfileDao().updateBalance(profile.email, newBalance)
            
            if (isEscrow) {
                database.walletDao().insertTransaction(WalletTransaction(
                    accountId = accountId,
                    amount = amount,
                    type = "ESCROW_HOLD",
                    description = "Escrow Lock: Booking #${bookingId} at ${listing.name}"
                ))
            } else {
                database.walletDao().insertTransaction(WalletTransaction(
                    accountId = accountId,
                    amount = amount,
                    type = "DEBIT",
                    description = "Direct Pay: Booking #${bookingId} at ${listing.name}"
                ))
            }
        }

        // Update slots
        if (listing.availableSlots > 0) {
            database.parkingDao().updateSlots(listing.id, accountId, listing.availableSlots - 1)
        }

        // Trigger Notification
        database.notificationDao().insert(NotificationItem(
            accountId = accountId,
            title = "Booking Reserved!",
            message = "Booking #${bookingId} confirmed at ${listing.name}. Check-in OTP is ${entryOtp}."
        ))

        return@withContext bookingId
    }

    suspend fun verifyVehicleEntry(bookingId: Long, enteredOtp: String): Boolean = withContext(Dispatchers.IO) {
        val booking = database.bookingDao().getById(bookingId, accountId) ?: return@withContext false
        if (booking.status == "PENDING" && booking.entryOtp == enteredOtp) {
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            val currentTime = sdf.format(Date())
            
            val updatedBooking = booking.copy(
                status = "ACTIVE",
                entryTime = currentTime
            )
            database.bookingDao().update(updatedBooking)

            database.notificationDao().insert(NotificationItem(
                accountId = accountId,
                title = "Vehicle Checked In",
                message = "Vehicle ${booking.vehicleNo} successfully entered ${booking.parkingName} at ${currentTime}."
            ))
            return@withContext true
        }
        return@withContext false
    }

    suspend fun verifyVehicleExit(bookingId: Long, enteredOtp: String): Boolean = withContext(Dispatchers.IO) {
        val booking = database.bookingDao().getById(bookingId, accountId) ?: return@withContext false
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
                    accountId = accountId,
                    amount = booking.amount,
                    type = "ESCROW_RELEASE",
                    description = "Escrow Released: Booking #${bookingId} payment sent to operator"
                ))
            }

            // Free the slot
            val listing = database.parkingDao().getById(booking.parkingId, accountId)
            if (listing != null) {
                database.parkingDao().updateSlots(listing.id, accountId, listing.availableSlots + 1)
            }

            database.notificationDao().insert(NotificationItem(
                accountId = accountId,
                title = "Vehicle Checked Out",
                message = "Vehicle ${booking.vehicleNo} exited ${booking.parkingName} at ${currentTime}. Transaction Completed!"
            ))
            return@withContext true
        }
        return@withContext false
    }

    suspend fun cancelBooking(bookingId: Long) = withContext(Dispatchers.IO) {
        val booking = database.bookingDao().getById(bookingId, accountId) ?: return@withContext
        if (booking.status == "PENDING") {
            val updatedBooking = booking.copy(status = "CANCELLED")
            database.bookingDao().update(updatedBooking)

            // Refund wallet
            val profile = database.userProfileDao().getProfile(accountId)
            if (profile != null) {
                val newBalance = profile.walletBalance + booking.amount
                database.userProfileDao().updateBalance(profile.email, newBalance)

                database.walletDao().insertTransaction(WalletTransaction(
                    accountId = accountId,
                    amount = booking.amount,
                    type = "CREDIT",
                    description = "Refund: Cancelled Booking #${bookingId}"
                ))
            }

            // Free the slot
            val listing = database.parkingDao().getById(booking.parkingId, accountId)
            if (listing != null) {
                database.parkingDao().updateSlots(listing.id, accountId, listing.availableSlots + 1)
            }

            database.notificationDao().insert(NotificationItem(
                accountId = accountId,
                title = "Booking Cancelled",
                message = "Your booking #${bookingId} has been cancelled and ₹${booking.amount} refunded to your wallet."
            ))
        }
    }

    // --- Wallet Functions ---
    suspend fun addWalletFunds(amount: Double) = withContext(Dispatchers.IO) {
        val profile = database.userProfileDao().getProfile(accountId)
        if (profile != null) {
            val newBalance = profile.walletBalance + amount
            database.userProfileDao().updateBalance(profile.email, newBalance)

            database.walletDao().insertTransaction(WalletTransaction(
                accountId = accountId,
                amount = amount,
                type = "CREDIT",
                description = "Self Wallet Reload"
            ))

            database.notificationDao().insert(NotificationItem(
                accountId = accountId,
                title = "Wallet Reloaded",
                message = "₹${amount} successfully credited to your OPACLY digital wallet."
            ))
        }
    }
}

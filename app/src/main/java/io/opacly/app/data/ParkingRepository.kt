package io.opacly.app.data

// [SPEC VERIFIED: /.app/app_booking.md - Booking Lifecycle, Escrow hold on creation, Release on checkout]
// [SPEC VERIFIED: /.app/app_payment_wallet_escrow.md - Wallet balance check, escrow locking, commission & payouts]
// [SPEC VERIFIED: /.app/app_validation_rules.md - Slot availability, booking constraints, OTP validation]
import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.*

// The sync caller supplies absolute totals and a globally unique positive numeric operation ID.
// Reserve negative ledger keys for confirmations so Room's generated local IDs stay disjoint.
data class LedgerConfirmation(
    val operationId: Long,
    val walletBalance: Double,
    val availableSlots: Int? = null
)

private class MutationRejected(message: String) : Exception(message)

private fun reject(message: String): Nothing = throw MutationRejected(message)

private fun Int.requireOneChange() {
    if (this != 1) reject("The booking or balance changed. Please try again.")
}

private fun validateAmount(amount: Double) {
    if (!amount.isFinite() || amount <= 0.0) reject("Enter a positive amount.")
}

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
    suspend fun saveProfile(profile: UserProfile) = database.withTransaction {
        require(profile.email == accountId)
        // Sync and role refreshes must never overwrite the device's verified lock policy.
        val dao = database.userProfileDao()
        val enabled = dao.getProfile(accountId)?.isBiometricEnabled ?: false
        dao.saveProfile(profile.copy(isBiometricEnabled = enabled))
    }

    suspend fun getProfile(): UserProfile? = withContext(Dispatchers.IO) {
        database.userProfileDao().getProfile(accountId)
    }

    internal suspend fun updateBiometric(enabled: Boolean) = withContext(Dispatchers.IO) {
        check(database.userProfileDao().updateBiometric(accountId, enabled) == 1)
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

    suspend fun upsertListings(listings: List<ParkingListing>) = withContext(Dispatchers.IO) {
        if (listings.isEmpty()) return@withContext
        database.parkingDao().insertAll(listings)
    }

    suspend fun markNotificationRead(id: Long) = withContext(Dispatchers.IO) {
        database.notificationDao().markAsRead(id, accountId)
    }

    suspend fun hasActiveBookingForVehicle(licensePlate: String): Boolean = withContext(Dispatchers.IO) {
        val currentBookings = bookings.firstOrNull() ?: emptyList()
        currentBookings.any {
            it.vehicleNo.equals(licensePlate, ignoreCase = true) &&
                (it.status == "PENDING" || it.status == "ACTIVE")
        }
    }

    // --- Vehicle Functions ---
    suspend fun addVehicle(vehicle: Vehicle) = withContext(Dispatchers.IO) {
        database.vehicleDao().insert(vehicle.copy(accountId = accountId))
    }

    suspend fun deleteVehicle(vehicle: Vehicle) = withContext(Dispatchers.IO) {
        if (vehicle.accountId == accountId) database.vehicleDao().delete(vehicle)
    }

    // --- Booking Functions ---
    // A rejection must escape withTransaction before it becomes a Result, even after a write.
    private suspend fun <T> mutate(
        confirmation: LedgerConfirmation? = null,
        action: suspend (UserProfile) -> T
    ): Result<T> = try {
        Result.success(database.withTransaction {
            val profile = database.userProfileDao().getProfile(accountId)
                ?: reject("Your profile is unavailable. Please sign in again.")
            if (!profile.walletBalance.isFinite() || profile.walletBalance < 0.0) {
                reject("Your wallet balance is invalid.")
            }
            if (confirmation != null) {
                if (confirmation.operationId <= 0 || !confirmation.walletBalance.isFinite() ||
                    confirmation.walletBalance < 0.0
                ) reject("Invalid wallet confirmation.")
                if (database.walletDao().hasTransaction(accountId, -confirmation.operationId)) {
                    reject("This wallet operation was already applied.")
                }
            }
            action(profile)
        })
    } catch (failure: MutationRejected) {
        Result.failure(failure)
    } catch (failure: SQLiteException) {
        Result.failure(IllegalStateException("Could not save changes. Please try again.", failure))
    }

    private suspend fun bookingForTransition(id: Long, expected: String): Booking {
        val booking = database.bookingDao().getById(id, accountId) ?: reject("Booking unavailable.")
        if (booking.status != expected) reject("This booking is no longer $expected.")
        validateAmount(booking.amount)
        return booking
    }

    private suspend fun listingFor(
        id: String, reserving: Boolean, confirmation: LedgerConfirmation?
    ): ParkingListing {
        val listing = database.parkingDao().getById(id, accountId) ?: reject("Parking space unavailable.")
        if (listing.availableSlots !in 0..listing.totalSlots) reject("Invalid parking capacity.")
        if (reserving && listing.availableSlots == 0) reject("No parking slots remain.")
        if (!reserving && listing.availableSlots == listing.totalSlots) reject("No reserved slot to release.")
        if (confirmation != null) {
            val slots = confirmation.availableSlots ?: reject("Missing confirmed capacity.")
            if (slots !in 0..listing.totalSlots || (reserving && slots == listing.totalSlots)) {
                reject("Invalid confirmed parking capacity.")
            }
        }
        return listing
    }

    private suspend fun updateCapacity(listing: ParkingListing, change: Int, confirmation: LedgerConfirmation?) {
        val slots = confirmation?.availableSlots ?: (listing.availableSlots + change)
        database.parkingDao().updateSlots(listing.id, accountId, listing.availableSlots, slots).requireOneChange()
    }

    private suspend fun updateBalance(profile: UserProfile, change: Double, confirmation: LedgerConfirmation?) {
        val balance = confirmation?.walletBalance ?: (profile.walletBalance + change)
        if (!balance.isFinite() || balance < 0.0 || (confirmation == null && balance == profile.walletBalance)) {
            reject("Invalid wallet balance.")
        }
        database.userProfileDao().updateBalance(accountId, profile.walletBalance, balance).requireOneChange()
    }

    private suspend fun recordLedger(
        amount: Double, type: String, description: String, confirmation: LedgerConfirmation?
    ) {
        database.walletDao().insertTransaction(WalletTransaction(
            id = confirmation?.let { -it.operationId } ?: 0L,
            accountId = accountId,
            amount = amount,
            type = type,
            description = description
        ))
    }

    suspend fun createBooking(
        parkingId: String,
        vehicleNo: String,
        fromTime: String,
        toTime: String,
        amount: Double,
        isEscrow: Boolean = true,
        confirmation: LedgerConfirmation? = null
    ): Result<Long> = mutate(confirmation) { profile ->
        validateAmount(amount)
        if (profile.walletBalance < amount) reject("Insufficient wallet balance.")
        val listing = listingFor(parkingId, reserving = true, confirmation = confirmation)
        
        // Generate cryptographically secure 4-digit OTPs
        val random = SecureRandom()
        val entryOtp = String.format(Locale.US, "%04d", random.nextInt(10000))
        val exitOtp = String.format(Locale.US, "%04d", random.nextInt(10000))
        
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

        updateBalance(profile, -amount, confirmation)
        updateCapacity(listing, -1, confirmation)
        val payment = if (isEscrow) "Escrow Lock" else "Direct Pay"
        recordLedger(
            amount, if (isEscrow) "ESCROW_HOLD" else "DEBIT",
            "$payment: Booking #$bookingId at ${listing.name}", confirmation
        )

        // Trigger Notification without exposing entry/exit gate secrets
        database.notificationDao().insert(NotificationItem(
            accountId = accountId,
            title = "Booking Reserved!",
            message = "Booking #${bookingId} confirmed at ${listing.name}."
        ))

        bookingId
    }

    // Preserve the Boolean gate API while the ViewModel receives the reason for a rejection.
    suspend fun verifyVehicleEntry(bookingId: Long, enteredOtp: String): Boolean =
        checkIn(bookingId, enteredOtp).isSuccess

    suspend fun checkIn(bookingId: Long, enteredOtp: String): Result<Unit> = mutate {
        val booking = bookingForTransition(bookingId, "PENDING")
        if (enteredOtp.isBlank() || enteredOtp != booking.entryOtp) reject("Incorrect entry code.")
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        database.bookingDao().checkIn(bookingId, accountId, enteredOtp, time).requireOneChange()
        database.notificationDao().insert(NotificationItem(
            accountId = accountId,
            title = "Vehicle Checked In",
            message = "Vehicle ${booking.vehicleNo} successfully entered ${booking.parkingName} at $time."
        ))
    }

    suspend fun verifyVehicleExit(bookingId: Long, enteredOtp: String): Boolean =
        checkOut(bookingId, enteredOtp).isSuccess

    suspend fun checkOut(
        bookingId: Long, enteredOtp: String, confirmation: LedgerConfirmation? = null
    ): Result<Unit> = mutate(confirmation) { profile ->
        val booking = bookingForTransition(bookingId, "ACTIVE")
        if (enteredOtp.isBlank() || enteredOtp != booking.exitOtp) reject("Incorrect exit code.")
        if (!booking.isEscrow && confirmation != null) reject("Direct payment was already settled.")
        val listing = listingFor(booking.parkingId, reserving = false, confirmation = confirmation)
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        database.bookingDao().checkOut(bookingId, accountId, enteredOtp, time).requireOneChange()

        // The hold already debited the driver. Only a supplied snapshot changes that balance.
        if (confirmation != null) updateBalance(profile, 0.0, confirmation)
        if (booking.isEscrow) {
            recordLedger(
                booking.amount, "ESCROW_RELEASE",
                "Escrow Released: Booking #$bookingId payment sent to operator", confirmation
            )
        }
        updateCapacity(listing, 1, confirmation)
        database.notificationDao().insert(NotificationItem(
            accountId = accountId,
            title = "Vehicle Checked Out",
            message = "Vehicle ${booking.vehicleNo} exited ${booking.parkingName} at $time. Transaction Completed!"
        ))
    }

    suspend fun cancelBooking(
        bookingId: Long, confirmation: LedgerConfirmation? = null
    ): Result<Unit> = mutate(confirmation) { profile ->
        val booking = bookingForTransition(bookingId, "PENDING")
        val listing = listingFor(booking.parkingId, reserving = false, confirmation = confirmation)
        database.bookingDao().cancel(bookingId, accountId).requireOneChange()
        updateBalance(profile, booking.amount, confirmation)
        recordLedger(booking.amount, "CREDIT", "Refund: Cancelled Booking #$bookingId", confirmation)
        updateCapacity(listing, 1, confirmation)
        database.notificationDao().insert(NotificationItem(
            accountId = accountId,
            title = "Booking Cancelled",
            message = "Your booking #$bookingId has been cancelled and ₹${booking.amount} refunded to your wallet."
        ))
    }

    // --- Wallet Functions ---
    suspend fun addWalletFunds(
        amount: Double, confirmation: LedgerConfirmation? = null
    ): Result<Unit> = mutate(confirmation) { profile ->
        validateAmount(amount)
        updateBalance(profile, amount, confirmation)
        recordLedger(amount, "CREDIT", "Self Wallet Reload", confirmation)
        database.notificationDao().insert(NotificationItem(
            accountId = accountId,
            title = "Wallet Reloaded",
            message = "₹$amount successfully credited to your OPACLY digital wallet."
        ))
    }
}

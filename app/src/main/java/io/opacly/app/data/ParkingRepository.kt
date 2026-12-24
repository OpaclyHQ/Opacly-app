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

// The sync caller supplies absolute totals and a globally unique positive numeric operation ID.
// Reserve negative ledger keys for confirmations so Room's generated local IDs stay disjoint.
data class LedgerConfirmation(
    val operationId: Long,
    val walletBalance: Double,
    val availableSlots: Int? = null
)

private class MutationRejected(message: String) : Exception(message)

internal fun reject(message: String): Nothing = throw MutationRejected(message)

internal fun Int.requireOneChange() {
    if (this != 1) reject("The booking or balance changed. Please try again.")
}

internal fun validateAmount(amount: Double) {
    if (!amount.isFinite() || amount <= 0.0) reject("Enter a positive amount.")
}

// A suspended operation keeps its original principal, even across an account switch.
class ParkingRepository internal constructor(
    internal val database: AppDatabase,
    internal val accountId: String
) {
    init {
        require(accountId.isNotBlank())
    }

    val parkingListings: Flow<List<ParkingListing>> = database.parkingDao().getAll(accountId)
    val bookings: Flow<List<Booking>> = database.bookingDao().getAll(accountId)
    val vehicles: Flow<List<Vehicle>> = database.vehicleDao().getAll(accountId)
    val walletTransactions: Flow<List<WalletTransaction>> = database.walletDao().getAllTransactions(accountId)
    val wallet: Flow<WalletAccount?> = database.walletDao().observeAccount(accountId)
    val notifications: Flow<List<NotificationItem>> = database.notificationDao().getAll(accountId)
    val userProfile: Flow<UserProfile?> = database.userProfileDao().getProfileFlow(accountId)

    internal fun facilityCatalog(role: String): Flow<List<FacilityRecord>> {
        requireCatalogRole(role)
        return database.facilityDao().catalog(accountId, role)
    }

    // The caller serializes fetch and apply with bookingSyncLock. Never hold a Room
    // transaction over the network or interpret a failed response as an empty list.
    internal suspend fun replaceFacilities(role: String, rows: List<FacilityRecord>) {
        requireCatalogRole(role)
        val snapshot = rows.toList()
        val ids = HashSet<Long>()
        for (row in snapshot) {
            require(row.accountId == accountId && row.role == role)
            require(row.serverId > 0 && ids.add(row.serverId))
        }
        database.withTransaction {
            val dao = database.facilityDao()
            dao.clear(accountId, role)
            dao.save(snapshot)
        }
    }

    internal suspend fun saveFacility(row: FacilityRecord) {
        requireCatalogRole(row.role)
        require(row.accountId == accountId && row.serverId > 0)
        database.facilityDao().save(listOf(row))
    }

    internal suspend fun removeFacility(role: String, id: Long) {
        requireCatalogRole(role)
        require(id > 0)
        database.facilityDao().remove(accountId, role, id)
    }

    private fun requireCatalogRole(role: String) {
        require(role == "DRIVER" || role == "OWNER" || role == "ADMIN")
    }

    // --- User Profile Functions ---
    suspend fun saveProfile(profile: UserProfile) = database.withTransaction {
        require(profile.email == accountId)
        // Sync and role refreshes must never overwrite the device's verified lock policy.
        val dao = database.userProfileDao()
        val enabled = dao.getProfile(accountId)?.isBiometricEnabled ?: false
        val balance = database.walletDao().account(accountId)?.availableMinor?.let { it / 100.0 }
        dao.saveProfile(profile.copy(isBiometricEnabled = enabled, walletBalance = balance ?: profile.walletBalance))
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
            title = "Parking details saved",
            message = "Parking details for '${listing.name}' are cached on this device."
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

    // Only a complete, validated snapshot can expire a remote item. Preserve local notices
    // and never let a stale page reset a previously confirmed read.
    internal suspend fun replaceRemoteNotifications(items: List<NotificationItem>) {
        val snapshot = items.associateBy { item ->
            require(item.accountId == accountId && item.id == 0L)
            requireNotNull(item.serverId).also { require(it.isNotBlank()) }
        }
        require(snapshot.size == items.size)
        database.withTransaction {
            val dao = database.notificationDao()
            val existing = dao.remote(accountId).associateBy { checkNotNull(it.serverId) }
            for ((id, item) in snapshot) {
                val prior = existing[id]
                if (prior == null) {
                    dao.insert(item)
                } else {
                    val merged = item.copy(id = prior.id, isRead = prior.isRead || item.isRead)
                    if (merged != prior) dao.update(merged)
                }
            }
            for (removed in existing.keys - snapshot.keys) dao.remove(accountId, removed)
        }
    }

    internal suspend fun confirmNotificationRead(serverId: String) {
        check(database.notificationDao().confirmRead(accountId, serverId) == 1)
    }

    suspend fun markNotificationRead(id: Long) = withContext(Dispatchers.IO) {
        database.notificationDao().markAsRead(id, accountId)
    }

    suspend fun hasActiveBookingForVehicle(licensePlate: String): Boolean = withContext(Dispatchers.IO) {
        val currentBookings = bookings.firstOrNull() ?: emptyList()
        currentBookings.any {
            it.serverId != null && normalizedPlate(it.vehicleNo) == licensePlate &&
                (it.status == "PENDING" || it.status == "ACTIVE")
        }
    }

    // --- Vehicle Functions ---
    // v6 stores display data. Only a fresh authenticated response supplies a selectable ID.
    internal suspend fun replaceVehicles(vehicles: List<Vehicle>) {
        require(vehicles.all { it.accountId == accountId })
        database.withTransaction {
            database.vehicleDao().clear(accountId)
            database.vehicleDao().insertConfirmed(vehicles)
        }
    }

    suspend fun addVehicle(vehicle: Vehicle) = withContext(Dispatchers.IO) {
        database.vehicleDao().insert(vehicle.copy(accountId = accountId))
    }

    suspend fun deleteVehicle(vehicle: Vehicle) = withContext(Dispatchers.IO) {
        if (vehicle.accountId == accountId) database.vehicleDao().delete(vehicle)
    }

    // --- Account-scoped booking and wallet transaction primitives ---
    // A rejection must escape withTransaction before it becomes a Result, even after a write.
    internal suspend fun <T> mutate(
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

    internal suspend fun bookingForTransition(id: Long, expected: String): Booking {
        val booking = database.bookingDao().getById(id, accountId) ?: reject("Booking unavailable.")
        if (booking.status != expected) reject("This booking is no longer $expected.")
        validateAmount(booking.amount)
        return booking
    }

    internal suspend fun listingFor(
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

    internal suspend fun updateCapacity(listing: ParkingListing, change: Int, confirmation: LedgerConfirmation?) {
        val slots = confirmation?.availableSlots ?: (listing.availableSlots + change)
        database.parkingDao().updateSlots(listing.id, accountId, listing.availableSlots, slots).requireOneChange()
    }
}

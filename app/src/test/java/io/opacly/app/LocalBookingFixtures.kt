package io.opacly.app

import io.opacly.app.data.Booking
import io.opacly.app.data.LedgerConfirmation
import io.opacly.app.data.NotificationItem
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.WalletTransaction
import io.opacly.app.data.reject
import io.opacly.app.data.requireOneChange
import io.opacly.app.data.validateAmount

// Local commands for the Room transaction and UI fixtures only. All writes and checks
// use the app's actual account-scoped DAOs, balance guards and transaction runner.
internal suspend fun ParkingRepository.createBooking(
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
    val booking = Booking(
        accountId = accountId,
        parkingId = parkingId,
        parkingName = listing.name,
        vehicleNo = vehicleNo,
        fromTime = fromTime,
        toTime = toTime,
        amount = amount,
        status = "PENDING",
        entryOtp = "0123",
        exitOtp = "0456",
        isEscrow = isEscrow,
        dateStr = "2026-01-01"
    )
    val id = database.bookingDao().insert(booking)
    updateBalance(profile, -amount, confirmation)
    updateCapacity(listing, -1, confirmation)
    recordLedger(amount, if (isEscrow) "ESCROW_HOLD" else "DEBIT", "Booking #$id", confirmation)
    notifyFixture(id, "Booking reserved")
    id
}

private suspend fun ParkingRepository.notifyFixture(id: Long, title: String) {
    database.notificationDao().insert(NotificationItem(accountId = accountId, title = title, message = "Booking #$id"))
}

private suspend fun ParkingRepository.fixtureForTransition(id: Long, expected: String): Booking {
    val booking = bookingForTransition(id, expected)
    if (booking.serverId != null) reject("Only local fixtures can use this transition.")
    return booking
}

internal suspend fun ParkingRepository.verifyVehicleEntry(bookingId: Long, enteredOtp: String): Boolean =
    checkIn(bookingId, enteredOtp).isSuccess

internal suspend fun ParkingRepository.checkIn(bookingId: Long, enteredOtp: String): Result<Unit> = mutate {
    val booking = fixtureForTransition(bookingId, "PENDING")
    if (enteredOtp.isBlank() || enteredOtp != booking.entryOtp) reject("Incorrect entry code.")
    database.bookingDao().update(booking.copy(status = "ACTIVE", entryTime = "09:00")).requireOneChange()
    notifyFixture(bookingId, "Vehicle checked in")
}

internal suspend fun ParkingRepository.verifyVehicleExit(bookingId: Long, enteredOtp: String): Boolean =
    checkOut(bookingId, enteredOtp).isSuccess

internal suspend fun ParkingRepository.checkOut(
    bookingId: Long, enteredOtp: String, confirmation: LedgerConfirmation? = null
): Result<Unit> = mutate(confirmation) { profile ->
    val booking = fixtureForTransition(bookingId, "ACTIVE")
    if (enteredOtp.isBlank() || enteredOtp != booking.exitOtp) reject("Incorrect exit code.")
    if (!booking.isEscrow && confirmation != null) reject("Direct payment was already settled.")
    val listing = listingFor(booking.parkingId, reserving = false, confirmation = confirmation)
    database.bookingDao().update(booking.copy(status = "COMPLETED", exitTime = "10:00")).requireOneChange()
    if (confirmation != null) updateBalance(profile, 0.0, confirmation)
    if (booking.isEscrow) recordLedger(booking.amount, "ESCROW_RELEASE", "Booking #$bookingId", confirmation)
    updateCapacity(listing, 1, confirmation)
    notifyFixture(bookingId, "Vehicle checked out")
}

internal suspend fun ParkingRepository.cancelBooking(
    bookingId: Long, confirmation: LedgerConfirmation? = null
): Result<Unit> = mutate(confirmation) { profile ->
    val booking = fixtureForTransition(bookingId, "PENDING")
    val listing = listingFor(booking.parkingId, reserving = false, confirmation = confirmation)
    database.bookingDao().update(booking.copy(status = "CANCELLED")).requireOneChange()
    updateBalance(profile, booking.amount, confirmation)
    recordLedger(booking.amount, "CREDIT", "Refund for booking #$bookingId", confirmation)
    updateCapacity(listing, 1, confirmation)
    notifyFixture(bookingId, "Booking cancelled")
}

private suspend fun ParkingRepository.updateBalance(profile: UserProfile, change: Double, confirmation: LedgerConfirmation?) {
    val balance = confirmation?.walletBalance ?: (profile.walletBalance + change)
    if (!balance.isFinite() || balance < 0.0 || (confirmation == null && balance == profile.walletBalance)) {
        reject("Invalid wallet balance.")
    }
    database.userProfileDao().updateBalance(accountId, profile.walletBalance, balance).requireOneChange()
}

private suspend fun ParkingRepository.recordLedger(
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

// Legacy v4 fixture for transaction rollback tests. No application entry point.
internal suspend fun ParkingRepository.addWalletFunds(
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

package io.opacly.app.data

import androidx.room.withTransaction
import io.opacly.app.data.network.BookingDto
import io.opacly.app.data.network.BookingSpot

internal suspend fun ParkingRepository.cacheBookingSpots(spots: List<BookingSpot>) = database.withTransaction {
    val dao = database.parkingDao()
    for (spot in spots) {
        val lat = spot.latitude ?: continue
        val lng = spot.longitude ?: continue
        val price = spot.base_price * spot.dynamic_multiplier
        if (spot.id <= 0 || !price.isFinite() || price <= 0 || spot.total_capacity <= 0 ||
            lat !in -90.0..90.0 || lng !in -180.0..180.0
        ) continue
        // The deployed schema only promises availability. One is a lower bound,
        // never a free-slot count to display or an inventory value to decrement.
        val free = if (!spot.is_available) 0 else spot.available_slots ?: 1
        if (free !in 0..spot.total_capacity) continue
        val row = ParkingListing(
            id = spot.id.toString(), name = spot.name, address = "", latitude = lat, longitude = lng,
            ratePerHour = price, totalSlots = spot.total_capacity, availableSlots = free, isPublic = true
        )
        val old = dao.getById(row.id, accountId)
        if (old == null) dao.insertAll(listOf(row)) else if (old.isPublic) dao.update(row)
    }
}

private fun BookingDto.localStatus(): String = when (booking_status) {
    "reserved" -> "PENDING"
    "active" -> "ACTIVE"
    "completed" -> "COMPLETED"
    "cancelled" -> "CANCELLED"
    else -> invalidBooking()
}

private fun Booking.accepts(next: String) = when (status) {
    "PENDING" -> true // A second client may already have completed both gate transitions.
    "ACTIVE" -> next == "ACTIVE" || next == "COMPLETED"
    else -> next == status
}

private fun BookingDto.validate(previous: Booking?, status: String) {
    if (id <= 0 || user_id <= 0 || spot_id <= 0 || !total_amount.isFinite() || total_amount <= 0 ||
        (wallet_balance != null && (!wallet_balance.isFinite() || wallet_balance < 0)) ||
        (available_slots != null && available_slots < 0) || (version != null && version < 0) ||
        payment_status !in setOf("pending", "failed", "paid", "refunded") ||
        (payment_mode != null && payment_mode !in setOf("direct", "escrow")) ||
        (status in setOf("ACTIVE", "COMPLETED") && payment_status != "paid") ||
        (payment_status == "refunded" && status != "CANCELLED") ||
        instant(start_time) >= instant(end_time)
    ) invalidBooking()
    if (previous == null) return
    val oldVersion = previous.serverVersion
    if (previous.serverUserId != user_id || previous.parkingId != spot_id.toString() ||
        previous.amount != total_amount || !previous.accepts(status) ||
        instant(previous.fromTime) != instant(start_time) || instant(previous.toTime) != instant(end_time) ||
        (oldVersion != null && (version == null || version < oldVersion ||
            (version == oldVersion && (previous.status != status || previous.paymentStatus != payment_status)))) ||
        (previous.paymentStatus == "paid" && payment_status !in setOf("paid", "refunded")) ||
        (previous.paymentStatus == "refunded" && payment_status != "refunded") ||
        (payment_mode != null && previous.isEscrow != (payment_mode == "escrow")) ||
        (vehicle_number != null && previous.vehicleNo.isNotBlank() && previous.vehicleNo != vehicle_number)
    ) invalidBooking()
}

internal suspend fun ParkingRepository.applyConfirmation(
    remote: BookingDto, attempt: BookingAttempt, action: BookingAction?
): Long = mutate { profile ->
    val dao = database.bookingDao()
    val previous = dao.confirmed(accountId, remote.id)
    if (dao.attempt(accountId, attempt.action) != attempt ||
        (action == null && previous != null) ||
        (action != null && (previous?.status != action.required || remote.localStatus() != action.result)) ||
        (remote.idempotency_key != null && remote.idempotency_key != attempt.requestKey)
    ) invalidBooking()
    val id = reconcile(remote, profile, attempt)
    dao.finish(accountId, attempt.action, attempt.requestKey)
    id
}.getOrThrow()

internal suspend fun ParkingRepository.applySnapshot(rows: List<BookingDto>) {
    mutate { profile ->
        if (rows.distinctBy { it.id }.size != rows.size || rows.map { it.user_id }.distinct().size > 1) {
            invalidBooking()
        }
        val dao = database.bookingDao()
        // Keep invisible row identities for replay protection when a later snapshot
        // restores an archived booking. A malformed row rolls back the entire snapshot.
        dao.hideSnapshot(accountId)
        val pending = dao.attempt(accountId, "create")
        val recoveredRow = pending?.let { attempt -> rows.singleOrNull { attempt.identifies(it) } }
        if (pending != null && rows.any { it.idempotency_key == pending.requestKey && it !== recoveredRow }) {
            invalidBooking()
        }
        for (row in rows) {
            val recovered = pending?.takeIf { row === recoveredRow }
            reconcile(row, profile, recovered, snapshot = true)
            if (recovered != null) dao.finish(accountId, recovered.action, recovered.requestKey)
            for (action in BookingAction.entries) {
                if (row.localStatus() != action.required) {
                    val name = "${action.direction}:${row.id}"
                    dao.attempt(accountId, name)?.let { dao.finish(accountId, name, it.requestKey) }
                }
            }
        }
    }.getOrThrow()
}

private suspend fun ParkingRepository.reconcile(
    remote: BookingDto, profile: UserProfile, attempt: BookingAttempt?, snapshot: Boolean = false
): Long {
    val dao = database.bookingDao()
    val previous = dao.confirmed(accountId, remote.id)
    val owner = dao.serverOwner(accountId)
    if (owner != null && owner != remote.user_id) invalidBooking()
    val wallet = database.walletDao().account(accountId)
    if (wallet != null && wallet.userId != remote.user_id) invalidBooking()
    val status = remote.localStatus()
    remote.validate(previous, status)
    val parkingId = remote.spot_id.toString()
    val listing = database.parkingDao().getById(parkingId, accountId)
    val start = utcTime(instant(remote.start_time))
    val row = Booking(
        id = previous?.id ?: 0L,
        accountId = accountId,
        serverId = remote.id,
        serverUserId = remote.user_id,
        serverVersion = remote.version,
        paymentStatus = remote.payment_status,
        parkingId = parkingId,
        parkingName = listing?.name ?: previous?.parkingName ?: "Parking #$parkingId",
        vehicleNo = remote.vehicle_number ?: previous?.vehicleNo ?: attempt?.registration?.plate.orEmpty(),
        fromTime = start,
        toTime = utcTime(instant(remote.end_time)),
        amount = remote.total_amount,
        status = status,
        isEscrow = remote.payment_mode?.let { it == "escrow" } ?: previous?.isEscrow ?: false,
        dateStr = start.substringBefore('T')
    )
    val id = if (previous == null) dao.insert(row) else {
        dao.update(row).requireOneChange()
        previous.id
    }
    if (id <= 0L) invalidBooking()
    if (previous != null && previous.status == status && previous.paymentStatus == row.paymentStatus) return id

    // Snapshot rows may be historical. Never sum them into a wallet or infer a
    // refund from "cancelled". Only an explicit server total can change the balance.
    if (listing != null && remote.available_slots != null) {
        if (remote.available_slots !in 0..listing.totalSlots) invalidBooking()
        database.parkingDao().updateSlots(
            parkingId, accountId, listing.availableSlots, remote.available_slots
        ).requireOneChange()
    }
    // A booking status is not a ledger entry. Only apply a complete server wallet
    // in a mutation response or when recovering an interrupted submission. Never
    // roll back a newer wallet by replaying the history of completed bookings.
    if (!snapshot || attempt != null) {
        remote.wallet?.let { statement ->
            if (statement.user_id != remote.user_id) invalidBooking()
            val entries = applyWallet(statement, profile)
            val expected = when {
                status == "PENDING" && row.paymentStatus == "paid" ->
                    if (row.isEscrow) "ESCROW_HOLD" else "DEBIT"
                status == "CANCELLED" && row.paymentStatus == "refunded" -> "REFUND"
                status == "COMPLETED" && row.isEscrow -> "ESCROW_RELEASE"
                else -> null
            }
            if (expected != null) {
                val receipt = entries.singleOrNull {
                    it.bookingId == remote.id && it.status == "SUCCESS" && it.type == expected
                } ?: invalidBooking()
                if (receipt.operationKey != null && !snapshot && receipt.operationKey != attempt?.requestKey) {
                    invalidBooking()
                }
            }
        }
    }
    if (!snapshot || attempt != null || previous != null) {
        database.notificationDao().insert(NotificationItem(
            title = "Booking updated",
            message = "Booking #${remote.id}: $status.",
            accountId = accountId
        ))
    }
    return id
}

package io.opacly.app.data

import io.opacly.app.data.network.BookingApi
import io.opacly.app.data.network.BookingDto
import io.opacly.app.data.network.CancelBookingRequest
import io.opacly.app.data.network.CreateBookingRequest
import io.opacly.app.data.network.GateVerifyRequest
import io.opacly.app.data.security.GateCodeDecoder
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

internal class BookingFailure(message: String) : Exception(message)

internal enum class BookingAction(val required: String, val result: String, val direction: String) {
    CANCEL("PENDING", "CANCELLED", "cancel"),
    ENTRY("PENDING", "ACTIVE", "entry"),
    EXIT("ACTIVE", "COMPLETED", "exit")
}

internal fun invalidBooking(): Nothing =
    throw BookingFailure("The server returned inconsistent booking details. Refresh your bookings.")

internal fun utcTime(epoch: Long): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(epoch))

// FastAPI emits ISO 8601 with an offset and optional microseconds. DateFormat also works on API 24.
private val timestamp = Regex("""(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:\.(\d{1,6}))?(Z|[+-]\d{2}:\d{2})""")

internal fun instant(value: String): Long {
    val (seconds, fraction, zone) = timestamp.matchEntire(value)?.destructured ?: invalidBooking()
    val offset = if (zone == "Z") "+0000" else zone.replace(":", "")
    val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply { isLenient = false }
    return parser.parse(seconds + offset)!!.time + fraction.padEnd(3, '0').take(3).toLong()
}

private fun price(value: Double): BigDecimal {
    if (!value.isFinite() || value <= 0.0) invalidBooking()
    return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_EVEN)
}

// All operations are bound to the repository created for this login. The remote call
// runs between short database operations, never inside a Room transaction.
internal class BookingSync(
    private val repository: ParkingRepository,
    private val api: BookingApi,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val db = repository.database
    private val dao = db.bookingDao()
    private val account = repository.accountId

    private suspend fun <T> Response<T>.confirmed(attempt: BookingAttempt? = null): T {
        currentCoroutineContext().ensureActive()
        if (isSuccessful) return body() ?: invalidBooking()
        val code = code()
        // Preserve the exact request on an ambiguous outcome. A rejected proof may be replaced.
        if (attempt != null && code in 400..499 && code != 408) {
            dao.finish(account, attempt.action, attempt.requestKey)
        }
        throw BookingFailure(when (code) {
            401, 403 -> "Booking access denied. Check your account or sign in again."
            402 -> "Payment was not accepted. Check your wallet."
            404, 405 -> "This booking or service is unavailable. Refresh and try again."
            409 -> "Booking, price or availability changed. Refresh your bookings before retrying."
            410 -> "This gate proof has expired. Request a new code at the gate."
            400, 422 -> "The server rejected the booking or gate proof. Check the details and try again."
            429 -> "Too many attempts. Wait before trying again."
            else -> "The server could not confirm this request. Refresh your bookings and retry."
        })
    }

    suspend fun refresh() = db.bookingSyncLock.withLock {
        val response = api.getBookings().confirmed()
        val rows = response.data?.takeIf { response.success } ?: invalidBooking()
        repository.applySnapshot(rows)
    }

    suspend fun create(
        spot: String, vehicle: RegisteredVehicle, hours: Int, amount: Double, escrow: Boolean,
        checkPolicy: () -> Unit = {}
    ): Long = db.bookingSyncLock.withLock {
        val id = spot.toLongOrNull()?.takeIf { it > 0 && it.toString() == spot }
            ?: throw BookingFailure("Choose a current server listing.")
        val mode = if (escrow) "escrow" else "direct"
        val plate = vehicle.vehicle.licensePlate
        if (vehicle.vehicle.accountId != account || vehicle.id.isBlank() || vehicle.userId <= 0 ||
            normalizedPlate(plate) != plate || vehicle.vehicle !in repository.vehicles.first()
        ) throw BookingFailure("Choose a verified vehicle on this account.")
        val registration = BookingVehicle(plate, vehicle.id, vehicle.userId)
        if (hours !in 1..24 || plate.isBlank() || !amount.isFinite() || amount <= 0) invalidBooking()
        if (dao.alreadyReserved(account, spot, plate)) {
            throw BookingFailure("This vehicle already has a reservation here. Refresh your bookings.")
        }
        checkPolicy()
        val pending = dao.attempt(account, "create")
        val attempt = if (pending != null) {
            // A timeout may follow a successful debit. Replay the original UTC window
            // and key even if the resulting reservation consumed the last slot.
            if (pending.spotId != id || pending.registration != registration || pending.paymentMode != mode ||
                pending.durationHours != hours || pending.amount != amount
            ) throw BookingFailure("Your previous reservation is unconfirmed. Refresh or retry the same booking.")
            pending
        } else {
            // A replay may already have spent the funds. Only preflight new intents.
            val available = db.walletDao().account(account)?.availableMinor
            val cost = inrMinor(amount) ?: invalidBooking()
            if (available != null && cost > available) {
                throw BookingFailure("Insufficient verified funds. Refresh your wallet.")
            }
            val listing = db.parkingDao().getById(spot, account)
                ?: throw BookingFailure("Parking space unavailable. Refresh and choose a listing.")
            if (listing.availableSlots !in 1..listing.totalSlots) throw BookingFailure("No slots remain.")
            val quote = api.getBookingSpot(id).confirmed()
            val live = quote.data?.takeIf { quote.success && it.id == id } ?: invalidBooking()
            if (!live.is_available || live.total_capacity <= 0 ||
                (live.available_slots != null && live.available_slots !in 1..live.total_capacity)
            ) throw BookingFailure("This facility is full or unavailable. Select another one.")
            if (escrow && !live.escrow_supported) throw BookingFailure("Escrow is unavailable. Review your payment choice.")
            if (price(live.base_price * live.dynamic_multiplier * hours) != price(amount) ||
                price(listing.ratePerHour * hours) != price(amount)
            ) throw BookingFailure("The rate changed. Refresh and review the new price.")
            val start = now()
            BookingAttempt(
                account, "create", UUID.randomUUID().toString(), id, registration.encode(), utcTime(start),
                utcTime(start + hours * 3_600_000L), hours, mode, amount, live.quote_version
            ).also {
                checkPolicy()
                dao.begin(it)
            }
        }
        val request = CreateBookingRequest(
            id, requireNotNull(attempt.startTime), requireNotNull(attempt.endTime), plate, mode,
            attempt.quoteVersion, vehicle_id = vehicle.id
        )
        checkPolicy()
        val booked = api.createBooking(attempt.requestKey, request).confirmed(attempt)
        if (!attempt.identifies(booked) || price(booked.total_amount) != price(amount) ||
            booked.booking_status != "reserved" || booked.payment_status != "paid" ||
            (booked.payment_mode ?: "direct") != mode
        ) invalidBooking()
        repository.applyConfirmation(booked, attempt, null)
    }

    suspend fun transition(localId: Long, action: BookingAction, proof: String = ""): Unit =
        db.bookingSyncLock.withLock {
            val row = dao.getById(localId, account)
            val id = row?.serverId
            if (row == null || id == null || !row.visible || row.status != action.required) {
                throw BookingFailure("This booking cannot make that transition. Refresh your bookings.")
            }
            if (action != BookingAction.CANCEL) {
                if (row.paymentStatus != "paid") throw BookingFailure("Payment must be confirmed before gate access.")
                if (!GateCodeDecoder.isValidScannedGateCode(proof)) {
                    throw BookingFailure("Scan a gate QR code or enter the four-digit code provided at the gate.")
                }
            }
            val name = "${action.direction}:$id"
            val attempt = dao.attempt(account, name) ?: BookingAttempt(
                account, name, UUID.randomUUID().toString()
            ).also { dao.begin(it) }
            val key = attempt.requestKey
            val response = when (action) {
                BookingAction.CANCEL -> api.cancelBooking(id, key, CancelBookingRequest())
                BookingAction.ENTRY -> api.checkInBooking(id, key, GateVerifyRequest(proof, action.direction, row.serverVersion))
                BookingAction.EXIT -> api.checkoutBooking(id, key, GateVerifyRequest(proof, action.direction, row.serverVersion))
            }.confirmed(attempt)
            val confirmed = response.data?.takeIf { response.success && it.id == id } ?: invalidBooking()
            repository.applyConfirmation(confirmed, attempt, action)
            Unit
        }
}

// A snapshot can recover a committed request even when the charged amount differed
// from the quote. Only the create response with the agreed price can signal success.
internal fun BookingAttempt.identifies(remote: BookingDto): Boolean =
    remote.spot_id == spotId && instant(remote.start_time) == instant(requireNotNull(startTime)) &&
        instant(remote.end_time) == instant(requireNotNull(endTime)) &&
        (remote.idempotency_key == null || remote.idempotency_key == requestKey) &&
        registration?.let { expected ->
            if (expected.id == null) remote.vehicle_number == null || remote.vehicle_number == expected.plate
            else remote.vehicle_id == expected.id && remote.user_id == expected.userId &&
                remote.vehicle_number == expected.plate
        } == true

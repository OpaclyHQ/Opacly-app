package io.opacly.app

import io.opacly.app.data.network.BookingActionResponse
import io.opacly.app.data.network.BookingApi
import io.opacly.app.data.network.BookingDto
import io.opacly.app.data.network.BookingSpot
import io.opacly.app.data.network.BookingSpotResponse
import io.opacly.app.data.network.BookingsResponse
import io.opacly.app.data.network.CancelBookingRequest
import io.opacly.app.data.network.CreateBookingRequest
import io.opacly.app.data.network.GateVerifyRequest
import io.opacly.app.data.network.AddFundsRequest
import io.opacly.app.data.network.CheckoutDto
import io.opacly.app.data.network.CheckoutResponse
import io.opacly.app.data.network.WalletApi
import io.opacly.app.data.network.WalletDto
import io.opacly.app.data.network.WalletResponse
import io.opacly.app.data.network.WalletTransactionDto
import retrofit2.Response

// One reservation per scenario. These fixtures never write Room or produce local gate codes.
internal class FixtureBookingApi(
    private val hourlyRate: Double = 20.0,
    private val capacity: Int = 1,
    private val balanceBeforeBooking: Double = 1000.0
) : BookingApi, WalletApi {
    private var booking: BookingDto? = null
    private val time = "2026-08-10T08:00:00Z"
    var statement = WalletDto(12, 17, "INR", time, emptyList(), balance = 1000.0, version = 1L)
    var orders = 0

    override suspend fun getWallet() = Response.success(WalletResponse(true, statement))

    override suspend fun addFunds(key: String, request: AddFundsRequest): Response<CheckoutResponse> {
        orders++
        val order = CheckoutDto(
            "order_1", "INR", request.amount, "https://checkout.razorpay.com/start", "pending", key
        )
        val credit = WalletTransactionDto(
            1, 12, "CREDIT", "SUCCESS", time, "order_1", request.amount, idempotency_key = key
        )
        statement = statement.copy(balance = balanceBeforeBooking, transactions = listOf(credit), version = 2L)
        return Response.success(CheckoutResponse(true, order))
    }

    private fun receipt(key: String, kind: String, balance: Double, held: Long = 0L): WalletDto {
        val direction = if (kind == "REFUND") "CREDIT" else "DEBIT"
        val row = WalletTransactionDto(
            100L + statement.transactions.size, 12, direction, "SUCCESS", time,
            "BOOKING_41", hourlyRate, kind = kind, booking_id = 41L, idempotency_key = key
        )
        statement = statement.copy(
            transactions = statement.transactions + row, version = requireNotNull(statement.version) + 1,
            balance = balance, held_balance_minor = held
        )
        return statement
    }

    override suspend fun getBookings() = Response.success(BookingsResponse(true, listOfNotNull(booking)))

    override suspend fun getBookingSpot(id: Long): Response<BookingSpotResponse> {
        val free = booking?.available_slots ?: capacity
        val spot = BookingSpot(
            id = id, name = "Lot", base_price = hourlyRate, total_capacity = capacity,
            is_available = free > 0, available_slots = free, escrow_supported = true
        )
        return Response.success(BookingSpotResponse(true, spot))
    }

    override suspend fun createBooking(key: String, request: CreateBookingRequest): Response<BookingDto> {
        check(key.isNotBlank() && booking == null)
        val reserved = BookingDto(
            id = 41L, user_id = 17L, spot_id = request.spot_id,
            start_time = request.start_time, end_time = request.end_time,
            total_amount = hourlyRate, booking_status = "reserved", payment_status = "paid",
            vehicle_number = request.vehicle_number, vehicle_id = request.vehicle_id, payment_mode = request.payment_mode,
            available_slots = capacity - 1, wallet_balance = balanceBeforeBooking - hourlyRate,
            version = 1L, idempotency_key = key,
            wallet = if (request.payment_mode == "escrow") {
                receipt(key, "ESCROW_HOLD", balanceBeforeBooking - hourlyRate, (hourlyRate * 100).toLong())
            } else receipt(key, "DEBIT", balanceBeforeBooking - hourlyRate)
        )
        booking = reserved
        return Response.success(reserved)
    }

    override suspend fun cancelBooking(id: Long, key: String, request: CancelBookingRequest): Response<BookingActionResponse> {
        check(request.status == "cancelled")
        return transition(id, key, "reserved", "cancelled")
    }

    override suspend fun checkInBooking(id: Long, key: String, request: GateVerifyRequest): Response<BookingActionResponse> {
        check(request.direction == "entry" && request.gate_proof == "0123")
        return transition(id, key, "reserved", "active")
    }

    override suspend fun checkoutBooking(id: Long, key: String, request: GateVerifyRequest): Response<BookingActionResponse> {
        check(request.direction == "exit" && request.gate_proof == "0456")
        return transition(id, key, "active", "completed")
    }

    private fun transition(id: Long, key: String, from: String, to: String): Response<BookingActionResponse> {
        val current = requireNotNull(booking)
        check(key.isNotBlank() && current.id == id && current.booking_status == from)
        val confirmed = current.copy(
            booking_status = to, version = requireNotNull(current.version) + 1,
            payment_status = if (to == "cancelled") "refunded" else "paid",
            available_slots = if (to == "active") capacity - 1 else capacity,
            wallet_balance = if (to == "cancelled") balanceBeforeBooking else current.wallet_balance,
            idempotency_key = key,
            wallet = when {
                to == "cancelled" -> receipt(key, "REFUND", balanceBeforeBooking)
                to == "completed" && current.payment_mode == "escrow" ->
                    receipt(key, "ESCROW_RELEASE", balanceBeforeBooking - hourlyRate)
                else -> null
            }
        )
        booking = confirmed
        return Response.success(BookingActionResponse(true, confirmed))
    }
}

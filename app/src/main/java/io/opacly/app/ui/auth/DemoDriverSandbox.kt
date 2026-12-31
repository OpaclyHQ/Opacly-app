package io.opacly.app.ui.auth

import io.opacly.app.data.Booking
import java.security.SecureRandom
import kotlin.math.max
import kotlin.math.min

/**
 * Isolated in-memory Demo Driver Sandbox mirroring `d:\opacly\src\utils\localDemoStore.js`.
 *
 * Strictly separate from real authentication, `SecureStorage`, Room SQLite, and escrow ledgers.
 * Exists solely so signed-out visitors can explore the 16-space OPACLY experience safely.
 */
data class DemoSpot(
    val id: String,
    val name: String,
    val address: String,
    val city: String,
    val pricePerHour: Double,
    val totalSlots: Int,
    val availableSlots: Int,
    val isCovered: Boolean,
    val hasEv: Boolean,
    val amenities: List<String>
) {
    val isAvailable: Boolean get() = availableSlots > 0
}

data class DemoTransaction(
    val id: String,
    val title: String,
    val amount: Double,
    val isCredit: Boolean,
    val status: String
)

data class DemoSandboxState(
    val walletBalance: Double,
    val spots: List<DemoSpot>,
    val bookings: List<Booking>,
    val transactions: List<DemoTransaction>,
    val vehicles: List<String>
)

internal object DemoDriverSandbox {
    private val rng = SecureRandom()

    private fun generateDemoOtp(): String = (100000 + rng.nextInt(900000)).toString()

    fun initialState(): DemoSandboxState {
        val spots = listOf(
            DemoSpot("demo-spot-01", "Connaught Place Block A Underground", "Inner Circle, Connaught Place, New Delhi", "New Delhi", 40.0, 60, 18, true, true, listOf("Covered", "EV Fast Charge", "QR Boom Barrier", "24/7 CCTV")),
            DemoSpot("demo-spot-02", "CyberHub West Deck", "DLF Phase 2, Sector 24, Gurugram", "Gurugram", 60.0, 120, 34, true, true, listOf("Covered", "EV Ready", "ANPR Gate")),
            DemoSpot("demo-spot-03", "Saket District Centre Open Bay", "Press Enclave Marg, Saket, New Delhi", "New Delhi", 30.0, 45, 12, false, false, listOf("Open Air", "Security Guard", "QR Entry")),
            DemoSpot("demo-spot-04", "Sector 18 Metro Annex", "Atta Market Road, Sector 18, Noida", "Noida", 35.0, 80, 26, true, false, listOf("Covered", "Metro Access", "QR Entry")),
            DemoSpot("demo-spot-05", "Hauz Khas Village North Lot", "Deer Park Approach Rd, Hauz Khas, New Delhi", "New Delhi", 50.0, 35, 9, false, true, listOf("Open Air", "EV Charger", "Valet Desk")),
            DemoSpot("demo-spot-06", "Aerocity Terminal P3 Vault", "Hospitality District, Aerocity, New Delhi", "New Delhi", 120.0, 150, 42, true, true, listOf("Covered", "Airport Shuttle", "EV Fast Charge", "24/7 CCTV")),
            DemoSpot("demo-spot-07", "Khan Market Side Lane Deck", "Rabindra Nagar, Khan Market, New Delhi", "New Delhi", 70.0, 28, 6, true, false, listOf("Covered", "Valet Assistance", "QR Entry")),
            DemoSpot("demo-spot-08", "Nehru Place Tech Plaza Bay", "Outer Ring Rd, Nehru Place, New Delhi", "New Delhi", 35.0, 90, 23, true, true, listOf("Covered", "EV Ready", "Guard Booth")),
            DemoSpot("demo-spot-09", "Golf Course Road One Horizon", "Sector 43, Golf Course Rd, Gurugram", "Gurugram", 80.0, 100, 31, true, true, listOf("Covered", "EV Fast Charge", "ANPR Gate")),
            DemoSpot("demo-spot-10", "Karol Bagh Ajmal Khan Lot", "Ajmal Khan Rd, Karol Bagh, New Delhi", "New Delhi", 25.0, 50, 14, false, false, listOf("Open Air", "Budget Rate", "QR Entry")),
            DemoSpot("demo-spot-11", "MG Road Metro Smart Bay", "MG Road, Sector 28, Gurugram", "Gurugram", 45.0, 70, 19, true, false, listOf("Covered", "Metro Link", "24/7 CCTV")),
            DemoSpot("demo-spot-12", "Noida Electronic City Tower P2", "Sector 62, Electronic City, Noida", "Noida", 30.0, 110, 48, true, true, listOf("Covered", "EV Charger", "Monthly Passes")),
            DemoSpot("demo-spot-13", "Indirapuram Habitat Centre Lot", "Ahinsa Khand 1, Indirapuram, Ghaziabad", "Ghaziabad", 25.0, 65, 21, false, false, listOf("Open Air", "Family Safe", "QR Entry")),
            DemoSpot("demo-spot-14", "Vasant Kunj Promenade Basement", "Nelson Mandela Marg, Vasant Kunj, New Delhi", "New Delhi", 55.0, 85, 27, true, true, listOf("Covered", "EV Ready", "Mall Access")),
            DemoSpot("demo-spot-15", "Rajouri Garden West Mall Deck", "Ring Road, Rajouri Garden, New Delhi", "New Delhi", 40.0, 75, 16, true, false, listOf("Covered", "Security Guard", "24/7 CCTV")),
            DemoSpot("demo-spot-16", "Faridabad Sector 21C Transit Bay", "Sector 21C Main Rd, Faridabad", "Faridabad", 25.0, 40, 0, false, false, listOf("Open Air", "Waitlist Enabled"))
        )

        val bookings = listOf(
            Booking(
                id = 1001L,
                parkingId = "demo-spot-01",
                parkingName = "Connaught Place Block A Underground",
                vehicleNo = "DL 01 AB 1234",
                fromTime = "Now",
                toTime = "+2 hrs",
                amount = 80.0,
                status = "ACTIVE",
                entryOtp = generateDemoOtp(),
                isEscrow = true,
                dateStr = "Today",
                accountId = "demo.customer@opacly.local",
                serverId = 9001L,
                paymentStatus = "paid"
            ),
            Booking(
                id = 1002L,
                parkingId = "demo-spot-02",
                parkingName = "CyberHub West Deck",
                vehicleNo = "HR 26 DK 8080",
                fromTime = "10:00",
                toTime = "12:00",
                amount = 120.0,
                status = "COMPLETED",
                isEscrow = true,
                dateStr = "Yesterday",
                accountId = "demo.customer@opacly.local",
                serverId = 9002L,
                paymentStatus = "paid"
            ),
            Booking(
                id = 1003L,
                parkingId = "demo-spot-04",
                parkingName = "Sector 18 Metro Annex",
                vehicleNo = "UP 16 CX 4512",
                fromTime = "09:00",
                toTime = "13:00",
                amount = 140.0,
                status = "COMPLETED",
                isEscrow = true,
                dateStr = "2 days ago",
                accountId = "demo.customer@opacly.local",
                serverId = 9003L,
                paymentStatus = "paid"
            )
        )

        val transactions = listOf(
            DemoTransaction("demo-tx-04", "Connaught Place Block A Underground", 80.0, false, "ESCROW HOLD"),
            DemoTransaction("demo-tx-03", "CyberHub West Deck", 120.0, false, "SETTLED"),
            DemoTransaction("demo-tx-02", "Sector 18 Metro Annex", 140.0, false, "SETTLED"),
            DemoTransaction("demo-tx-01", "Initial Demo Wallet Credit", 2840.0, true, "CREDITED")
        )

        return DemoSandboxState(
            walletBalance = 2500.0,
            spots = spots,
            bookings = bookings,
            transactions = transactions,
            vehicles = listOf("DL 01 AB 1234", "HR 26 DK 8080", "UP 16 CX 4512")
        )
    }

    fun reserve(
        state: DemoSandboxState,
        spotId: String,
        durationHours: Int,
        vehiclePlate: String
    ): Result<DemoSandboxState> {
        val spot = state.spots.firstOrNull { it.id == spotId }
            ?: return Result.failure(IllegalArgumentException("Selected parking spot was not found."))
        if (!spot.isAvailable) {
            return Result.failure(IllegalStateException("This parking spot is currently full."))
        }
        val hrs = min(72, max(1, durationHours))
        val cost = spot.pricePerHour * hrs
        if (state.walletBalance < cost) {
            return Result.failure(IllegalStateException("Not enough demo wallet balance. Add demo funds first."))
        }
        val nextId = (state.bookings.maxOfOrNull { it.id } ?: 1000L) + 1L
        val nextServerId = (state.bookings.maxOfOrNull { it.serverId ?: 9000L } ?: 9000L) + 1L
        val plate = vehiclePlate.trim().uppercase()
        val booking = Booking(
            id = nextId,
            parkingId = spot.id,
            parkingName = spot.name,
            vehicleNo = plate,
            fromTime = "Now",
            toTime = "+${hrs}h",
            amount = cost,
            status = "ACTIVE",
            entryOtp = generateDemoOtp(),
            isEscrow = true,
            dateStr = "Today",
            accountId = "demo.customer@opacly.local",
            serverId = nextServerId,
            paymentStatus = "paid"
        )
        val updatedSpots = state.spots.map {
            if (it.id == spot.id) it.copy(availableSlots = max(0, it.availableSlots - 1)) else it
        }
        val updatedTx = listOf(
            DemoTransaction("demo-tx-$nextId", spot.name, cost, false, "ESCROW HOLD")
        ) + state.transactions
        val updatedVehicles = if (plate.isNotEmpty()) {
            (listOf(plate) + state.vehicles).distinct().take(8)
        } else {
            state.vehicles
        }
        return Result.success(
            state.copy(
                walletBalance = state.walletBalance - cost,
                spots = updatedSpots,
                bookings = listOf(booking) + state.bookings,
                transactions = updatedTx,
                vehicles = updatedVehicles
            )
        )
    }

    fun topUpWallet(state: DemoSandboxState, amount: Double): Result<DemoSandboxState> {
        if (!amount.isFinite() || amount <= 0.0 || amount > 50_000.0) {
            return Result.failure(IllegalArgumentException("Enter an amount between Rs. 1 and Rs. 50,000."))
        }
        val txId = "demo-tx-topup-${state.transactions.size + 1}"
        return Result.success(
            state.copy(
                walletBalance = state.walletBalance + amount,
                transactions = listOf(
                    DemoTransaction(txId, "Demo Wallet Top-Up", amount, true, "CREDITED")
                ) + state.transactions
            )
        )
    }
}

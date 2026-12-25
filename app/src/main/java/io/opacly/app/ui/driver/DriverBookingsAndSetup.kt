package io.opacly.app.ui.driver

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.Booking
import io.opacly.app.data.ParkingListing
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.theme.*
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingSetupScreen(
    listing: ParkingListing,
    viewModel: ParkingViewModel,
    onBack: () -> Unit,
    onBookingConfirmed: (Long) -> Unit
) {
    val colors = OpaclyTheme.colors
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()

    val liveListing = listings.find { it.id == listing.id } ?: listing
    val bookingAccount = remember { profile?.email }
    if (bookingAccount == null || bookingAccount != profile?.email ||
        (!liveListing.isPublic && liveListing.accountId != bookingAccount)
    ) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    MutationFeedback(viewModel)
    val pending by viewModel.mutationPending.collectAsStateWithLifecycle()

    var selectedVehicle by remember { mutableStateOf("") }
    var selectedHours by remember { mutableIntStateOf(2) }

    LaunchedEffect(vehicles) {
        val currentStillExists = vehicles.any { it.licensePlate == selectedVehicle }
        selectedVehicle = when {
            vehicles.isEmpty() -> ""
            !currentStillExists -> vehicles.first().licensePlate
            else -> selectedVehicle
        }
    }

    val totalAmount = liveListing.ratePerHour * selectedHours
    val hasAvailableSlots = liveListing.availableSlots > 0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "Confirm Reservation",
                    fontFamily = GeistFontFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.textPrimary
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surfaceDefault)
        )
        HorizontalDivider(color = colors.borderDefault)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = liveListing.name,
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = colors.textPrimary
                )
                Text(
                    text = liveListing.address,
                    fontFamily = InterFontFamily,
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.LocalParking,
                            contentDescription = null,
                            tint = if (hasAvailableSlots) colors.sysSuccess else colors.sysError,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${liveListing.availableSlots}/${liveListing.totalSlots} slots available",
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            color = colors.textSecondary
                        )
                    }
                    Text(
                        text = "₹${String.format(Locale.US, "%.2f", liveListing.ratePerHour)}/hr",
                        fontFamily = GeistFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = colors.interactiveDefault
                    )
                }
            }

            if (!policy.canReserve) {
                Surface(
                    color = colors.sysWarning.copy(alpha = 0.14f),
                    shape = OpaclyShapes.CardShape,
                    border = BorderStroke(1.dp, colors.sysWarning.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Maintenance mode is active. New bookings are temporarily paused.",
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.sysWarning,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Text(
                "Select Vehicle",
                fontFamily = GeistFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = colors.textPrimary
            )

            if (vehicles.isEmpty()) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No vehicles saved on this account. Add a vehicle in the Profile tab before reserving a slot.",
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        color = colors.sysError
                    )
                }
            } else {
                vehicles.forEach { vehicle ->
                    val isSelected = selectedVehicle == vehicle.licensePlate
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedVehicle = vehicle.licensePlate },
                        shape = OpaclyShapes.CardShape,
                        color = colors.surfaceDefault,
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) colors.interactiveDefault else colors.borderDefault
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.DirectionsCar,
                                    contentDescription = null,
                                    tint = colors.interactiveDefault
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        vehicle.licensePlate,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = colors.textPrimary
                                    )
                                    Text(
                                        vehicle.type,
                                        fontFamily = InterFontFamily,
                                        fontSize = 12.sp,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedVehicle = vehicle.licensePlate },
                                colors = RadioButtonDefaults.colors(selectedColor = colors.interactiveDefault)
                            )
                        }
                    }
                }
            }

            Text(
                "Duration (Hours)",
                fontFamily = GeistFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = colors.textPrimary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(1, 2, 4, 8, 12).forEach { hrs ->
                    val isSelected = selectedHours == hrs
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { selectedHours = hrs },
                        shape = OpaclyShapes.ButtonShapeSmall,
                        color = if (isSelected) colors.interactiveDefault else colors.surfaceDefault,
                        border = BorderStroke(1.dp, if (isSelected) colors.interactiveDefault else colors.borderDefault)
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${hrs}h",
                                fontFamily = GeistFontFamily,
                                color = if (isSelected) Color.White else colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            ReservationPaymentControls(
                policy = policy,
                pending = pending,
                hasVehicle = selectedVehicle.isNotBlank() && vehicles.any { it.licensePlate == selectedVehicle },
                walletBalance = profile?.walletBalance ?: 0.0,
                totalAmount = totalAmount,
                hasAvailableSlots = hasAvailableSlots
            ) { useEscrow ->
                viewModel.reserveSlot(
                    parkingId = liveListing.id,
                    vehicleNo = selectedVehicle,
                    fromTime = "Now",
                    toTime = "+$selectedHours hrs",
                    amount = totalAmount,
                    isEscrow = useEscrow,
                    onComplete = onBookingConfirmed
                )
            }
        }
    }
}

@Composable
internal fun ReservationPaymentControls(
    policy: FeaturePolicy,
    pending: Boolean,
    hasVehicle: Boolean,
    walletBalance: Double,
    totalAmount: Double,
    hasAvailableSlots: Boolean = true,
    onConfirm: (useEscrow: Boolean) -> Unit
) {
    val colors = OpaclyTheme.colors
    // A policy refresh must never turn an escrow selection into an immediate debit.
    var directPayment by remember(policy.escrow) { mutableStateOf(false) }
    val isBalanceSufficient = walletBalance >= totalAmount
    val canConfirm = policy.canReserve && !pending && hasAvailableSlots && hasVehicle &&
        isBalanceSufficient && (policy.escrow || directPayment)
    Surface(
        color = colors.interactiveDefault.copy(alpha = 0.08f),
        shape = OpaclyShapes.CardShape,
        border = BorderStroke(1.dp, colors.interactiveDefault.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = if (policy.escrow) !directPayment else directPayment,
                enabled = policy.canReserve && !pending,
                onCheckedChange = { directPayment = if (policy.escrow) !it else it },
                colors = CheckboxDefaults.colors(checkedColor = colors.interactiveDefault),
                modifier = Modifier.testTag(if (policy.escrow) "escrow_option" else "direct_payment_consent")
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (policy.escrow) "Escrow-protected payment" else "Pay directly without escrow",
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = colors.interactiveDefault
                )
                Text(
                    text = when {
                        !policy.escrow -> "Escrow is unavailable. Confirm that your wallet can be debited directly."
                        directPayment -> "Direct wallet debit applies when you book."
                        else -> "Funds are held securely and settled upon verified exit."
                    },
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }
        }
    }

    if (!isBalanceSufficient) {
        Text(
            text = "Insufficient wallet balance (₹${String.format(Locale.US, "%.2f", walletBalance)}). Add funds in the Wallet tab.",
            fontFamily = InterFontFamily,
            color = colors.sysError,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }

    Button(
        onClick = { if (canConfirm) onConfirm(!directPayment) },
        enabled = canConfirm,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.brandPurple,
            contentColor = colors.brandChartreuse
        ),
        shape = OpaclyShapes.ButtonShape,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag("confirm_booking_button")
    ) {
        val amount = String.format(Locale.US, "%.2f", totalAmount)
        Text(
            text = when {
                !hasAvailableSlots -> "No Slots Available"
                !policy.escrow || directPayment -> "Pay directly (₹$amount)"
                else -> "Confirm Reservation (₹$amount)"
            },
            fontFamily = GeistFontFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun DriverBookingsScreen(
    viewModel: ParkingViewModel,
    onScanEntry: (Booking) -> Unit,
    onScanExit: (Booking) -> Unit,
    onExploreClick: (() -> Unit)? = null
) {
    val colors = OpaclyTheme.colors
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
            .imePadding()
            .padding(16.dp)
    ) {
        Text(
            text = "My Bookings",
            fontFamily = GeistFontFamily,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary
        )
        Text(
            text = "Active passes, entry/exit OTPs, and past reservations.",
            fontFamily = InterFontFamily,
            fontSize = 13.sp,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (bookings.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.ConfirmationNumber,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No bookings yet",
                        fontFamily = GeistFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "Reserve a parking slot from the Explore tab.",
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        color = colors.textSecondary
                    )
                    if (onExploreClick != null) {
                        Spacer(modifier = Modifier.height(14.dp))
                        GlassButton(
                            text = "Browse Parking Map",
                            onClick = onExploreClick,
                            containerColor = colors.brandPurple,
                            contentColor = colors.brandChartreuse
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(bookings, key = { it.id }) { booking ->
                    val listingName = listings.find { it.id == booking.parkingId }?.name ?: booking.parkingId
                    BookingCard(
                        booking = booking,
                        listingName = listingName,
                        viewModel = viewModel,
                        onScanEntry = { onScanEntry(booking) },
                        onScanExit = { onScanExit(booking) }
                    )
                }
            }
        }
    }
}

@Composable
fun BookingCard(
    booking: Booking,
    listingName: String,
    viewModel: ParkingViewModel,
    onScanEntry: () -> Unit,
    onScanExit: () -> Unit
) {
    val colors = OpaclyTheme.colors
    val statusColor = when (booking.status) {
        "PENDING" -> colors.sysWarning
        "ACTIVE" -> colors.sysSuccess
        "COMPLETED" -> colors.interactiveDefault
        else -> colors.sysError
    }

    val escrowLabel = when (booking.status) {
        "PENDING", "ACTIVE" -> "ESCROW LOCKED"
        "COMPLETED" -> "ESCROW SETTLED"
        "CANCELLED" -> "ESCROW REFUNDED"
        else -> "ESCROW"
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        testTag = "booking_card_${booking.id}"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = listingName,
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = colors.textPrimary
                )
                Text(
                    text = "${booking.vehicleNo} • ${booking.fromTime} to ${booking.toTime}",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            Surface(
                shape = OpaclyShapes.BadgeShape,
                color = statusColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.3f))
            ) {
                Text(
                    text = booking.status,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = statusColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "₹${String.format(Locale.US, "%.2f", booking.amount)}",
                fontFamily = GeistFontFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            if (booking.isEscrow) {
                Surface(
                    shape = OpaclyShapes.BadgeShape,
                    color = statusColor.copy(alpha = 0.1f)
                ) {
                    Text(
                        text = escrowLabel,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        if (booking.status == "PENDING" || booking.status == "ACTIVE") {
            val pending by viewModel.mutationPending.collectAsStateWithLifecycle()
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                color = colors.surfaceElevated,
                shape = OpaclyShapes.InputShape,
                border = BorderStroke(1.dp, colors.borderDefault),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (booking.status == "PENDING") "ENTRY OTP" else "EXIT OTP",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textSecondary
                    )
                    Text(
                        text = if (booking.status == "PENDING") booking.entryOtp else booking.exitOtp,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                        color = colors.brandPurpleText
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (pending) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (booking.status == "PENDING") {
                    GlassButton(
                        text = "Scan Entry QR",
                        onClick = onScanEntry,
                        containerColor = colors.interactiveDefault,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "Cancel",
                        onClick = { viewModel.cancelBooking(booking.id) },
                        isOutlined = true,
                        modifier = Modifier.weight(0.7f)
                    )
                } else {
                    GlassButton(
                        text = "Scan Exit QR",
                        onClick = onScanExit,
                        containerColor = colors.brandPurple,
                        contentColor = colors.brandChartreuse,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

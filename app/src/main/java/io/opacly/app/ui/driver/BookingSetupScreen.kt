package io.opacly.app.ui.driver

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.formatInr
import io.opacly.app.data.inrMinor
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.theme.*
import java.util.Locale

@Composable
fun BookingSetupScreen(
    listing: ParkingListing,
    viewModel: ParkingViewModel,
    onBack: () -> Unit,
    onBookingConfirmed: (Long) -> Unit
) = BookingSetupScreen(listing.id, listing.ratePerHour, viewModel, onBack, onBookingConfirmed)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookingSetupScreen(
    listingId: String,
    initialRate: Double?,
    viewModel: ParkingViewModel,
    onBack: () -> Unit,
    onBookingConfirmed: (Long) -> Unit
) {
    val colors = OpaclyTheme.colors
    val garage by viewModel.vehicleState.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
    val escrowSupported by viewModel.bookingEscrowSupported.collectAsStateWithLifecycle()
    val wallet by viewModel.wallet.collectAsStateWithLifecycle()
    val checkingWallet by viewModel.walletRefreshing.collectAsStateWithLifecycle()
    val walletError by viewModel.walletError.collectAsStateWithLifecycle()

    val liveListing = listings.find { it.id == listingId }
    val bookingAccount = remember { profile?.email }
    if (bookingAccount == null || bookingAccount != profile?.email) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    if (liveListing == null || (!liveListing.isPublic && liveListing.accountId != bookingAccount) ||
        !liveListing.ratePerHour.isFinite() || liveListing.ratePerHour <= 0
    ) {
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text("Parking space unavailable") },
            text = { Text("Choose a current listing and review the price before booking.") },
            confirmButton = { TextButton(onClick = onBack) { Text("Back to Explore") } }
        )
        return
    }

    val available = wallet?.takeIf { it.accountId == bookingAccount && it.currency == "INR" }?.availableMinor
    MutationFeedback(viewModel)
    val pending by viewModel.mutationPending.collectAsStateWithLifecycle()

    val selectedVehicle = garage.selected
    val navigation = driverNavigation()
    val selectedHours = navigation.hours
    var reviewedRate by remember(listingId) { mutableStateOf(initialRate) }

    LaunchedEffect(bookingAccount) { viewModel.refreshVehicles() }

    val totalAmount = java.math.BigDecimal.valueOf(liveListing.ratePerHour)
        .multiply(java.math.BigDecimal.valueOf(selectedHours.toLong()))
        .setScale(2, java.math.RoundingMode.HALF_EVEN).toDouble()
    val hasAvailableSlots = liveListing.availableSlots in 1..liveListing.totalSlots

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
                IconButton(onClick = onBack, enabled = !pending) {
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
                            text = if (liveListing.isPublic && hasAvailableSlots) "Available" else "${liveListing.availableSlots}/${liveListing.totalSlots} slots available",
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

            BookingVehiclePicker(
                state = garage,
                enabled = !pending,
                onSelect = viewModel::selectVehicle,
                onRefresh = viewModel::refreshVehicles
            )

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
                reservationHours.forEach { hrs ->
                    val isSelected = selectedHours == hrs
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = !pending) { navigation.hours = hrs },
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

            if (reviewedRate != liveListing.ratePerHour) {
                val message = if (reviewedRate == null) "Review the current total before continuing."
                    else "The hourly rate changed. Review the new total before continuing."
                Text(message, color = colors.sysWarning)
                TextButton(enabled = !pending, onClick = { reviewedRate = liveListing.ratePerHour }) {
                    Text("Review total of ₹${String.format(Locale.US, "%.2f", totalAmount)}")
                }
            } else if (available == null || walletError != null || checkingWallet) {
                if (checkingWallet) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Text(walletError ?: "Wallet balance unavailable.", color = colors.sysWarning)
                    TextButton(enabled = !pending, onClick = { viewModel.refreshRemoteWalletBalance() }) {
                        Text("Check wallet balance")
                    }
                }
            } else key(selectedVehicle, selectedHours, reviewedRate) {
                ReservationPaymentControls(
                    policy = policy.copy(escrow = policy.escrow && escrowSupported),
                    pending = pending,
                    hasVehicle = garage.canBook,
                    walletBalance = available / 100.0,
                    totalAmount = totalAmount,
                    hasAvailableSlots = hasAvailableSlots
                ) { useEscrow ->
                    val chosen = selectedVehicle ?: return@ReservationPaymentControls
                    viewModel.reserveSlot(
                        parkingId = liveListing.id,
                        vehicleNo = chosen.vehicle.licensePlate,
                        vehicleId = chosen.id,
                        durationHours = selectedHours,
                        amount = totalAmount,
                        isEscrow = useEscrow,
                        onComplete = onBookingConfirmed
                    )
                }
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
    val balanceMinor = inrMinor(walletBalance)
    val totalMinor = inrMinor(totalAmount)?.takeIf { it > 0 }
    val isBalanceSufficient = balanceMinor != null && totalMinor != null && balanceMinor >= totalMinor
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
            text = when {
                balanceMinor == null -> "Check your wallet balance before booking."
                totalMinor == null -> "Refresh the listing to check the price."
                else -> "Insufficient wallet balance (${formatInr(balanceMinor)}). Add funds in the Wallet tab."
            },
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
        val amount = totalMinor?.let(::formatInr)
        Text(
            text = when {
                pending -> "Confirming with server..."
                !hasAvailableSlots -> "No Slots Available"
                amount == null -> "Price unavailable"
                !policy.escrow || directPayment -> "Pay directly ($amount)"
                else -> "Confirm Reservation ($amount)"
            },
            fontFamily = GeistFontFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

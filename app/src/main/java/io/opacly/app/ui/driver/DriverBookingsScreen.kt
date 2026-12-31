package io.opacly.app.ui.driver

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.Booking
import io.opacly.app.data.formatInr
import io.opacly.app.data.inrMinor
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.ParkingReceiptDialog
import io.opacly.app.ui.theme.*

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
    val refreshing by viewModel.bookingsRefreshing.collectAsStateWithLifecycle()
    val syncError by viewModel.bookingSyncError.collectAsStateWithLifecycle()
    val pending by viewModel.mutationPending.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) { viewModel.refreshBookings() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
            .imePadding()
            .padding(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "My Bookings",
                fontFamily = GeistFontFamily,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = viewModel::refreshBookings,
                enabled = !refreshing && !pending,
                modifier = Modifier.testTag("refresh_bookings")
            ) {
                Text(if (syncError == null) "Refresh" else "Retry")
            }
        }
        if (refreshing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (syncError != null) {
            Text(syncError.orEmpty(), color = colors.sysError, fontFamily = InterFontFamily)
            if (bookings.isNotEmpty()) Text("Showing saved bookings.", color = colors.textSecondary)
        } else {
            Text(
                text = "Scan a code at the gate to verify entry or exit.",
                fontFamily = InterFontFamily,
                fontSize = 13.sp,
                color = colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        if (bookings.isEmpty() && !refreshing && syncError == null) {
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
                    val matchedListing = listings.find { it.id == booking.parkingId }
                    val listingName = matchedListing?.name
                        ?: booking.parkingName.ifBlank { booking.parkingId }
                    BookingCard(
                        booking = booking,
                        listingName = listingName,
                        listingAddress = matchedListing?.address,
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
    onScanExit: () -> Unit,
    listingAddress: String? = null
) {
    val colors = OpaclyTheme.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var showReceipt by remember(booking.id) { mutableStateOf(false) }
    val serverId = booking.serverId?.takeIf { it > 0L }
    val paid = booking.paymentStatus.equals("paid", ignoreCase = true)
    val validEntryOtp = booking.entryOtp.trim().takeIf { it.length == 6 && it.all(Char::isDigit) }
    val statusColor = when (booking.status) {
        "PENDING" -> colors.sysWarning
        "ACTIVE" -> colors.sysSuccess
        "COMPLETED" -> colors.interactiveDefault
        else -> colors.sysError
    }

    val entries by viewModel.walletTransactions.collectAsStateWithLifecycle()
    val escrowLabel = remember(booking, entries) {
        val amount = inrMinor(booking.amount)
        fun confirmed(type: String, direction: String) = entries.any {
            it.serverId != null && it.status == "SUCCESS" && it.accountId == booking.accountId &&
                it.bookingId == serverId && it.type == type && it.direction == direction &&
                it.currency == "INR" && amount != null && it.amountMinor == amount
        }
        when {
            !booking.isEscrow || serverId == null -> null
            confirmed("REFUND", "CREDIT") -> "ESCROW REFUNDED"
            confirmed("ESCROW_RELEASE", "DEBIT") -> "ESCROW SETTLED"
            booking.status == "CANCELLED" -> "REFUND UNCONFIRMED"
            booking.status == "COMPLETED" -> "SETTLEMENT UNCONFIRMED"
            confirmed("ESCROW_HOLD", "DEBIT") -> "ESCROW LOCKED"
            else -> "HOLD UNCONFIRMED"
        }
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
                    text = listOfNotNull(
                        serverId?.let { "Booking #$it" } ?: "Archived booking",
                        booking.vehicleNo.takeIf { it.isNotBlank() }
                    ).joinToString(" • "),
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
                Text(
                    text = "${booking.fromTime} to ${booking.toTime}",
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    color = colors.textSecondary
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
                text = inrMinor(booking.amount)?.let(::formatInr) ?: "Amount unavailable",
                fontFamily = GeistFontFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            if (escrowLabel != null) {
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

        if (validEntryOtp != null && (booking.status == "PENDING" || booking.status == "ACTIVE")) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = OpaclyShapes.InputShape,
                color = colors.surfaceElevated,
                border = BorderStroke(1.dp, colors.borderDefault),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booking_entry_otp_${booking.id}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "GATE ENTRY OTP",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = colors.textSecondary
                        )
                        Text(
                            text = validEntryOtp,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 3.sp,
                            color = colors.brandTeal
                        )
                    }
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(validEntryOtp))
                            Toast.makeText(context, "Copied entry OTP", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.testTag("copy_entry_otp_btn_${booking.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy entry OTP",
                            tint = colors.interactiveDefault,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy", fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.interactiveDefault)
                    }
                }
            }
        }

        if (showReceipt) {
            ParkingReceiptDialog(
                booking = booking,
                listingName = listingName,
                listingAddress = listingAddress,
                escrowLabel = escrowLabel,
                onDismiss = { showReceipt = false }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        TextButton(
            onClick = { showReceipt = true },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.testTag("booking_receipt_btn_${booking.id}")
        ) {
            Icon(
                imageVector = Icons.Default.Receipt,
                contentDescription = null,
                tint = colors.interactiveDefault,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "View Receipt",
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.interactiveDefault
            )
        }

        if (booking.status == "PENDING" || booking.status == "ACTIVE") {
            val pending by viewModel.mutationPending.collectAsStateWithLifecycle()
            val refreshing by viewModel.bookingsRefreshing.collectAsStateWithLifecycle()
            Spacer(modifier = Modifier.height(12.dp))
            if (serverId == null) {
                Text("No server confirmation. Refresh your bookings.", color = colors.sysWarning)
                return@GlassCard
            }
            if (!paid) {
                Text("Gate access requires confirmed payment. Refresh your bookings.", color = colors.sysWarning)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (pending || refreshing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (booking.status == "PENDING") {
                    if (paid) {
                        GlassButton(
                            text = "Scan Entry QR",
                            onClick = onScanEntry,
                            containerColor = colors.interactiveDefault,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    GlassButton(
                        text = "Cancel",
                        onClick = { viewModel.cancelBooking(booking.id) },
                        isOutlined = true,
                        modifier = Modifier.weight(0.7f)
                    )
                } else if (paid) {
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

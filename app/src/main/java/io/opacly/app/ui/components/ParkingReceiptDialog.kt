package io.opacly.app.ui.components

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.opacly.app.data.Booking
import io.opacly.app.data.formatInr
import io.opacly.app.data.inrMinor
import io.opacly.app.ui.theme.GeistFontFamily
import io.opacly.app.ui.theme.InterFontFamily
import io.opacly.app.ui.theme.JetBrainsMonoFontFamily
import io.opacly.app.ui.theme.OpaclyShapes
import io.opacly.app.ui.theme.OpaclyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Formats a plain-text parking receipt from real booking data only.
 */
internal fun formatParkingReceiptText(
    booking: Booking,
    listingName: String,
    listingAddress: String?,
    escrowLabel: String?
): String {
    val ref = booking.serverId?.takeIf { it > 0L }?.let { "Booking #$it" } ?: "Archived booking"
    val vehicle = booking.vehicleNo.ifBlank { "No vehicle added" }
    val amount = inrMinor(booking.amount)?.let(::formatInr) ?: "Amount unavailable"
    val otpValue = booking.entryOtp.trim().takeIf { it.length == 6 && it.all(Char::isDigit) }
    val lines = buildList {
        add("OPACLY Parking Receipt")
        add("Facility: ${listingName.ifBlank { "OPACLY Parking" }}")
        listingAddress?.takeIf { it.isNotBlank() }?.let { add("Address: $it") }
        add("Reference: $ref")
        add("Status: ${booking.status}")
        add("Window: ${booking.fromTime} to ${booking.toTime}")
        add("Vehicle: $vehicle")
        add("Payment: ${booking.paymentStatus?.uppercase() ?: "PENDING"}")
        otpValue?.let { add("Entry OTP: $it") }
        escrowLabel?.let { add("Escrow: $it") }
        add("Total: $amount")
    }
    return lines.joinToString("\n")
}

/**
 * Thermal-paper styled booking receipt modal inspired by the OPACLY web ReceiptPrinter.
 * Uses only verified booking and facility data, with animated feed-in, reference copy, and sharing.
 */
@Composable
fun ParkingReceiptDialog(
    booking: Booking,
    listingName: String,
    listingAddress: String? = null,
    escrowLabel: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val colors = OpaclyTheme.colors
    var exporting by remember { mutableStateOf(false) }
    val paperColor = if (colors.isDark) Color(0xFF151923) else Color(0xFFFFFFFF)
    val inkPrimary = if (colors.isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A)
    val inkMuted = if (colors.isDark) Color(0xFF94A3B8) else Color(0xFF64748B)
    val dividerColor = if (colors.isDark) Color(0xFF2B3242) else Color(0xFFD6DCE6)

    val reference = booking.serverId?.takeIf { it > 0L }?.let { "#$it" } ?: "LOCAL-${booking.id}"
    val fileSlug = remember(reference) { sanitizeReceiptFilename(reference.removePrefix("#"), "pass") }
    val otpValue = booking.entryOtp.trim().takeIf { it.length == 6 && it.all(Char::isDigit) }
    val vehicleLabel = booking.vehicleNo.ifBlank { "No vehicle added" }
    val amountLabel = inrMinor(booking.amount)?.let(::formatInr) ?: "Amount unavailable"
    val paymentLabel = booking.paymentStatus?.uppercase() ?: "UNCONFIRMED"
    val shareText = remember(booking, listingName, listingAddress, escrowLabel) {
        formatParkingReceiptText(booking, listingName, listingAddress, escrowLabel)
    }

    val savePngLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exporting = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = renderReceiptPngBytes(booking, listingName, listingAddress, escrowLabel)
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: error("Unable to open output stream")
                }.isSuccess
            }
            exporting = false
            Toast.makeText(
                context,
                if (saved) "Saved PNG receipt." else "Could not save PNG receipt.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        exporting = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = renderReceiptPdfBytes(booking, listingName, listingAddress, escrowLabel)
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        ?: error("Unable to open output stream")
                }.isSuccess
            }
            exporting = false
            Toast.makeText(
                context,
                if (saved) "Saved PDF receipt." else "Could not save PDF receipt.",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val reducedMotion = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Throwable) {
            false
        }
    }
    val feedProgress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (!reducedMotion) {
            feedProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
                .testTag("parking_receipt_dialog"),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Printer slot bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .background(colors.brandPurple, OpaclyShapes.BadgeShape)
            )

            // Animated thermal receipt sheet
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .graphicsLayer {
                        val p = feedProgress.value
                        translationY = (1f - p) * -42f
                        alpha = 0.25f + 0.75f * p
                    }
            ) {
                Surface(
                    color = paperColor,
                    shape = RectangleShape,
                    border = BorderStroke(1.dp, dividerColor),
                    shadowElevation = if (colors.isDark) 0.dp else 8.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "OPACLY RECEIPT",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.6.sp,
                                    color = colors.brandTeal
                                )
                                Text(
                                    text = listingName.ifBlank { "OPACLY Parking" },
                                    fontFamily = GeistFontFamily,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = inkPrimary,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                                if (!listingAddress.isNullOrBlank()) {
                                    Text(
                                        text = listingAddress,
                                        fontFamily = InterFontFamily,
                                        fontSize = 12.sp,
                                        color = inkMuted
                                    )
                                }
                            }
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close receipt",
                                    tint = inkMuted
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = dividerColor, thickness = 1.dp)
                        Spacer(modifier = Modifier.height(12.dp))

                        ReceiptLine("REFERENCE", reference, inkPrimary, inkMuted)
                        ReceiptLine("STATUS", booking.status, inkPrimary, inkMuted)
                        ReceiptLine("DATE", booking.dateStr.ifBlank { "-" }, inkPrimary, inkMuted)
                        ReceiptLine("WINDOW", "${booking.fromTime} to ${booking.toTime}", inkPrimary, inkMuted)
                        ReceiptLine("VEHICLE", vehicleLabel, inkPrimary, inkMuted)
                        ReceiptLine("PAYMENT", paymentLabel, inkPrimary, inkMuted)
                        if (otpValue != null) {
                            ReceiptLine("ENTRY OTP", otpValue, colors.brandTeal, inkMuted)
                        }
                        if (escrowLabel != null) {
                            ReceiptLine("ESCROW", escrowLabel, inkPrimary, inkMuted)
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = dividerColor, thickness = 1.dp)
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "TOTAL",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp,
                                color = inkMuted
                            )
                            Text(
                                text = amountLabel,
                                fontFamily = GeistFontFamily,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = inkPrimary
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Present your gate QR code at entry and exit.",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = inkMuted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { savePngLauncher.launch("opacly-receipt-$fileSlug.png") },
                                enabled = !exporting,
                                shape = OpaclyShapes.ButtonShapeSmall,
                                border = BorderStroke(1.dp, dividerColor),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("receipt_save_png_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Image,
                                    contentDescription = null,
                                    tint = inkPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save PNG", fontFamily = InterFontFamily, color = inkPrimary, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { savePdfLauncher.launch("opacly-receipt-$fileSlug.pdf") },
                                enabled = !exporting,
                                shape = OpaclyShapes.ButtonShapeSmall,
                                border = BorderStroke(1.dp, dividerColor),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("receipt_save_pdf_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PictureAsPdf,
                                    contentDescription = null,
                                    tint = inkPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save PDF", fontFamily = InterFontFamily, color = inkPrimary, fontSize = 12.sp)
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(reference))
                                    Toast.makeText(context, "Copied $reference", Toast.LENGTH_SHORT).show()
                                },
                                shape = OpaclyShapes.ButtonShapeSmall,
                                border = BorderStroke(1.dp, dividerColor),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("receipt_copy_ref_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = null,
                                    tint = inkPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy Ref", fontFamily = InterFontFamily, color = inkPrimary, fontSize = 12.sp)
                            }
                            Button(
                                onClick = {
                                    try {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "OPACLY Receipt $reference")
                                            putExtra(Intent.EXTRA_TEXT, shareText)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share Receipt"))
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "Unable to open share sheet.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.brandPurple,
                                    contentColor = colors.brandChartreuse
                                ),
                                shape = OpaclyShapes.ButtonShapeSmall,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("receipt_share_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Share", fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // Serrated thermal tear-off bottom edge
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                ) {
                    val teeth = 20
                    val step = size.width / teeth
                    val path = Path().apply {
                        moveTo(0f, 0f)
                        for (i in 0 until teeth) {
                            lineTo(step * (i + 0.5f), size.height)
                            lineTo(step * (i + 1f), 0f)
                        }
                        close()
                    }
                    drawPath(path = path, color = paperColor)
                }
            }
        }
    }
}

@Composable
private fun ReceiptLine(
    label: String,
    value: String,
    inkPrimary: Color,
    inkMuted: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            color = inkMuted
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = inkPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

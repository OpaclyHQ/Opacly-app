package io.opacly.app.ui.driver

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.opacly.app.R
import io.opacly.app.data.ParkingListing
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.theme.*
import java.util.Locale
import kotlin.math.abs

internal fun hasValidCoordinates(lat: Double, lng: Double): Boolean =
    lat.isFinite() && lng.isFinite() && (lat != 0.0 || lng != 0.0) &&
        lat in -90.0..90.0 && lng in -180.0..180.0

internal fun formatDisplayCoordinates(lat: Double, lng: Double): String {
    val ns = if (lat >= 0.0) "N" else "S"
    val ew = if (lng >= 0.0) "E" else "W"
    return String.format(Locale.US, "%.4f° %s, %.4f° %s", abs(lat), ns, abs(lng), ew)
}

internal fun googleMapsDirectionsUrl(lat: Double, lng: Double): String? =
    if (hasValidCoordinates(lat, lng)) {
        String.format(Locale.US, "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f", lat, lng)
    } else {
        null
    }

private fun slotDrawableFor(listing: ParkingListing): Int {
    return when {
        listing.ratePerHour >= 80.0 -> R.drawable.slot_vip
        listing.ratePerHour >= 50.0 -> R.drawable.slot_premium
        else -> R.drawable.slot_standard
    }
}

@Composable
internal fun FacilityDetails(
    listing: ParkingListing,
    policy: FeaturePolicy,
    origin: MapPoint?,
    onDismiss: () -> Unit,
    onBookListing: (ParkingListing) -> Unit
) {
    val colors = OpaclyTheme.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    // The catalog may expose booking status without a live count. FastAPI checks capacity.
    val hasSlots = (listing.availableSlots == -1 || listing.availableSlots in 1..listing.totalSlots) &&
        listing.ratePerHour.isFinite() && listing.ratePerHour > 0
    val distanceLabel = listing.distanceLabel(origin)
    val directionsUrl = remember(listing.latitude, listing.longitude) {
        googleMapsDirectionsUrl(listing.latitude, listing.longitude)
    }
    val coordLabel = remember(listing.latitude, listing.longitude) {
        if (hasValidCoordinates(listing.latitude, listing.longitude)) {
            formatDisplayCoordinates(listing.latitude, listing.longitude)
        } else null
    }
    Surface(
        color = colors.surfaceDefault,
        shape = OpaclyShapes.SheetShape,
        border = BorderStroke(1.dp, colors.borderDefault),
        shadowElevation = 12.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("listing_detail_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = slotDrawableFor(listing)),
                    contentDescription = listing.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(OpaclyShapes.CardShape)
                        .border(1.dp, colors.borderDefault, OpaclyShapes.CardShape)
                )

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = listing.name,
                            fontFamily = GeistFontFamily,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close details", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        text = "${listing.address}$distanceLabel",
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Text(
                            text = "₹${String.format(Locale.US, "%.2f", listing.ratePerHour)}/hr",
                            fontFamily = GeistFontFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.interactiveDefault
                        )
                        if (listing.isAiPricingEnabled) {
                            Surface(
                                shape = OpaclyShapes.BadgeShape,
                                color = colors.brandPurpleLight
                            ) {
                                Text(
                                    text = "DYNAMIC",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 9.sp,
                                    color = colors.brandPurpleText,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.LocalParking,
                        contentDescription = "Slots",
                        tint = if (hasSlots) colors.sysSuccess else colors.sysError,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            !hasSlots -> "Unavailable"
                            listing.availableSlots == -1 -> "Open for booking"
                            else -> "${listing.availableSlots} of ${listing.totalSlots} slots free"
                        },
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                }

                ReserveSlotButton(policy, hasSlots) { onBookListing(listing) }
            }

            if (directionsUrl != null && coordLabel != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(
                                AnnotatedString(String.format(Locale.US, "%.6f, %.6f", listing.latitude, listing.longitude))
                            )
                            Toast.makeText(context, "Copied coordinates", Toast.LENGTH_SHORT).show()
                        },
                        shape = OpaclyShapes.ButtonShapeSmall,
                        border = BorderStroke(1.dp, colors.borderDefault),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("copy_coords_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = null,
                            tint = colors.textPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = coordLabel,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(directionsUrl)))
                            } catch (_: Exception) {
                                Toast.makeText(context, "Could not open maps app.", Toast.LENGTH_SHORT).show()
                            }
                        },
                        shape = OpaclyShapes.ButtonShapeSmall,
                        border = BorderStroke(1.dp, colors.interactiveDefault.copy(alpha = 0.5f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("open_directions_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Directions,
                            contentDescription = null,
                            tint = colors.interactiveDefault,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Directions",
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.interactiveDefault
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReserveSlotButton(policy: FeaturePolicy, hasSlots: Boolean = true, onClick: () -> Unit) {
    val colors = OpaclyTheme.colors
    Button(
        onClick = onClick,
        enabled = policy.canReserve && hasSlots,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.brandPurple,
            contentColor = colors.brandChartreuse,
            disabledContainerColor = colors.borderDefault,
            disabledContentColor = colors.textSecondary
        ),
        shape = OpaclyShapes.ButtonShape,
        modifier = Modifier.testTag("reserve_slot_button")
    ) {
        Text(
            text = when {
                !policy.canReserve -> "Bookings paused"
                !hasSlots -> "Unavailable"
                else -> "Reserve Slot"
            },
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )
    }
}

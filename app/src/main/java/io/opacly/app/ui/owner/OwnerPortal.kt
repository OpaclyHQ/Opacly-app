package io.opacly.app.ui.owner

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.PricingSuggestion
import io.opacly.app.data.network.GeocodePlace
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.NotificationInbox
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*
import io.opacly.app.ui.verifiedPortalProfile
import java.util.Locale

private fun parseHourlyRate(value: String): Double? {
    val amount = value.trim()
    if (!amount.matches(Regex("""[0-9]+(?:\.[0-9]{1,2})?"""))) return null
    return amount.toDoubleOrNull()?.takeIf { it > 0 && it <= 10_000 }
}

@Composable
private fun HourlyRateDialog(
    listing: ParkingListing,
    pending: Boolean,
    changed: Boolean,
    onClose: () -> Unit,
    onSave: (Double, (Boolean, String?) -> Unit) -> Unit
) {
    var input by remember(listing) { mutableStateOf(String.format(Locale.US, "%.2f", listing.ratePerHour)) }
    var error by remember(listing) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!pending) onClose() },
        containerColor = OpaclyTheme.colors.surfaceDefault,
        shape = OpaclyShapes.CardShapeLarge,
        title = { Text("Edit Hourly Rate", fontFamily = GeistFontFamily) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(listing.name)
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        error = null
                    },
                    label = { Text("Hourly Rate (₹)") },
                    singleLine = true,
                    enabled = !pending && !changed,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                val feedback = if (changed) "This facility changed. Reopen it to review the current rate." else error
                feedback?.let { Text(it, color = OpaclyTheme.colors.sysError) }
            }
        },
        confirmButton = {
            TextButton(enabled = !pending && !changed, onClick = {
                val rate = parseHourlyRate(input)
                if (rate == null) {
                    error = "Enter ₹0.01 to ₹10,000 with up to two decimal places."
                } else {
                    onSave(rate) { ok, message ->
                        if (ok) onClose() else error = message ?: "Rate update failed. Please retry."
                    }
                }
            }) { Text(if (pending) "Saving…" else "Save Rate") }
        },
        dismissButton = { TextButton(enabled = !pending, onClick = onClose) { Text("Cancel") } }
    )
}

@Composable
internal fun PricingAction(
    policy: FeaturePolicy,
    active: Boolean,
    loading: Boolean = false,
    onDisable: () -> Unit,
    onOptimize: () -> Unit
) {
    val colors = OpaclyTheme.colors
    if (active) {
        GlassButton(text = "Disable AI Rate", onClick = onDisable, isOutlined = true)
    } else if (policy.pricing) {
        GlassButton(
            text = if (loading) "Analyzing..." else "Optimize Rate",
            onClick = { if (!loading) onOptimize() },
            containerColor = colors.brandPurple,
            contentColor = colors.brandChartreuse
        )
    } else {
        Text(
            text = "AI pricing paused",
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 11.sp,
            color = colors.textSecondary
        )
    }
}

@Composable
fun OwnerPortal(
    viewModel: ParkingViewModel,
    onLogOut: () -> Unit
) {
    val profile = viewModel.verifiedPortalProfile("OWNER") ?: return
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val facilities by viewModel.facilities.collectAsStateWithLifecycle()
    val totals = facilities.totals
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
    val pricingLoadingIds by viewModel.pricingLoadingIds.collectAsStateWithLifecycle()
    val geocodeResults by viewModel.geocodeResults.collectAsStateWithLifecycle()

    var showAddDialog by remember(profile.email) { mutableStateOf(false) }
    var newListingName by remember(profile.email) { mutableStateOf("") }
    var newListingAddress by remember(profile.email) { mutableStateOf("") }
    var newListingRate by remember(profile.email) { mutableStateOf("") }
    var newListingSlots by remember(profile.email) { mutableStateOf("") }
    var selectedPlace by remember(profile.email) { mutableStateOf<GeocodePlace?>(null) }
    var addDialogError by remember(profile.email) { mutableStateOf<String?>(null) }
    var editing by remember(profile.email) { mutableStateOf<ParkingListing?>(null) }
    // Discard a pending review if pricing is paused, even if the feature is later re-enabled.
    var pendingPricingReview by remember(profile.email, policy.pricing) { mutableStateOf<Pair<ParkingListing, PricingSuggestion>?>(null) }

    val showResult: (Boolean, String?) -> Unit = { ok, message ->
        Toast.makeText(context, if (ok) "Facility updated." else message ?: "Update failed. Please retry.", Toast.LENGTH_LONG).show()
    }

    Scaffold(
        containerColor = colors.canvasEditorial,
        topBar = {
            Surface(
                color = colors.surfaceDefault,
                border = BorderStroke(1.dp, colors.borderDefault)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OpaclyLogo(
                        modifier = Modifier.weight(1f),
                        size = OpaclyLogoSize.XS,
                        framed = true,
                        showWordmark = true,
                        subtitle = "Operator Portal"
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        NotificationInbox(viewModel, profile.email)
                        ThemeToggle(isDarkMode = isDarkMode, onToggle = { viewModel.setDarkMode(it) })
                        IconButton(onClick = { viewModel.logOut { onLogOut() } }) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out", tint = colors.sysError)
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { if (!facilities.creating) showAddDialog = true },
                containerColor = colors.brandPurple,
                contentColor = colors.brandChartreuse,
                shape = OpaclyShapes.ButtonShape
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Parking Lot")
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassCard(modifier = Modifier.weight(1f)) {
                        Text("SETTLED REVENUE", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            totals.revenue?.let { String.format(Locale.US, "₹%,.2f", it) } ?: "Unavailable",
                            fontFamily = GeistFontFamily,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.interactiveDefault
                        )
                    }
                    GlassCard(modifier = Modifier.weight(1f)) {
                        Text("ACTIVE / PENDING", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "${totals.active ?: "Unavailable"} active · ${totals.pending ?: "Unavailable"} pending",
                            fontFamily = GeistFontFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.brandPurpleText
                        )
                    }
                }
            }

            item {
                val occupancy = totals.occupancyPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "unavailable"
                Text("Occupancy $occupancy", color = colors.textSecondary, fontFamily = InterFontFamily)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val status = when {
                        facilities.loading -> "Refreshing facilities…"
                        facilities.error != null && listings.isNotEmpty() -> "Showing last confirmed facilities."
                        facilities.error != null -> "Facility inventory unavailable."
                        !facilities.confirmed -> "Only confirmed facilities are shown. The inventory may be incomplete."
                        listings.isEmpty() -> "No managed facilities."
                        else -> "Inventory confirmed"
                    }
                    Text(status, Modifier.weight(1f), color = colors.textSecondary, fontSize = 12.sp, fontFamily = InterFontFamily)
                    TextButton(
                        enabled = !facilities.loading && !facilities.creating && facilities.pending.isEmpty(),
                        onClick = { viewModel.refreshFacilities() }
                    ) { Text(if (facilities.error != null) "Retry" else "Refresh") }
                }
                facilities.error?.let { Text(it, color = colors.sysError) }
                Text(
                    text = totals.facilityCount?.let { "Managed Facilities ($it)" } ?: "Managed Facilities (total unavailable)",
                    fontFamily = GeistFontFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            }

            items(listings, key = { it.id }) { listing ->
                val isPricingLoading = listing.id in pricingLoadingIds
                val pending = listing.id in facilities.pending
                val available = listing.id in facilities.available
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(listing.name, fontFamily = GeistFontFamily, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Text(listing.address, fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
                        }
                        Text(
                            text = "₹${String.format(Locale.US, "%.2f", listing.ratePerHour)}/hr",
                            fontFamily = GeistFontFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.interactiveDefault
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                pending -> "Saving…"
                                !available -> "Paused"
                                listing.availableSlots < 0 -> "Open"
                                else -> "${listing.availableSlots}/${listing.totalSlots} slots free"
                            },
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = colors.textSecondary
                        )

                        if (!pending && !facilities.loading) PricingAction(
                            policy = policy,
                            active = listing.isAiPricingEnabled,
                            loading = isPricingLoading,
                            onDisable = { viewModel.disableDynamicPricing(listing.id, onResult = showResult) }
                        ) {
                            viewModel.getAiPricingRecommendation(listing.id) { suggestion ->
                                if (suggestion.success && suggestion.recommendedRateInr != null) {
                                    pendingPricingReview = listing to suggestion
                                } else {
                                    Toast.makeText(
                                        context,
                                        suggestion.error ?: "Unable to fetch AI pricing recommendation.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !pending && !facilities.loading, onClick = { editing = listing }) {
                            Text("Edit Rate")
                        }
                        TextButton(enabled = !pending && !facilities.loading, onClick = {
                            viewModel.setFacilityAvailability(listing.id, !available, onResult = showResult)
                        }) { Text(if (available) "Pause bookings" else "Open bookings") }
                    }
                }
            }
        }
    }

    editing?.let { listing ->
        HourlyRateDialog(
            listing = listing,
            pending = listing.id in facilities.pending,
            changed = listing !in listings,
            onClose = { editing = null },
            onSave = { rate, callback -> viewModel.setHourlyRate(listing.id, rate, onResult = callback) }
        )
    }

    pendingPricingReview?.takeIf { policy.pricing }?.let { (listing, suggestion) ->
        val pending = listing.id in facilities.pending
        val changed = listing !in listings
        val proposedRate = suggestion.recommendedRateInr ?: listing.ratePerHour
        AlertDialog(
            onDismissRequest = { if (!pending) pendingPricingReview = null },
            containerColor = colors.surfaceDefault,
            shape = OpaclyShapes.CardShapeLarge,
            title = {
                Text("Review AI Pricing Recommendation", fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${listing.name}: ₹${String.format(Locale.US, "%.2f", listing.ratePerHour)}/hr -> ₹${String.format(Locale.US, "%.2f", proposedRate)}/hr",
                        fontFamily = GeistFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.interactiveDefault
                    )
                    Text(
                        suggestion.rationale,
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        color = colors.textSecondary
                    )
                    if (changed) Text("This facility changed. Request a new recommendation.", color = colors.sysError)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !pending && !changed && !facilities.loading,
                    onClick = {
                        viewModel.saveDynamicPricing(listing.id, proposedRate) { ok, err ->
                            if (ok) {
                                pendingPricingReview = null
                                Toast.makeText(context, "Dynamic pricing applied.", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, err ?: "Failed to update rate.", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) { Text(if (pending) "Saving…" else "Apply Rate") }
            },
            dismissButton = {
                TextButton(enabled = !pending, onClick = { pendingPricingReview = null }) {
                    Text("Dismiss", fontFamily = InterFontFamily, color = colors.textSecondary)
                }
            }
        )
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { if (!facilities.creating) showAddDialog = false },
            containerColor = colors.surfaceDefault,
            shape = OpaclyShapes.CardShapeLarge,
            title = {
                Text("Add Parking Facility", fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = newListingName,
                        enabled = !facilities.creating,
                        onValueChange = {
                            newListingName = it
                            addDialogError = null
                        },
                        label = { Text("Facility Name", fontFamily = InterFontFamily) },
                        shape = OpaclyShapes.InputShape,
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newListingAddress,
                        enabled = !facilities.creating,
                        onValueChange = {
                            newListingAddress = it
                            selectedPlace = null
                            addDialogError = null
                            viewModel.searchLocations(it)
                        },
                        label = { Text("Address (type to search locations)", fontFamily = InterFontFamily) },
                        shape = OpaclyShapes.InputShape,
                        singleLine = true
                    )
                    if (geocodeResults.isNotEmpty() && selectedPlace == null) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            geocodeResults.take(3).forEach { place ->
                                TextButton(
                                    onClick = {
                                        selectedPlace = place
                                        newListingAddress = place.formattedAddress.ifBlank { place.name }
                                        addDialogError = null
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        place.formattedAddress.ifBlank { place.name },
                                        fontFamily = InterFontFamily,
                                        fontSize = 11.sp,
                                        color = colors.interactiveDefault,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newListingRate,
                        enabled = !facilities.creating,
                        onValueChange = {
                            newListingRate = it
                            addDialogError = null
                        },
                        label = { Text("Hourly Rate (₹)", fontFamily = InterFontFamily) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = OpaclyShapes.InputShape,
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newListingSlots,
                        enabled = !facilities.creating,
                        onValueChange = {
                            newListingSlots = it
                            addDialogError = null
                        },
                        label = { Text("Total Slots", fontFamily = InterFontFamily) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = OpaclyShapes.InputShape,
                        singleLine = true
                    )
                    addDialogError?.let { err ->
                        Text(err, fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.sysError)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !facilities.creating && !facilities.loading,
                    onClick = {
                        val rate = parseHourlyRate(newListingRate)
                        val slots = newListingSlots.trim().toIntOrNull()
                        if (newListingName.isBlank() || newListingAddress.isBlank()) {
                            addDialogError = "Facility name and address are required."
                            return@TextButton
                        }
                        if (rate == null) {
                            addDialogError = "Enter ₹0.01 to ₹10,000 with up to two decimal places."
                            return@TextButton
                        }
                        if (slots == null || slots !in 1..5000) {
                            addDialogError = "Total slots must be between 1 and 5000."
                            return@TextButton
                        }
                        val lat = selectedPlace?.latitude
                        val lng = selectedPlace?.longitude
                        if (lat == null || lng == null || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
                            addDialogError = "Select a verified address from the location suggestions."
                            return@TextButton
                        }
                        viewModel.addListing(newListingName, newListingAddress, rate, slots, lat, lng) { ok, err ->
                            if (ok) {
                                showAddDialog = false
                                newListingName = ""
                                newListingAddress = ""
                                newListingRate = ""
                                newListingSlots = ""
                                selectedPlace = null
                                viewModel.searchLocations("")
                                addDialogError = null
                                Toast.makeText(context, "Facility saved.", Toast.LENGTH_SHORT).show()
                            } else {
                                addDialogError = err ?: "Unable to save facility."
                            }
                        }
                    }
                ) { Text(if (facilities.creating) "Saving…" else "Save Facility") }
            },
            dismissButton = {
                TextButton(enabled = !facilities.creating, onClick = {
                    showAddDialog = false
                    addDialogError = null
                }) {
                    Text("Cancel", fontFamily = InterFontFamily, color = colors.textSecondary)
                }
            }
        )
    }
}

package io.opacly.app.ui.owner

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.PricingSuggestion
import io.opacly.app.data.network.GeocodePlace
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*
import java.util.Locale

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
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val allowedRoles by viewModel.allowedRoles.collectAsStateWithLifecycle()
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
    val pricingLoadingIds by viewModel.pricingLoadingIds.collectAsStateWithLifecycle()
    val geocodeResults by viewModel.geocodeResults.collectAsStateWithLifecycle()

    var showAddDialog by remember { mutableStateOf(false) }
    var newListingName by remember { mutableStateOf("") }
    var newListingAddress by remember { mutableStateOf("") }
    var newListingRate by remember { mutableStateOf("50") }
    var newListingSlots by remember { mutableStateOf("20") }
    var selectedPlace by remember { mutableStateOf<GeocodePlace?>(null) }
    var addDialogError by remember { mutableStateOf<String?>(null) }
    // Discard a pending review if pricing is paused, even if the feature is later re-enabled.
    var pendingPricingReview by remember(policy.pricing) { mutableStateOf<Pair<ParkingListing, PricingSuggestion>?>(null) }

    val settledRevenue = bookings.filter { it.status == "COMPLETED" }.sumOf { it.amount }
    val activeCount = bookings.count { it.status == "ACTIVE" }
    val pendingCount = bookings.count { it.status == "PENDING" }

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
                        size = OpaclyLogoSize.XS,
                        framed = true,
                        showWordmark = true,
                        subtitle = "Operator Portal"
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                onClick = { showAddDialog = true },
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
                            "₹${String.format(Locale.US, "%.2f", settledRevenue)}",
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
                            "$activeCount active • $pendingCount pending",
                            fontFamily = GeistFontFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.brandPurpleText
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Managed Facilities (${listings.size})",
                        fontFamily = GeistFontFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    if ("DRIVER" in allowedRoles) {
                        TextButton(onClick = { viewModel.switchRole("DRIVER") }) {
                            Text("Switch to Driver", fontFamily = InterFontFamily, color = colors.interactiveDefault)
                        }
                    }
                }
            }

            if (listings.isEmpty()) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "No parking facilities yet",
                                fontFamily = GeistFontFamily,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Add your first parking lot to start accepting bookings.",
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp,
                                color = colors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            GlassButton(
                                text = "Add Parking Facility",
                                onClick = { showAddDialog = true },
                                containerColor = colors.brandPurple,
                                contentColor = colors.brandChartreuse
                            )
                        }
                    }
                }
            }

            items(listings, key = { it.id }) { listing ->
                val isPricingLoading = listing.id in pricingLoadingIds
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
                            text = "${listing.availableSlots}/${listing.totalSlots} slots free",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            color = colors.textSecondary
                        )

                        PricingAction(
                            policy = policy,
                            active = listing.isAiPricingEnabled,
                            loading = isPricingLoading,
                            onDisable = { viewModel.disableDynamicPricing(listing.id) }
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
                }
            }
        }
    }

    pendingPricingReview?.takeIf { policy.pricing }?.let { (listing, suggestion) ->
        val proposedRate = suggestion.recommendedRateInr ?: listing.ratePerHour
        AlertDialog(
            onDismissRequest = { pendingPricingReview = null },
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
                }
            },
            confirmButton = {
                GlassButton(
                    text = "Apply Rate",
                    onClick = {
                        viewModel.saveDynamicPricing(listing.id, proposedRate) { ok, err ->
                            if (ok) {
                                pendingPricingReview = null
                                Toast.makeText(context, "Dynamic pricing applied.", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, err ?: "Failed to update rate.", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    containerColor = colors.brandPurple,
                    contentColor = colors.brandChartreuse
                )
            },
            dismissButton = {
                TextButton(onClick = { pendingPricingReview = null }) {
                    Text("Dismiss", fontFamily = InterFontFamily, color = colors.textSecondary)
                }
            }
        )
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = colors.surfaceDefault,
            shape = OpaclyShapes.CardShapeLarge,
            title = {
                Text("Add Parking Facility", fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newListingName,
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
                        Text(
                            err,
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            color = colors.sysError,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
                        )
                    }
                }
            },
            confirmButton = {
                GlassButton(
                    text = "Save Facility",
                    onClick = {
                        val rate = newListingRate.trim().toDoubleOrNull()
                        val slots = newListingSlots.trim().toIntOrNull()
                        if (newListingName.isBlank() || newListingAddress.isBlank()) {
                            addDialogError = "Facility name and address are required."
                            return@GlassButton
                        }
                        if (rate == null || !rate.isFinite() || rate <= 0.0) {
                            addDialogError = "Enter a positive hourly rate greater than zero."
                            return@GlassButton
                        }
                        if (slots == null || slots !in 1..5000) {
                            addDialogError = "Total slots must be between 1 and 5000."
                            return@GlassButton
                        }
                        val lat = selectedPlace?.latitude ?: geocodeResults.firstOrNull()?.latitude
                        val lng = selectedPlace?.longitude ?: geocodeResults.firstOrNull()?.longitude
                        if (lat == null || lng == null) {
                            addDialogError = "Select a verified address from the location suggestions."
                            return@GlassButton
                        }
                        viewModel.addListing(newListingName, newListingAddress, rate, slots, lat, lng) { ok, err ->
                            if (ok) {
                                showAddDialog = false
                                newListingName = ""
                                newListingAddress = ""
                                selectedPlace = null
                                addDialogError = null
                                Toast.makeText(context, "Facility saved.", Toast.LENGTH_SHORT).show()
                            } else {
                                addDialogError = err ?: "Unable to save facility."
                            }
                        }
                    },
                    containerColor = colors.brandPurple,
                    contentColor = colors.brandChartreuse
                )
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddDialog = false
                    addDialogError = null
                }) {
                    Text("Cancel", fontFamily = InterFontFamily, color = colors.textSecondary)
                }
            }
        )
    }
}

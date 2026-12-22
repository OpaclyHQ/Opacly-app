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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*

@Composable
internal fun PricingAction(
    policy: FeaturePolicy,
    active: Boolean,
    onDisable: () -> Unit,
    onOptimize: () -> Unit
) {
    val colors = OpaclyTheme.colors
    if (active) {
        GlassButton(text = "Disable AI Rate", onClick = onDisable, isOutlined = true)
    } else if (policy.pricing) {
        GlassButton(
            text = "Optimize Rate",
            onClick = onOptimize,
            containerColor = colors.brandPurple,
            contentColor = colors.brandChartreuse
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
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()

    var showAddDialog by remember { mutableStateOf(false) }
    var newListingName by remember { mutableStateOf("") }
    var newListingAddress by remember { mutableStateOf("") }
    var newListingRate by remember { mutableStateOf("50") }
    var newListingSlots by remember { mutableStateOf("20") }

    val totalRevenue = bookings.filter { it.status == "COMPLETED" || it.status == "ACTIVE" }.sumOf { it.amount }
    val activeCount = bookings.count { it.status == "ACTIVE" || it.status == "PENDING" }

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
                        Text("REVENUE", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("₹${totalRevenue.toInt()}", fontFamily = GeistFontFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.interactiveDefault)
                    }
                    GlassCard(modifier = Modifier.weight(1f)) {
                        Text("ACTIVE BOOKINGS", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("$activeCount", fontFamily = GeistFontFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.brandPurpleText)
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
                    TextButton(onClick = { viewModel.switchRole("DRIVER") }) {
                        Text("Switch to Driver", fontFamily = InterFontFamily, color = colors.interactiveDefault)
                    }
                }
            }

            items(listings) { listing ->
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
                            text = "₹${listing.ratePerHour.toInt()}/hr",
                            fontFamily = GeistFontFamily,
                            fontSize = 16.sp,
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
                            onDisable = { viewModel.disableDynamicPricing(listing.id) }
                        ) {
                            viewModel.getAiPricingRecommendation(listing.id) { recommendation, suggestedRate ->
                                viewModel.saveDynamicPricing(listing.id, suggestedRate)
                                Toast.makeText(context, recommendation, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
        }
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
                        onValueChange = { newListingName = it },
                        label = { Text("Facility Name", fontFamily = InterFontFamily) },
                        shape = OpaclyShapes.InputShape,
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newListingAddress,
                        onValueChange = { newListingAddress = it },
                        label = { Text("Address", fontFamily = InterFontFamily) },
                        shape = OpaclyShapes.InputShape,
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newListingRate,
                        onValueChange = { newListingRate = it },
                        label = { Text("Hourly Rate (₹)", fontFamily = InterFontFamily) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = OpaclyShapes.InputShape,
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newListingSlots,
                        onValueChange = { newListingSlots = it },
                        label = { Text("Total Slots", fontFamily = InterFontFamily) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = OpaclyShapes.InputShape,
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                GlassButton(
                    text = "Save Facility",
                    onClick = {
                        val rate = newListingRate.toDoubleOrNull() ?: 50.0
                        val slots = newListingSlots.toIntOrNull() ?: 20
                        if (newListingName.isNotBlank() && newListingAddress.isNotBlank()) {
                            viewModel.addListing(newListingName, newListingAddress, rate, slots, 28.6304, 77.2177)
                            showAddDialog = false
                            newListingName = ""
                            newListingAddress = ""
                        }
                    },
                    containerColor = colors.brandPurple,
                    contentColor = colors.brandChartreuse
                )
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel", fontFamily = InterFontFamily, color = colors.textSecondary)
                }
            }
        )
    }
}

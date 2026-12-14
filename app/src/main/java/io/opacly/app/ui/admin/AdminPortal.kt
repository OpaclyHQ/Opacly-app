package io.opacly.app.ui.admin

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*

@Composable
fun AdminPortal(
    viewModel: ParkingViewModel,
    onLogOut: () -> Unit
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val featureFlags by viewModel.featureFlags.collectAsStateWithLifecycle()
    val adminUsers by viewModel.adminUsersList.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.fetchAdminUsers()
        viewModel.fetchFeatureFlags()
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
                        size = OpaclyLogoSize.XS,
                        framed = true,
                        showWordmark = true,
                        subtitle = "Admin Console"
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ThemeToggle(isDarkMode = isDarkMode, onToggle = { viewModel.setDarkMode(it) })
                        IconButton(onClick = { viewModel.logOut { onLogOut() } }) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Sign Out", tint = colors.sysError)
                        }
                    }
                }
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
                        Text("FACILITIES", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("${listings.size}", fontFamily = GeistFontFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.interactiveDefault)
                    }
                    GlassCard(modifier = Modifier.weight(1f)) {
                        Text("BOOKINGS", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("${bookings.size}", fontFamily = GeistFontFamily, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.brandPurpleText)
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Feature Flags", fontFamily = GeistFontFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                    TextButton(onClick = { viewModel.switchRole("DRIVER") }) {
                        Text("Switch to Driver", fontFamily = InterFontFamily, color = colors.interactiveDefault)
                    }
                }
            }

            items(featureFlags) { flag ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(flag.name, fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Text(flag.description, fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
                        }
                        Switch(
                            checked = flag.value,
                            onCheckedChange = { isChecked ->
                                viewModel.updateFeatureFlag(flag.name, isChecked) { success ->
                                    if (!success) {
                                        Toast.makeText(context, "Failed to update flag.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        )
                    }
                }
            }

            item {
                Text("Registered Users (${adminUsers.size})", fontFamily = GeistFontFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            }

            items(adminUsers) { user ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(user.name, fontFamily = GeistFontFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Text("${user.email} • ${user.role}", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = colors.textSecondary)
                        }
                        if (!user.is_protected) {
                            IconButton(onClick = {
                                viewModel.deleteAdminUser(user.email) { _, msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete User", tint = colors.sysError)
                            }
                        }
                    }
                }
            }

            item {
                Text("Parking Facilities", fontFamily = GeistFontFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            }

            items(listings) { listing ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(listing.name, fontFamily = GeistFontFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Text(listing.address, fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
                        }
                        IconButton(onClick = { viewModel.deleteListing(listing.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Listing", tint = colors.sysError)
                        }
                    }
                }
            }
        }
    }
}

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
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassButton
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
    val adminUsersLoading by viewModel.adminUsersLoading.collectAsStateWithLifecycle()
    val adminUsersError by viewModel.adminUsersError.collectAsStateWithLifecycle()
    val allowedRoles by viewModel.allowedRoles.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()

    var pendingUserDeletion by remember { mutableStateOf<AdminUserItem?>(null) }
    var pendingListingDeletion by remember { mutableStateOf<ParkingListing?>(null) }

    LaunchedEffect(profile?.role) {
        if (profile?.role == "ADMIN") {
            viewModel.fetchAdminUsers()
            viewModel.fetchFeatureFlags()
        }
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
                    if ("DRIVER" in allowedRoles) {
                        TextButton(onClick = { viewModel.switchRole("DRIVER") }) {
                            Text("Switch to Driver", fontFamily = InterFontFamily, color = colors.interactiveDefault)
                        }
                    }
                }
            }

            items(featureFlags, key = { it.name }) { flag ->
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(flag.name, fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                                if (flag.is_protected) {
                                    Text("PROTECTED", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = colors.sysWarning)
                                }
                            }
                            Text(flag.description, fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
                        }
                        Switch(
                            checked = flag.value,
                            enabled = !flag.is_protected,
                            onCheckedChange = { isChecked ->
                                viewModel.updateFeatureFlag(flag.name, isChecked) { success ->
                                    if (!success) {
                                        Toast.makeText(
                                            context,
                                            viewModel.mutationError.value ?: "Failed to update flag; reverted.",
                                            Toast.LENGTH_SHORT
                                        ).show()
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

            if (adminUsersLoading) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = colors.interactiveDefault)
                            Text("Loading directory...", fontFamily = InterFontFamily, fontSize = 13.sp, color = colors.textSecondary)
                        }
                    }
                }
            } else if (adminUsersError != null) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(adminUsersError!!, fontFamily = InterFontFamily, fontSize = 13.sp, color = colors.sysError)
                            GlassButton(text = "Retry", onClick = viewModel::fetchAdminUsers, isOutlined = true)
                        }
                    }
                }
            } else if (adminUsers.isEmpty()) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text("No registered directory users returned.", fontFamily = InterFontFamily, fontSize = 13.sp, color = colors.textSecondary)
                    }
                }
            }

            items(adminUsers, key = { it.email }) { user ->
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
                            IconButton(onClick = { pendingUserDeletion = user }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete User", tint = colors.sysError)
                            }
                        }
                    }
                }
            }

            item {
                Text("Parking Facilities", fontFamily = GeistFontFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            }

            items(listings, key = { it.id }) { listing ->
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
                        IconButton(onClick = { pendingListingDeletion = listing }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Listing", tint = colors.sysError)
                        }
                    }
                }
            }
        }
    }

    pendingUserDeletion?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingUserDeletion = null },
            containerColor = colors.surfaceDefault,
            shape = OpaclyShapes.CardShapeLarge,
            title = {
                Text("Delete User Account?", fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Text(
                    "Remove ${target.name} (${target.email}) from the platform directory? This cannot be undone.",
                    fontFamily = InterFontFamily,
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteAdminUser(target.email) { _, msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                        pendingUserDeletion = null
                    }
                ) {
                    Text("Delete", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, color = colors.sysError)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUserDeletion = null }) {
                    Text("Cancel", fontFamily = InterFontFamily, color = colors.textSecondary)
                }
            }
        )
    }

    pendingListingDeletion?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingListingDeletion = null },
            containerColor = colors.surfaceDefault,
            shape = OpaclyShapes.CardShapeLarge,
            title = {
                Text("Delete Parking Facility?", fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Text(
                    "Remove ${target.name} (${target.address})? Active or pending bookings must be cleared first.",
                    fontFamily = InterFontFamily,
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteListing(target.id) { ok, err ->
                            Toast.makeText(
                                context,
                                if (ok) "Listing deleted." else (err ?: "Unable to delete listing."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        pendingListingDeletion = null
                    }
                ) {
                    Text("Delete", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, color = colors.sysError)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingListingDeletion = null }) {
                    Text("Cancel", fontFamily = InterFontFamily, color = colors.textSecondary)
                }
            }
        )
    }
}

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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.NetworkTelemetry
import io.opacly.app.ui.NotificationInbox
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.SkeletonCard
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*
import io.opacly.app.ui.verifiedPortalProfile
import java.util.Locale

@Composable
fun AdminPortal(
    viewModel: ParkingViewModel,
    onLogOut: () -> Unit
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val admin by viewModel.adminState.collectAsStateWithLifecycle()
    val profile = viewModel.verifiedPortalProfile("ADMIN")
    if (!admin.authorized || profile == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("Administrator access required.", color = colors.textPrimary)
            TextButton(onClick = { viewModel.logOut(onLogOut) }) { Text("Sign out") }
        }
        return
    }

    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val facilities by viewModel.facilities.collectAsStateWithLifecycle()
    val totals = facilities.totals
    val featureFlags by viewModel.featureFlags.collectAsStateWithLifecycle()
    val adminUsers by viewModel.adminUsersList.collectAsStateWithLifecycle()
    val backendHealth by viewModel.backendHealth.collectAsStateWithLifecycle()
    var pendingListingId by remember(profile.email) { mutableStateOf<String?>(null) }

    LaunchedEffect(profile.email) {
        viewModel.checkBackendHealth()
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
                        subtitle = "Admin Console"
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
                        Text(totals.facilityCount?.toString() ?: "Unavailable", fontFamily = GeistFontFamily, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.interactiveDefault)
                        Text("Active catalog", color = colors.textSecondary, fontSize = 12.sp)
                    }
                    GlassCard(modifier = Modifier.weight(1f)) {
                        Text("PAID REVENUE", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(totals.revenue?.let { String.format(Locale.US, "₹%,.2f", it) } ?: "Unavailable", fontFamily = GeistFontFamily, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.brandPurpleText)
                    }
                }
            }

            item {
                val latency = remember(backendHealth, featureFlags.size, adminUsers.size) {
                    NetworkTelemetry.latencySnapshot()
                }
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("SYSTEM HEALTH & LATENCY", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "API: ${backendHealth ?: "checking..."} • p50 ${latency.p50Ms}ms / p95 ${latency.p95Ms}ms (${latency.sampleCount} req)",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = colors.textPrimary
                            )
                        }
                        TextButton(onClick = viewModel::checkBackendHealth) {
                            Text("Refresh", fontFamily = InterFontFamily, color = colors.interactiveDefault)
                        }
                    }
                }
            }

            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("BOOKINGS", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary)
                    Text(
                        "Active ${totals.active ?: "unavailable"} · Pending ${totals.pending ?: "unavailable"} · Completed ${totals.completed ?: "unavailable"}",
                        color = colors.textPrimary, fontFamily = InterFontFamily
                    )
                    Text("Active users ${totals.activeUsers ?: "unavailable"}", color = colors.textSecondary)
                    val occupancy = totals.occupancyPercent?.let { String.format(Locale.US, "%.1f%%", it) }
                    Text("Occupancy ${occupancy ?: "unavailable"}", color = colors.textSecondary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                facilities.loading -> "Refreshing dashboard…"
                                facilities.error != null -> "Updates unavailable. Any figures shown are from the last successful sync."
                                !facilities.confirmed -> "Facility list may be incomplete."
                                else -> "Server totals"
                            },
                            modifier = Modifier.weight(1f), fontFamily = InterFontFamily,
                            fontSize = 12.sp, color = colors.textSecondary
                        )
                        TextButton(
                            enabled = !facilities.loading && facilities.pending.isEmpty(),
                            onClick = { viewModel.refreshFacilities() }
                        ) { Text(if (facilities.error != null) "Retry" else "Refresh") }
                    }
                    facilities.error?.let { Text(it, color = colors.sysError) }
                }
            }

            item {
                Text("Feature Flags", fontFamily = GeistFontFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                AdminSectionStatus(
                    admin.loadingFlags, admin.flagError,
                    emptyMessage = if (featureFlags.isEmpty()) "No feature flags." else null,
                    retryEnabled = admin.pendingFlags.isEmpty(),
                    retry = viewModel::fetchFeatureFlags
                )
            }

            if (admin.loadingFlags && featureFlags.isEmpty()) {
                items(2, key = { "flag-skeleton:$it" }) {
                    SkeletonCard(lines = 2)
                }
            }

            items(featureFlags, key = { "flag:${it.name}" }) { flag ->
                val pending = flag.name in admin.pendingFlags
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
                            if (pending) Text("Saving…", color = colors.textSecondary)
                        }
                        AdminFlagSwitch(flag, pending || admin.loadingFlags) { value ->
                            viewModel.updateFeatureFlag(flag.name, value) { success ->
                                if (!success) {
                                    val reason = viewModel.adminState.value.flagError ?: "Flag unchanged. Please retry."
                                    Toast.makeText(context, reason, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text("Registered Users (${adminUsers.size})", fontFamily = GeistFontFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                AdminSectionStatus(
                    admin.loadingUsers, admin.userError,
                    emptyMessage = if (adminUsers.isEmpty()) "No registered users." else null,
                    retryEnabled = admin.pendingUsers.isEmpty(),
                    retry = viewModel::fetchAdminUsers
                )
            }

            if (admin.loadingUsers && adminUsers.isEmpty()) {
                items(2, key = { "user-skeleton:$it" }) {
                    SkeletonCard(lines = 2)
                }
            }

            items(adminUsers, key = { "user:${it.email}" }) { user ->
                val pending = user.email in admin.pendingUsers
                val self = user.email.equals(profile.email, ignoreCase = true)
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(user.name, fontFamily = GeistFontFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Text("${user.email} • ${user.role}", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = colors.textSecondary)
                            if (pending) Text("Deleting…", color = colors.textSecondary)
                            if (self) Text("Current account", color = colors.textSecondary)
                            if (user.is_protected) Text("Protected", color = colors.textSecondary)
                        }
                        AdminDeleteUser(user, pending || admin.loadingUsers || self) {
                            viewModel.deleteAdminUser(user.email) { success, message ->
                                Toast.makeText(context, message, if (success) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }

            item {
                Text("Parking Facilities", fontFamily = GeistFontFamily, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                if (listings.isEmpty() && !facilities.loading) {
                    Text(
                        if (facilities.confirmed) "No facilities found." else "Facility inventory unavailable.",
                        color = colors.textSecondary
                    )
                }
            }

            items(listings, key = { "listing:${it.id}" }) { listing ->
                val pending = listing.id in facilities.pending
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(listing.name, fontFamily = GeistFontFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                            Text(listing.address, fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
                            if (pending) Text("Deleting…", color = colors.textSecondary)
                        }
                        IconButton(enabled = !pending && !facilities.loading, onClick = { pendingListingId = listing.id }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete ${listing.name}", tint = colors.sysError)
                        }
                    }
                }
            }
        }
    }

    pendingListingId?.let { id ->
        val target = listings.firstOrNull { it.id == id } ?: return@let
        AlertDialog(
            onDismissRequest = { pendingListingId = null },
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
                    enabled = id !in facilities.pending && !facilities.loading,
                    onClick = {
                        viewModel.deleteListing(target.id) { ok, err ->
                            Toast.makeText(
                                context,
                                if (ok) "Listing deleted." else (err ?: "Unable to delete listing."),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        pendingListingId = null
                    }
                ) {
                    Text("Delete", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, color = colors.sysError)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingListingId = null }) {
                    Text("Cancel", fontFamily = InterFontFamily, color = colors.textSecondary)
                }
            }
        )
    }
}

@Composable
internal fun AdminSectionStatus(
    loading: Boolean,
    error: String?,
    emptyMessage: String?,
    retryEnabled: Boolean = true,
    retry: () -> Unit
) {
    val colors = OpaclyTheme.colors
    when {
        loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error, color = colors.sysError, modifier = Modifier.weight(1f))
            TextButton(enabled = retryEnabled, onClick = retry) { Text("Retry") }
        }
        emptyMessage != null -> Text(emptyMessage, color = colors.textSecondary)
    }
}

@Composable
internal fun AdminFlagSwitch(flag: FeatureFlag, pending: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = flag.value,
        enabled = !flag.is_protected && !pending,
        onCheckedChange = onChange,
        modifier = Modifier.semantics { contentDescription = flag.name }
    )
}

@Composable
internal fun AdminDeleteUser(user: AdminUserItem, pending: Boolean, onDelete: () -> Unit) {
    val colors = OpaclyTheme.colors
    var confirming by remember(user, pending) { mutableStateOf(false) }
    val allowed = !user.is_protected && !pending
    IconButton(enabled = allowed, onClick = { confirming = true }) {
        Icon(Icons.Default.Delete, contentDescription = "Delete ${user.name}")
    }
    if (allowed && confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            containerColor = colors.surfaceDefault,
            shape = OpaclyShapes.CardShapeLarge,
            title = {
                Text("Delete user?", fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Text(
                    "Remove ${user.name} (${user.email}) from the platform directory? This cannot be undone.",
                    fontFamily = InterFontFamily,
                    color = colors.textSecondary
                )
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("Cancel", color = colors.textSecondary) }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onDelete()
                }) { Text("Delete", color = colors.sysError) }
            }
        )
    }
}

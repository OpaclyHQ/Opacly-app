package io.opacly.app.ui.driver

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.RegisteredVehicle
import io.opacly.app.data.vehicleTypes
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.LegalDocumentDialog
import io.opacly.app.ui.components.OPACLY_LEGAL_DOCS
import io.opacly.app.ui.theme.*
import kotlinx.coroutines.launch

@Composable
internal fun BiometricLockSwitch(checked: Boolean, enabled: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        enabled = enabled,
        onCheckedChange = onCheckedChange,
        modifier = Modifier.testTag("biometric_lock_switch")
    )
}

@Composable
internal fun BiometricLockSetting(
    policy: FeaturePolicy, checked: Boolean, busy: Boolean, onCheckedChange: (Boolean) -> Unit
) {
    val colors = OpaclyTheme.colors
    val available = checked || policy.biometricEnrollment
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Biometric Lock",
                fontFamily = GeistFontFamily,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            Text(
                text = if (available) "Require biometric verification on sensitive actions."
                    else "New biometric enrollment is unavailable.",
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
        BiometricLockSwitch(checked, enabled = !busy && available, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun DriverProfileScreen(
    viewModel: ParkingViewModel,
    onLogOut: () -> Unit
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val garage by viewModel.vehicleState.collectAsStateWithLifecycle()
    val pending by viewModel.mutationPending.collectAsStateWithLifecycle()
    val ready = !garage.busy && !pending
    val allowedRoles by viewModel.allowedRoles.collectAsStateWithLifecycle()
    var vehicleInput by remember(profile?.email) { mutableStateOf("") }
    val navigation = driverNavigation()
    val selectedVehicleType = navigation.vehicleType
    var vehicleError by remember(profile?.email) { mutableStateOf<String?>(null) }
    var pendingVehicleDelete by remember(profile?.email) { mutableStateOf<RegisteredVehicle?>(null) }
    var activeLegalDoc by remember { mutableStateOf<String?>(null) }

    if (activeLegalDoc != null) {
        LegalDocumentDialog(docType = activeLegalDoc!!, onDismiss = { activeLegalDoc = null })
    }

    pendingVehicleDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingVehicleDelete = null },
            containerColor = colors.surfaceDefault,
            shape = OpaclyShapes.CardShapeLarge,
            title = {
                Text("Remove Vehicle?", fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            },
            text = {
                Text(
                    "Remove ${target.vehicle.licensePlate} (${target.vehicle.type}) from your saved garage?",
                    fontFamily = InterFontFamily,
                    color = colors.textSecondary
                )
            },
            confirmButton = {
                TextButton(
                    enabled = ready && garage.confirmed && target in garage.items,
                    onClick = {
                        viewModel.deleteVehicle(target) { ok, err ->
                            if (!ok) {
                                Toast.makeText(context, err ?: "Cannot delete vehicle.", Toast.LENGTH_LONG).show()
                            } else {
                                coroutineScope.launch {
                                    val result = snackbarHostState.showSnackbar(
                                        message = "Removed ${target.vehicle.licensePlate}",
                                        actionLabel = "Undo",
                                        duration = SnackbarDuration.Long
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        viewModel.addVehicle(target.vehicle.licensePlate, target.vehicle.type) { _, _ -> }
                                    }
                                }
                            }
                        }
                        pendingVehicleDelete = null
                    }
                ) {
                    Text("Remove", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, color = colors.sysError)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingVehicleDelete = null }) {
                    Text("Cancel", fontFamily = InterFontFamily, color = colors.textSecondary)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Account & Security",
            fontFamily = GeistFontFamily,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary
        )

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(OpaclyShapes.CardShape)
                        .background(colors.brandPurple),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Person, contentDescription = null, tint = colors.brandChartreuse)
                }
                Column {
                    Text(
                        text = profile?.name ?: "Driver",
                        fontFamily = GeistFontFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = profile?.email ?: "",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Registered Vehicles",
                fontFamily = GeistFontFamily,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val status = when {
                    garage.loading -> "Checking vehicles…"
                    garage.creating -> "Registering vehicle…"
                    garage.deletingId != null -> "Removing vehicle…"
                    !garage.confirmed -> "Refresh to verify your vehicles."
                    garage.items.isEmpty() -> "No vehicles registered."
                    else -> "Verified registrations"
                }
                Text(status, Modifier.weight(1f), color = colors.textSecondary, fontSize = 12.sp)
                TextButton(enabled = ready, onClick = {
                    vehicleError = null
                    viewModel.refreshVehicles()
                }) { Text(if (garage.error != null) "Retry" else "Refresh") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                vehicleTypes.forEach { vType ->
                    val active = selectedVehicleType == vType
                    Surface(
                        modifier = Modifier.clickable(enabled = ready) { navigation.vehicleType = vType },
                        shape = OpaclyShapes.BadgeShape,
                        color = if (active) colors.brandPurple else colors.surfaceElevated,
                        border = BorderStroke(1.dp, if (active) colors.brandPurple else colors.borderDefault)
                    ) {
                        Text(
                            text = vType,
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (active) colors.brandChartreuse else colors.textSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = vehicleInput,
                    enabled = ready,
                    onValueChange = {
                        vehicleInput = it
                        vehicleError = null
                    },
                    placeholder = { Text("e.g. DL01AB1234", fontFamily = JetBrainsMonoFontFamily) },
                    isError = vehicleError != null,
                    shape = OpaclyShapes.InputShape,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vehicle_add_input")
                )
                Button(
                    enabled = ready,
                    onClick = {
                        viewModel.addVehicle(vehicleInput, selectedVehicleType) { ok, message ->
                            if (ok) vehicleInput = ""
                            vehicleError = message
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.brandPurple, contentColor = colors.brandChartreuse),
                    shape = OpaclyShapes.ButtonShape,
                    modifier = Modifier.width(84.dp).testTag("vehicle_add_btn")
                ) { Text("Add", fontFamily = InterFontFamily) }
            }

            (vehicleError ?: garage.error)?.let { err ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = err,
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    color = colors.sysError,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            garage.items.forEach { registration ->
                val vehicle = registration.vehicle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${vehicle.licensePlate} (${vehicle.type})",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                    IconButton(enabled = ready && garage.confirmed, onClick = { pendingVehicleDelete = registration }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove Vehicle", tint = colors.sysError)
                    }
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            val lock by viewModel.biometricState.collectAsStateWithLifecycle()
            val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
            val pending by viewModel.mutationPending.collectAsStateWithLifecycle()
            BiometricLockSetting(
                policy = policy,
                checked = lock.enabled,
                busy = pending || lock.busy,
                onCheckedChange = viewModel::updateBiometric
            )
        }

        if ("OWNER" in allowedRoles) {
            GlassButton(
                text = "Switch to Operator Portal",
                onClick = { viewModel.switchRole("OWNER") },
                isOutlined = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Legal & Compliance",
                fontFamily = GeistFontFamily,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            OPACLY_LEGAL_DOCS.forEachIndexed { index, doc ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { activeLegalDoc = doc.key }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = doc.title,
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Open ${doc.title}",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (index < OPACLY_LEGAL_DOCS.lastIndex) {
                    HorizontalDivider(color = colors.borderDefault, thickness = 1.dp)
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Community & Channels",
                fontFamily = GeistFontFamily,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            val channels = listOf(
                Triple("WhatsApp Channel", "https://whatsapp.com/channel/0029VbCaXxEH5JM7DYf1YF0l", "whatsapp_button_profile"),
                Triple("Instagram (@opacly.india)", "https://www.instagram.com/opacly.india", "instagram_button_profile"),
                Triple("LinkedIn (OPACLY)", "https://www.linkedin.com/company/opacly/", "linkedin_button_profile")
            )
            channels.forEachIndexed { index, (title, url, tag) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(tag)
                        .clickable {
                            try {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Open $title",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (index < channels.lastIndex) {
                    HorizontalDivider(color = colors.borderDefault, thickness = 1.dp)
                }
            }
        }

        Button(
            onClick = { viewModel.logOut { onLogOut() } },
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.sysError.copy(alpha = 0.12f),
                contentColor = colors.sysError
            ),
            shape = OpaclyShapes.ButtonShape,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("driver_logout_btn")
        ) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Log Out", modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Sign Out", fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
        }

        SnackbarHost(hostState = snackbarHostState)
    }
}

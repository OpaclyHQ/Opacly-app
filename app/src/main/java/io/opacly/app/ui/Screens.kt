package io.opacly.app.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.NotificationItem
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.security.BiometricResult
import io.opacly.app.ui.admin.AdminPortal
import io.opacly.app.ui.auth.WelcomeScreen
import io.opacly.app.ui.driver.BookingSetupScreen
import io.opacly.app.ui.driver.DriverPortal
import io.opacly.app.ui.owner.OwnerPortal
import io.opacly.app.ui.scanner.QrScannerScreen
import io.opacly.app.ui.theme.InterFontFamily
import io.opacly.app.ui.theme.OpaclyTheme
import kotlinx.coroutines.launch

private fun BiometricResult.feedback(): String = when (this) {
    BiometricResult.NO_HARDWARE -> "This device has no supported biometric sensor."
    BiometricResult.UNAVAILABLE -> "Biometrics are unavailable. Check your device settings and try again."
    BiometricResult.NOT_ENROLLED -> "Enroll a strong biometric in device settings first."
    BiometricResult.CANCELLED -> "Verification cancelled."
    BiometricResult.FAILED -> "Biometric verification failed. Try again."
    BiometricResult.LOCKED_OUT -> "Biometrics are locked. Unlock your device with its PIN or password and try again."
    BiometricResult.INVALIDATED -> "The biometric key is no longer valid. Sign in again to reset the lock."
    BiometricResult.KEY_ERROR -> "The biometric key could not be used. Try again or sign in to reset the lock."
    BiometricResult.VERIFIED -> "Verified"
}

@Composable
internal fun AnnouncementBanner(policy: FeaturePolicy, item: NotificationItem?) {
    if (!policy.announcements || item == null) return
    var dismissed by remember(item.accountId, item.id) { mutableStateOf(false) }
    if (!dismissed) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("announcement_banner"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Keep private message bodies and check-in codes out of the global banner.
            Text(item.title, modifier = Modifier.weight(1f), color = OpaclyTheme.colors.textPrimary)
            TextButton(onClick = { dismissed = true }) { Text("Dismiss") }
        }
    }
}

@Composable
fun AppNavigation(
    viewModel: ParkingViewModel,
    modifier: Modifier = Modifier,
    initialEmailFromDeepLink: String? = null,
    initialRoleFromDeepLink: String? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val colors = OpaclyTheme.colors

    // Keep collecting while paused so the portal, booking and scanner all leave composition.
    val lock by viewModel.biometricState.collectAsState()
    if (lock.locked) {
        Column(
            modifier = modifier.fillMaxSize().padding(24.dp).testTag("biometric_lock_gate"),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("OPACLY is locked", color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 24.sp)
            Text(lock.error?.feedback() ?: "Verify your identity to continue.", color = colors.textSecondary)
            Button(enabled = !lock.busy, onClick = viewModel::unlockBiometric) { Text("Unlock") }
            if (lock.canRecover) {
                TextButton(onClick = viewModel::recoverBiometrics) { Text("Sign in to reset Biometric Lock") }
            }
            TextButton(onClick = { viewModel.logOut {} }) { Text("Sign out") }
        }
        return
    }
    LaunchedEffect(lock.error) {
        lock.error?.let { Toast.makeText(context, it.feedback(), Toast.LENGTH_LONG).show() }
    }

    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
    val admin by viewModel.adminState.collectAsStateWithLifecycle()
    val announcement by viewModel.announcement.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val isUsingMockBackend by viewModel.isUsingMockBackend.collectAsStateWithLifecycle()

    var currentScreen by remember { mutableStateOf("welcome") }
    var selectedListingForBooking by remember { mutableStateOf<ParkingListing?>(null) }
    var isQrScannerOpen by remember { mutableStateOf(false) }
    var activeQrBookingId by remember { mutableStateOf<Long?>(null) }
    var qrScannerMode by remember { mutableStateOf("entry") }

    LaunchedEffect(initialEmailFromDeepLink, initialRoleFromDeepLink, profile) {
        if (profile != null && !initialEmailFromDeepLink.isNullOrBlank()) {
            val role = initialRoleFromDeepLink ?: "DRIVER"
            viewModel.switchRole(role)
            Toast.makeText(context, "Signed in via deep link as $role", Toast.LENGTH_LONG).show()
            currentScreen = when (role) {
                "DRIVER" -> "driver_main"
                "OWNER" -> "owner_main"
                "ADMIN" -> "admin_main"
                else -> "driver_main"
            }
        } else if (profile != null) {
            currentScreen = when (profile?.role) {
                "DRIVER" -> "driver_main"
                "OWNER" -> "owner_main"
                "ADMIN" -> "admin_main"
                else -> "welcome"
            }
        } else {
            currentScreen = "welcome"
        }
    }

    Scaffold(
        containerColor = colors.canvasEditorial,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                if (!admin.authorized) {
                    when {
                        admin.loadingFlags -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        admin.flagError != null -> Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(admin.flagError.orEmpty(), Modifier.weight(1f), color = colors.sysError)
                            TextButton(onClick = viewModel::fetchFeatureFlags) { Text("Retry") }
                        }
                        profile != null && policy.maintenance -> Text(
                            "New reservations are paused. Existing bookings remain available.",
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            color = colors.textPrimary
                        )
                    }
                }
                if (profile != null) {
                    AnnouncementBanner(policy, announcement?.takeIf { it.accountId == profile?.email })
                }
                AnimatedVisibility(
                    visible = !isOnline || isUsingMockBackend,
                    enter = slideInVertically() + fadeIn(),
                    exit = slideOutVertically() + fadeOut()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isUsingMockBackend) colors.sysWarning else colors.sysError)
                            .padding(vertical = 6.dp, horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (isUsingMockBackend) Icons.Default.CloudQueue else Icons.Default.CloudOff,
                                contentDescription = "Network Status",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isUsingMockBackend) {
                                    "Offline Fallback Mode: Local cache active"
                                } else {
                                    "Offline: Changes saved to local cache"
                                },
                                fontFamily = InterFontFamily,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = modifier.padding(innerPadding)) {
            when {
                profile == null || currentScreen == "welcome" -> {
                    WelcomeScreen(
                        viewModel = viewModel,
                        onLoginSuccess = { _, role ->
                            currentScreen = when (role) {
                                "DRIVER" -> "driver_main"
                                "OWNER" -> "owner_main"
                                "ADMIN" -> "admin_main"
                                else -> "welcome"
                            }
                        }
                    )
                }

                isQrScannerOpen -> {
                    QrScannerScreen(
                        onCodeScanned = { code ->
                            isQrScannerOpen = false
                            val bId = activeQrBookingId
                            if (bId != null) {
                                coroutineScope.launch {
                                    val success = if (qrScannerMode == "entry") {
                                        viewModel.checkInVehicle(bId, code)
                                    } else {
                                        viewModel.checkOutVehicle(bId, code)
                                    }
                                    if (success) {
                                        Toast.makeText(context, "Verification successful.", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Invalid OTP code. Try again.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                        onBack = { isQrScannerOpen = false },
                        expectedCode = if (qrScannerMode == "entry") "XXXX" else "YYYY"
                    )
                }

                selectedListingForBooking != null -> {
                    BookingSetupScreen(
                        listing = selectedListingForBooking!!,
                        viewModel = viewModel,
                        onBack = { selectedListingForBooking = null },
                        onBookingConfirmed = {
                            selectedListingForBooking = null
                            Toast.makeText(context, "Reservation confirmed.", Toast.LENGTH_LONG).show()
                        }
                    )
                }

                currentScreen == "driver_main" -> {
                    DriverPortal(
                        viewModel = viewModel,
                        onLogOut = { currentScreen = "welcome" },
                        onBookListing = { listing -> selectedListingForBooking = listing },
                        onScanEntry = { booking ->
                            activeQrBookingId = booking.id
                            qrScannerMode = "entry"
                            isQrScannerOpen = true
                        },
                        onScanExit = { booking ->
                            activeQrBookingId = booking.id
                            qrScannerMode = "exit"
                            isQrScannerOpen = true
                        }
                    )
                }

                currentScreen == "owner_main" -> {
                    OwnerPortal(
                        viewModel = viewModel,
                        onLogOut = { currentScreen = "welcome" }
                    )
                }

                currentScreen == "admin_main" -> {
                    AdminPortal(
                        viewModel = viewModel,
                        onLogOut = { currentScreen = "welcome" }
                    )
                }
            }
        }
    }
}

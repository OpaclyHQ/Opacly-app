package io.opacly.app.ui

import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.saveable.rememberSaveable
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
    val allowedRoles by viewModel.allowedRoles.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val isUsingMockBackend by viewModel.isUsingMockBackend.collectAsStateWithLifecycle()

    var currentScreen by remember { mutableStateOf("welcome") }
    var selectedListingForBooking by remember { mutableStateOf<ParkingListing?>(null) }
    var isQrScannerOpen by remember { mutableStateOf(false) }
    var isQrVerifying by remember { mutableStateOf(false) }
    var qrErrorMessage by remember { mutableStateOf<String?>(null) }
    var activeQrBookingId by remember { mutableStateOf<Long?>(null) }
    var qrScannerMode by remember { mutableStateOf("entry") }
    var deepLinkHandled by rememberSaveable(initialEmailFromDeepLink, initialRoleFromDeepLink) { mutableStateOf(false) }
    var driverTabIndex by rememberSaveable(profile?.email) { mutableIntStateOf(0) }
    var exploreSearchQuery by rememberSaveable(profile?.email) { mutableStateOf("") }

    LaunchedEffect(initialEmailFromDeepLink, initialRoleFromDeepLink, profile, allowedRoles) {
        val currentProfile = profile
        if (currentProfile == null) {
            selectedListingForBooking = null
            isQrScannerOpen = false
            isQrVerifying = false
            qrErrorMessage = null
            activeQrBookingId = null
            currentScreen = "welcome"
            return@LaunchedEffect
        }

        if (!deepLinkHandled && !initialRoleFromDeepLink.isNullOrBlank()) {
            deepLinkHandled = true
            val requestedRole = initialRoleFromDeepLink.trim().uppercase()
            if (requestedRole in allowedRoles && viewModel.switchRole(requestedRole)) {
                currentScreen = when (requestedRole) {
                    "DRIVER" -> "driver_main"
                    "OWNER" -> "owner_main"
                    "ADMIN" -> "admin_main"
                    else -> "driver_main"
                }
                return@LaunchedEffect
            } else {
                Toast.makeText(
                    context,
                    "Requested role ($requestedRole) is not authorized for this account.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        currentScreen = when (currentProfile.role) {
            "DRIVER" -> "driver_main"
            "OWNER" -> "owner_main"
            "ADMIN" -> "admin_main"
            else -> "welcome"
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
                                    "Debug Sandbox Mode: Local prototype data active"
                                } else {
                                    "Offline: Showing cached data. Live actions require a connection."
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
            val activeRoute = when {
                profile == null || currentScreen == "welcome" -> "welcome"
                isQrScannerOpen -> "qr_scanner"
                selectedListingForBooking != null -> "booking_setup"
                else -> currentScreen
            }

            AnimatedContent(
                targetState = activeRoute,
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(140))
                    }
                },
                label = "AppRouteTransition"
            ) { route ->
                when (route) {
                    "welcome" -> {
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

                    "qr_scanner" -> {
                        QrScannerScreen(
                            modeLabel = if (qrScannerMode == "entry") "ENTRY VERIFICATION" else "EXIT VERIFICATION",
                            isVerifying = isQrVerifying,
                            errorMessage = qrErrorMessage,
                            onCodeScanned = { code ->
                                if (isQrVerifying) return@QrScannerScreen
                                val bId = activeQrBookingId ?: return@QrScannerScreen
                                isQrVerifying = true
                                qrErrorMessage = null
                                viewModel.clearMutationError()
                                coroutineScope.launch {
                                    val success = if (qrScannerMode == "entry") {
                                        viewModel.checkInVehicle(bId, code)
                                    } else {
                                        viewModel.checkOutVehicle(bId, code)
                                    }
                                    isQrVerifying = false
                                    if (success) {
                                        isQrScannerOpen = false
                                        qrErrorMessage = null
                                        Toast.makeText(context, "Verification successful.", Toast.LENGTH_LONG).show()
                                    } else {
                                        qrErrorMessage = viewModel.mutationError.value
                                            ?: "Invalid gate code or OTP. Please try again."
                                    }
                                }
                            },
                            onBack = {
                                if (!isQrVerifying) {
                                    isQrScannerOpen = false
                                    qrErrorMessage = null
                                }
                            }
                        )
                    }

                    "booking_setup" -> {
                        val listing = selectedListingForBooking
                        if (listing != null) {
                            BackHandler {
                                selectedListingForBooking = null
                            }
                            BookingSetupScreen(
                                listing = listing,
                                viewModel = viewModel,
                                onBack = { selectedListingForBooking = null },
                                onBookingConfirmed = { bookingId ->
                                    selectedListingForBooking = null
                                    Toast.makeText(context, "Booking #$bookingId confirmed.", Toast.LENGTH_LONG).show()
                                }
                            )
                        }
                    }

                    "driver_main" -> {
                        DriverPortal(
                            viewModel = viewModel,
                            selectedTab = driverTabIndex,
                            onSelectTab = { driverTabIndex = it },
                            searchQuery = exploreSearchQuery,
                            onSearchQueryChange = { exploreSearchQuery = it },
                            onLogOut = { currentScreen = "welcome" },
                            onBookListing = { listing -> selectedListingForBooking = listing },
                            onScanEntry = { booking ->
                                activeQrBookingId = booking.id
                                qrScannerMode = "entry"
                                qrErrorMessage = null
                                isQrScannerOpen = true
                            },
                            onScanExit = { booking ->
                                activeQrBookingId = booking.id
                                qrScannerMode = "exit"
                                qrErrorMessage = null
                                isQrScannerOpen = true
                            }
                        )
                    }

                    "owner_main" -> {
                        OwnerPortal(
                            viewModel = viewModel,
                            onLogOut = { currentScreen = "welcome" }
                        )
                    }

                    "admin_main" -> {
                        AdminPortal(
                            viewModel = viewModel,
                            onLogOut = { currentScreen = "welcome" }
                        )
                    }
                }
            }
        }
    }
}

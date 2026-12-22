package io.opacly.app.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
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

private data class GateTarget(val bookingId: Long, val serverId: Long, val entry: Boolean)

@Composable
private fun BookingGateScanner(target: GateTarget, viewModel: ParkingViewModel, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var verifying by remember(target) { mutableStateOf(false) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    QrScannerScreen(
        modeLabel = if (target.entry) "ENTRY VERIFICATION" else "EXIT VERIFICATION",
        isVerifying = verifying,
        errorMessage = error,
        onCodeScanned = { code ->
            if (verifying) return@QrScannerScreen
            val expected = if (target.entry) "PENDING" else "ACTIVE"
            val account = viewModel.userProfile.value?.email
            val current = viewModel.bookings.value.any {
                it.id == target.bookingId && it.serverId == target.serverId && it.accountId == account &&
                    it.status == expected && it.paymentStatus.equals("paid", ignoreCase = true)
            }
            if (!current || viewModel.biometricState.value.locked) {
                error = "This pass is unavailable. Go back and refresh your bookings."
                return@QrScannerScreen
            }
            verifying = true
            error = null
            viewModel.clearMutationError()
            scope.launch {
                try {
                    val success = if (target.entry) {
                        viewModel.checkInVehicle(target.bookingId, code)
                    } else {
                        viewModel.checkOutVehicle(target.bookingId, code)
                    }
                    if (viewModel.userProfile.value?.email != account || viewModel.biometricState.value.locked) {
                        return@launch
                    }
                    if (success) {
                        close()
                        Toast.makeText(context, "Verification successful.", Toast.LENGTH_LONG).show()
                    } else {
                        error = viewModel.mutationError.value ?: "Verification failed. Request a fresh code and retry."
                    }
                } finally {
                    verifying = false
                }
            }
        },
        onBack = { if (!verifying) close() }
    )
}

@Composable
fun AppNavigation(
    viewModel: ParkingViewModel,
    modifier: Modifier = Modifier,
    initialEmailFromDeepLink: String? = null,
    initialRoleFromDeepLink: String? = null
) {
    val context = LocalContext.current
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
    var selectedListingForBooking by remember(profile?.email, profile?.role) { mutableStateOf<ParkingListing?>(null) }
    var gateTarget by remember(profile?.email, profile?.role) { mutableStateOf<GateTarget?>(null) }
    var deepLinkHandled by rememberSaveable(initialEmailFromDeepLink, initialRoleFromDeepLink) { mutableStateOf(false) }
    var driverTabIndex by rememberSaveable(profile?.email) { mutableIntStateOf(0) }
    var exploreSearchQuery by rememberSaveable(profile?.email) { mutableStateOf("") }

    LaunchedEffect(initialEmailFromDeepLink, initialRoleFromDeepLink, profile, allowedRoles) {
        val currentProfile = profile
        if (currentProfile == null) {
            selectedListingForBooking = null
            gateTarget = null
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
            val target = gateTarget
            val listingToBook = selectedListingForBooking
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

                target != null -> BookingGateScanner(target, viewModel) { gateTarget = null }

                listingToBook != null -> {
                    BackHandler {
                        if (!viewModel.mutationPending.value) selectedListingForBooking = null
                    }
                    BookingSetupScreen(
                        listing = listingToBook,
                        viewModel = viewModel,
                        onBack = { selectedListingForBooking = null },
                        onBookingConfirmed = { bookingId ->
                            if (bookingId > 0L && selectedListingForBooking?.id == listingToBook.id) {
                                selectedListingForBooking = null
                                driverTabIndex = 1
                                Toast.makeText(context, "Booking confirmed.", Toast.LENGTH_LONG).show()
                            }
                        }
                    )
                }

                currentScreen == "driver_main" -> {
                    DriverPortal(
                        viewModel = viewModel,
                        selectedTab = driverTabIndex,
                        onSelectTab = { driverTabIndex = it },
                        searchQuery = exploreSearchQuery,
                        onSearchQueryChange = { exploreSearchQuery = it },
                        onLogOut = { currentScreen = "welcome" },
                        onBookListing = { listing -> selectedListingForBooking = listing },
                        onScanEntry = { booking ->
                            booking.serverId?.let { gateTarget = GateTarget(booking.id, it, entry = true) }
                        },
                        onScanExit = { booking ->
                            booking.serverId?.let { gateTarget = GateTarget(booking.id, it, entry = false) }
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

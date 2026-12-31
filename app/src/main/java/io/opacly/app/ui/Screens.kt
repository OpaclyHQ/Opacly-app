package io.opacly.app.ui

import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.NotificationItem
import io.opacly.app.data.UserProfile
import io.opacly.app.data.security.BiometricResult
import io.opacly.app.ui.admin.AdminPortal
import io.opacly.app.ui.auth.DemoDriverPortalScreen
import io.opacly.app.ui.auth.WelcomeScreen
import io.opacly.app.ui.driver.BookingSetupScreen
import io.opacly.app.ui.driver.DriverPortal
import io.opacly.app.ui.driver.DriverNavigation
import io.opacly.app.ui.driver.LocalDriverNavigation
import io.opacly.app.ui.driver.rememberDriverNavigation
import io.opacly.app.ui.owner.OwnerPortal
import io.opacly.app.ui.scanner.GateSubmissionGuard
import io.opacly.app.ui.scanner.QrScannerScreen
import io.opacly.app.ui.theme.OpaclyTheme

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

// Reopening even the same booking must create a distinct route and discard late callbacks.
internal class GateTarget(val bookingId: Long, val serverId: Long, val entry: Boolean) {
    val submissions = GateSubmissionGuard()
}

@Composable
private fun BookingGateScanner(target: GateTarget, viewModel: ParkingViewModel) {
    val context = LocalContext.current
    key(target) {
        BackHandler { viewModel.closeGate() }
        QrScannerScreen(
            modeLabel = if (target.entry) "ENTRY VERIFICATION" else "EXIT VERIFICATION",
            guard = target.submissions,
            verify = { code -> viewModel.verifyGate(target, code) },
            onVerified = {
                if (viewModel.gateTarget.value === target && viewModel.canAccessPortal("DRIVER")) {
                    viewModel.closeGate()
                    Toast.makeText(context, "Verification successful.", Toast.LENGTH_LONG).show()
                }
            },
            onBack = viewModel::closeGate
        )
    }
}

// Also guard direct composable calls, including when a foreground refresh closes a portal.
@Composable
internal fun ParkingViewModel.verifiedPortalProfile(role: String): UserProfile? {
    val session by sessionStatus.collectAsState()
    val lock by biometricState.collectAsState()
    if (lock.locked || session.authorizedRole() != role || !canAccessPortal(role)) return null
    return (session as? SessionStatus.Verified)?.profile?.takeIf { it.email == userProfile.value?.email }
}

@Composable
fun AppNavigation(
    viewModel: ParkingViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors

    // Keep collecting while paused so the portal, booking and scanner all leave composition.
    val session by viewModel.sessionStatus.collectAsState()
    val navigation = rememberDriverNavigation(session, viewModel.driverNavigationScope)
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

    // Only a verified, unlocked session can expose a portal, including during restoration.
    if (session == SessionStatus.Restoring || session == SessionStatus.Locked) {
        LinearProgressIndicator(modifier.fillMaxWidth())
        return
    }
    val role = session.authorizedRole()?.takeIf(viewModel::canAccessPortal)
    val profile = (session as? SessionStatus.Verified)?.profile?.takeIf {
        role != null && it.email == viewModel.userProfile.value?.email
    }
    var demoPreviewActive by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(profile) {
        if (profile != null && demoPreviewActive) demoPreviewActive = false
    }
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
    val admin by viewModel.adminState.collectAsStateWithLifecycle()
    val announcement by viewModel.announcement.collectAsStateWithLifecycle()

    // Gate targets are in memory only and never part of the saved navigation state.
    val gateTarget by viewModel.gateTarget.collectAsStateWithLifecycle()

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
                    AnnouncementBanner(policy, announcement?.takeIf { it.accountId == profile.email })
                    val inbox by viewModel.inboxState.collectAsStateWithLifecycle()
                    InboxStatusBanner(inbox, viewModel::refreshNotifications)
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
            val destination = when {
                profile == null && demoPreviewActive -> "demo"
                profile == null -> "welcome"
                role == "DRIVER" -> "driver"
                role == "OWNER" -> "owner"
                role == "ADMIN" -> "admin"
                else -> "welcome"
            }
            AnimatedContent(
                targetState = destination,
                transitionSpec = {
                    if (reducedMotion) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(animationSpec = tween(180)) togetherWith fadeOut(animationSpec = tween(140))
                    }
                },
                label = "PortalRouteTransition"
            ) { target ->
                when (target) {
                    "demo" -> DemoDriverPortalScreen(onExit = { demoPreviewActive = false })
                    "driver" -> DriverRoute(viewModel, navigation, gateTarget)
                    "owner" -> OwnerPortal(viewModel, onLogOut = {})
                    "admin" -> AdminPortal(viewModel, onLogOut = {})
                    else -> WelcomeScreen(viewModel, onTryDemo = { demoPreviewActive = true })
                }
            }
        }
    }
}

@Composable
internal fun DriverRoute(
    viewModel: ParkingViewModel,
    navigation: DriverNavigation,
    gateTarget: GateTarget?
) {
    if (viewModel.verifiedPortalProfile("DRIVER") == null ||
        navigation.scope != viewModel.driverNavigationScope
    ) return

    val context = LocalContext.current
    key(navigation.scope) {
        CompositionLocalProvider(LocalDriverNavigation provides navigation) {
            val setupId = navigation.setupId
            when {
                gateTarget != null -> BookingGateScanner(gateTarget, viewModel)
                setupId != null -> {
                    val back = {
                        if (!viewModel.mutationPending.value) navigation.dismissSetup()
                    }
                    BackHandler(onBack = back)
                    BookingSetupScreen(
                        listingId = setupId,
                        initialRate = navigation.initialRate,
                        viewModel = viewModel,
                        onBack = back,
                        onBookingConfirmed = { bookingId ->
                            if (bookingId > 0L && navigation.setupId == setupId &&
                                navigation.scope == viewModel.driverNavigationScope
                            ) {
                                navigation.dismissSetup()
                                navigation.tab = 1
                                Toast.makeText(context, "Booking confirmed.", Toast.LENGTH_LONG).show()
                            }
                        }
                    )
                }
                else -> DriverPortal(
                    viewModel = viewModel,
                    selectedTab = navigation.tab,
                    onSelectTab = { navigation.tab = it },
                    searchQuery = navigation.search,
                    onSearchQueryChange = { navigation.search = it },
                    onLogOut = {},
                    onBookListing = { navigation.startSetup(it.id, it.ratePerHour) },
                    onScanEntry = { viewModel.openGate(it, entry = true) },
                    onScanExit = { viewModel.openGate(it, entry = false) }
                )
            }
        }
    }
}

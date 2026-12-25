package io.opacly.app.ui.driver

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.Booking
import io.opacly.app.data.ParkingListing
import io.opacly.app.ui.NotificationInbox
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*
import io.opacly.app.ui.verifiedPortalProfile

@Composable
internal fun MutationFeedback(viewModel: ParkingViewModel) {
    val context = LocalContext.current
    val error by viewModel.mutationError.collectAsStateWithLifecycle()
    LaunchedEffect(error) {
        error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearMutationError()
        }
    }
}

@Composable
fun DriverPortal(
    viewModel: ParkingViewModel,
    selectedTab: Int = 0,
    onSelectTab: (Int) -> Unit = {},
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    onLogOut: () -> Unit,
    onBookListing: (ParkingListing) -> Unit,
    onScanEntry: (Booking) -> Unit,
    onScanExit: (Booking) -> Unit
) {
    val profile = viewModel.verifiedPortalProfile("DRIVER") ?: return
    val colors = OpaclyTheme.colors
    BackHandler(enabled = selectedTab != 0) { onSelectTab(0) }
    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()

    MutationFeedback(viewModel)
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
                        subtitle = profile.name.ifBlank { "Driver Portal" }
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NotificationInbox(viewModel, profile.email)
                        ThemeToggle(
                            isDarkMode = isDarkMode,
                            onToggle = { viewModel.setDarkMode(it) }
                        )
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = colors.surfaceDefault,
                border = BorderStroke(1.dp, colors.borderDefault)
            ) {
                NavigationBar(
                    containerColor = colors.surfaceDefault,
                    tonalElevation = 0.dp,
                    modifier = Modifier.testTag("driver_nav_bar")
                ) {
                    val itemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.brandPurple,
                        selectedTextColor = colors.brandPurpleText,
                        indicatorColor = colors.brandPurpleLight,
                        unselectedIconColor = colors.textSecondary,
                        unselectedTextColor = colors.textSecondary
                    )
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { onSelectTab(0) },
                        icon = { Icon(Icons.Default.Map, "Explore") },
                        label = { Text("Explore", fontFamily = InterFontFamily, fontSize = 11.sp) },
                        colors = itemColors,
                        modifier = Modifier.testTag("tab_explore")
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { onSelectTab(1) },
                        icon = { Icon(Icons.Default.ConfirmationNumber, "Bookings") },
                        label = { Text("Bookings", fontFamily = InterFontFamily, fontSize = 11.sp) },
                        colors = itemColors,
                        modifier = Modifier.testTag("tab_bookings")
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { onSelectTab(2) },
                        icon = { Icon(Icons.Default.AccountBalanceWallet, "Wallet") },
                        label = { Text("Wallet", fontFamily = InterFontFamily, fontSize = 11.sp) },
                        colors = itemColors,
                        modifier = Modifier.testTag("tab_wallet")
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { onSelectTab(3) },
                        icon = { Icon(Icons.Default.SmartToy, "AI Copilot") },
                        label = { Text("Copilot", fontFamily = InterFontFamily, fontSize = 11.sp) },
                        colors = itemColors,
                        modifier = Modifier.testTag("tab_ai")
                    )
                    NavigationBarItem(
                        selected = selectedTab == 4,
                        onClick = { onSelectTab(4) },
                        icon = { Icon(Icons.Default.Person, "Profile") },
                        label = { Text("Profile", fontFamily = InterFontFamily, fontSize = 11.sp) },
                        colors = itemColors,
                        modifier = Modifier.testTag("tab_profile")
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            key(profile.email) {
                when (selectedTab) {
                    0 -> ExploreMapScreen(
                        viewModel = viewModel,
                        searchQuery = searchQuery,
                        onSearchQueryChange = onSearchQueryChange,
                        onBookListing = onBookListing
                    )
                    1 -> DriverBookingsScreen(viewModel, onScanEntry, onScanExit)
                    2 -> DriverWalletScreen(viewModel)
                    3 -> DriverAiScreen(viewModel)
                    4 -> DriverProfileScreen(viewModel, onLogOut)
                }
            }
        }
    }
}

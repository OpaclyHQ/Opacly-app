package io.opacly.app.ui.driver

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.opacly.app.MapplsInitializer
import io.opacly.app.R
import io.opacly.app.data.Booking
import io.opacly.app.data.NotificationItem
import io.opacly.app.data.ParkingListing
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*
import io.opacly.app.ui.verifiedPortalProfile
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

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
    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val unreadCount by viewModel.unreadNotificationCount.collectAsStateWithLifecycle()
    var showNotificationsSheet by remember { mutableStateOf(false) }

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
                        size = OpaclyLogoSize.XS,
                        framed = true,
                        showWordmark = true,
                        subtitle = profile.name.ifBlank { "Driver Portal" }
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BadgedBox(
                            badge = {
                                if (unreadCount > 0) {
                                    Badge(containerColor = colors.sysError, contentColor = Color.White) {
                                        Text("$unreadCount", fontSize = 10.sp)
                                    }
                                }
                            }
                        ) {
                            IconButton(
                                onClick = { showNotificationsSheet = true },
                                modifier = Modifier.testTag("notifications_inbox_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Notifications,
                                    contentDescription = "Notifications",
                                    tint = colors.textPrimary
                                )
                            }
                        }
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

    if (showNotificationsSheet) {
        NotificationsInboxDialog(
            notifications = notifications,
            onMarkRead = viewModel::markNotificationRead,
            onDismiss = { showNotificationsSheet = false }
        )
    }
}

@Composable
private fun NotificationsInboxDialog(
    notifications: List<NotificationItem>,
    onMarkRead: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = OpaclyTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceDefault,
        shape = OpaclyShapes.CardShapeLarge,
        title = {
            Text(
                text = "Notifications (${notifications.count { !it.isRead }} unread)",
                fontFamily = GeistFontFamily,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
        },
        text = {
            if (notifications.isEmpty()) {
                Text(
                    text = "No notifications yet.",
                    fontFamily = InterFontFamily,
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 360.dp)
                ) {
                    items(notifications, key = { it.id }) { item ->
                        GlassCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { if (!item.isRead) onMarkRead(item.id) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.title,
                                    fontFamily = GeistFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = if (item.isRead) colors.textSecondary else colors.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!item.isRead) {
                                    Text(
                                        text = "NEW",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.interactiveDefault
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = item.message,
                                fontFamily = InterFontFamily,
                                fontSize = 12.sp,
                                color = colors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(item.timestamp)),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                color = colors.textSecondary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", fontFamily = InterFontFamily, color = colors.interactiveDefault)
            }
        }
    )
}

private fun slotDrawableFor(listing: ParkingListing): Int {
    return when {
        listing.ratePerHour >= 80.0 -> R.drawable.slot_vip
        listing.ratePerHour >= 50.0 -> R.drawable.slot_premium
        else -> R.drawable.slot_standard
    }
}

private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return 2 * r * asin(min(1.0, sqrt(a)))
}

@SuppressLint("MissingPermission")
private fun requestCurrentDeviceLocation(
    context: android.content.Context,
    onResult: (Double, Double) -> Unit,
    onError: (String) -> Unit
) {
    try {
        val client = LocationServices.getFusedLocationProviderClient(context)
        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null)
            .addOnSuccessListener { location ->
                if (location != null) {
                    onResult(location.latitude, location.longitude)
                } else {
                    client.lastLocation.addOnSuccessListener { last ->
                        if (last != null) {
                            onResult(last.latitude, last.longitude)
                        } else {
                            onError("Current location unavailable. Enable GPS or try outdoors.")
                        }
                    }.addOnFailureListener {
                        onError("Unable to read device location.")
                    }
                }
            }
            .addOnFailureListener {
                onError("Unable to read device location.")
            }
    } catch (_: Throwable) {
        onError("Location service is unavailable on this device.")
    }
}

@Composable
fun ExploreMapScreen(
    viewModel: ParkingViewModel,
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    onBookListing: (ParkingListing) -> Unit
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val facilities by viewModel.facilities.collectAsStateWithLifecycle()
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
    val geocodeResults by viewModel.geocodeResults.collectAsStateWithLifecycle()
    val isMapplsReady by MapplsInitializer.isReady.collectAsStateWithLifecycle()

    var selectedListingId by remember { mutableStateOf<String?>(null) }
    var userCoordinates by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    val filteredListings = remember(listings, facilities.available, searchQuery, userCoordinates) {
        val matches = listings.filter {
            it.id in facilities.available && (searchQuery.isBlank() ||
                it.name.contains(searchQuery, ignoreCase = true) ||
                it.address.contains(searchQuery, ignoreCase = true))
        }
        val origin = userCoordinates
        if (origin != null) {
            matches.sortedBy { distanceKm(origin.first, origin.second, it.latitude, it.longitude) }
        } else {
            matches
        }
    }

    val selectedListing = remember(filteredListings, selectedListingId) {
        selectedListingId?.let { id -> filteredListings.find { it.id == id } }
    }
    LaunchedEffect(selectedListingId, selectedListing) {
        if (selectedListing == null) selectedListingId = null
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        val hasLocation = granted[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (hasLocation) {
            requestCurrentDeviceLocation(
                context = context,
                onResult = { lat, lng ->
                    userCoordinates = lat to lng
                    Toast.makeText(
                        context,
                        "Centered near ${String.format(Locale.US, "%.3f, %.3f", lat, lng)}",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onError = { msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            )
        } else {
            Toast.makeText(context, "Location permission is required to sort by nearby distance.", Toast.LENGTH_LONG).show()
        }
    }

    val mapBg = if (colors.isDark) ElevatedNavy else EditorialCanvasLight
    val roadColor = if (colors.isDark) Slate800 else SurfaceWhite
    val laneColor = if (colors.isDark) Slate400.copy(alpha = 0.25f) else Slate200

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = colors.surfaceDefault,
            border = BorderStroke(1.dp, colors.borderDefault)
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        onSearchQueryChange(it)
                        viewModel.searchLocations(it)
                    },
                    placeholder = {
                        Text(
                            text = "Search city, mall, or metro in India...",
                            fontFamily = InterFontFamily,
                            fontSize = 14.sp,
                            color = colors.textSecondary
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search",
                            tint = colors.interactiveDefault
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = {
                                onSearchQueryChange("")
                                viewModel.searchLocations("")
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear Search", tint = colors.textSecondary)
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.interactiveDefault,
                        unfocusedBorderColor = colors.borderDefault,
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary
                    ),
                    shape = OpaclyShapes.InputShape,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("map_search_field")
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isMapplsReady) "Mappls SDK ready" else "Coordinate Map",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = colors.textSecondary
                    )
                    userCoordinates?.let { (lat, lng) ->
                        Text(
                            text = "GPS ${String.format(Locale.US, "%.2f, %.2f", lat, lng)}",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = colors.interactiveDefault
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val status = when {
                        facilities.loading -> "Refreshing facilities…"
                        facilities.error != null && listings.isNotEmpty() -> "Showing last confirmed facilities."
                        facilities.error != null -> "Facility inventory unavailable."
                        !facilities.confirmed -> "Facility list may be incomplete."
                        listings.isEmpty() -> "No facilities available."
                        filteredListings.isEmpty() -> "No matching facilities."
                        else -> "${filteredListings.size} facilities"
                    }
                    Text(status, modifier = Modifier.weight(1f), fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
                    TextButton(enabled = !facilities.loading, onClick = { viewModel.refreshFacilities() }) {
                        Text(if (facilities.error != null) "Retry" else "Refresh")
                    }
                }
                facilities.error?.let { Text(it, color = colors.sysError, fontSize = 12.sp) }
            }
        }

        if (geocodeResults.isNotEmpty() && searchQuery.trim().length >= 3) {
            Surface(
                color = colors.surfaceDefault,
                border = BorderStroke(1.dp, colors.borderDefault),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    geocodeResults.take(3).forEach { place ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSearchQueryChange(place.name)
                                    viewModel.searchLocations("")
                                    userCoordinates = place.latitude to place.longitude
                                    Toast.makeText(
                                        context,
                                        "${place.name} (${String.format(Locale.US, "%.3f, %.3f", place.latitude, place.longitude)})",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = colors.interactiveDefault,
                                modifier = Modifier.size(16.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = place.name,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (place.formattedAddress.isNotBlank()) {
                                    Text(
                                        text = place.formattedAddress,
                                        fontFamily = InterFontFamily,
                                        fontSize = 11.sp,
                                        color = colors.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Coordinate-projected Map Canvas derived from live listing latitude/longitude
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(mapBg)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { selectedListingId = null }
                    .testTag("interactive_canvas_map")
            ) {
                drawLine(roadColor, Offset(0f, size.height * 0.3f), Offset(size.width, size.height * 0.3f), strokeWidth = 24.dp.toPx())
                drawLine(roadColor, Offset(0f, size.height * 0.7f), Offset(size.width, size.height * 0.7f), strokeWidth = 24.dp.toPx())
                drawLine(roadColor, Offset(size.width * 0.3f, 0f), Offset(size.width * 0.3f, size.height), strokeWidth = 24.dp.toPx())
                drawLine(roadColor, Offset(size.width * 0.7f, 0f), Offset(size.width * 0.7f, size.height), strokeWidth = 24.dp.toPx())

                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 16f), 0f)
                drawLine(laneColor, Offset(0f, size.height * 0.3f), Offset(size.width, size.height * 0.3f), strokeWidth = 2f, pathEffect = dashEffect)
                drawLine(laneColor, Offset(size.width * 0.3f, 0f), Offset(size.width * 0.3f, size.height), strokeWidth = 2f, pathEffect = dashEffect)
            }

            if (filteredListings.isNotEmpty()) {
                val minLat = filteredListings.minOf { it.latitude }
                val maxLat = filteredListings.maxOf { it.latitude }
                val minLng = filteredListings.minOf { it.longitude }
                val maxLng = filteredListings.maxOf { it.longitude }
                val latSpan = (maxLat - minLat).takeIf { it > 0.0001 } ?: 1.0
                val lngSpan = (maxLng - minLng).takeIf { it > 0.0001 } ?: 1.0

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    filteredListings.forEach { listing ->
                        val normX = if (maxLng > minLng + 0.0001) {
                            ((listing.longitude - minLng) / lngSpan).toFloat()
                        } else {
                            0.5f
                        }
                        val normY = if (maxLat > minLat + 0.0001) {
                            (1.0 - (listing.latitude - minLat) / latSpan).toFloat()
                        } else {
                            0.5f
                        }
                        val relativeX = (0.14f + normX * 0.72f).coerceIn(0.10f, 0.88f)
                        val relativeY = (0.16f + normY * 0.68f).coerceIn(0.12f, 0.86f)
                        val pxX = maxWidth * relativeX
                        val pxY = maxHeight * relativeY
                        val isSelected = selectedListing?.id == listing.id

                        Surface(
                            modifier = Modifier
                                .offset(x = pxX - 20.dp, y = pxY - 20.dp)
                                .size(40.dp)
                                .clickable { selectedListingId = listing.id }
                                .testTag("map_marker_${listing.id}"),
                            shape = RoundedCornerShape(10.dp),
                            color = when {
                                listing.availableSlots == 0 -> colors.sysError
                                isSelected -> colors.brandPurple
                                else -> colors.interactiveDefault
                            },
                            border = BorderStroke(2.dp, colors.surfaceDefault),
                            shadowElevation = 4.dp
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = if (listing.availableSlots == 0) "0" else "✓",
                                    fontFamily = GeistFontFamily,
                                    color = if (isSelected) colors.brandChartreuse else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            FloatingActionButton(
                onClick = {
                    val fineGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    val coarseGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    if (fineGranted || coarseGranted) {
                        requestCurrentDeviceLocation(
                            context = context,
                            onResult = { lat, lng ->
                                userCoordinates = lat to lng
                                Toast.makeText(
                                    context,
                                    "Sorted by distance from ${String.format(Locale.US, "%.3f, %.3f", lat, lng)}",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onError = { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        )
                    } else {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                },
                containerColor = colors.surfaceDefault,
                contentColor = colors.interactiveDefault,
                shape = OpaclyShapes.ButtonShape,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .size(48.dp)
                    .border(1.dp, colors.borderDefault, OpaclyShapes.ButtonShape)
                    .testTag("location_fab")
            ) {
                Icon(imageVector = Icons.Default.MyLocation, contentDescription = "Current Location")
            }
        }

        // Selected Listing Detail Sheet
        AnimatedVisibility(
            visible = selectedListing != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
        ) {
            selectedListing?.let { listing ->
                // The catalog may expose booking status without a live count. FastAPI checks capacity.
                val hasSlots = listing.id in facilities.available &&
                    (listing.availableSlots == -1 || listing.availableSlots in 1..listing.totalSlots) &&
                    listing.ratePerHour.isFinite() && listing.ratePerHour > 0
                val distanceLabel = userCoordinates?.let { (lat, lng) ->
                    String.format(Locale.US, " • %.1f km away", distanceKm(lat, lng, listing.latitude, listing.longitude))
                } ?: ""
                Surface(
                    color = colors.surfaceDefault,
                    shape = OpaclyShapes.SheetShape,
                    border = BorderStroke(1.dp, colors.borderDefault),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("listing_detail_panel")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(
                                painter = painterResource(id = slotDrawableFor(listing)),
                                contentDescription = listing.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(OpaclyShapes.CardShape)
                                    .border(1.dp, colors.borderDefault, OpaclyShapes.CardShape)
                            )

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = listing.name,
                                    fontFamily = GeistFontFamily,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = "${listing.address}$distanceLabel",
                                    fontFamily = InterFontFamily,
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "₹${String.format(Locale.US, "%.2f", listing.ratePerHour)}/hr",
                                    fontFamily = GeistFontFamily,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.interactiveDefault
                                )
                                if (listing.isAiPricingEnabled) {
                                    Surface(
                                        shape = OpaclyShapes.BadgeShape,
                                        color = colors.brandPurpleLight,
                                        modifier = Modifier.padding(top = 4.dp)
                                    ) {
                                        Text(
                                            text = "AI DYNAMIC",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 9.sp,
                                            color = colors.brandPurpleText,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.LocalParking,
                                    contentDescription = "Slots",
                                    tint = if (hasSlots) colors.sysSuccess else colors.sysError,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = when {
                                        !hasSlots -> "Unavailable"
                                        listing.availableSlots == -1 -> "Open for booking"
                                        else -> "${listing.availableSlots} of ${listing.totalSlots} slots free"
                                    },
                                    fontFamily = InterFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary
                                )
                            }

                            ReserveSlotButton(policy, hasSlots) { onBookListing(listing) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReserveSlotButton(policy: FeaturePolicy, hasSlots: Boolean = true, onClick: () -> Unit) {
    val colors = OpaclyTheme.colors
    Button(
        onClick = onClick,
        enabled = policy.canReserve && hasSlots,
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.brandPurple,
            contentColor = colors.brandChartreuse,
            disabledContainerColor = colors.borderDefault,
            disabledContentColor = colors.textSecondary
        ),
        shape = OpaclyShapes.ButtonShape,
        modifier = Modifier.testTag("reserve_slot_button")
    ) {
        Text(
            text = when {
                !policy.canReserve -> "Bookings paused"
                !hasSlots -> "Unavailable"
                else -> "Reserve Slot"
            },
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )
    }
}

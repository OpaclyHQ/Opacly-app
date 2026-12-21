package io.opacly.app.ui.driver

import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.R
import io.opacly.app.data.Booking
import io.opacly.app.data.ParkingListing
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.LegalDocumentDialog
import io.opacly.app.ui.components.OPACLY_LEGAL_DOCS
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
private fun MutationFeedback(viewModel: ParkingViewModel) {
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
    onLogOut: () -> Unit,
    onBookListing: (ParkingListing) -> Unit,
    onScanEntry: (Booking) -> Unit,
    onScanExit: (Booking) -> Unit
) {
    val colors = OpaclyTheme.colors
    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    var selectedTab by remember(profile?.email) { mutableStateOf(0) } // 0: Map, 1: Bookings, 2: Wallet, 3: AI, 4: Profile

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
                        subtitle = profile?.name ?: "Driver Portal"
                    )
                    ThemeToggle(
                        isDarkMode = isDarkMode,
                        onToggle = { viewModel.setDarkMode(it) }
                    )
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
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.Map, "Explore") },
                        label = { Text("Explore", fontFamily = InterFontFamily, fontSize = 11.sp) },
                        colors = itemColors,
                        modifier = Modifier.testTag("tab_explore")
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.ConfirmationNumber, "Bookings") },
                        label = { Text("Bookings", fontFamily = InterFontFamily, fontSize = 11.sp) },
                        colors = itemColors,
                        modifier = Modifier.testTag("tab_bookings")
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.AccountBalanceWallet, "Wallet") },
                        label = { Text("Wallet", fontFamily = InterFontFamily, fontSize = 11.sp) },
                        colors = itemColors,
                        modifier = Modifier.testTag("tab_wallet")
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = { Icon(Icons.Default.SmartToy, "AI Copilot") },
                        label = { Text("Copilot", fontFamily = InterFontFamily, fontSize = 11.sp) },
                        colors = itemColors,
                        modifier = Modifier.testTag("tab_ai")
                    )
                    NavigationBarItem(
                        selected = selectedTab == 4,
                        onClick = { selectedTab = 4 },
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
            key(profile?.email) {
                when (selectedTab) {
                    0 -> ExploreMapScreen(viewModel, onBookListing)
                    1 -> DriverBookingsScreen(viewModel, onScanEntry, onScanExit)
                    2 -> DriverWalletScreen(viewModel)
                    3 -> DriverAiScreen(viewModel)
                    4 -> DriverProfileScreen(viewModel, onLogOut)
                }
            }
        }
    }
}

private fun slotDrawableFor(listing: ParkingListing): Int {
    return when {
        listing.ratePerHour >= 80.0 -> R.drawable.slot_vip
        listing.ratePerHour >= 50.0 -> R.drawable.slot_premium
        else -> R.drawable.slot_standard
    }
}

// --- EXPLORE MAP SCREEN ---
@Composable
fun ExploreMapScreen(
    viewModel: ParkingViewModel,
    onBookListing: (ParkingListing) -> Unit
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val geocodeResults by viewModel.geocodeResults.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }
    var selectedListing by remember { mutableStateOf<ParkingListing?>(null) }

    val filteredListings = listings.filter {
        it.name.contains(searchQuery, ignoreCase = true) ||
            it.address.contains(searchQuery, ignoreCase = true)
    }

    val mapBg = if (colors.isDark) ElevatedNavy else EditorialCanvasLight
    val roadColor = if (colors.isDark) Slate800 else SurfaceWhite
    val laneColor = if (colors.isDark) Slate400.copy(alpha = 0.25f) else Slate200

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = colors.surfaceDefault,
            border = BorderStroke(1.dp, colors.borderDefault)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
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
                                    searchQuery = place.name
                                    viewModel.searchLocations("")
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

        // Interactive Grid Map Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(mapBg)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { selectedListing = null }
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

            filteredListings.forEachIndexed { index, listing ->
                val relativeX = when (listing.id) {
                    "cp_delhi" -> 0.18f
                    "ind_blr" -> 0.48f
                    "phoenix_mum" -> 0.78f
                    "hitech_hyd" -> 0.25f
                    "apollo_chn" -> 0.62f
                    else -> (0.25f + (index * 0.14f)).coerceAtMost(0.85f)
                }
                val relativeY = when (listing.id) {
                    "cp_delhi" -> 0.22f
                    "ind_blr" -> 0.50f
                    "phoenix_mum" -> 0.80f
                    "hitech_hyd" -> 0.75f
                    "apollo_chn" -> 0.40f
                    else -> (0.25f + (index * 0.12f)).coerceAtMost(0.85f)
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val pxX = maxWidth * relativeX
                    val pxY = maxHeight * relativeY
                    val isSelected = selectedListing?.id == listing.id

                    Surface(
                        modifier = Modifier
                            .offset(x = pxX - 20.dp, y = pxY - 20.dp)
                            .size(40.dp)
                            .clickable { selectedListing = listing }
                            .testTag("map_marker_${listing.id}"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) colors.brandPurple else colors.interactiveDefault,
                        border = BorderStroke(2.dp, colors.surfaceDefault),
                        shadowElevation = 4.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "${listing.availableSlots}",
                                fontFamily = GeistFontFamily,
                                color = if (isSelected) colors.brandChartreuse else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            FloatingActionButton(
                onClick = {
                    Toast.makeText(context, "Centered on current location.", Toast.LENGTH_SHORT).show()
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
                                    text = listing.address,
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
                                    text = "₹${listing.ratePerHour.toInt()}/hr",
                                    fontFamily = GeistFontFamily,
                                    fontSize = 18.sp,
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
                                    tint = colors.sysSuccess,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${listing.availableSlots} of ${listing.totalSlots} slots free",
                                    fontFamily = InterFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary
                                )
                            }

                            Button(
                                onClick = { onBookListing(listing) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.brandPurple,
                                    contentColor = colors.brandChartreuse
                                ),
                                shape = OpaclyShapes.ButtonShape,
                                modifier = Modifier.testTag("reserve_slot_button")
                            ) {
                                Text(
                                    text = "Reserve Slot",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// --- BOOKING SETUP SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingSetupScreen(
    listing: ParkingListing,
    viewModel: ParkingViewModel,
    onBack: () -> Unit,
    onBookingConfirmed: (Long) -> Unit
) {
    val colors = OpaclyTheme.colors
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()

    val bookingAccount = remember { profile?.email }
    if (bookingAccount == null || bookingAccount != profile?.email ||
        (!listing.isPublic && listing.accountId != bookingAccount)
    ) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    MutationFeedback(viewModel)
    val pending by viewModel.mutationPending.collectAsStateWithLifecycle()
    var selectedVehicle by remember { mutableStateOf("") }
    var selectedHours by remember { mutableStateOf(2) }
    var useEscrow by remember { mutableStateOf(true) }

    LaunchedEffect(vehicles) {
        if (vehicles.isNotEmpty() && selectedVehicle.isBlank()) {
            selectedVehicle = vehicles.first().licensePlate
        }
    }

    val totalAmount = listing.ratePerHour * selectedHours

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "Confirm Reservation",
                    fontFamily = GeistFontFamily,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.textPrimary
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surfaceDefault)
        )
        HorizontalDivider(color = colors.borderDefault)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                color = colors.brandPurple,
                shape = OpaclyShapes.CardShapeLarge,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "FACILITY",
                        fontFamily = JetBrainsMonoFontFamily,
                        color = colors.brandChartreuse,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = listing.name,
                        fontFamily = GeistFontFamily,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = listing.address,
                        fontFamily = InterFontFamily,
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("RATE", fontFamily = JetBrainsMonoFontFamily, color = Color.White.copy(alpha = 0.7f), fontSize = 10.sp)
                            Text("₹${listing.ratePerHour.toInt()}/hr", fontFamily = GeistFontFamily, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("TOTAL", fontFamily = JetBrainsMonoFontFamily, color = Color.White.copy(alpha = 0.7f), fontSize = 10.sp)
                            Text("₹${totalAmount.toInt()}", fontFamily = GeistFontFamily, color = colors.brandChartreuse, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Text("Select Vehicle", fontFamily = GeistFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.textPrimary)
            if (vehicles.isEmpty()) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No vehicles registered. Add a vehicle in your Profile tab.",
                        fontFamily = InterFontFamily,
                        color = colors.sysError,
                        fontSize = 13.sp
                    )
                }
            } else {
                vehicles.forEach { vehicle ->
                    val isSelected = selectedVehicle == vehicle.licensePlate
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedVehicle = vehicle.licensePlate },
                        shape = OpaclyShapes.CardShape,
                        color = colors.surfaceDefault,
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) colors.interactiveDefault else colors.borderDefault
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(imageVector = Icons.Default.DirectionsCar, contentDescription = null, tint = colors.interactiveDefault)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(vehicle.licensePlate, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = colors.textPrimary)
                                    Text(vehicle.type, fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
                                }
                            }
                            RadioButton(
                                selected = isSelected,
                                onClick = { selectedVehicle = vehicle.licensePlate },
                                colors = RadioButtonDefaults.colors(selectedColor = colors.interactiveDefault)
                            )
                        }
                    }
                }
            }

            Text("Duration (Hours)", fontFamily = GeistFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.textPrimary)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(1, 2, 4, 8, 12).forEach { hrs ->
                    val isSelected = selectedHours == hrs
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { selectedHours = hrs },
                        shape = OpaclyShapes.ButtonShapeSmall,
                        color = if (isSelected) colors.interactiveDefault else colors.surfaceDefault,
                        border = BorderStroke(1.dp, if (isSelected) colors.interactiveDefault else colors.borderDefault)
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${hrs}h",
                                fontFamily = GeistFontFamily,
                                color = if (isSelected) Color.White else colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }

            Surface(
                color = colors.interactiveDefault.copy(alpha = 0.08f),
                shape = OpaclyShapes.CardShape,
                border = BorderStroke(1.dp, colors.interactiveDefault.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = useEscrow,
                        onCheckedChange = { useEscrow = it },
                        colors = CheckboxDefaults.colors(checkedColor = colors.interactiveDefault)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Escrow-protected payment",
                            fontFamily = GeistFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = colors.interactiveDefault
                        )
                        Text(
                            text = "Funds are held securely and released to the operator upon verified exit.",
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            color = colors.textSecondary
                        )
                    }
                }
            }

            val walletBalance = profile?.walletBalance ?: 0.0
            val isBalanceSufficient = walletBalance >= totalAmount

            if (!isBalanceSufficient) {
                Text(
                    text = "Insufficient wallet balance (₹${walletBalance.toInt()}). Add funds in the Wallet tab.",
                    fontFamily = InterFontFamily,
                    color = colors.sysError,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Button(
                onClick = {
                    if (selectedVehicle.isNotBlank() && isBalanceSufficient) {
                        viewModel.reserveSlot(
                            parkingId = listing.id,
                            vehicleNo = selectedVehicle,
                            fromTime = "Now",
                            toTime = "+$selectedHours hrs",
                            amount = totalAmount,
                            isEscrow = useEscrow,
                            onComplete = { bId -> onBookingConfirmed(bId) }
                        )
                    }
                },
                enabled = !pending && selectedVehicle.isNotBlank() && isBalanceSufficient,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.brandPurple,
                    contentColor = colors.brandChartreuse
                ),
                shape = OpaclyShapes.ButtonShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("confirm_booking_button")
            ) {
                Text(
                    text = "Confirm Reservation (₹${totalAmount.toInt()})",
                    fontFamily = GeistFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// --- DRIVER BOOKINGS SCREEN ---
@Composable
fun DriverBookingsScreen(
    viewModel: ParkingViewModel,
    onScanEntry: (Booking) -> Unit,
    onScanExit: (Booking) -> Unit
) {
    val colors = OpaclyTheme.colors
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
            .imePadding()
            .padding(16.dp)
    ) {
        Text(
            text = "My Bookings",
            fontFamily = GeistFontFamily,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary
        )
        Text(
            text = "Active passes, entry/exit OTPs, and past reservations.",
            fontFamily = InterFontFamily,
            fontSize = 13.sp,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(16.dp))

        if (bookings.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.ConfirmationNumber,
                        contentDescription = null,
                        tint = colors.textSecondary,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No bookings yet",
                        fontFamily = GeistFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "Reserve a parking slot from the Explore tab.",
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        color = colors.textSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(bookings) { booking ->
                    val listingName = listings.find { it.id == booking.parkingId }?.name ?: booking.parkingId
                    BookingCard(
                        booking = booking,
                        listingName = listingName,
                        viewModel = viewModel,
                        onScanEntry = { onScanEntry(booking) },
                        onScanExit = { onScanExit(booking) }
                    )
                }
            }
        }
    }
}

@Composable
fun BookingCard(
    booking: Booking,
    listingName: String,
    viewModel: ParkingViewModel,
    onScanEntry: () -> Unit,
    onScanExit: () -> Unit
) {
    val colors = OpaclyTheme.colors
    val statusColor = when (booking.status) {
        "PENDING" -> colors.sysWarning
        "ACTIVE" -> colors.sysSuccess
        "COMPLETED" -> colors.interactiveDefault
        else -> colors.sysError
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        testTag = "booking_card_${booking.id}"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = listingName,
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = colors.textPrimary
                )
                Text(
                    text = "${booking.vehicleNo} • ${booking.fromTime} to ${booking.toTime}",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            Surface(
                shape = OpaclyShapes.BadgeShape,
                color = statusColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.3f))
            ) {
                Text(
                    text = booking.status,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = statusColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "₹${booking.amount.toInt()}",
                fontFamily = GeistFontFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary
            )
            if (booking.isEscrow) {
                Surface(
                    shape = OpaclyShapes.BadgeShape,
                    color = colors.interactiveDefault.copy(alpha = 0.1f)
                ) {
                    Text(
                        text = "ESCROW LOCKED",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.interactiveDefault,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        if (booking.status == "PENDING" || booking.status == "ACTIVE") {
            val pending by viewModel.mutationPending.collectAsStateWithLifecycle()
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                color = colors.surfaceElevated,
                shape = OpaclyShapes.InputShape,
                border = BorderStroke(1.dp, colors.borderDefault),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (booking.status == "PENDING") "ENTRY OTP" else "EXIT OTP",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textSecondary
                    )
                    Text(
                        text = if (booking.status == "PENDING") booking.entryOtp else booking.exitOtp,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                        color = colors.brandPurpleText
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (pending) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (booking.status == "PENDING") {
                    GlassButton(
                        text = "Scan Entry QR",
                        onClick = onScanEntry,
                        containerColor = colors.interactiveDefault,
                        modifier = Modifier.weight(1f)
                    )
                    GlassButton(
                        text = "Cancel",
                        onClick = { viewModel.cancelBooking(booking.id) },
                        isOutlined = true,
                        modifier = Modifier.weight(0.7f)
                    )
                } else {
                    GlassButton(
                        text = "Scan Exit QR",
                        onClick = onScanExit,
                        containerColor = colors.brandPurple,
                        contentColor = colors.brandChartreuse,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

// --- DRIVER WALLET SCREEN ---
@Composable
fun DriverWalletScreen(viewModel: ParkingViewModel) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val transactions by viewModel.walletTransactions.collectAsStateWithLifecycle()
    val pending by viewModel.mutationPending.collectAsStateWithLifecycle()
    val isUsingMockBackend by viewModel.isUsingMockBackend.collectAsStateWithLifecycle()
    val upiCheckout by viewModel.upiCheckout.collectAsStateWithLifecycle()
    var customAmount by remember { mutableStateOf("500") }

    val openPaymentUrl: (String) -> Unit = { url ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(context, "Open the UPI link in a browser to complete payment.", Toast.LENGTH_LONG).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
            .imePadding()
            .padding(16.dp)
    ) {
        Text(
            text = "Digital Wallet",
            fontFamily = GeistFontFamily,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary
        )
        Text(
            text = "Escrow-backed balance with verified UPI top-ups.",
            fontFamily = InterFontFamily,
            fontSize = 13.sp,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(16.dp))

        Surface(
            color = colors.brandPurple,
            shape = OpaclyShapes.CardShapeLarge,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "AVAILABLE BALANCE",
                    fontFamily = JetBrainsMonoFontFamily,
                    color = colors.brandChartreuse,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "₹${String.format(Locale.US, "%.2f", profile?.walletBalance ?: 0.0)}",
                    fontFamily = GeistFontFamily,
                    color = Color.White,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(100, 200, 500, 1000).forEach { amt ->
                        val isPresetSelected = customAmount == amt.toString()
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = !pending) { customAmount = amt.toString() },
                            shape = OpaclyShapes.ButtonShapeSmall,
                            color = if (isPresetSelected) colors.brandChartreuse else Color.White.copy(alpha = 0.14f)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "+₹$amt",
                                    fontFamily = GeistFontFamily,
                                    color = if (isPresetSelected) colors.brandPurple else colors.brandChartreuse,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = customAmount,
                enabled = !pending,
                onValueChange = { customAmount = it },
                placeholder = { Text("Amount (₹1 - ₹1,00,000)", fontFamily = InterFontFamily) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = OpaclyShapes.InputShape,
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            GlassButton(
                text = if (upiCheckout?.isCreating == true) "..." else "Pay via UPI",
                onClick = {
                    val amt = customAmount.toDoubleOrNull()
                    if (amt == null || amt < 1.0 || amt > 100000.0) {
                        Toast.makeText(context, "Enter an amount between ₹1 and ₹1,00,000.", Toast.LENGTH_SHORT).show()
                    } else {
                        viewModel.startUpiWalletTopup(amt) { url -> openPaymentUrl(url) }
                    }
                },
                containerColor = colors.interactiveDefault,
                modifier = Modifier.widthIn(min = 112.dp)
            )
            if (isUsingMockBackend) {
                GlassButton(
                    text = "Demo Top-up",
                    onClick = {
                        val amt = customAmount.toDoubleOrNull()
                        if (!pending && amt != null) {
                            viewModel.addFunds(amt) {
                                customAmount = ""
                                Toast.makeText(context, "Added ₹${amt.toInt()} in demo sandbox.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    isOutlined = true,
                    modifier = Modifier.widthIn(min = 104.dp)
                )
            }
        }

        upiCheckout?.let { upi ->
            Spacer(modifier = Modifier.height(12.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                val statusLabel = when (upi.status) {
                    "paid" -> "UPI Order Paid"
                    "expired" -> "UPI Order Expired"
                    "failed", "cancelled" -> "UPI Order Failed"
                    else -> "UPI Payment Pending"
                }
                val statusColor = when (upi.status) {
                    "paid" -> colors.sysSuccess
                    "expired", "failed", "cancelled" -> colors.sysError
                    else -> colors.sysWarning
                }
                Text(
                    text = statusLabel,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "₹${String.format(Locale.US, "%.2f", upi.amount)} • ${upi.orderNo ?: upi.clientOrderId ?: "Creating order"}",
                    fontFamily = GeistFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = upi.error ?: when (upi.status) {
                        "paid" -> "Payment confirmed and credited to your wallet."
                        "expired", "failed", "cancelled" -> "Order did not complete. Start a new UPI payment above."
                        else -> "Complete payment on the UPI page. Status refreshes automatically every 4 seconds."
                    },
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    color = if (upi.error != null) colors.sysError else colors.textSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!upi.paymentUrl.isNullOrBlank() && upi.status != "paid") {
                        GlassButton(
                            text = "Open UPI Page",
                            onClick = { openPaymentUrl(upi.paymentUrl) },
                            containerColor = colors.brandPurple,
                            contentColor = colors.brandChartreuse,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    GlassButton(
                        text = "Dismiss",
                        onClick = { viewModel.dismissUpiCheckout() },
                        isOutlined = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Recent Ledger",
            fontFamily = GeistFontFamily,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(transactions) { tx ->
                val isCredit = tx.type == "CREDIT" || tx.type == "ESCROW_RELEASE"
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tx.description,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp,
                                color = colors.textPrimary
                            )
                            Text(
                                text = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(tx.timestamp)),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                color = colors.textSecondary
                            )
                        }
                        Text(
                            text = "${if (isCredit) "+" else "-"}₹${tx.amount.toInt()}",
                            fontFamily = GeistFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = if (isCredit) colors.sysSuccess else colors.sysError
                        )
                    }
                }
            }
        }
    }
}

// --- DRIVER AI COPILOT SCREEN ---
@Composable
fun DriverAiScreen(viewModel: ParkingViewModel) {
    val colors = OpaclyTheme.colors
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isLoading by viewModel.isChatLoading.collectAsStateWithLifecycle()
    var textInput by remember { mutableStateOf("") }
    var selectedAiMode by remember { mutableStateOf("low_latency") }
    val listState = rememberLazyListState()
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
            .imePadding()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "OPACLY Copilot",
                    fontFamily = GeistFontFamily,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = "Ask about nearby parking, rates, or bookings.",
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }
            TextButton(onClick = { viewModel.clearChat() }) {
                Text("Clear", fontFamily = InterFontFamily, color = colors.interactiveDefault)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "low_latency" to "Fast",
                "high_thinking" to "Deep",
                "maps" to "Places"
            ).forEach { (mode, label) ->
                val active = selectedAiMode == mode
                Surface(
                    modifier = Modifier.clickable { selectedAiMode = mode },
                    shape = OpaclyShapes.BadgeShape,
                    color = if (active) colors.brandPurple else colors.surfaceDefault,
                    border = BorderStroke(1.dp, if (active) colors.brandPurple else colors.borderDefault)
                ) {
                    Text(
                        text = label,
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) colors.brandChartreuse else colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            items(messages) { msg ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (msg.isUser) colors.brandPurple else colors.surfaceDefault,
                        shape = OpaclyShapes.CardShape,
                        border = if (msg.isUser) null else BorderStroke(1.dp, colors.borderDefault),
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) {
                        Text(
                            text = msg.text,
                            fontFamily = InterFontFamily,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = if (msg.isUser) Color.White else colors.textPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            if (isLoading) {
                item {
                    CircularProgressIndicator(
                        color = colors.interactiveDefault,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = textInput,
                onValueChange = { textInput = it },
                placeholder = { Text("Ask OPACLY Copilot...", fontFamily = InterFontFamily) },
                shape = OpaclyShapes.InputShape,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (textInput.isNotBlank()) {
                        viewModel.askGemini(textInput, selectedAiMode)
                        textInput = ""
                        keyboardController?.hide()
                    }
                }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_chat_input")
            )

            IconButton(
                onClick = {
                    if (textInput.isNotBlank()) {
                        viewModel.askGemini(textInput, selectedAiMode)
                        textInput = ""
                        keyboardController?.hide()
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(OpaclyShapes.ButtonShape)
                    .background(colors.interactiveDefault)
                    .testTag("ai_chat_send_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    tint = Color.White
                )
            }
        }
    }
}

// --- DRIVER PROFILE & SECURITY SCREEN ---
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
fun DriverProfileScreen(
    viewModel: ParkingViewModel,
    onLogOut: () -> Unit
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    var vehicleInput by remember { mutableStateOf("") }
    var activeLegalDoc by remember { mutableStateOf<String?>(null) }

    if (activeLegalDoc != null) {
        LegalDocumentDialog(docType = activeLegalDoc!!, onDismiss = { activeLegalDoc = null })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "Profile & Vehicles",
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
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = vehicleInput,
                    onValueChange = { vehicleInput = it },
                    placeholder = { Text("e.g. DL01AB1234", fontFamily = JetBrainsMonoFontFamily) },
                    shape = OpaclyShapes.InputShape,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vehicle_add_input")
                )
                GlassButton(
                    text = "Add",
                    onClick = {
                        if (vehicleInput.isNotBlank()) {
                            viewModel.addVehicle(vehicleInput.uppercase(), "Car")
                            vehicleInput = ""
                        }
                    },
                    testTag = "vehicle_add_btn",
                    modifier = Modifier.width(84.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            vehicles.forEach { vehicle ->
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
                    IconButton(onClick = { viewModel.deleteVehicle(vehicle) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove Vehicle", tint = colors.sysError)
                    }
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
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
                        text = "Require biometric verification on sensitive actions.",
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
                val lock by viewModel.biometricState.collectAsStateWithLifecycle()
                val flags by viewModel.featureFlags.collectAsStateWithLifecycle()
                val pending by viewModel.mutationPending.collectAsStateWithLifecycle()
                val canEnable = flags.none { it.name == "biometrics_enabled" && !it.value }
                BiometricLockSwitch(
                    checked = lock.enabled,
                    enabled = !pending && !lock.busy && (lock.enabled || canEnable),
                    onCheckedChange = viewModel::updateBiometric
                )
            }
        }

        GlassButton(
            text = "Switch to Operator Portal",
            onClick = { viewModel.switchRole("OWNER") },
            isOutlined = true,
            modifier = Modifier.fillMaxWidth()
        )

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

        GlassButton(
            text = "Follow OPACLY on LinkedIn",
            onClick = {
                try {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.linkedin.com/company/opacly/"))
                    context.startActivity(intent)
                } catch (e: Exception) {
                    Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                }
            },
            isOutlined = true,
            testTag = "linkedin_button_profile",
            modifier = Modifier.fillMaxWidth()
        )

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
    }
}

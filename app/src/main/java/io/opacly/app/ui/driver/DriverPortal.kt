package io.opacly.app.ui.driver

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.MapplsInitializer
import io.opacly.app.R
import io.opacly.app.data.Booking
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.network.GeocodePlace
import io.opacly.app.ui.FacilityState
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.NotificationInbox
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*
import io.opacly.app.ui.verifiedPortalProfile
import java.util.Locale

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

private fun slotDrawableFor(listing: ParkingListing): Int {
    return when {
        listing.ratePerHour >= 80.0 -> R.drawable.slot_vip
        listing.ratePerHour >= 50.0 -> R.drawable.slot_premium
        else -> R.drawable.slot_standard
    }
}

@Composable
fun ExploreMapScreen(
    viewModel: ParkingViewModel,
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    onBookListing: (ParkingListing) -> Unit
) {
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val facilities by viewModel.facilities.collectAsStateWithLifecycle()
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
    val geocodeResults by viewModel.geocodeResults.collectAsStateWithLifecycle()
    val isMapplsReady by MapplsInitializer.isReady.collectAsStateWithLifecycle()
    val geocodeFailed by viewModel.geocodeFailed.collectAsStateWithLifecycle()
    ExploreContent(
        listings, facilities, policy, searchQuery, geocodeResults, geocodeFailed, isMapplsReady,
        onQuery = {
            onSearchQueryChange(it)
            viewModel.searchLocations(it)
        },
        onRefresh = viewModel::refreshFacilities,
        onBookListing = onBookListing
    )
}

@Composable
internal fun ExploreContent(
    listings: List<ParkingListing>,
    facilities: FacilityState,
    policy: FeaturePolicy,
    searchQuery: String,
    geocodeResults: List<GeocodePlace>,
    geocodeFailed: Boolean,
    configured: Boolean,
    onQuery: (String) -> Unit,
    onRefresh: () -> Unit,
    onBookListing: (ParkingListing) -> Unit,
    mapFactory: (Context) -> ExploreMapSurface = ::MapplsSurface,
    locationControl: @Composable ((MapPoint) -> Unit) -> Unit = { ExploreLocationControl(it) }
) {
    val colors = OpaclyTheme.colors
    val keyboard = LocalFocusManager.current
    val scroll = rememberLazyListState()
    var selectedId by remember { mutableStateOf<String?>(null) }
    var origin by remember { mutableStateOf<MapFocus?>(null) }
    var placeName by remember { mutableStateOf<String?>(null) }
    var locationRequest by remember { mutableIntStateOf(0) }

    val filteredListings = remember(listings, facilities.available, searchQuery, origin) {
        matchingFacilities(listings, facilities.available, searchQuery, origin?.point)
    }
    val pins = remember(filteredListings) { filteredListings.mapNotNull { it.pin() } }
    val selectedListing = filteredListings.firstOrNull { it.id == selectedId }
    val focus = remember(selectedListing?.id, selectedListing?.latitude, selectedListing?.longitude, origin, searchQuery) {
        selectedListing?.pin()?.point?.let(::MapFocus) ?: origin.takeIf { searchQuery.isBlank() }
    }

    fun select(id: String?) {
        keyboard.clearFocus()
        locationRequest++
        selectedId = id
    }

    fun search(text: String) {
        locationRequest++
        selectedId = null
        onQuery(text)
    }

    fun center(point: MapPoint, label: String?) {
        keyboard.clearFocus()
        selectedId = null
        placeName = label
        origin = MapFocus(point)
        onQuery("")
    }

    BackHandler(enabled = selectedId != null) { select(null) }
    LaunchedEffect(selectedId, selectedListing?.id) {
        if (selectedListing == null) selectedId = null
        else scroll.scrollToItem(1) // Show the map and the selected facility together.
    }

    LazyColumn(Modifier.fillMaxSize().testTag("explore_results"), state = scroll) {
        item(key = "explore_search") {
            Surface(
                color = colors.surfaceDefault,
                border = BorderStroke(1.dp, colors.borderDefault)
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = ::search,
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
                                IconButton(onClick = { search("") }) {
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
                    if (geocodeFailed) {
                        Text("Place search unavailable. Search facilities by name or address.",
                            fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
                    }
                    if (searchQuery.trim().length >= 3) {
                        geocodeResults.take(3).forEach { place ->
                            val point = MapPoint(place.latitude, place.longitude)
                            if (point.valid) {
                                PlaceSuggestion(place) {
                                    locationRequest++
                                    center(point, place.name)
                                }
                            }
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
                        TextButton(enabled = !facilities.loading, onClick = onRefresh) {
                            Text(if (facilities.error != null) "Retry" else "Refresh")
                        }
                    }
                    facilities.error?.let { Text(it, color = colors.sysError, fontSize = 12.sp) }
                    placeName?.let { name ->
                        Text("By distance from $name", color = colors.textSecondary, fontFamily = InterFontFamily, fontSize = 12.sp)
                    }
                    key(locationRequest) {
                        locationControl { point -> if (point.valid) center(point, null) }
                    }
                }
            }
        }

        item(key = "explore_map") {
            ExploreMapHost(
                configured, pins, focus, onSelect = ::select,
                modifier = Modifier.fillMaxWidth().height(if (configured) 240.dp else 76.dp),
                factory = mapFactory
            )
        }

        if (selectedListing != null) {
            item(key = "explore_selection") {
                FacilityDetails(
                    selectedListing, policy, origin?.point,
                    onDismiss = { select(null) },
                    onBookListing = onBookListing
                )
            }
        }

        items(filteredListings, key = { "facility_${it.id}" }) { listing ->
            Column(
                Modifier.fillMaxWidth().testTag("facility_${listing.id}")
                    .clickable { select(listing.id) }.padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(listing.name, color = colors.textPrimary, fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold)
                Text(listing.address + listing.distanceLabel(origin?.point), fontFamily = InterFontFamily,
                    fontSize = 13.sp, color = colors.textSecondary)
                val rate = String.format(Locale.US, "₹%.2f/hr", listing.ratePerHour)
                Text(if (listing.availableSlots == 0) "Sold out" else rate, fontFamily = GeistFontFamily,
                    color = colors.interactiveDefault, fontSize = 14.sp)
            }
            HorizontalDivider(color = colors.borderDefault)
        }
    }
}

@Composable
private fun PlaceSuggestion(place: GeocodePlace, onSelect: () -> Unit) {
    val colors = OpaclyTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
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

@Composable
private fun FacilityDetails(
    listing: ParkingListing,
    policy: FeaturePolicy,
    origin: MapPoint?,
    onDismiss: () -> Unit,
    onBookListing: (ParkingListing) -> Unit
) {
    val colors = OpaclyTheme.colors
    // The catalog may expose booking status without a live count. FastAPI checks capacity.
    val hasSlots = (listing.availableSlots == -1 || listing.availableSlots in 1..listing.totalSlots) &&
        listing.ratePerHour.isFinite() && listing.ratePerHour > 0
    val distanceLabel = listing.distanceLabel(origin)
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
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close details", tint = colors.textSecondary)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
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

package io.opacly.app.ui.auth

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.opacly.app.data.Booking
import io.opacly.app.data.formatInr
import io.opacly.app.data.inrMinor
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.ParkingReceiptDialog
import io.opacly.app.ui.theme.GeistFontFamily
import io.opacly.app.ui.theme.InterFontFamily
import io.opacly.app.ui.theme.JetBrainsMonoFontFamily
import io.opacly.app.ui.theme.OpaclyShapes
import io.opacly.app.ui.theme.OpaclyTheme

/**
 * Isolated Demo Driver Preview Portal matching the website's 16-space Demo Driver experience.
 * Zero real auth tokens, zero Room writes, zero backend mutations.
 */
@Composable
fun DemoDriverPortalScreen(
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val colors = OpaclyTheme.colors

    var state by remember { mutableStateOf(DemoDriverSandbox.initialState()) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var reservingSpot by remember { mutableStateOf<DemoSpot?>(null) }
    var receiptBooking by remember { mutableStateOf<Booking?>(null) }

    BackHandler(onBack = onExit)

    receiptBooking?.let { booking ->
        val spotAddress = state.spots.firstOrNull { it.id == booking.parkingId }?.address
        ParkingReceiptDialog(
            booking = booking,
            listingName = booking.parkingName,
            listingAddress = spotAddress,
            escrowLabel = if (booking.status == "ACTIVE") "DEMO ESCROW HOLD" else "DEMO SETTLED",
            onDismiss = { receiptBooking = null }
        )
    }

    reservingSpot?.let { spot ->
        var hours by remember(spot.id) { mutableIntStateOf(2) }
        var plate by remember(spot.id) { mutableStateOf(state.vehicles.firstOrNull().orEmpty()) }
        val total = spot.pricePerHour * hours
        AlertDialog(
            onDismissRequest = { reservingSpot = null },
            containerColor = colors.surfaceDefault,
            shape = OpaclyShapes.CardShapeLarge,
            title = {
                Text(
                    text = "Demo Reservation",
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(spot.name, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                    Text(spot.address, fontFamily = InterFontFamily, fontSize = 12.sp, color = colors.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 4, 8).forEach { h ->
                            val active = hours == h
                            Surface(
                                shape = OpaclyShapes.ButtonShapeSmall,
                                color = if (active) colors.brandPurple else colors.surfaceElevated,
                                border = BorderStroke(1.dp, if (active) colors.brandPurple else colors.borderDefault),
                                modifier = Modifier.clickable { hours = h }
                            ) {
                                Text(
                                    text = "${h}h",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) colors.brandChartreuse else colors.textPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = plate,
                        onValueChange = { plate = it.uppercase() },
                        label = { Text("Vehicle number (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Total (demo wallet): ${inrMinor(total)?.let(::formatInr) ?: "Rs. $total"}",
                        fontFamily = GeistFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = colors.brandTeal
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        DemoDriverSandbox.reserve(state, spot.id, hours, plate)
                            .onSuccess { updated ->
                                state = updated
                                reservingSpot = null
                                selectedTab = 1
                                Toast.makeText(context, "Demo booking created.", Toast.LENGTH_SHORT).show()
                            }
                            .onFailure { err ->
                                Toast.makeText(context, err.message ?: "Unable to reserve.", Toast.LENGTH_SHORT).show()
                            }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.brandPurple,
                        contentColor = colors.brandChartreuse
                    )
                ) {
                    Text("Confirm Demo")
                }
            },
            dismissButton = {
                TextButton(onClick = { reservingSpot = null }) {
                    Text("Cancel", color = colors.textSecondary)
                }
            }
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize().testTag("demo_driver_portal"),
        containerColor = colors.canvasEditorial,
        topBar = {
            Surface(
                color = colors.brandPurple,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DEMO PREVIEW MODE",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                            color = colors.brandChartreuse,
                            modifier = Modifier.testTag("demo_mode_banner")
                        )
                        Text(
                            text = "16 preview spaces, isolated from real accounts & payments.",
                            fontFamily = InterFontFamily,
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.86f)
                        )
                    }
                    TextButton(
                        onClick = onExit,
                        modifier = Modifier.testTag("exit_demo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                            contentDescription = "Exit demo",
                            tint = colors.brandChartreuse,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Exit",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = colors.brandChartreuse
                        )
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = colors.surfaceDefault) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.LocalParking, contentDescription = "Explore") },
                    label = { Text("Spaces (16)", fontFamily = InterFontFamily, fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.ConfirmationNumber, contentDescription = "Bookings") },
                    label = { Text("Bookings", fontFamily = InterFontFamily, fontSize = 11.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.AccountBalanceWallet, contentDescription = "Wallet") },
                    label = { Text("Wallet", fontFamily = InterFontFamily, fontSize = 11.sp) }
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> {
                val filtered = remember(state.spots, searchQuery) {
                    val q = searchQuery.trim().lowercase()
                    if (q.isEmpty()) state.spots
                    else state.spots.filter {
                        q in it.name.lowercase() || q in it.address.lowercase() || q in it.city.lowercase()
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        placeholder = { Text("Search 16 demo NCR parking spaces...") },
                        singleLine = true,
                        shape = OpaclyShapes.InputShape,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(filtered, key = { it.id }) { spot ->
                            GlassCard(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = spot.name,
                                            fontFamily = GeistFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            color = colors.textPrimary
                                        )
                                        Text(
                                            text = spot.address,
                                            fontFamily = InterFontFamily,
                                            fontSize = 12.sp,
                                            color = colors.textSecondary
                                        )
                                    }
                                    Text(
                                        text = "${inrMinor(spot.pricePerHour)?.let(::formatInr) ?: "Rs. ${spot.pricePerHour}"}/hr",
                                        fontFamily = GeistFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = colors.interactiveDefault
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = if (spot.isAvailable) "${spot.availableSlots}/${spot.totalSlots} open" else "Full (Waitlist)",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (spot.isAvailable) colors.sysSuccess else colors.sysError
                                        )
                                        if (spot.hasEv) {
                                            Icon(
                                                imageVector = Icons.Default.EvStation,
                                                contentDescription = "EV charging",
                                                tint = colors.brandTeal,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                    Button(
                                        enabled = spot.isAvailable,
                                        onClick = { reservingSpot = spot },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = colors.brandPurple,
                                            contentColor = colors.brandChartreuse
                                        ),
                                        shape = OpaclyShapes.ButtonShapeSmall,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                    ) {
                                        Text("Preview Book", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            1 -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.bookings, key = { it.id }) { booking ->
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(booking.parkingName, fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = colors.textPrimary)
                                    Text(
                                        "${booking.dateStr} | ${booking.fromTime} to ${booking.toTime}",
                                        fontFamily = InterFontFamily,
                                        fontSize = 12.sp,
                                        color = colors.textSecondary
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = (if (booking.status == "ACTIVE") colors.sysSuccess else colors.interactiveDefault).copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = booking.status,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (booking.status == "ACTIVE") colors.sysSuccess else colors.interactiveDefault,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (booking.entryOtp.length == 6 && booking.status == "ACTIVE") {
                                Spacer(modifier = Modifier.height(8.dp))
                                Surface(
                                    shape = OpaclyShapes.InputShape,
                                    color = colors.surfaceElevated,
                                    border = BorderStroke(1.dp, colors.borderDefault),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text("DEMO ENTRY OTP", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary)
                                            Text(booking.entryOtp, fontFamily = JetBrainsMonoFontFamily, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp, color = colors.brandTeal)
                                        }
                                        TextButton(onClick = {
                                            clipboard.setText(AnnotatedString(booking.entryOtp))
                                            Toast.makeText(context, "Copied demo OTP", Toast.LENGTH_SHORT).show()
                                        }) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Copy", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    inrMinor(booking.amount)?.let(::formatInr) ?: "Rs. ${booking.amount}",
                                    fontFamily = GeistFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    color = colors.textPrimary
                                )
                                TextButton(onClick = { receiptBooking = booking }) {
                                    Icon(Icons.Default.Receipt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("View / Export Receipt", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text("DEMO WALLET BALANCE", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = colors.textSecondary)
                        Text(
                            text = inrMinor(state.walletBalance)?.let(::formatInr) ?: "Rs. ${state.walletBalance}",
                            fontFamily = GeistFontFamily,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = colors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(250.0, 500.0, 1000.0).forEach { amt ->
                                OutlinedButton(
                                    onClick = {
                                        DemoDriverSandbox.topUpWallet(state, amt).onSuccess {
                                            state = it
                                            Toast.makeText(context, "Added demo balance.", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    shape = OpaclyShapes.ButtonShapeSmall
                                ) {
                                    Text("+Rs. ${amt.toInt()}", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Preview Ledger", fontFamily = GeistFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = colors.textPrimary)
                        Spacer(modifier = Modifier.height(8.dp))
                        state.transactions.forEachIndexed { idx, tx ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tx.title, fontFamily = InterFontFamily, fontSize = 13.sp, color = colors.textPrimary)
                                    Text(tx.status, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp, color = colors.textSecondary)
                                }
                                Text(
                                    text = "${if (tx.isCredit) "+" else "-"}${inrMinor(tx.amount)?.let(::formatInr) ?: "Rs. ${tx.amount}"}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = if (tx.isCredit) colors.sysSuccess else colors.textPrimary
                                )
                            }
                            if (idx < state.transactions.lastIndex) {
                                HorizontalDivider(color = colors.borderDefault)
                            }
                        }
                    }
                }
            }
        }
    }
}

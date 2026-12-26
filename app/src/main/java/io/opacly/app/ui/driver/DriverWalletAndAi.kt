package io.opacly.app.ui.driver

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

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
        val uri = runCatching { Uri.parse(url.trim()) }.getOrNull()
        val scheme = uri?.scheme?.lowercase(Locale.US)
        val isAllowed = uri != null &&
            (scheme == "https" || scheme == "upi") &&
            !uri.host.isNullOrBlank()
        if (!isAllowed) {
            Toast.makeText(context, "Blocked unsafe payment link.", Toast.LENGTH_LONG).show()
        } else {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: Exception) {
                Toast.makeText(context, "Open the UPI link in a browser to complete payment.", Toast.LENGTH_LONG).show()
            }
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
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = OpaclyShapes.InputShape,
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            GlassButton(
                text = if (upiCheckout?.isCreating == true) "..." else "Pay via UPI",
                onClick = {
                    val amt = customAmount.trim().toDoubleOrNull()
                    if (amt == null || !amt.isFinite() || amt < 1.0 || amt > 100000.0) {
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
                        val amt = customAmount.trim().toDoubleOrNull()
                        if (!pending && amt != null && amt.isFinite() && amt > 0.0) {
                            viewModel.addFunds(amt) {
                                customAmount = ""
                                Toast.makeText(
                                    context,
                                    "Added ₹${String.format(Locale.US, "%.2f", amt)} in debug sandbox.",
                                    Toast.LENGTH_SHORT
                                ).show()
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

        if (transactions.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "No wallet transactions yet",
                        fontFamily = GeistFontFamily,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Use Pay via UPI above to add funds for bookings.",
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(transactions, key = { it.id }) { tx ->
                    val formattedAmount = String.format(Locale.US, "%.2f", tx.amount)
                    val (displayAmount, amountColor) = when (tx.type) {
                        "CREDIT" -> "+₹$formattedAmount" to colors.sysSuccess
                        "ESCROW_RELEASE" -> "SETTLED ₹$formattedAmount" to colors.textSecondary
                        else -> "-₹$formattedAmount" to colors.sysError
                    }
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
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = displayAmount,
                                fontFamily = GeistFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = amountColor
                            )
                        }
                    }
                }
            }
        }
    }
}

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

    val sendPrompt = {
        val candidate = textInput.trim()
        if (!isLoading && candidate.isNotBlank()) {
            viewModel.askGemini(candidate, selectedAiMode)
            textInput = ""
            keyboardController?.hide()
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
                    modifier = Modifier.clickable(enabled = !isLoading) { selectedAiMode = mode },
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
            items(
                items = messages,
                key = { "${it.timestamp}_${it.isUser}_${it.text.hashCode()}" }
            ) { msg ->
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
                enabled = !isLoading,
                placeholder = { Text("Ask OPACLY Copilot...", fontFamily = InterFontFamily) },
                shape = OpaclyShapes.InputShape,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendPrompt() }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_chat_input")
            )

            IconButton(
                onClick = sendPrompt,
                enabled = !isLoading && textInput.isNotBlank(),
                modifier = Modifier
                    .size(48.dp)
                    .clip(OpaclyShapes.ButtonShape)
                    .background(
                        if (!isLoading && textInput.isNotBlank()) colors.interactiveDefault
                        else colors.borderDefault
                    )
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

package io.opacly.app.ui.driver

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.WalletTransaction
import io.opacly.app.data.formatInr
import io.opacly.app.data.parseTopUpMinor
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun DriverWalletScreen(viewModel: ParkingViewModel) {
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val accountId = profile?.email
    val wallet by viewModel.wallet.collectAsStateWithLifecycle()
    val transactions by viewModel.walletTransactions.collectAsStateWithLifecycle()
    val confirmed = wallet?.takeIf { it.accountId == accountId && it.currency == "INR" }
    val entries = remember(transactions, accountId) {
        transactions.filter {
            it.accountId == accountId && it.serverId != null && it.status == "SUCCESS" &&
                it.currency == "INR" && it.amountMinor != null && when (it.type) {
                    "CREDIT", "TOP_UP", "REFUND" -> it.direction == "CREDIT"
                    "DEBIT", "ESCROW_HOLD", "ESCROW_RELEASE" -> it.direction == "DEBIT"
                    else -> false
                }
        }
    }
    LaunchedEffect(accountId) {
        if (accountId != null) viewModel.refreshRemoteWalletBalance()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(OpaclyTheme.colors.canvasEditorial)
            .imePadding()
            .testTag("wallet_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            key(accountId) {
                WalletOverview(viewModel, confirmed?.availableMinor, confirmed?.heldMinor)
            }
        }
        if (entries.isEmpty()) {
            item { Text("No confirmed transactions to show.", color = OpaclyTheme.colors.textSecondary) }
        } else {
            items(entries, key = { it.id }) { WalletEntry(it) }
        }
    }
}

@Composable
private fun WalletOverview(viewModel: ParkingViewModel, availableMinor: Long?, heldMinor: Long?) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val pending by viewModel.mutationPending.collectAsStateWithLifecycle()
    val refreshing by viewModel.walletRefreshing.collectAsStateWithLifecycle()
    val walletError by viewModel.walletError.collectAsStateWithLifecycle()
    val upiCheckout by viewModel.upiCheckout.collectAsStateWithLifecycle()
    val busy = pending || refreshing || upiCheckout?.status == "creating"
    val canStart = !busy && availableMinor != null && walletError == null && upiCheckout == null
    var customAmount by remember { mutableStateOf("500") }
    val invalidAmount = parseTopUpMinor(customAmount) == null

    val openPaymentUrl: (String) -> Unit = { url ->
        val uri = runCatching { Uri.parse(url.trim()) }.getOrNull()
        val scheme = uri?.scheme?.lowercase()
        val isAllowedScheme = scheme == "https" || scheme == "upi"
        if (uri == null || !isAllowedScheme || uri.host.isNullOrBlank()) {
            Toast.makeText(context, "Blocked unsafe payment redirect link.", Toast.LENGTH_LONG).show()
        } else {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: Exception) {
                Toast.makeText(context, "Unable to open the UPI page. Check your browser.", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Digital Wallet",
                fontFamily = GeistFontFamily,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { viewModel.refreshRemoteWalletBalance() },
                enabled = !busy,
                modifier = Modifier.testTag("refresh_wallet")
            ) {
                Text(when {
                    refreshing -> "Checking..."
                    walletError != null || availableMinor == null -> "Retry"
                    upiCheckout?.status == "pending" -> "Check status"
                    else -> "Refresh"
                })
            }
        }
        if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        walletError?.let { Text(it, color = colors.sysError, fontFamily = InterFontFamily) }
        Spacer(modifier = Modifier.height(8.dp))

        Surface(
            color = colors.brandPurple,
            shape = OpaclyShapes.CardShapeLarge,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = if (walletError == null) "AVAILABLE BALANCE" else "LAST CONFIRMED BALANCE",
                    fontFamily = JetBrainsMonoFontFamily,
                    color = colors.brandChartreuse,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = availableMinor?.let(::formatInr) ?: "Unavailable",
                    fontFamily = GeistFontFamily,
                    color = Color.White,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Held in escrow  ${heldMinor?.let(::formatInr) ?: "Unavailable"}",
                    fontFamily = GeistFontFamily,
                    color = Color.White,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(100, 200, 500, 1000).forEach { amt ->
                        val isPresetSelected = customAmount == amt.toString()
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = canStart) { customAmount = amt.toString() },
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
                enabled = canStart,
                isError = invalidAmount,
                onValueChange = { customAmount = it },
                placeholder = { Text("Amount (₹1 - ₹1,00,000)", fontFamily = InterFontFamily) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = OpaclyShapes.InputShape,
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = canStart && !invalidAmount,
                onClick = { viewModel.startUpiWalletTopup(customAmount) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.interactiveDefault),
                shape = OpaclyShapes.ButtonShape,
                modifier = Modifier.testTag("start_upi_topup")
            ) {
                Text("Pay via UPI", fontFamily = InterFontFamily)
            }
        }
        if (invalidAmount) {
            Text("Enter ₹1 to ₹1,00,000 with up to two decimal places.", color = colors.sysError)
        }

        upiCheckout?.let { upi ->
            Spacer(modifier = Modifier.height(12.dp))
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                val statusLabel = when (upi.status) {
                    "creating" -> "Starting UPI payment"
                    "paid" -> "UPI payment confirmed"
                    "expired" -> "UPI order expired"
                    "failed" -> "UPI payment failed"
                    "cancelled" -> "UPI payment cancelled"
                    "timeout" -> "UPI verification timed out"
                    "pending" -> "UPI payment pending"
                    else -> "UPI payment unconfirmed"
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
                    text = formatInr(upi.amountMinor),
                    fontFamily = GeistFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = upi.error ?: when (upi.status) {
                        "creating" -> "Waiting for the payment provider."
                        "paid" -> "The server confirmed the credit to your wallet."
                        "expired", "failed", "cancelled" -> "Your wallet was not credited."
                        "pending" -> "Check the status after paying. Your balance changes only after verification."
                        else -> "Retry this payment request to check for a credit before starting another."
                    },
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    color = if (upi.error != null) colors.sysError else colors.textSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                val paymentUrl = upi.paymentUrl
                when (upi.status) {
                    "pending" -> if (paymentUrl != null) {
                        TextButton(
                            enabled = !busy,
                            onClick = {
                                if (viewModel.upiCheckout.value == upi) openPaymentUrl(paymentUrl)
                            }
                        ) { Text("Open UPI page") }
                    }
                    "paid", "expired", "failed", "cancelled" -> {
                        TextButton(
                            enabled = !busy,
                            onClick = { viewModel.dismissUpiCheckout() }
                        ) { Text("Dismiss") }
                    }
                    "timeout", "unknown" -> {
                        TextButton(
                            enabled = !busy,
                            onClick = { viewModel.retryWalletTopUp() }
                        ) { Text("Retry same request") }
                    }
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
    }
}

@Composable
private fun WalletEntry(tx: WalletTransaction) {
    val colors = OpaclyTheme.colors
    val formattedAmount = formatInr(requireNotNull(tx.amountMinor))
    val (displayAmount, amountColor) = when {
        tx.type == "ESCROW_RELEASE" -> "SETTLED $formattedAmount" to colors.textSecondary
        tx.type == "ESCROW_HOLD" -> "HELD $formattedAmount" to colors.textSecondary
        tx.direction == "CREDIT" -> "+$formattedAmount" to colors.sysSuccess
        else -> "-$formattedAmount" to colors.sysError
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

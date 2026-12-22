package io.opacly.app.data

import io.opacly.app.data.network.WalletDto
import io.opacly.app.data.network.WalletTransactionDto
import java.math.BigDecimal

internal class WalletFailure(message: String) : Exception(message)

internal fun invalidWallet(): Nothing =
    throw WalletFailure("Wallet details could not be verified. Refresh before making another payment.")

internal fun inrMinor(value: Double): Long? {
    if (!value.isFinite() || value < 0.0) return null
    return try {
        BigDecimal.valueOf(value).movePointRight(2).longValueExact()
    } catch (_: ArithmeticException) {
        null
    }
}

internal fun parseTopUpMinor(raw: String): Long? {
    val input = raw.trim()
    if (!Regex("""[0-9]{1,6}(?:\.[0-9]{1,2})?""").matches(input)) return null
    return BigDecimal(input).movePointRight(2).longValueExact().takeIf { it in 100L..10_000_000L }
}

internal fun formatInr(minor: Long): String = "₹" + BigDecimal.valueOf(minor, 2).toPlainString()

// The current wire format uses decimal rupees. Reject sub-paise and conflicting
// representations during the server's transition to integer amounts.
private fun money(major: Double?, minor: Long?): Long {
    val converted = major?.let { inrMinor(it) ?: invalidWallet() }
    if (minor != null && (minor < 0 || (converted != null && converted != minor))) invalidWallet()
    return minor ?: converted ?: invalidWallet()
}

private fun WalletTransactionDto.toEntry(account: WalletAccount): WalletTransaction {
    val minor = money(amount, amount_minor)
    if (id <= 0 || wallet_id != account.walletId || minor == 0L ||
        status !in setOf("SUCCESS", "PENDING", "CANCELLED", "EXPIRED", "FAILED")
    ) invalidWallet()
    val booking = booking_id ?: reference_id?.takeIf { it.startsWith("BOOKING_") }
        ?.removePrefix("BOOKING_")?.toLongOrNull()
    if (booking != null && (booking <= 0 || (reference_id?.startsWith("BOOKING_") == true &&
            reference_id != "BOOKING_$booking"))) invalidWallet()
    val type = kind ?: transaction_type
    val expectedDirection = when (type) {
        "DEBIT", "ESCROW_HOLD", "ESCROW_RELEASE" -> "DEBIT"
        "CREDIT", "REFUND", "PAYOUT", "TOP_UP" -> "CREDIT"
        else -> invalidWallet()
    }
    if (transaction_type != expectedDirection || (type == "CREDIT" && booking != null) ||
        (type in setOf("ESCROW_HOLD", "ESCROW_RELEASE", "REFUND", "PAYOUT") && booking == null) ||
        (type == "TOP_UP" && booking != null)
    ) invalidWallet()
    val label = when (type) {
        "ESCROW_HOLD" -> "Escrow held"
        "ESCROW_RELEASE" -> "Escrow settled"
        "PAYOUT" -> "Operator payout"
        "REFUND" -> "Booking refund"
        "DEBIT" -> "Wallet debit"
        "TOP_UP" -> "Wallet top-up"
        else -> "Wallet credit"
    }
    return WalletTransaction(
        accountId = account.accountId, serverId = id, type = type, direction = transaction_type,
        amountMinor = minor, amount = minor / 100.0, currency = account.currency,
        timestamp = instant(timestamp), status = status, bookingId = booking,
        reference = checkout_session_id ?: reference_id, operationKey = idempotency_key,
        description = booking?.let { "$label • Booking #$it" } ?: label
    )
}

private fun WalletAccount.validateUpdate(previous: WalletAccount?, changed: Boolean, settled: Boolean) {
    if (previous == null) return
    val oldVersion = previous.version
    if (walletId != previous.walletId || userId != previous.userId || updatedAt < previous.updatedAt ||
        (oldVersion != null && (version == null || version < oldVersion ||
            (version == oldVersion && (this != previous || changed)))) ||
        (!settled && (availableMinor != previous.availableMinor || heldMinor != previous.heldMinor))
    ) invalidWallet()
}

// Called inside the account transaction shared with booking reconciliation. The
// authenticated /me response is a complete history, never a page or a local delta.
internal suspend fun ParkingRepository.applyWallet(
    wallet: WalletDto, profile: UserProfile
): List<WalletTransaction> {
    val dao = database.walletDao()
    val owner = database.bookingDao().serverOwner(accountId)
    if (profile.email != accountId || wallet.id <= 0 || wallet.user_id <= 0 ||
        (owner != null && owner != wallet.user_id) || wallet.currency != "INR" ||
        (wallet.held_balance_minor ?: 0L) < 0 || (wallet.version ?: 0L) < 0
    ) invalidWallet()
    val account = WalletAccount(
        accountId, wallet.id, wallet.user_id, money(wallet.balance, wallet.balance_minor),
        wallet.held_balance_minor, wallet.currency, wallet.version, instant(wallet.updated_at)
    )
    val previous = dao.account(accountId)
    val old = dao.entries(accountId).associateBy { it.serverId }
    val keys = wallet.transactions.mapNotNull { it.idempotency_key }
    if (keys.any { it.isBlank() } || keys.distinct().size != keys.size) invalidWallet()
    val rows = wallet.transactions.map { it.toEntry(account) }
    val byId = rows.associateBy { it.serverId }
    if (byId.size != rows.size || !byId.keys.containsAll(old.keys)) invalidWallet()
    val references = mutableSetOf<String>()
    val bookingOperations = mutableSetOf<Pair<Long, String>>()
    val changed = rows.mapNotNull { row ->
        if (row.status == "SUCCESS") {
            val booking = row.bookingId
            if (booking != null) {
                // One funding leg and one disposition per booking. A second ID
                // must not disguise a double debit or both a release and a refund.
                val leg = when (row.type) {
                    "DEBIT", "ESCROW_HOLD" -> "funding"
                    "REFUND", "ESCROW_RELEASE" -> "disposition"
                    else -> row.type
                }
                if (!bookingOperations.add(booking to leg)) invalidWallet()
                val local = database.bookingDao().confirmed(accountId, booking)
                if (local != null) {
                    val charge = inrMinor(local.amount) ?: invalidWallet()
                    val minor = row.amountMinor ?: invalidWallet()
                    when (row.type) {
                        "DEBIT" -> if (local.isEscrow || minor != charge) invalidWallet()
                        "ESCROW_HOLD", "ESCROW_RELEASE" -> if (!local.isEscrow || minor != charge) invalidWallet()
                        "REFUND" -> if (minor > charge) invalidWallet()
                        else -> invalidWallet()
                    }
                }
            }
            if (booking == null && row.reference != null && !references.add(row.reference)) invalidWallet()
        }
        val prior = old[row.serverId] ?: return@mapNotNull row
        val next = row.copy(id = prior.id)
        if (prior == next) return@mapNotNull null
        if (prior.status != "PENDING" || prior.copy(status = next.status) != next) invalidWallet()
        next
    }
    account.validateUpdate(previous, changed.isNotEmpty(), changed.any { it.status == "SUCCESS" })
    if (account != previous) {
        dao.saveAccount(account)
        if (dao.account(accountId) != account) invalidWallet()
    }
    for (row in changed) {
        if (row.id == 0L) dao.insertTransaction(row) else dao.updateTransaction(row).requireOneChange()
    }
    // Keep old readers compatible. Never add, subtract or derive a balance from events.
    val balance = account.availableMinor / 100.0
    if (profile.walletBalance != balance) {
        database.userProfileDao().updateBalance(accountId, profile.walletBalance, balance).requireOneChange()
    }
    return rows
}

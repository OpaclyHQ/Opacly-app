package io.opacly.app.data

import io.opacly.app.data.network.AddFundsRequest
import io.opacly.app.data.network.WalletApi
import io.opacly.app.data.network.WalletDto
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import retrofit2.Response
import java.util.UUID

internal data class WalletPayment(
    val status: String,
    val amountMinor: Long,
    val paymentUrl: String? = null
)

internal class WalletSync(private val repo: ParkingRepository, private val api: WalletApi) {
    private val db = repo.database
    private val dao = db.walletDao()
    private val account = repo.accountId

    private suspend fun <T> Response<T>.confirmed(intent: WalletTopUp? = null): T {
        currentCoroutineContext().ensureActive()
        if (isSuccessful) return body() ?: invalidWallet()
        val status = code()
        if (intent != null && status in 400..499 && status !in setOf(408, 409, 429)) {
            dao.clearTopUp(account, intent.requestKey)
        }
        throw WalletFailure(when (status) {
            401, 403 -> "Wallet access denied. Sign in again."
            409 -> "Payment conflict. Check the wallet before retrying."
            429 -> "Too many payment requests. Wait and check again."
            else -> "Wallet request failed (HTTP $status). Refresh to check your balance."
        })
    }

    // Booking commits and wallet snapshots share a lock. No database transaction
    // is held during a network request, including while waiting on the provider.
    suspend fun refresh(): WalletPayment? = db.bookingSyncLock.withLock {
        val body = api.getWallet().confirmed()
        val wallet = body.data?.takeIf { body.success } ?: invalidWallet()
        repo.mutate { profile ->
            val intent = dao.topUp(account)
            val payment = intent?.let { paymentState(wallet, it) }
            repo.applyWallet(wallet, profile)
            if (intent != null && payment != null && payment.status !in setOf("pending", "unknown")) {
                dao.clearTopUp(account, intent.requestKey).requireOneChange()
            }
            payment
        }.getOrThrow()
    }

    private fun paymentState(wallet: WalletDto, intent: WalletTopUp): WalletPayment {
        val matches = wallet.transactions.filter {
            (intent.sessionId != null && (it.checkout_session_id ?: it.reference_id) == intent.sessionId) ||
                it.idempotency_key == intent.requestKey
        }
        if (matches.isEmpty()) {
            return WalletPayment(if (intent.sessionId == null) "unknown" else "pending", intent.amountMinor)
        }
        val row = matches.singleOrNull() ?: invalidWallet()
        if ((row.idempotency_key != null && row.idempotency_key != intent.requestKey) ||
            (intent.sessionId != null && (row.checkout_session_id ?: row.reference_id) != intent.sessionId) ||
            row.transaction_type != "CREDIT" || row.kind !in setOf(null, "CREDIT", "TOP_UP") ||
            row.booking_id != null || row.reference_id?.startsWith("BOOKING_") == true ||
            (row.amount_minor ?: row.amount?.let(::inrMinor)) != intent.amountMinor
        ) invalidWallet()
        val status = when (row.status) {
            "SUCCESS" -> "paid"
            "PENDING" -> "pending"
            "CANCELLED" -> "cancelled"
            "FAILED" -> "failed"
            "EXPIRED" -> "expired"
            else -> invalidWallet()
        }
        return WalletPayment(status, intent.amountMinor)
    }

    suspend fun start(amountMinor: Long, retry: Boolean = false): WalletPayment = db.bookingSyncLock.withLock {
        if (amountMinor !in 100L..10_000_000L) throw WalletFailure("Enter ₹1.00 to ₹100,000.00.")
        if (dao.account(account) == null) throw WalletFailure("Refresh your wallet before starting a payment.")
        val prior = dao.topUp(account)
        if (prior != null && (!retry || prior.amountMinor != amountMinor)) {
            throw WalletFailure("A payment is already in progress. Check its status.")
        }
        if (retry && prior == null) throw WalletFailure("Check your wallet before starting a new payment.")
        val intent = prior ?: WalletTopUp(account, UUID.randomUUID().toString(), amountMinor).also {
            dao.saveTopUp(it)
        }
        // Rejection of a replay says nothing about settlement of the original request.
        val body = api.addFunds(intent.requestKey, AddFundsRequest(amountMinor / 100.0))
            .confirmed(if (retry) null else intent)
        val order = body.data?.takeIf { body.success } ?: invalidWallet()
        if (order.currency != "INR" || inrMinor(order.amount) != amountMinor ||
            order.checkout_session_id.isBlank() ||
            (prior?.sessionId != null && prior.sessionId != order.checkout_session_id) ||
            (order.idempotency_key != null && order.idempotency_key != intent.requestKey)
        ) invalidWallet()
        // FastAPI currently returns a simulated order without a payment URL or status.
        // Do not launch it, submit client-side verification, or treat it as money.
        if (order.status == null && order.payment_url == null && !retry) {
            dao.clearTopUp(account, intent.requestKey)
            throw WalletFailure("Verified checkout is unavailable. No payment was started.")
        }
        if (order.idempotency_key != intent.requestKey) invalidWallet()
        if (dao.entries(account).any { it.reference == order.checkout_session_id && it.status == "SUCCESS" }) {
            invalidWallet()
        }
        val status = order.status?.lowercase()
        if (status in setOf("cancelled", "expired", "failed")) {
            dao.clearTopUp(account, intent.requestKey)
            return@withLock WalletPayment(requireNotNull(status), amountMinor)
        }
        if (status !in setOf("pending", "paid", "success")) invalidWallet()
        dao.saveTopUp(intent.copy(sessionId = order.checkout_session_id))
        val url = order.payment_url?.takeIf { status == "pending" }?.let {
            val parsed = it.toHttpUrlOrNull() ?: invalidWallet()
            if (!parsed.isHttps || parsed.port != 443 || parsed.username.isNotEmpty() ||
                parsed.password.isNotEmpty() || parsed.host !in setOf("checkout.razorpay.com", "api.razorpay.com")
            ) invalidWallet()
            parsed.toString()
        }
        WalletPayment("pending", amountMinor, url)
    }
}

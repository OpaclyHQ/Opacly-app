package io.opacly.app

import com.squareup.moshi.Moshi
import io.opacly.app.data.network.AddFundsRequest
import io.opacly.app.data.network.RetrofitClient
import io.opacly.app.data.security.StorageException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue

class WalletContractTest {
    private val origin = "https://parking.example.test/".toHttpUrl()
    private val requests = ConcurrentLinkedQueue<Request>()
    @Volatile private var session: String? = "test-session"
    @Volatile private var payload = ""

    // Exercise the production session interceptor and Moshi adapters without network access.
    private val client = RetrofitClient.configureRequests(OkHttpClient.Builder(), origin) { session }
        .addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(payload.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
    private val api = RetrofitClient.createWalletService(origin.toString(), client)

    @After
    fun shutdown() {
        client.dispatcher.executorService.shutdown()
    }

    private fun request(method: String, path: String, key: String? = null): Request {
        val sent = requests.remove()
        assertTrue(requests.isEmpty())
        assertEquals(method, sent.method)
        assertEquals("https://parking.example.test/api/v1/wallets/$path", sent.url.toString())
        assertEquals(listOf("Bearer test-session"), sent.headers("Authorization"))
        assertEquals(listOfNotNull(key), sent.headers("Idempotency-Key"))
        return sent
    }

    @Test
    fun walletReadDecodesServerIdentityBalanceAndLedgerTogether() = runBlocking {
        payload = """
            {"success":true,"data":{"id":12,"user_id":17,"balance":30.45,"currency":"INR",
             "created_at":"2026-08-10T08:00:00Z","updated_at":"2026-08-10T10:00:00.125000+00:00",
             "transactions":[{"id":1,"wallet_id":12,"transaction_type":"DEBIT","status":"SUCCESS",
                "amount":20.05,"timestamp":"2026-08-10T10:00:00Z","reference_id":"BOOKING_41"}]}}
        """
        val response = requireNotNull(api.getWallet().body())
        assertNull(request("GET", "me").body)
        assertTrue(response.success)
        val wallet = requireNotNull(response.data)
        assertEquals(12L, wallet.id)
        assertEquals(17L, wallet.user_id)
        assertEquals(30.45, requireNotNull(wallet.balance), 0.0)
        assertEquals("INR", wallet.currency)
        val debit = wallet.transactions.single()
        assertEquals(1L, debit.id)
        assertEquals(wallet.id, debit.wallet_id)
        assertEquals("DEBIT", debit.transaction_type)
        assertEquals("SUCCESS", debit.status)
        assertEquals(20.05, requireNotNull(debit.amount), 0.0)
        assertEquals("BOOKING_41", debit.reference_id)
    }

    @Test
    fun optionalMinorUnitsAndOperationReferencesSurviveDeserialization() = runBlocking {
        payload = """
            {"success":true,"data":{"id":12,"user_id":17,"currency":"INR",
             "updated_at":"2026-08-10T10:00:00Z","version":7,"balance_minor":3045,"held_balance_minor":2005,
             "transactions":[
                {"id":1,"wallet_id":12,"transaction_type":"DEBIT","status":"SUCCESS",
                 "amount_minor":2005,"timestamp":"2026-08-10T09:00:00Z","kind":"ESCROW_HOLD","booking_id":41},
                {"id":2,"wallet_id":12,"transaction_type":"CREDIT","status":"SUCCESS",
                 "amount_minor":1500,"timestamp":"2026-08-10T10:00:00Z","checkout_session_id":"order_test",
                 "idempotency_key":"attempt-1"}]}}
        """
        val wallet = requireNotNull(api.getWallet().body()?.data)
        assertEquals(7L, wallet.version)
        assertEquals(3045L, wallet.balance_minor)
        assertEquals(2005L, wallet.held_balance_minor)
        val (hold, credit) = wallet.transactions
        assertEquals("ESCROW_HOLD", hold.kind)
        assertEquals(41L, hold.booking_id)
        assertEquals(2005L, hold.amount_minor)
        assertEquals("order_test", credit.checkout_session_id)
        assertEquals("attempt-1", credit.idempotency_key)
    }

    @Test
    fun omittedBalanceRemainsUnknown() = runBlocking {
        payload = """
            {"success":true,"data":{"id":12,"user_id":17,"currency":"INR","transactions":[],
             "created_at":"2026-08-10T08:00:00Z","updated_at":"2026-08-10T10:00:00Z"}}
        """
        val wallet = requireNotNull(api.getWallet().body()?.data)
        assertNull(wallet.balance)
    }

    @Test
    fun addFundsSendsOnlyTheAmountAndPreservesTheKeyWithoutInventingACheckoutUrl() = runBlocking {
        payload = """
            {"success":true,"data":{"checkout_session_id":"order_test","amount":30.45,
             "currency":"INR","message":"Simulated Razorpay order created successfully."}}
        """
        val json = Moshi.Builder().build().adapter(Any::class.java)
        repeat(2) {
            val result = requireNotNull(api.addFunds("attempt-1", AddFundsRequest(30.45)).body()?.data)
            val sent = request("POST", "add-funds", "attempt-1")
            val bytes = Buffer()
            requireNotNull(sent.body).writeTo(bytes)
            assertEquals(mapOf("amount" to 30.45), json.fromJson(bytes.readUtf8()))
            assertEquals("order_test", result.checkout_session_id)
            assertEquals(30.45, result.amount, 0.0)
            assertEquals("INR", result.currency)
            assertNull(result.payment_url)
        }
    }

    @Test
    fun missingSessionStopsBothWalletRequestsBeforeTransport() = runBlocking {
        session = null
        val read = runCatching { api.getWallet() }.exceptionOrNull()
        val write = runCatching { api.addFunds("attempt-1", AddFundsRequest(30.45)) }.exceptionOrNull()
        assertTrue(read is StorageException)
        assertTrue(write is StorageException)
        assertTrue(requests.isEmpty())
    }
}

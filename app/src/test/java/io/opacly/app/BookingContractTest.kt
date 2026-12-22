package io.opacly.app

import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import io.opacly.app.data.network.CancelBookingRequest
import io.opacly.app.data.network.CreateBookingRequest
import io.opacly.app.data.network.GateVerifyRequest
import io.opacly.app.data.network.RetrofitClient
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue

class BookingContractTest {
    private val origin = "https://parking.example.test/".toHttpUrl()
    private val requests = ConcurrentLinkedQueue<Request>()
    private val json = Moshi.Builder().build().adapter(Any::class.java)
    @Volatile private var payload = ""

    // Stop after the real session interceptor and before any network or DNS access.
    private val client = RetrofitClient.configureRequests(OkHttpClient.Builder(), origin) { "test-session" }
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
    private val api = RetrofitClient.createBookingService(origin.toString(), client)

    @After
    fun shutdown() {
        client.dispatcher.executorService.shutdown()
    }

    private val start = "2026-08-10T08:00:00Z"
    private val end = "2026-08-10T10:00:00Z"
    private fun booking(status: String) = """
        {"id":31,"user_id":12,"spot_id":8,"start_time":"$start","end_time":"$end",
         "total_amount":75.5,"payment_status":"paid","booking_status":"$status","version":6}
    """.trimIndent()

    private fun assertRequest(method: String, path: String, key: String? = null, body: String? = null) {
        val request = requests.remove()
        assertTrue(requests.isEmpty())
        assertEquals(method, request.method)
        assertEquals("https://parking.example.test/api/v1/$path", request.url.toString())
        assertNull(request.url.query)
        assertEquals(listOf("Bearer test-session"), request.headers("Authorization"))
        assertEquals(listOfNotNull(key), request.headers("Idempotency-Key"))
        if (body == null) {
            assertNull(request.body)
        } else {
            val bytes = Buffer()
            requireNotNull(request.body).writeTo(bytes)
            assertEquals(json.fromJson(body), json.fromJson(bytes.readUtf8()))
        }
    }

    @Test
    fun spotAndListReadFastApiDataEnvelopes() = runBlocking {
        payload = """{"success":true,"data":{"id":8,"name":"Lot","base_price":37.75,"total_capacity":4,"is_available":true}}"""
        val spot = requireNotNull(api.getBookingSpot(8).body()?.data)
        assertRequest("GET", "spots/8")
        assertEquals(37.75, spot.base_price, 0.0)
        assertEquals(4, spot.total_capacity)
        assertNull(spot.available_slots)

        payload = """{"success":true,"data":[${booking("reserved")}]}"""
        val row = requireNotNull(api.getBookings().body()?.data).single()
        assertRequest("GET", "bookings")
        assertEquals(31L, row.id)
        assertEquals(12L, row.user_id)
        assertEquals("reserved", row.booking_status)
        assertEquals("paid", row.payment_status)
    }

    @Test
    fun createUsesTrailingSlashUtcWindowAndBareBookingResponse() = runBlocking {
        payload = booking("reserved")
        val request = CreateBookingRequest(8, start, end, "CAR1", "direct", quote_version = 4)
        val row = requireNotNull(api.createBooking("intent-1", request).body())
        assertRequest("POST", "bookings/", "intent-1", """
            {"spot_id":8,"start_time":"$start","end_time":"$end",
             "vehicle_number":"CAR1","payment_mode":"direct","quote_version":4}
        """)
        assertEquals(31L, row.id)
        assertEquals(75.5, row.total_amount, 0.0)
        assertEquals(start, row.start_time)
        assertEquals(end, row.end_time)
    }

    @Test
    fun cancelPatchesTheBookingAndReadsTheAcknowledgedStatus() = runBlocking {
        payload = """{"success":true,"data":${booking("cancelled")}}"""
        val reply = api.cancelBooking(31, "cancel-1", CancelBookingRequest())
        assertRequest("PATCH", "bookings/31", "cancel-1", """{"status":"cancelled"}""")
        assertEquals("cancelled", reply.body()?.data?.booking_status)
    }

    @Test
    fun gateProofIsInTheBodyOnlyAndBoundToTheDirectionAndBooking() = runBlocking {
        val entry = GateVerifyRequest("0123", "entry", 5)
        val exit = GateVerifyRequest("gate-challenge", "exit", 6)
        assertFalse(entry.toString().contains(entry.gate_proof))
        assertFalse(exit.toString().contains(exit.gate_proof))
        payload = """{"success":true,"data":${booking("active")}}"""
        val checkedIn = api.checkInBooking(31, "entry-1", entry)
        assertRequest("POST", "bookings/31/check-in", "entry-1",
            """{"gate_proof":"0123","direction":"entry","version":5}""")
        assertEquals("active", checkedIn.body()?.data?.booking_status)

        payload = """{"success":true,"data":${booking("completed")}}"""
        val checkedOut = api.checkoutBooking(31, "exit-1", exit)
        assertRequest("POST", "bookings/31/check-out", "exit-1",
            """{"gate_proof":"gate-challenge","direction":"exit","version":6}""")
        assertEquals("completed", checkedOut.body()?.data?.booking_status)
    }

    @Test
    fun missingPaymentStatusCannotDeserializeAsAConfirmedBooking() = runBlocking {
        payload = booking("reserved").replace("\"payment_status\":\"paid\",", "")
        val request = CreateBookingRequest(8, start, end, "CAR1", "direct")
        val failure = runCatching { api.createBooking("intent-2", request) }.exceptionOrNull()
        assertTrue(failure is JsonDataException)
    }
}

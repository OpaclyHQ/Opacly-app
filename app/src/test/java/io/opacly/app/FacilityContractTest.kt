package io.opacly.app

import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import io.opacly.app.data.network.ChangeFacility
import io.opacly.app.data.network.CreateFacility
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue

class FacilityContractTest {
    private val origin = "https://parking.example.test/".toHttpUrl()
    private val requests = ConcurrentLinkedQueue<Request>()
    private val json = Moshi.Builder().build().adapter(Any::class.java)
    private val spot = """
        {"id":73,"name":"West","latitude":12.9,"longitude":77.6,"base_price":32.5,
         "total_capacity":42,"dynamic_multiplier":1.25,"is_available":false}
    """.trimIndent()
    private val create = CreateFacility("West", 12.9, 77.6, 32.5, 42, false, 1.25)
    private val version = "\"rate-4\""
    @Volatile private var token: String? = "test-session"
    @Volatile private var status = 200
    @Volatile private var payload = ""
    @Volatile private var etag: String? = null

    // Capture the request after the production session interceptor, before any network access.
    private val client = RetrofitClient.configureRequests(OkHttpClient.Builder(), origin) { token }
        .addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("Test response")
                .apply { etag?.let { header("ETag", it) } }
                .body(payload.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
    private val api = RetrofitClient.createFacilityService(origin.toString(), client)

    @After
    fun shutdown() {
        client.dispatcher.executorService.shutdown()
    }

    private fun assertRequest(
        method: String,
        path: String,
        authenticated: Boolean,
        body: String? = null,
        ifMatch: String? = null
    ) {
        val request = requests.remove()
        assertTrue(requests.isEmpty())
        assertEquals(method, request.method)
        assertEquals("https://parking.example.test/api/v1/$path", request.url.toString())
        val auth = if (authenticated) listOf("Bearer test-session") else emptyList()
        assertEquals(auth, request.headers("Authorization"))
        assertEquals(listOfNotNull(ifMatch), request.headers("If-Match"))
        if (body == null) {
            assertNull(request.body)
        } else {
            val bytes = Buffer()
            requireNotNull(request.body).writeTo(bytes)
            assertEquals(json.fromJson(body), json.fromJson(bytes.readUtf8()))
        }
    }

    @Test
    fun publicCatalogReadsSpotEnvelopeWithoutSendingSession() = runBlocking {
        payload = """{"success":true,"data":[$spot]}"""
        val catalog = requireNotNull(api.catalog().body())
        assertRequest("GET", "spots", authenticated = false)
        assertTrue(catalog.success)
        val row = requireNotNull(catalog.data).single()
        assertEquals(73L, row.id)
        assertEquals(42, row.total_capacity)
        assertEquals(32.5, row.base_price, 0.0)
        assertEquals(1.25, row.dynamic_multiplier, 0.0)
        assertFalse(row.is_available)
        assertNull(row.available_slots)
    }

    @Test
    fun publicDetailPreservesMissingOrQuotedServerVersion() = runBlocking {
        payload = """{"success":true,"data":$spot}"""
        for (tag in listOf(null, version)) {
            etag = tag
            val detail = api.detail(73)
            assertRequest("GET", "spots/73", authenticated = false)
            assertEquals(tag, detail.headers()["ETag"])
            assertEquals("West", detail.body()?.data?.name)
        }
    }

    @Test
    fun authenticatedCreateUsesParkingTrailingSlashAndRawSpotResponse() = runBlocking {
        payload = spot
        val result = requireNotNull(api.create(create).body())
        assertRequest("POST", "parking/", authenticated = true, body = """
            {"name":"West","latitude":12.9,"longitude":77.6,"base_price":32.5,
             "total_capacity":42,"is_available":false,"dynamic_multiplier":1.25}
        """)
        assertEquals(73L, result.id)
        assertFalse(result.is_available)
    }

    @Test
    fun pricingApprovalBindsIdempotencyKeyAndServerVersionToTheReviewedOperation() = runBlocking {
        payload = """{"success":true,"data":$spot}"""
        val change = ChangeFacility(dynamic_multiplier = 1.25, recommendation_id = "rec-42")
        api.update(73, version, change)
        assertEquals("rec-42", requests.single().header("Idempotency-Key"))
        assertRequest("PUT", "spots/73", authenticated = true,
            body = """{"dynamic_multiplier":1.25,"recommendation_id":"rec-42"}""", ifMatch = version)
    }

    @Test
    fun authenticatedConditionalPutSendsOnlyChangedFieldsAndParsesEnvelope() = runBlocking {
        payload = """{"success":true,"data":$spot}"""
        val rates = ChangeFacility(base_price = 32.5, dynamic_multiplier = 1.25)
        val updated = requireNotNull(api.update(73, version, rates).body())
        assertRequest("PUT", "spots/73", authenticated = true,
            body = """{"base_price":32.5,"dynamic_multiplier":1.25}""", ifMatch = version)
        assertTrue(updated.success)
        assertEquals(32.5, requireNotNull(updated.data).base_price, 0.0)

        val closed = api.update(73, version, ChangeFacility(is_available = false))
        assertRequest("PUT", "spots/73", authenticated = true,
            body = """{"is_available":false}""", ifMatch = version)
        assertFalse(requireNotNull(closed.body()?.data).is_available)
    }

    @Test
    fun rejectedUpdatesExposeStatusWithoutParsingErrorBodyAsConfirmation() = runBlocking {
        payload = """{"detail":"Update rejected"}"""
        for (code in listOf(403, 409, 412, 422, 500)) {
            status = code
            val reply = api.update(73, version, ChangeFacility(base_price = 43.0))
            assertRequest("PUT", "spots/73", authenticated = true,
                body = """{"base_price":43.0}""", ifMatch = version)
            assertEquals(code, reply.code())
            assertNull(reply.body())
        }
    }

    @Test
    fun adminStatsRequireBearerAndReadRawServerTotals() = runBlocking {
        payload = """
            {"total_active_users":11,"total_completed_bookings":79,
             "total_revenue":362.25,"occupancy_rate_percent":45.5}
        """.trimIndent()
        val stats = requireNotNull(api.adminStats().body())
        assertRequest("GET", "admins/dashboard-stats", authenticated = true)
        assertEquals(11, stats.total_active_users)
        assertEquals(79, stats.total_completed_bookings)
        assertEquals(362.25, stats.total_revenue, 0.0)
        assertEquals(45.5, stats.occupancy_rate_percent, 0.0)
    }

    @Test
    fun missingServerRevenueCannotDeserializeAsZero() = runBlocking {
        payload = """{"total_active_users":11,"total_completed_bookings":79,"occupancy_rate_percent":45.5}"""
        val failure = runCatching { api.adminStats() }.exceptionOrNull()
        assertTrue(failure is JsonDataException)
    }

    @Test
    fun missingSessionStopsBothWritesAndAdminReadBeforeDispatch() = runBlocking {
        token = null
        assertTrue(runCatching { api.create(create) }.exceptionOrNull() is StorageException)
        assertTrue(runCatching {
            api.update(73, version, ChangeFacility(is_available = true))
        }.exceptionOrNull() is StorageException)
        assertTrue(runCatching { api.adminStats() }.exceptionOrNull() is StorageException)
        assertTrue(requests.isEmpty())
    }
}

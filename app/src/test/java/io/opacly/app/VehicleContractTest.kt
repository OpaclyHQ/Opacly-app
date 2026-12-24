package io.opacly.app

import com.squareup.moshi.Moshi
import io.opacly.app.data.network.CreateBookingRequest
import io.opacly.app.data.network.CreateVehicleRequest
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

// Tests Android's proposed contract. No registration route is mounted in FastAPI yet.
class VehicleContractTest {
    private val origin = "https://parking.example.test/".toHttpUrl()
    private val requests = ConcurrentLinkedQueue<Request>()
    private val json = Moshi.Builder().build().adapter(Any::class.java)
    private val vehicle = """{"id":"42","license_plate":"DL01AB1234","type":"SUV","user_id":9,"is_active":true}"""
    private val registration = CreateVehicleRequest("DL01AB1234", "SUV", "register-1")
    @Volatile private var token: String? = "test-session"
    @Volatile private var status = 200
    @Volatile private var payload = ""

    private val client = RetrofitClient.configureRequests(OkHttpClient.Builder(), origin) { token }
        .addInterceptor { chain ->
            requests.add(chain.request())
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("Fixture")
                .body(payload.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
    private val api = RetrofitClient.createPlatformService(origin.toString(), client)

    @After
    fun shutdown() {
        client.dispatcher.executorService.shutdown()
    }

    private fun assertRequest(method: String, path: String, key: String? = null, body: String? = null) {
        val request = requests.remove()
        assertTrue(requests.isEmpty())
        assertEquals(method, request.method)
        assertEquals("https://parking.example.test/api/v1/$path", request.url.toString())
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

    @Test fun listRequiresExplicitBookingSupportAndPreservesVehicleIdentity() = runBlocking {
        payload = """{"success":true,"vehicles":[$vehicle]}"""
        val snapshot = requireNotNull(api.getVehicles().body())
        assertRequest("GET", "vehicles")
        assertFalse(snapshot.booking_vehicle_id_supported)
        val row = requireNotNull(snapshot.vehicles).single()
        assertEquals("42", row.id)
        assertEquals(9L, row.user_id)
        assertTrue(row.is_active)
        payload = """{"success":true,"vehicles":[],"booking_vehicle_id_supported":true}"""
        val empty = requireNotNull(api.getVehicles().body())
        assertRequest("GET", "vehicles")
        assertTrue(empty.booking_vehicle_id_supported)
        assertTrue(requireNotNull(empty.vehicles).isEmpty())
    }

    @Test fun missingInventoryCannotBecomeAConfirmedEmptyList() = runBlocking {
        payload = """{"success":true}"""
        val result = requireNotNull(api.getVehicles().body())
        assertRequest("GET", "vehicles")
        assertNull(result.vehicles)
    }

    @Test fun registrationRetriesSendTheSameKeyOnlyInTheHeader() = runBlocking {
        payload = vehicle
        repeat(2) {
            val row = requireNotNull(api.addVehicle(registration).body())
            assertRequest("POST", "vehicles", "register-1", """{"license_plate":"DL01AB1234","type":"SUV"}""")
            assertEquals("42", row.id)
            assertEquals("SUV", row.type)
        }
    }

    @Test fun deleteUsesStableIdAndExposesExactAcknowledgementStatus() = runBlocking {
        for (code in listOf(204, 200, 404, 409, 503)) {
            status = code
            payload = if (code == 204) "" else """{"detail":"Unconfirmed"}"""
            val response = api.deleteVehicle("42")
            assertRequest("DELETE", "vehicles/42")
            assertEquals(code, response.code())
        }
    }

    @Test fun requestsStopBeforeDispatchWithoutSession() = runBlocking {
        token = null
        assertTrue(runCatching { api.getVehicles() }.exceptionOrNull() is StorageException)
        assertTrue(runCatching { api.addVehicle(registration) }.exceptionOrNull() is StorageException)
        assertTrue(runCatching { api.deleteVehicle("42") }.exceptionOrNull() is StorageException)
        assertTrue(requests.isEmpty())
    }

    @Test fun bookingSendsAndReadsTheVehicleIdAlongsideThePlate() = runBlocking {
        val bookings = RetrofitClient.createBookingService(origin.toString(), client)
        val start = "2026-08-10T08:00:00Z"
        val end = "2026-08-10T09:00:00Z"
        val request = CreateBookingRequest(8, start, end, "DL01AB1234", "direct", vehicle_id = "42")
        payload = """
            {"id":31,"user_id":9,"spot_id":8,"start_time":"$start","end_time":"$end",
             "total_amount":50,"payment_status":"paid","booking_status":"reserved",
             "vehicle_id":"42","vehicle_number":"DL01AB1234"}
        """
        val result = requireNotNull(bookings.createBooking("booking-1", request).body())
        assertRequest("POST", "bookings/", "booking-1", """
            {"spot_id":8,"start_time":"$start","end_time":"$end","vehicle_number":"DL01AB1234",
             "payment_mode":"direct","vehicle_id":"42"}
        """)
        assertEquals("42", result.vehicle_id)
    }
}

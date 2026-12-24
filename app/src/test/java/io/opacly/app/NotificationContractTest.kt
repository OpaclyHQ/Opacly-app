package io.opacly.app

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

class NotificationContractTest {
    private val origin = "https://parking.example.test/".toHttpUrl()
    private val requests = ConcurrentLinkedQueue<Request>()
    @Volatile private var token: String? = "test-session"
    @Volatile private var payload = ""
    private val client = RetrofitClient.configureRequests(OkHttpClient.Builder(), origin) { token }
        .addInterceptor { chain ->
            requests.add(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("Fixture")
                .body(payload.toResponseBody("application/json".toMediaType())).build()
        }.build()
    private val api = RetrofitClient.createPlatformService(origin.toString(), client)

    @After fun close() {
        client.dispatcher.executorService.shutdown()
    }

    @Test fun readinessUsesPublicFastApiRouteAndDoesNotNeedAToken() = runBlocking {
        token = null
        payload = """{"status":"ready"}"""
        assertEquals("ready", api.getHealth().body()?.status)
        val request = requests.remove()
        assertEquals("GET", request.method)
        assertEquals("/ready", request.url.encodedPath)
        assertNull(request.header("Authorization"))
    }

    @Test fun authenticatedCursorAndReadRequestsUseOpaqueIdsAndExplicitConfirmation() = runBlocking {
        val cursor = "page+/= &"
        val json = """{"id":"n_2","title":"Trip","message":"Confirmed","created_at":"2026-01-01T00:00:00Z","read_at":null}"""
        payload = """{"success":true,"items":[$json],"next_cursor":"$cursor"}"""
        val page = requireNotNull(api.getNotifications().body())
        assertEquals(cursor, page.next_cursor)
        val first = requests.remove()
        assertEquals("GET", first.method)
        assertEquals("/api/v1/notifications", first.url.encodedPath)
        assertNull(first.url.query)
        assertEquals("Bearer test-session", first.header("Authorization"))
        payload = """{"success":true,"items":[],"next_cursor":null}"""
        assertTrue(requireNotNull(api.getNotifications(page.next_cursor).body()?.items).isEmpty())
        val next = requests.remove()
        assertEquals(cursor, next.url.queryParameter("cursor"))
        assertEquals("Bearer test-session", next.header("Authorization"))

        payload = """{"success":true}"""
        val item = requireNotNull(page.items).single()
        assertEquals("2026-01-01T00:00:00Z", item.created_at)
        assertNull(item.read_at)
        assertEquals(true, api.markNotificationRead(item.id).body()?.success)
        val patch = requests.remove()
        assertEquals("PATCH", patch.method)
        assertEquals("/api/v1/notifications/n_2", patch.url.encodedPath)
        assertEquals("Bearer test-session", patch.header("Authorization"))
        val bytes = Buffer()
        requireNotNull(patch.body).writeTo(bytes)
        assertEquals("""{"is_read":true}""", bytes.readUtf8())
    }

    @Test fun missingListIsNotEmptyAndMissingAcknowledgementIsNotSuccess() = runBlocking {
        payload = """{"success":true}"""
        assertNull(requireNotNull(api.getNotifications().body()).items)
        payload = "{}"
        assertEquals(false, api.markNotificationRead("item").body()?.success)
    }

    @Test fun missingSessionStopsBothInboxOperationsBeforeTransport() = runBlocking {
        token = null
        assertTrue(runCatching { api.getNotifications() }.exceptionOrNull() is StorageException)
        assertTrue(runCatching { api.markNotificationRead("item") }.exceptionOrNull() is StorageException)
        assertTrue(requests.isEmpty())
    }
}

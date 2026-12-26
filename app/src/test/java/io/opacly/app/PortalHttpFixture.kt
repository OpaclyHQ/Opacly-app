package io.opacly.app

import io.opacly.app.data.network.RetrofitClient
import io.opacly.app.ui.SessionTokens
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/** Match requests by method and path so concurrent startup refreshes can arrive in any order. */
internal class PortalHttpFixture : SessionTokens, Closeable {
    private val routes = ConcurrentHashMap<String, () -> Reply>()
    private val unexpected = ConcurrentLinkedQueue<String>()
    private val requests = ConcurrentLinkedQueue<Request>()
    private val origin = "https://portal.example.test/"
    @Volatile private var session: String? = null

    override fun get() = session
    override fun save(token: String) { session = token }
    override fun clear() { session = null }

    private data class Reply(val code: Int, val body: String, val etag: String?)

    fun respond(route: String, json: String = "", code: Int = 200, etag: String? = null) {
        routes[route] = { Reply(code, json, etag) }
    }

    fun disconnect(route: String, failure: IOException) {
        routes[route] = { throw failure }
    }

    private fun route(request: Request) = request.method + " " + request.url.encodedPath
    fun calls(key: String) = requests.filter { route(it) == key }

    // This terminal application interceptor has no proceed path, even for unexpected URLs.
    private val client = RetrofitClient.configureRequests(OkHttpClient.Builder(), origin.toHttpUrl(), ::get)
        .addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            val key = route(request)
            val handler = routes[key] ?: run {
                unexpected.add(key)
                throw IOException("Unexpected route")
            }
            val reply = handler()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(reply.code).message("Fixture")
                .apply { reply.etag?.let { header("ETag", it) } }
                .body(reply.body.toResponseBody("application/json".toMediaType()))
                .build()
        }.build()

    val auth by lazy { RetrofitClient.createService(origin, client) }
    val platform by lazy { RetrofitClient.createPlatformService(origin, client) }
    val bookings by lazy { RetrofitClient.createBookingService(origin, client) }
    val wallet by lazy { RetrofitClient.createWalletService(origin, client) }
    val facilities by lazy { RetrofitClient.createFacilityService(origin, client) }

    override fun close() {
        client.dispatcher.cancelAll()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
        RetrofitClient.clearSessionCookies()
        assertTrue("Unexpected requests: $unexpected", unexpected.isEmpty())
    }
}

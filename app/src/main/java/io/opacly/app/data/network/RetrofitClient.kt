package io.opacly.app.data.network

// [SPEC VERIFIED: /.app/app_technical_architecture.md - Retrofit HTTP Client with Bearer Token Injection]
// [SPEC VERIFIED: /.app/app_authentication.md - Native Token Management]
import android.content.Context
import io.opacly.app.BuildConfig
import io.opacly.app.data.security.SecureStorage
import io.opacly.app.data.security.StorageException
import io.opacly.app.data.security.StorageFailure
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import retrofit2.Invocation
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.net.URI
import java.net.UnknownServiceException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal class ApiInitializationException : IOException("Secure API setup failed.")

// Never expose a URL, adapter input, or provider diagnostics in a session error.
internal inline fun <T> initializeApi(create: () -> T): T = try {
    create()
} catch (_: Exception) {
    throw ApiInitializationException()
} catch (_: LinkageError) {
    throw ApiInitializationException()
}

internal class ApiServiceCache {
    private var service: OpaclyApi? = null

    @Synchronized
    fun get(create: () -> OpaclyApi): OpaclyApi =
        service ?: initializeApi(create).also { service = it }
}

object RetrofitClient {
    const val DEFAULT_BASE_URL = "https://opacly.vercel.app/"
    private val cache = ApiServiceCache()

    private val sessionCookieJar = object : CookieJar {
        private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()
        private fun bearerOnly(url: HttpUrl) = url.encodedPath in setOf(
            "/api/v1/auth/token", "/api/v1/auth/me", "/api/v1/auth/password-reset-request"
        )

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isEmpty() || bearerOnly(url)) return
            val existing = cookieStore.getOrPut(url.host) { mutableListOf() }
            synchronized(existing) {
                for (cookie in cookies) {
                    existing.removeAll { it.name == cookie.name }
                    if (cookie.expiresAt > System.currentTimeMillis()) {
                        existing.add(cookie)
                    }
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            if (bearerOnly(url)) return emptyList()
            val now = System.currentTimeMillis()
            val stored = cookieStore[url.host] ?: return emptyList()
            return synchronized(stored) {
                stored.removeAll { it.expiresAt <= now }
                stored.filter { it.matches(url) }
            }
        }

        fun clear() {
            cookieStore.clear()
        }

        fun csrfTokenFor(url: HttpUrl): String? {
            if (bearerOnly(url)) return null
            val now = System.currentTimeMillis()
            val stored = cookieStore[url.host] ?: return null
            return synchronized(stored) {
                stored.removeAll { it.expiresAt <= now }
                stored.firstOrNull {
                    it.matches(url) && (it.name == "csrf_token" || it.name == "opacly_csrf_token")
                }?.value
            }
        }
    }

    fun clearSessionCookies() {
        sessionCookieJar.clear()
    }

    internal fun parseOrigin(value: String, debug: Boolean): HttpUrl = initializeApi {
        // Reject malformed authorities and extra URL components before OkHttp normalizes them.
        val uri = URI(value)
        require(uri.host != null && uri.rawUserInfo == null && !uri.rawAuthority.endsWith(":"))
        require(uri.rawQuery == null && uri.rawFragment == null && uri.rawPath in setOf("", "/"))
        val origin = value.toHttpUrl()
        require(origin.isHttps || (debug && TlsSecurityConfig.isLoopbackDebugUrl(value)))
        origin
    }

    fun resolveBaseUrl(): String = parseOrigin(BuildConfig.BACKEND_BASE_URL, BuildConfig.DEBUG).toString()

    fun createOkHttpClient(context: Context, baseUrl: String = resolveBaseUrl()): OkHttpClient = initializeApi {
        val origin = parseOrigin(baseUrl, BuildConfig.DEBUG)
        val builder = TlsSecurityConfig.newSecureOkHttpClientBuilder(debugBaseUrl = origin.toString())
            .cookieJar(sessionCookieJar)
        val app = context.applicationContext
        configureRequests(builder, origin) { SecureStorage.getToken(app).getOrThrow() }.build()
    }

    internal fun configureRequests(
        builder: OkHttpClient.Builder,
        origin: HttpUrl,
        readToken: () -> String?
    ): OkHttpClient.Builder = builder
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request()
            val url = request.url
            // Preserve OkHttp's protocol rejection for a downgrade, before any credential lookup.
            if (origin.isHttps && !url.isHttps) {
                throw UnknownServiceException("CLEARTEXT communication not enabled for this client.")
            }
            if (url.scheme != origin.scheme || url.host != origin.host || url.port != origin.port) {
                throw IOException("Request outside the configured API origin.")
            }
            val outgoing = request.newBuilder().removeHeader("Authorization")
            if (request.method.equals("GET", ignoreCase = true) && request.header("Cache-Control").isNullOrBlank()) {
                outgoing.header("Cache-Control", "no-store")
            }
            if (request.method.uppercase() in setOf("POST", "PUT", "PATCH", "DELETE")) {
                sessionCookieJar.csrfTokenFor(url)?.let { csrf ->
                    outgoing.header("X-CSRF-Token", csrf)
                }
            }
            val requestId = request.header("X-Request-ID")?.takeIf { it.isNotBlank() }
                ?: UUID.randomUUID().toString()
            val trace = NetworkTelemetry.newTraceContext()
            outgoing.header("X-Request-ID", requestId)
            if (request.header("traceparent").isNullOrBlank()) {
                outgoing.header("traceparent", trace.traceparent)
            }
            val invocation = request.tag(Invocation::class.java)
            val method = invocation?.method()
            val registration = invocation?.arguments()?.singleOrNull() as? CreateVehicleRequest
            if (registration != null) {
                outgoing.header("Idempotency-Key", registration.idempotencyKey)
                outgoing.tag(Invocation::class.java, null)
            }
            // A Retrofit invocation tag can stringify form arguments, including credentials.
            if (url.encodedPath.startsWith("/api/v1/auth/") ||
                invocation?.arguments()?.singleOrNull() is AiChatRequest ||
                url.encodedPath.endsWith("/pricing-recommendation")
            ) outgoing.tag(Invocation::class.java, null)
            if (method?.isAnnotationPresent(RequiresSession::class.java) == true) {
                val token = if (method.declaringClass == FastApiSignIn::class.java) {
                    request.tag(PendingBearer::class.java)?.value
                } else {
                    readToken()
                }
                if (!token.isLoginToken()) {
                    throw StorageException(StorageFailure.MISSING)
                }
                outgoing.header("Authorization", "Bearer $token")
            }
            val startedNs = System.nanoTime()
            try {
                val response = chain.proceed(outgoing.build())
                val durationMs = (System.nanoTime() - startedNs) / 1_000_000L
                val cacheStatus = response.header("X-Cache")
                NetworkTelemetry.recordLatency(durationMs)
                NetworkTelemetry.recordCacheStatus(cacheStatus)
                NetworkTelemetry.logJson(
                    level = if (response.code >= 500) "ERROR" else if (response.code >= 400) "WARN" else "INFO",
                    event = "http_request",
                    fields = buildMap {
                        put("request_id", requestId)
                        put("trace_id", trace.traceId)
                        put("span_id", trace.spanId)
                        put("start_epoch_ns", trace.startEpochNs)
                        put("method", request.method)
                        put("path", url.encodedPath)
                        put("status", response.code)
                        put("duration_ms", durationMs)
                        if (!cacheStatus.isNullOrBlank()) put("cache_status", cacheStatus)
                    }
                )
                response
            } catch (error: IOException) {
                val durationMs = (System.nanoTime() - startedNs) / 1_000_000L
                NetworkTelemetry.recordLatency(durationMs)
                NetworkTelemetry.logJson(
                    level = "ERROR",
                    event = "http_request_error",
                    fields = mapOf(
                        "request_id" to requestId,
                        "trace_id" to trace.traceId,
                        "span_id" to trace.spanId,
                        "start_epoch_ns" to trace.startEpochNs,
                        "method" to request.method,
                        "path" to url.encodedPath,
                        "duration_ms" to durationMs
                    )
                )
                throw error
            }
        }

    @Volatile
    private var platformService: OpaclyPlatformApi? = null

    internal fun createService(baseUrl: String, client: OkHttpClient): OpaclyApi {
        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create())
            .validateEagerly(true)
            .build()
        return ServerSignIn(
            retrofit.create(FastApiSignIn::class.java),
            retrofit.create(ApplicationEndpoints::class.java)
        )
    }

    internal fun createPlatformService(baseUrl: String, client: OkHttpClient): OpaclyPlatformApi =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create())
            .validateEagerly(true)
            .build()
            .create(OpaclyPlatformApi::class.java)

    internal fun createFacilityService(baseUrl: String, client: OkHttpClient): FacilityApi =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create())
            .validateEagerly(true)
            .build()
            .create(FacilityApi::class.java)

    internal fun getFacilityApi(context: Context): FacilityApi = initializeApi {
        val origin = resolveBaseUrl()
        createFacilityService(origin, createOkHttpClient(context, origin))
    }

    internal fun createWalletService(baseUrl: String, client: OkHttpClient): WalletApi =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create())
            .validateEagerly(true)
            .build()
            .create(WalletApi::class.java)

    internal fun getWalletApi(context: Context): WalletApi = initializeApi {
        val origin = resolveBaseUrl()
        createWalletService(origin, createOkHttpClient(context, origin))
    }

    internal fun createBookingService(baseUrl: String, client: OkHttpClient): BookingApi =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create())
            .validateEagerly(true)
            .build()
            .create(BookingApi::class.java)

    internal fun getBookingApi(context: Context): BookingApi = initializeApi {
        val origin = resolveBaseUrl()
        createBookingService(origin, createOkHttpClient(context, origin))
    }

    fun getApi(context: Context): OpaclyApi = cache.get {
        val baseUrl = resolveBaseUrl()
        createService(baseUrl, createOkHttpClient(context, baseUrl))
    }

    fun getPlatformApi(context: Context): OpaclyPlatformApi {
        platformService?.let { return it }
        return synchronized(this) {
            platformService ?: initializeApi {
                val baseUrl = resolveBaseUrl()
                createPlatformService(baseUrl, createOkHttpClient(context, baseUrl))
            }.also { platformService = it }
        }
    }
}

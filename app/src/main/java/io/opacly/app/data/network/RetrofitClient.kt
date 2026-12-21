package io.opacly.app.data.network

// [SPEC VERIFIED: /.app/app_technical_architecture.md - Retrofit HTTP Client with Bearer Token Injection]
// [SPEC VERIFIED: /.app/app_authentication.md - Native Token Management]
import android.content.Context
import io.opacly.app.BuildConfig
import io.opacly.app.data.security.SecureStorage
import io.opacly.app.data.security.StorageException
import io.opacly.app.data.security.StorageFailure
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import retrofit2.Invocation
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.net.URI
import java.net.UnknownServiceException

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
    private val cache = ApiServiceCache()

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
            val method = request.tag(Invocation::class.java)?.method()
            if (method?.isAnnotationPresent(RequiresSession::class.java) == true) {
                val token = readToken()
                if (token.isNullOrBlank() || token.startsWith("mock_") || token.any { it !in '!'..'~' }) {
                    throw StorageException(StorageFailure.MISSING)
                }
                outgoing.header("Authorization", "Bearer $token")
            }
            chain.proceed(outgoing.build())
        }

    internal fun createService(baseUrl: String, client: OkHttpClient): OpaclyApi =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create())
            .validateEagerly(true)
            .build()
            .create(OpaclyApi::class.java)

    fun getApi(context: Context): OpaclyApi = cache.get {
        val baseUrl = resolveBaseUrl()
        createService(baseUrl, createOkHttpClient(context, baseUrl))
    }
}

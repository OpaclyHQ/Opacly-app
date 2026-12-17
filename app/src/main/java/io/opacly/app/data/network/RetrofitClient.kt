package io.opacly.app.data.network

// [SPEC VERIFIED: /.app/app_technical_architecture.md - Retrofit HTTP Client with Bearer Token Injection]
// [SPEC VERIFIED: /.app/app_authentication.md - Native Token Management]
import android.content.Context
import io.opacly.app.BuildConfig
import io.opacly.app.data.security.SecureStorage
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

object RetrofitClient {
    private var apiService: OpaclyApi? = null

    fun createOkHttpClient(context: Context, baseUrl: String = resolveBaseUrl()): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
            redactHeader("Authorization")
            redactHeader("Cookie")
        }

        return TlsSecurityConfig.newSecureOkHttpClientBuilder(
            connectTimeoutSeconds = 15L,
            readTimeoutSeconds = 15L,
            writeTimeoutSeconds = 15L,
            debugBaseUrl = baseUrl
        )
            .addInterceptor(loggingInterceptor)
            .addInterceptor { chain ->
                val token = SecureStorage.getToken(context)
                val requestBuilder = chain.request().newBuilder()
                if (token != null) {
                    requestBuilder.addHeader("Authorization", "Bearer $token")
                }
                chain.proceed(requestBuilder.build())
            }
            .build()
    }

    fun resolveBaseUrl(): String {
        return try {
            val url = BuildConfig.BACKEND_BASE_URL
            if (url.startsWith("http")) url else "https://opacly-backend-development.up.railway.app/"
        } catch (_: Exception) {
            "https://opacly-backend-development.up.railway.app/"
        }
    }

    fun getApi(context: Context): OpaclyApi {
        return apiService ?: synchronized(this) {
            val baseUrl = resolveBaseUrl()
            val client = createOkHttpClient(context, baseUrl)

            val retrofit = Retrofit.Builder()
                .baseUrl(if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/")
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create())
                .build()

            val service = retrofit.create(OpaclyApi::class.java)
            apiService = service
            service
        }
    }
}

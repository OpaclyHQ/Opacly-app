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
import java.util.concurrent.TimeUnit

object RetrofitClient {
    private var apiService: OpaclyApi? = null

    fun getApi(context: Context): OpaclyApi {
        return apiService ?: synchronized(this) {
            val loggingInterceptor = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BODY
            }

            val client = OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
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

            val baseUrl = try {
                val url = BuildConfig.BACKEND_BASE_URL
                if (url.startsWith("http")) url else "https://api.opacly.io/"
            } catch (e: Exception) {
                "https://api.opacly.io/"
            }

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

package io.opacly.app.data.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.TlsVersion
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GeocodePlace(
    val name: String,
    val formattedAddress: String,
    val latitude: Double,
    val longitude: Double
)

/**
 * Zero-API-key Photon (OpenStreetMap) geocoding fallback matching web MapSearch.jsx.
 * Uses a dedicated unauthenticated HTTPS client (no OPACLY cookies or auth headers).
 */
object GeocodingService {
    private val breaker = CircuitBreaker(failureThreshold = 4, openDurationMs = 30_000L)

    private val publicClient: OkHttpClient by lazy {
        val compatSpec = ConnectionSpec.Builder(ConnectionSpec.RESTRICTED_TLS)
            .tlsVersions(TlsVersion.TLS_1_3, TlsVersion.TLS_1_2)
            .build()

        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .connectionSpecs(listOf(compatSpec))
            .build()
    }

    suspend fun searchPlaces(query: String, limit: Int = 5): List<GeocodePlace> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 3) return@withContext emptyList()
        if (!breaker.allowRequest()) throw java.io.IOException("Place search temporarily unavailable")

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val request = Request.Builder()
            .url("https://photon.komoot.io/api/?q=$encoded&limit=$limit")
            .header("Accept", "application/json")
            .build()

        try {
            publicClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    if (response.code == 429 || response.code >= 500) breaker.recordFailure()
                    throw java.io.IOException("Place search unavailable")
                }
                breaker.recordSuccess()
                val features = JSONObject(requireNotNull(response.body).string()).getJSONArray("features")

                buildList {
                    for (i in 0 until features.length()) {
                        val feature = features.optJSONObject(i) ?: continue
                        val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                        if (coords.length() < 2) continue

                        val lng = coords.optDouble(0, Double.NaN)
                        val lat = coords.optDouble(1, Double.NaN)
                        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) continue

                        val props = feature.optJSONObject("properties") ?: JSONObject()
                        val parts = listOfNotNull(
                            props.optString("name").takeIf { it.isNotBlank() },
                            props.optString("street").takeIf { it.isNotBlank() },
                            props.optString("district").takeIf { it.isNotBlank() }
                                ?: props.optString("suburb").takeIf { it.isNotBlank() },
                            props.optString("city").takeIf { it.isNotBlank() },
                            props.optString("state").takeIf { it.isNotBlank() },
                            props.optString("country").takeIf { it.isNotBlank() }
                        )
                        val displayName = props.optString("name").takeIf { it.isNotBlank() }
                            ?: parts.firstOrNull()
                            ?: trimmed

                        add(
                            GeocodePlace(
                                name = displayName,
                                formattedAddress = parts.joinToString(", "),
                                latitude = lat,
                                longitude = lng
                            )
                        )
                    }
                }
            }
        } catch (error: Throwable) {
            if (error !is kotlinx.coroutines.CancellationException) breaker.recordFailure()
            throw error
        }
    }
}

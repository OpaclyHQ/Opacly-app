package io.opacly.app.data.network

import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

internal interface FacilityApi {
    @GET("api/v1/spots")
    suspend fun catalog(): Response<FacilityCatalogResponse>

    @GET("api/v1/spots/{id}")
    suspend fun detail(@Path("id") id: Long): Response<BookingSpotResponse>

    // The canonical parking router returns a bare resource, unlike the spots router.
    @RequiresSession
    @POST("api/v1/parking/")
    suspend fun create(@Body request: CreateFacility): Response<BookingSpot>

    @RequiresSession
    @PUT("api/v1/spots/{id}")
    suspend fun update(
        @Path("id") id: Long,
        @Header("If-Match") etag: String,
        @Body request: ChangeFacility,
        @Header("Idempotency-Key") key: String? = request.recommendation_id
    ): Response<BookingSpotResponse>

    @RequiresSession
    @GET("api/v1/admins/dashboard-stats")
    suspend fun adminStats(): Response<AdminStats>
}

@JsonClass(generateAdapter = true)
internal data class FacilityCatalogResponse(val success: Boolean, val data: List<BookingSpot>? = null)

@JsonClass(generateAdapter = true)
internal data class CreateFacility(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val base_price: Double,
    val total_capacity: Int,
    val is_available: Boolean = true,
    val dynamic_multiplier: Double = 1.0
)

@JsonClass(generateAdapter = true)
internal data class ChangeFacility(
    val base_price: Double? = null,
    val dynamic_multiplier: Double? = null,
    val is_available: Boolean? = null,
    val recommendation_id: String? = null
)

@JsonClass(generateAdapter = true)
internal data class AdminStats(
    val total_active_users: Int,
    val total_completed_bookings: Int,
    val total_revenue: Double,
    val occupancy_rate_percent: Double
)

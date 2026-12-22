package io.opacly.app.data.network

// [SPEC VERIFIED: /.app/app_api_contracts.md - Endpoints prefixed with api/v1/]
// [SPEC VERIFIED: /.app/app_authentication.md - Token & Session Exchange]
// [SPEC VERIFIED: /.app/app_feature_flags.md - Feature Flags Resolution]
import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.*

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
internal annotation class RequiresSession

interface OpaclyApi {
    @POST("api/v1/auth/token")
    @FormUrlEncoded
    suspend fun login(
        @Field("username") email: String,
        @Field("password")password: String
    ): Response<TokenResponse>

    @POST("api/v1/auth/register")
    suspend fun register(
        @Body request: RegisterRequest
    ): Response<RegisterResponse>

    @GET("api/v1/feature-flags")
    suspend fun getFeatureFlags(): Response<List<FeatureFlag>>

    @RequiresSession
    @PUT("api/v1/feature-flags/{name}")
    suspend fun updateFeatureFlag(
        @Path("name") name: String,
        @Body request: FeatureFlagUpdateRequest
    ): Response<FeatureFlag>

    @RequiresSession
    @GET("api/v1/admin/users")
    suspend fun getUsers(): Response<List<AdminUserItem>>

    @RequiresSession
    @DELETE("api/v1/admin/users/{email}")
    suspend fun deleteUser(
        @Path("email") email: String
    ): Response<Unit>
}

/**
 * Live Vercel / Render BFF customer auth, UPI wallet checkout, and consent endpoints
 * synchronized with d:\opacly.
 */
interface OpaclyPlatformApi {
    @POST("api/v1/auth/customer/login")
    suspend fun loginCustomer(
        @Body request: CustomerLoginRequest
    ): Response<CustomerAuthResponse>

    @POST("api/v1/auth/customer/signup")
    suspend fun signupCustomer(
        @Body request: CustomerSignupRequest
    ): Response<CustomerAuthResponse>

    @POST("api/v1/auth/customer/logout")
    suspend fun logoutCustomer(): Response<SimpleSuccessResponse>

    @RequiresSession
    @GET("api/v1/auth/me")
    suspend fun getMe(): Response<AuthMeResponse>

    @POST("api/v1/auth/password-reset-request")
    suspend fun requestPasswordReset(
        @Body request: PasswordResetRequest
    ): Response<PasswordResetResponse>

    @POST("api/v1/auth/forgot-password")
    suspend fun forgotPassword(
        @Body request: PasswordResetRequest
    ): Response<PasswordResetResponse>

    @RequiresSession
    @GET("api/v1/wallet/balance")
    suspend fun getWalletBalance(): Response<WalletBalanceResponse>

    @RequiresSession
    @POST("api/v1/payments/upi/create-order")
    suspend fun createUpiOrder(
        @Body request: CreateUpiOrderRequest
    ): Response<UpiOrderResponse>

    @RequiresSession
    @GET("api/v1/payments/upi/status/{orderNo}")
    suspend fun getUpiOrderStatus(
        @Path("orderNo") orderNo: String
    ): Response<UpiOrderResponse>

    @GET("api/v1/spots")
    suspend fun getSpots(): Response<SpotsResponse>

    @GET("api/v1/listings")
    suspend fun getListings(@Query("q") query: String? = null): Response<SpotsResponse>

    @RequiresSession
    @GET("api/v1/owner/listings")
    suspend fun getOwnerListings(): Response<SpotsResponse>

    @RequiresSession
    @POST("api/v1/listings")
    suspend fun createListing(
        @Body request: CreateListingRequest
    ): Response<ListingActionResponse>

    @RequiresSession
    @PATCH("api/v1/listings/{id}")
    suspend fun updateListing(
        @Path("id") id: String,
        @Body request: UpdateListingRequest
    ): Response<ListingActionResponse>

    @RequiresSession
    @DELETE("api/v1/listings/{id}")
    suspend fun deleteListing(
        @Path("id") id: String
    ): Response<SimpleSuccessResponse>

    @RequiresSession
    @GET("api/v1/vehicles")
    suspend fun getVehicles(): Response<VehiclesResponse>

    @RequiresSession
    @POST("api/v1/vehicles")
    suspend fun addVehicle(
        @Body request: CreateVehicleRequest
    ): Response<VehicleDto>

    @RequiresSession
    @DELETE("api/v1/vehicles/{id}")
    suspend fun deleteVehicle(
        @Path("id") id: String
    ): Response<Unit>

    @RequiresSession
    @GET("api/v1/notifications")
    suspend fun getNotifications(): Response<NotificationsResponse>

    @RequiresSession
    @PATCH("api/v1/notifications/{id}")
    suspend fun markNotificationRead(
        @Path("id") id: String,
        @Body request: MarkNotificationReadRequest = MarkNotificationReadRequest(true)
    ): Response<SimpleSuccessResponse>

    @RequiresSession
    @POST("api/v1/ai/chat")
    suspend fun aiChat(
        @Body request: AiChatRequest
    ): Response<AiChatResponse>

    @RequiresSession
    @POST("api/v1/listings/{id}/pricing-recommendation")
    suspend fun getPricingRecommendation(
        @Path("id") listingId: String
    ): Response<PricingRecommendationResponse>

    @POST("api/v1/privacy/consent")
    suspend fun recordPrivacyConsent(
        @Body request: PrivacyConsentRequest
    ): Response<PrivacyConsentResponse>

    @GET("api/v1/health")
    suspend fun getHealth(): Response<HealthStatusResponse>
}

@JsonClass(generateAdapter = true)
data class TokenResponse(
    val access_token: String,
    val token_type: String,
    val email: String,
    val name: String,
    val role: String,
    val wallet_balance: Double = 1000.0
)

@JsonClass(generateAdapter = true)
data class RegisterRequest(
    val email: String,
    val password: String,
    val name: String,
    val role: String,
    val vendor_type: String? = null,
    val accepted_terms: Boolean
)

@JsonClass(generateAdapter = true)
data class RegisterResponse(
    val success: Boolean,
    val message: String,
    val email: String? = null
)

@JsonClass(generateAdapter = true)
data class FeatureFlag(
    val name: String,
    val value: Boolean,
    val description: String = "",
    val is_protected: Boolean = false
)

@JsonClass(generateAdapter = true)
data class FeatureFlagUpdateRequest(
    val value: Boolean
)

@JsonClass(generateAdapter = true)
data class AdminUserItem(
    val email: String,
    val name: String,
    val role: String,
    val is_protected: Boolean = false
)

@JsonClass(generateAdapter = true)
data class CustomerLoginRequest(
    val email: String,
    val password: String
)

@JsonClass(generateAdapter = true)
data class CustomerSignupRequest(
    val full_name: String,
    val email: String,
    val password: String,
    val phone: String = "",
    val vehicle_number: String = "",
    val city: String = ""
)

@JsonClass(generateAdapter = true)
data class CustomerUserDto(
    val id: String,
    val email: String,
    val role: String = "CUSTOMER",
    val full_name: String? = null
)

@JsonClass(generateAdapter = true)
data class CustomerProfileDto(
    val id: String? = null,
    val user_id: String? = null,
    val full_name: String? = null,
    val email: String? = null,
    val phone: String? = null,
    val vehicle_number: String? = null,
    val wallet_balance: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class CustomerAuthResponse(
    val success: Boolean = false,
    val user: CustomerUserDto? = null,
    val profile: CustomerProfileDto? = null,
    val profileToken: String? = null,
    val detail: String? = null
)

@JsonClass(generateAdapter = true)
data class SimpleSuccessResponse(
    val success: Boolean = false
)

@JsonClass(generateAdapter = true)
data class WalletBalanceData(
    val balance: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class WalletTransactionDto(
    val id: String,
    val type: String,
    val title: String,
    val amount: Double,
    val status: String,
    val created_at: String? = null
)

@JsonClass(generateAdapter = true)
data class WalletBalanceResponse(
    val success: Boolean = false,
    val data: WalletBalanceData? = null,
    val transactions: List<WalletTransactionDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CreateUpiOrderRequest(
    val amount: Double,
    val customer_name: String? = null,
    val customer_email: String? = null,
    val customer_mobile: String? = null,
    val note: String = "OPACLY Wallet Top-up"
)

@JsonClass(generateAdapter = true)
data class UpiOrderData(
    val order_no: String? = null,
    val client_order_id: String? = null,
    val amount: Double? = null,
    val status: String? = null,
    val payment_url: String? = null,
    val checkout_url: String? = null
)

@JsonClass(generateAdapter = true)
data class UpiOrderResponse(
    val success: Boolean = false,
    val data: UpiOrderData? = null,
    val order_no: String? = null,
    val client_order_id: String? = null,
    val amount: Double? = null,
    val status: String? = null,
    val payment_url: String? = null,
    val checkout_url: String? = null,
    val walletCredited: Boolean = false,
    val detail: String? = null,
    val message: String? = null
) {
    fun resolvedData(): UpiOrderData {
        return data ?: UpiOrderData(
            order_no = order_no,
            client_order_id = client_order_id,
            amount = amount,
            status = status,
            payment_url = payment_url,
            checkout_url = checkout_url
        )
    }
}

@JsonClass(generateAdapter = true)
data class PrivacyConsentRequest(
    val user_id: String,
    val consent_id: String,
    val device_fingerprint: String,
    val policy_types: String,
    val purpose: String,
    val data_categories: String,
    val status: String = "GRANTED",
    val version: String = "1.0",
    val source: String = "ANDROID_APP"
)

@JsonClass(generateAdapter = true)
data class PrivacyConsentResponse(
    val success: Boolean = false,
    val consent_id: String? = null,
    val retention_days: Int = 30
)

@JsonClass(generateAdapter = true)
data class HealthStatusResponse(
    val status: String = "unknown",
    val overall_status: String = "unknown"
)

@JsonClass(generateAdapter = true)
data class AuthSessionDto(
    val user_id: String? = null,
    val email: String? = null,
    val name: String? = null,
    val role: String? = null,
    val allowed_roles: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class AuthMeResponse(
    val success: Boolean = false,
    val id: String? = null,
    val email: String? = null,
    val name: String? = null,
    val role: String? = null,
    val allowed_roles: List<String>? = null,
    val session: AuthSessionDto? = null
)

@JsonClass(generateAdapter = true)
data class PasswordResetRequest(
    val email: String
)

@JsonClass(generateAdapter = true)
data class PasswordResetResponse(
    val success: Boolean = false,
    val detail: String? = null,
    val message: String? = null
)

@JsonClass(generateAdapter = true)
data class SpotDto(
    val id: String,
    val name: String,
    val address: String = "",
    val latitude: Double = 28.6315,
    val longitude: Double = 77.2167,
    val price_per_hour: Double? = null,
    val rate_minor: Long? = null,
    val total_slots: Int = 10,
    val capacity: Int? = null,
    val available_slots: Int = 10,
    val ai_enabled: Boolean = false
)

@JsonClass(generateAdapter = true)
data class SpotsResponse(
    val success: Boolean = false,
    val spots: List<SpotDto> = emptyList(),
    val listings: List<SpotDto> = emptyList(),
    val data: List<BookingSpot>? = null
) {
    fun allSpots(): List<SpotDto> = spots.ifEmpty { listings }
}

@JsonClass(generateAdapter = true)
data class CreateListingRequest(
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val rate_minor: Long,
    val capacity: Int
)

@JsonClass(generateAdapter = true)
data class UpdateListingRequest(
    val rate_minor: Long,
    val ai_enabled: Boolean,
    val version: Int = 1
)

@JsonClass(generateAdapter = true)
data class ListingActionResponse(
    val success: Boolean = false,
    val listing: SpotDto? = null,
    val detail: String? = null
)

// FastAPI returns a bare booking on creation, but wraps lists and status changes in data.
interface BookingApi {
    @RequiresSession
    @GET("api/v1/spots/{id}")
    suspend fun getBookingSpot(@Path("id") id: Long): Response<BookingSpotResponse>

    @RequiresSession
    @GET("api/v1/bookings")
    suspend fun getBookings(): Response<BookingsResponse>

    @RequiresSession
    @POST("api/v1/bookings/")
    suspend fun createBooking(
        @Header("Idempotency-Key") key: String,
        @Body request: CreateBookingRequest
    ): Response<BookingDto>

    @RequiresSession
    @PATCH("api/v1/bookings/{id}")
    suspend fun cancelBooking(
        @Path("id") id: Long,
        @Header("Idempotency-Key") key: String,
        @Body request: CancelBookingRequest
    ): Response<BookingActionResponse>

    // Required server extensions. QR validation alone is not authorization to transition.
    @RequiresSession
    @POST("api/v1/bookings/{id}/check-in")
    suspend fun checkInBooking(
        @Path("id") id: Long,
        @Header("Idempotency-Key") key: String,
        @Body request: GateVerifyRequest
    ): Response<BookingActionResponse>

    @RequiresSession
    @POST("api/v1/bookings/{id}/check-out")
    suspend fun checkoutBooking(
        @Path("id") id: Long,
        @Header("Idempotency-Key") key: String,
        @Body request: GateVerifyRequest
    ): Response<BookingActionResponse>
}

@JsonClass(generateAdapter = true)
data class BookingSpot(
    val id: Long,
    val name: String,
    val base_price: Double,
    val total_capacity: Int,
    val is_available: Boolean,
    val dynamic_multiplier: Double = 1.0,
    val available_slots: Int? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val quote_version: Long? = null,
    val escrow_supported: Boolean = false
)

@JsonClass(generateAdapter = true)
data class BookingSpotResponse(val success: Boolean, val data: BookingSpot?)

@JsonClass(generateAdapter = true)
data class BookingDto(
    val id: Long,
    val user_id: Long,
    val spot_id: Long,
    val start_time: String,
    val end_time: String,
    val total_amount: Double,
    val booking_status: String,
    val payment_status: String,
    val vehicle_number: String? = null,
    val payment_mode: String? = null,
    val available_slots: Int? = null,
    val wallet_balance: Double? = null,
    val version: Long? = null,
    val idempotency_key: String? = null
)

@JsonClass(generateAdapter = true)
data class BookingsResponse(val success: Boolean, val data: List<BookingDto>?)

@JsonClass(generateAdapter = true)
data class CreateBookingRequest(
    val spot_id: Long,
    val start_time: String,
    val end_time: String,
    val vehicle_number: String,
    val payment_mode: String,
    val quote_version: Long? = null
)

@JsonClass(generateAdapter = true)
data class BookingActionResponse(val success: Boolean, val data: BookingDto?)

@JsonClass(generateAdapter = true)
data class CancelBookingRequest(val status: String = "cancelled")

@JsonClass(generateAdapter = true)
data class GateVerifyRequest(val gate_proof: String, val direction: String, val version: Long?) {
    override fun toString(): String = "GateVerifyRequest(direction=$direction)"
}

@JsonClass(generateAdapter = true)
data class VehicleDto(
    val id: String? = null,
    val license_plate: String,
    val type: String = "Car"
)

@JsonClass(generateAdapter = true)
data class VehiclesResponse(
    val success: Boolean = false,
    val vehicles: List<VehicleDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class CreateVehicleRequest(
    val license_plate: String,
    val type: String
)

@JsonClass(generateAdapter = true)
data class NotificationDto(
    val id: String,
    val title: String,
    val message: String,
    val created_at: String? = null,
    val read_at: String? = null
)

@JsonClass(generateAdapter = true)
data class NotificationsResponse(
    val success: Boolean = false,
    val items: List<NotificationDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class MarkNotificationReadRequest(
    val is_read: Boolean = true
)

@JsonClass(generateAdapter = true)
data class AiChatRequest(
    val mode: String,
    val message: String
)

@JsonClass(generateAdapter = true)
data class AiChatResponse(
    val success: Boolean = false,
    val reply: String? = null,
    val places: List<String> = emptyList(),
    val sources: List<String> = emptyList(),
    val detail: String? = null
)

@JsonClass(generateAdapter = true)
data class PricingRecommendationResponse(
    val success: Boolean = false,
    val rate_minor: Long? = null,
    val currency: String = "INR",
    val rationale: String? = null,
    val expires_at: String? = null,
    val version: Int = 1,
    val detail: String? = null
)

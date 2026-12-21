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

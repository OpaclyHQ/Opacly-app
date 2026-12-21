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

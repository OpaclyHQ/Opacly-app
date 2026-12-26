package io.opacly.app.data.network

import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Tag

@JsonClass(generateAdapter = true)
internal data class BearerEnvelope(val success: Boolean, val data: BearerData? = null)

@JsonClass(generateAdapter = true)
internal data class BearerData(val access_token: String, val token_type: String) {
    override fun toString() = "BearerData(redacted)"
}

// The candidate is scoped to one /me request. It is never installed as a session token.
internal class PendingBearer(val value: String) {
    override fun toString() = "PendingBearer(redacted)"
}

internal interface FastApiSignIn {
    @FormUrlEncoded
    @POST("api/v1/auth/token")
    suspend fun token(
        @Field("username") email: String,
        @Field("password") password: String
    ): Response<BearerEnvelope>

    @RequiresSession
    @GET("api/v1/auth/me")
    suspend fun identify(@Tag candidate: PendingBearer): Response<AuthMeResponse>
}

internal fun String?.isLoginToken(): Boolean =
    !isNullOrBlank() && all { it in '!'..'~' } && !startsWith("mock_", ignoreCase = true) &&
        !startsWith("session_", ignoreCase = true) && !equals("null", ignoreCase = true)

private val accountEmail = Regex("""[^\s@]+@[^\s@]+\.[^\s@]+""")

internal fun String.portalRole(): String? = when (uppercase()) {
    "CUSTOMER", "DRIVER" -> "DRIVER"
    "VENDOR", "OWNER" -> "OWNER"
    "ADMIN" -> "ADMIN"
    else -> null
}

internal fun AuthMeResponse.verifiedIdentity(expectedEmail: String): AccountIdentity? {
    val account = data ?: return null
    if (!success || !account.is_active || account.id <= 0 || !accountEmail.matches(account.email) ||
        !account.email.equals(expectedEmail, ignoreCase = true)
    ) return null
    val role = account.role.portalRole() ?: return null
    return account.copy(role = role)
}

internal class ServerSignIn(
    private val auth: FastApiSignIn,
    endpoints: ApplicationEndpoints
) : OpaclyApi, ApplicationEndpoints by endpoints {
    override suspend fun login(email: String, password: String): Response<TokenResponse> {
        val exchange = auth.token(email, password)
        if (!exchange.isSuccessful) return exchange.rejection()
        val envelope = exchange.body()
        val token = envelope?.data
        if (envelope?.success != true || token == null || !token.token_type.equals("bearer", true) ||
            !token.access_token.isLoginToken()
        ) return Response.success(null)

        val identity = auth.identify(PendingBearer(token.access_token))
        if (!identity.isSuccessful) return identity.rejection()
        val account = identity.body()?.verifiedIdentity(email) ?: return Response.success(null)
        return Response.success(
            TokenResponse(
                access_token = token.access_token,
                token_type = token.token_type,
                email = account.email,
                name = account.full_name?.takeIf { it.isNotBlank() } ?: account.email.substringBefore('@'),
                role = account.role
            )
        )
    }

    private fun Response<*>.rejection(): Response<TokenResponse> =
        Response.error(requireNotNull(errorBody()), raw())
}

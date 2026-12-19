package io.opacly.app

import com.squareup.moshi.Moshi
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.RegisterResponse
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.ui.RegistrationResult
import io.opacly.app.ui.authenticatedProfile
import io.opacly.app.ui.submitRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException

class RegistrationTest {
    private val form = RegisterRequest(
        email = " driver@example.test ",
        password = "  Chosen • अ  ",
        name = " Test Driver ",
        role = "DRIVER",
        accepted_terms = true
    )
    private val created = Response.success(RegisterResponse(true, "Created"))

    @Test
    fun driverRequestPreservesPasswordAndConsentAndDropsStaleOwnerType() = runTest {
        val calls = mutableListOf<RegisterRequest>()
        val result = submitRegistration(form.copy(vendor_type = "Organization")) {
            calls += it
            created
        }
        assertEquals(RegistrationResult.CREATED, result)
        val sent = calls.single()
        assertEquals("driver@example.test", sent.email)
        assertEquals("Test Driver", sent.name)
        assertEquals(form.password, sent.password)
        assertTrue(sent.accepted_terms)
        assertEquals("DRIVER", sent.role)
        assertNull(sent.vendor_type)
    }

    @Test
    fun ownerRequestAndResponsesUseTheDefaultMoshiWireFormat() = runTest {
        val moshi = Moshi.Builder().build()
        val owner = form.copy(role = "OWNER", vendor_type = "Organization")
        val result = submitRegistration(owner) { request ->
            val adapter = moshi.adapter(RegisterRequest::class.java)
            val json = adapter.toJsonValue(request) as Map<*, *>
            assertEquals(owner.password, json["password"])
            assertEquals("OWNER", json["role"])
            assertEquals("Organization", json["vendor_type"])
            assertEquals(true, json["accepted_terms"])
            val body = moshi.adapter(RegisterResponse::class.java)
                .fromJson("""{"success":true,"message":"Created"}""")
            Response.success(requireNotNull(body))
        }
        assertEquals(RegistrationResult.CREATED, result)
    }

    @Test
    fun rejectsBlankAndMaskedPasswordsBeforeCallingApi() = runTest {
        for (password in listOf("", " \t ", "••••••••", " •••• ")) {
            val result = submitRegistration(form.copy(password = password)) {
                error("Invalid password reached API")
            }
            assertEquals(RegistrationResult.INVALID_PASSWORD, result)
        }
    }

    @Test
    fun requiresConsentAndAnAllowedRegistrationRoleAndProvider() = runTest {
        val noCall: suspend (RegisterRequest) -> Response<RegisterResponse> = { error("Unexpected API call") }
        assertEquals(
            RegistrationResult.CONSENT_REQUIRED,
            submitRegistration(form.copy(accepted_terms = false), noCall)
        )
        for (invalid in listOf(
            form.copy(role = "ADMIN"), form.copy(role = "UNKNOWN"),
            form.copy(role = "OWNER"), form.copy(role = "OWNER", vendor_type = "Unknown"),
            form.copy(email = " "), form.copy(name = "")
        )) {
            assertEquals(RegistrationResult.INVALID_DETAILS, submitRegistration(invalid, noCall))
        }
    }

    @Test
    fun successfulHttpStatusRequiresExplicitRegistrationSuccess() = runTest {
        val rejected = submitRegistration(form) { Response.success(RegisterResponse(false, "Rejected")) }
        assertEquals(RegistrationResult.FAILED, rejected)
        val empty = submitRegistration(form) { Response.success<RegisterResponse>(204, null) }
        assertEquals(RegistrationResult.FAILED, empty)
    }

    @Test
    fun rejectedRequestsAndOfflineSubmissionNeverSimulateCreationOrRetry() = runTest {
        val errors = mapOf(
            400 to RegistrationResult.INVALID_DETAILS,
            409 to RegistrationResult.CONFLICT,
            422 to RegistrationResult.INVALID_DETAILS,
            503 to RegistrationResult.FAILED
        )
        for ((status, expected) in errors) {
            val result = submitRegistration(form) { Response.error(status, "{}".toResponseBody()) }
            assertEquals(expected, result)
        }
        var attempts = 0
        val offline = submitRegistration(form) {
            attempts++
            throw IOException("Offline")
        }
        assertEquals(RegistrationResult.OFFLINE, offline)
        assertEquals(1, attempts)
    }

    @Test(expected = CancellationException::class)
    fun cancellationPropagates() = runTest {
        submitRegistration(form) { throw CancellationException() }
    }

    @Test
    fun failedOrIncompleteLoginCannotCommitASession() = runTest {
        val login = TokenResponse("fixture", "bearer", form.email.trim(), form.name, "DRIVER")
        val attempts = listOf(
            Response.error<TokenResponse>(401, "{}".toResponseBody()),
            Response.success<TokenResponse>(204, null),
            Response.success(login.copy(access_token = " ")),
            Response.success(login.copy(access_token = "mock_fixture")),
            Response.success(login.copy(email = "")),
            Response.success(login.copy(role = "UNKNOWN"))
        )
        for (response in attempts) {
            assertNull(response.authenticatedProfile { _, _ -> error("Unexpected session write") })
        }
    }

    @Test
    fun onlyVerifiedLoginCommitsTheReturnedIdentityAndBalance() = runTest {
        val login = Moshi.Builder().build().adapter(TokenResponse::class.java).fromJson(
            """{"access_token":"fixture","token_type":"bearer","email":"driver@example.test",
               "name":"Driver","role":"DRIVER","wallet_balance":0.0}"""
        )
        val saved = mutableListOf<UserProfile>()
        val profile = Response.success(requireNotNull(login)).authenticatedProfile { _, user -> saved += user }
        assertEquals(saved.single(), profile)
        assertEquals("DRIVER", profile?.role)
        assertEquals(0.0, requireNotNull(profile).walletBalance, 0.0)
    }
}

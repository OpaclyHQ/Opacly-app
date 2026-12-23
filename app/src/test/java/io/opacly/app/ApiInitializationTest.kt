package io.opacly.app

import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.ApiInitializationException
import io.opacly.app.data.network.ApiServiceCache
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.RegisterResponse
import io.opacly.app.data.network.RetrofitClient
import io.opacly.app.data.network.TlsSecurityConfig
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.data.security.StorageException
import io.opacly.app.data.security.StorageFailure
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.KeyStore
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class ApiInitializationTest {
    private val base = "https://api.example.test/"

    // Exercise the real Retrofit converters and authorization interceptor without network access.
    private fun client(readToken: () -> String?, respond: (Request) -> String): OkHttpClient {
        val origin = RetrofitClient.parseOrigin(base, debug = false)
        val builder = OkHttpClient.Builder().addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("Authorization", "stale").build())
        }
        return RetrofitClient.configureRequests(builder, origin, readToken)
            .addInterceptor { chain ->
                val request = chain.request()
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(respond(request).toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()
    }

    private fun assertSetupFailure(action: () -> Any?) {
        val failure = runCatching(action).exceptionOrNull()
        assertTrue(failure is ApiInitializationException)
        assertEquals(ApiInitializationException().message, failure?.message)
        assertNull(failure?.cause)
    }

    @Test
    fun acceptsOnlyExplicitHttpsOriginsOrDebugLoopback() {
        assertEquals(base, RetrofitClient.parseOrigin(base.dropLast(1), debug = false).toString())
        for (invalid in listOf(
            "", "https:", "httpstuff://api.example.test", "https://api.example.test:99999",
            "https://private@api.example.test", "${base}path", "${base}?secret", "${base}#fragment",
            "http://api.example.test", "http://localhost.example.test"
        )) {
            assertSetupFailure { RetrofitClient.parseOrigin(invalid, debug = true) }
        }
        for (host in listOf("localhost", "127.0.0.1", "10.0.2.2")) {
            val local = "http://$host:8000/"
            assertSetupFailure { RetrofitClient.parseOrigin(local, debug = false) }
            assertEquals(local, RetrofitClient.parseOrigin(local, debug = true).toString())
        }
    }

    @Test
    fun missingProviderOrPlatformTrustStopsInitializationAndRetryBuildsOnce() {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        val trust = factory.trustManagers.filterIsInstance<X509TrustManager>().first()
        val cache = ApiServiceCache()
        assertSetupFailure { TlsSecurityConfig.configureTls(OkHttpClient.Builder(), null, trust) }
        assertSetupFailure { TlsSecurityConfig.configureTls(OkHttpClient.Builder(), factory.provider, null) }
        assertSetupFailure { cache.get { throw UnsatisfiedLinkError("private provider diagnostics") } }
        val service = cache.get { RetrofitClient.createService(base, client({ null }) { "[]" }) }
        assertSame(service, cache.get { error("Unexpected rebuild") })
    }

    @Test
    fun publicCallsSkipStorageAndProtectedCallsUseTheCurrentTokenWithKotlinDtos() = runBlocking {
        val requests = mutableListOf<Request>()
        var reads = 0
        val http = client({ "fixture-${++reads}" }) { request ->
            requests.add(request)
            when (request.url.encodedPath) {
                "/api/v1/auth/token" -> """{"success":true,"data":{"access_token":"session","token_type":"bearer"}}"""
                "/api/v1/auth/me" -> """{"success":true,"data":{"id":1,"email":"a@example.test","full_name":"A","is_active":true,"role":"customer"}}"""
                "/api/v1/auth/register" -> """{"success":true,"message":"ok"}"""
                "/api/v1/feature-flags" -> """[{"name":"sample","value":true}]"""
                "/api/v1/admin/users" -> """[{"email":"a@test","name":"A","role":"DRIVER"}]"""
                "/api/v1/feature-flags/sample" -> """{"name":"sample","value":false}"""
                else -> "{}"
            }
        }
        val api = RetrofitClient.createService(base, http)
        val login = api.login("a@example.test", "fixture")
        assertEquals(TokenResponse("session", "bearer", "a@example.test", "A", "DRIVER"), login.body())
        val registration = RegisterRequest("a@test", "fixture", "A", "DRIVER", accepted_terms = true)
        assertEquals(RegisterResponse(true, "ok"), api.register(registration).body())
        assertEquals(listOf(FeatureFlag("sample", true)), api.getFeatureFlags().body())
        assertEquals(0, reads)
        assertEquals(listOf(null, "Bearer session", null, null), requests.map { it.header("Authorization") })
        assertEquals(listOf("POST", "GET", "POST", "GET"), requests.map { it.method })
        val body = Buffer()
        requireNotNull(requests[2].body).writeTo(body)
        assertTrue(body.readUtf8().contains("\"accepted_terms\":true"))

        assertEquals(listOf(AdminUserItem("a@test", "A", "DRIVER")), api.getUsers().body())
        val updated = api.updateFeatureFlag("sample", FeatureFlagUpdateRequest(false))
        assertEquals(FeatureFlag("sample", false), updated.body())
        assertTrue(api.deleteUser("a@test").isSuccessful)
        assertEquals(3, reads)
        requests.drop(4).forEachIndexed { index, request ->
            assertEquals(listOf("Bearer fixture-${index + 1}"), request.headers("Authorization"))
        }
    }

    @Test
    fun foreignOriginsAndRedirectsCannotReceiveCredentials() = runBlocking {
        var reads = 0
        var sent = 0
        val http = client({ reads++; "fixture" }) { sent++; "[]" }
        assertFalse(http.followRedirects)
        assertFalse(http.followSslRedirects)
        for (other in listOf("https://other.test/", "https://api.example.test:8443/", "http://api.example.test/")) {
            val api = RetrofitClient.createService(other, http)
            assertTrue(runCatching { api.getUsers() }.exceptionOrNull() is IOException)
        }
        assertEquals(0, reads)
        assertEquals(0, sent)
    }

    @Test
    fun missingOrUnreadableCredentialsAbortProtectedRequests() = runBlocking {
        var sent = 0
        val failure = StorageException(StorageFailure.MISSING)
        val http = client({ throw failure }) { sent++; "[]" }
        val api = RetrofitClient.createService(base, http)
        assertSame(failure, runCatching { api.getUsers() }.exceptionOrNull())
        for (token in listOf(null, "", "mock_fixture", "invalid\nheader")) {
            val missing = RetrofitClient.createService(base, client({ token }) { sent++; "[]" })
            assertTrue(runCatching { missing.getUsers() }.exceptionOrNull() is StorageException)
        }
        assertEquals(0, sent)
    }
}

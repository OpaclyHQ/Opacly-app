package io.opacly.app

import com.squareup.moshi.Moshi
import io.opacly.app.data.AiFailure
import io.opacly.app.data.GeminiService
import io.opacly.app.data.network.AiChatRequest
import io.opacly.app.data.network.RetrofitClient
import io.opacly.app.data.security.StorageException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Invocation
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue

class CopilotProxyContractTest {
    private val origin = "https://parking.example.test/".toHttpUrl()
    private val requests = ConcurrentLinkedQueue<Request>()
    private val prompt = "Find covered parking"
    @Volatile private var token: String? = "test-session"
    @Volatile private var status = 200
    @Volatile private var payload = ""

    // Exercise production Retrofit, Moshi and session handling without contacting a provider.
    private val client = RetrofitClient.configureRequests(OkHttpClient.Builder(), origin) { token }
        .addInterceptor { chain ->
            val request = chain.request()
            requests.add(request)
            if (status == 0) throw IOException("Offline")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message("Test response")
                .body(payload.toResponseBody("application/json".toMediaType())).build()
        }.build()
    private val api = RetrofitClient.createPlatformService(origin.toString(), client)

    @org.junit.Before fun resetBreakers() {
        GeminiService.resetBreakers()
    }

    @After fun shutdown() {
        GeminiService.resetBreakers()
        client.dispatcher.executorService.shutdown()
    }

    private fun assertProxyPost(path: String): String {
        val request = requests.remove()
        assertTrue(requests.isEmpty())
        assertEquals("POST", request.method)
        assertEquals("https://parking.example.test/api/v1/$path", request.url.toString())
        assertEquals(listOf("Bearer test-session"), request.headers("Authorization"))
        assertNull(request.header("x-goog-api-key"))
        assertNull(request.tag(Invocation::class.java))
        assertFalse(request.toString().contains(prompt))
        val bytes = Buffer()
        request.body?.writeTo(bytes)
        return bytes.readUtf8()
    }

    private suspend fun assertRejected(call: suspend () -> Any) {
        val failure = runCatching { call() }.exceptionOrNull()
        assertTrue(failure is AiFailure)
        val message = failure?.message.orEmpty()
        assertTrue(message.isNotBlank())
        assertFalse(message.contains("internal-diagnostic"))
        assertFalse(message.contains(prompt))
    }

    @Test fun chatPostsOnlyModeAndPromptThroughAuthenticatedProxy() = runBlocking {
        val json = Moshi.Builder().build().adapter(Any::class.java)
        payload = """{"success":true,"reply":"Use the covered lot."}"""
        for (mode in listOf("low_latency", "high_thinking")) {
            assertEquals("Use the covered lot.", GeminiService.chat(mode, prompt, api))
            assertEquals(mapOf("mode" to mode, "message" to prompt), json.fromJson(assertProxyPost("ai/chat")))
        }
    }

    @Test fun pricingPostsOnlyFacilityIdAndReadsStructuredMinorUnits() = runBlocking {
        val expires = "2030-12-25T12:00:00Z"
        payload = """
            {"success":true,"facility_id":1,"rate_minor":2500,"currency":"INR","unit":"hour",
             "version":"v1","expires_at":"$expires","recommendation_id":"rec-1","rationale":"Demand"}
        """.trimIndent()
        val suggestion = GeminiService.requestPricingSuggestion("1", api)
        assertEquals("", assertProxyPost("listings/1/pricing-recommendation"))
        assertTrue(suggestion.success)
        assertEquals(25.0, requireNotNull(suggestion.recommendedRateInr), 0.0)
        assertEquals("Demand", suggestion.rationale)
    }

    @Test fun invalidNumericPayloadsNeverBecomeSuggestions() = runBlocking {
        for (amount in listOf("NaN", "Infinity", "\"unparseable\"", "-200", "0", "10.5", "1000001")) {
            payload = """
                {"success":true,"facility_id":1,"rate_minor":$amount,"currency":"INR","unit":"hour",
                 "version":"v1","expires_at":"2030-12-25T12:00:00Z","recommendation_id":"rec-1","rationale":"Demand"}
            """.trimIndent()
            assertTrue(runCatching { GeminiService.requestPricingSuggestion("1", api) }.isFailure)
        }
    }

    @Test fun missingSessionPreventsEitherRequestFromLeavingTheClient() = runBlocking {
        token = null
        assertTrue(runCatching { api.aiChat(AiChatRequest("low_latency", prompt)) }.exceptionOrNull() is StorageException)
        assertTrue(runCatching { api.getPricingRecommendation("1") }.exceptionOrNull() is StorageException)
        assertTrue(requests.isEmpty())
    }

    @Test fun missingProxyAndUnsupportedPlacesFailWithoutProviderFallback() = runBlocking {
        assertRejected { GeminiService.chat("low_latency", prompt, null) }
        assertRejected { GeminiService.requestPricingSuggestion("1", null) }
        assertRejected { GeminiService.chat("maps", prompt, api) }
        assertTrue(requests.isEmpty())
    }

    @Test fun httpRejectionsNeverExposeDiagnosticsOrTriggerFallbackRequests() = runBlocking {
        payload = """{"detail":"internal-diagnostic","reply":"internal-diagnostic","rate_minor":2500}"""
        for (code in listOf(401, 403, 404, 429, 500)) {
            status = code
            assertRejected { GeminiService.chat("low_latency", prompt, api) }
            assertProxyPost("ai/chat")
            assertRejected { GeminiService.requestPricingSuggestion("1", api) }
            assertProxyPost("listings/1/pricing-recommendation")
        }
    }

    @Test fun httpSuccessAloneCannotConfirmChatOrPricing() = runBlocking {
        payload = """{"success":false,"reply":"internal-diagnostic","rate_minor":2500,"detail":"internal-diagnostic"}"""
        assertRejected { GeminiService.chat("low_latency", prompt, api) }
        assertRejected { GeminiService.requestPricingSuggestion("1", api) }
        payload = """{"success":true,"reply":"  ","detail":"internal-diagnostic"}"""
        assertRejected { GeminiService.chat("low_latency", prompt, api) }
        assertRejected { GeminiService.requestPricingSuggestion("1", api) }
    }

    @Test fun offlineRequestsNeverBecomeRepliesOrPrices() = runBlocking {
        status = 0
        val chat = runCatching { GeminiService.chat("low_latency", prompt, api) }.exceptionOrNull()
        val price = runCatching { GeminiService.requestPricingSuggestion("1", api) }.exceptionOrNull()
        assertTrue(chat is IOException || chat is AiFailure)
        assertTrue(price is IOException || price is AiFailure)
        assertEquals(2, requests.size)
    }
}

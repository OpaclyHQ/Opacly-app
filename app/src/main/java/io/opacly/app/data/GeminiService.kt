package io.opacly.app.data

// [SPEC VERIFIED: /.app/app_overview.md & /.app/app_product_requirements.md - AI Copilot via Backend Proxy / Gemini]
import io.opacly.app.BuildConfig
import io.opacly.app.data.network.AiChatRequest
import io.opacly.app.data.network.CircuitBreaker
import io.opacly.app.data.network.NetworkTelemetry
import io.opacly.app.data.network.OpaclyPlatformApi
import io.opacly.app.data.network.TlsSecurityConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class AiChatResult(
    val success: Boolean,
    val message: String,
    val sources: List<String> = emptyList()
)

data class PricingSuggestion(
    val success: Boolean,
    val rationale: String,
    val recommendedRateInr: Double? = null,
    val error: String? = null
)

object GeminiService {
    private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    private val geminiBreaker = CircuitBreaker(failureThreshold = 4, openDurationMs = 30_000L)

    internal val client: OkHttpClient by lazy {
        TlsSecurityConfig.createSecureOkHttpClient(
            connectTimeoutSeconds = 60L,
            readTimeoutSeconds = 60L,
            writeTimeoutSeconds = 60L,
            callTimeoutSeconds = 75L
        )
    }

    fun isDirectKeyConfigured(): Boolean {
        if (!BuildConfig.DEBUG) return false
        val key = try {
            BuildConfig.GEMINI_API_KEY
        } catch (_: Throwable) {
            ""
        }
        return key.isNotBlank() && key != "MY_GEMINI_API_KEY"
    }

    /**
     * Routes Copilot queries through the authenticated OPACLY backend proxy first;
     * falls back to direct Gemini REST only in local/debug builds when a local key is explicitly configured.
     */
    suspend fun chat(
        mode: String,
        prompt: String,
        systemInstruction: String,
        platformApi: OpaclyPlatformApi? = null
    ): AiChatResult {
        if (platformApi != null) {
            if (!geminiBreaker.allowRequest()) {
                return AiChatResult(
                    success = false,
                    message = "Copilot is temporarily cooling down after repeated errors. Please try again shortly."
                )
            }

            try {
                val proxyResp = platformApi.aiChat(AiChatRequest(mode = mode, message = prompt))
                if (proxyResp.isSuccessful) {
                    val body = proxyResp.body()
                    val reply = body?.reply?.trim()
                    if (!reply.isNullOrBlank()) {
                        geminiBreaker.recordSuccess()
                        return AiChatResult(
                            success = true,
                            message = reply,
                            sources = body.sources + body.places
                        )
                    }
                    geminiBreaker.recordFailure()
                } else if (proxyResp.code() == 400 || proxyResp.code() == 422 || proxyResp.code() == 501) {
                    return AiChatResult(
                        success = false,
                        message = "Selected Copilot mode is currently unavailable on the server."
                    )
                } else if (proxyResp.code() == 429 || proxyResp.code() >= 500) {
                    geminiBreaker.recordFailure()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                geminiBreaker.recordFailure()
                // Fall through to direct fallback only if local key is explicitly configured
            }
        }

        if (!isDirectKeyConfigured()) {
            return AiChatResult(
                success = false,
                message = "Copilot service is unavailable. Connect to the OPACLY server to use AI assistance."
            )
        }

        val model = when (mode) {
            "high_thinking" -> "gemini-3.1-pro-preview"
            else -> "gemini-3.5-flash"
        }
        return callGeminiApi(
            model = model,
            prompt = prompt,
            systemInstruction = systemInstruction,
            enableSearchGrounding = mode == "search"
        )
    }

    suspend fun requestPricingSuggestion(
        listingId: String,
        listingName: String,
        address: String,
        currentRateInr: Double,
        availableSlots: Int,
        totalSlots: Int,
        platformApi: OpaclyPlatformApi? = null
    ): PricingSuggestion {
        if (platformApi != null) {
            if (!geminiBreaker.allowRequest()) {
                return PricingSuggestion(
                    success = false,
                    rationale = "",
                    error = "Copilot is temporarily cooling down after repeated errors. Please try again shortly."
                )
            }

            try {
                val resp = platformApi.getPricingRecommendation(listingId)
                if (resp.isSuccessful) {
                    val body = resp.body()
                    val rateMinor = body?.rate_minor
                    if (rateMinor != null && rateMinor > 0) {
                        val rateInr = rateMinor / 100.0
                        if (rateInr.isFinite() && rateInr > 0.0) {
                            geminiBreaker.recordSuccess()
                            return PricingSuggestion(
                                success = true,
                                rationale = body.rationale?.takeIf { it.isNotBlank() }
                                    ?: "Recommended rate based on current bay demand.",
                                recommendedRateInr = rateInr
                            )
                        }
                    }
                    geminiBreaker.recordFailure()
                    return PricingSuggestion(
                        success = false,
                        rationale = "",
                        error = body?.detail ?: "Invalid pricing recommendation returned."
                    )
                } else if (resp.code() == 429 || resp.code() >= 500) {
                    geminiBreaker.recordFailure()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                geminiBreaker.recordFailure()
                // Fall through if backend pricing proxy is unavailable
            }
        }

        val prompt = """
            For parking facility '$listingName' ($address), current rate is ₹$currentRateInr/hr with $availableSlots/$totalSlots slots available.
            Recommend a fair dynamic hourly rate in INR in at most 2 concise sentences, ending with:
            RECOMMENDED_RATE: <positive_number>
        """.trimIndent()
        val result = chat(
            mode = "high_thinking",
            prompt = prompt,
            systemInstruction = "You are OPACLY's pricing assistant. Provide fair, concise INR hourly rate recommendations.",
            platformApi = null
        )
        if (!result.success) {
            return PricingSuggestion(success = false, rationale = "", error = result.message)
        }

        val match = Regex("RECOMMENDED_RATE:\\s*([0-9]+(?:\\.[0-9]+)?)").find(result.message)
        val parsedRate = match?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        if (parsedRate == null || !parsedRate.isFinite() || parsedRate <= 0.0 || parsedRate > 10000.0) {
            return PricingSuggestion(
                success = false,
                rationale = "",
                error = "Unable to validate a safe recommended rate from the AI response."
            )
        }
        return PricingSuggestion(
            success = true,
            rationale = result.message,
            recommendedRateInr = parsedRate
        )
    }

    private suspend fun callGeminiApi(
        model: String,
        prompt: String,
        systemInstruction: String?,
        enableSearchGrounding: Boolean = false
    ): AiChatResult = withContext(Dispatchers.IO) {
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (!isDirectKeyConfigured()) {
            return@withContext AiChatResult(
                success = false,
                message = "Copilot service is not configured."
            )
        }

        if (!geminiBreaker.allowRequest()) {
            return@withContext AiChatResult(
                success = false,
                message = "Copilot is temporarily cooling down after repeated errors. Please try again shortly."
            )
        }

        try {
            val requestJson = JSONObject()
            val contentsArray = JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", prompt))
                    })
                })
            }
            requestJson.put("contents", contentsArray)

            if (!systemInstruction.isNullOrBlank()) {
                requestJson.put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", systemInstruction))
                    })
                })
            }

            if (enableSearchGrounding) {
                requestJson.put("tools", JSONArray().apply {
                    put(JSONObject().put("googleSearch", JSONObject()))
                })
            }

            requestJson.put("generationConfig", JSONObject().put("temperature", 0.7))

            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val request = Request.Builder()
                .url(url)
                .header("x-goog-api-key", apiKey)
                .post(requestJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.newCall(request).execute().use { response ->
                val bodyString = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    if (response.code == 429 || response.code >= 500) {
                        geminiBreaker.recordFailure()
                    }
                    NetworkTelemetry.logJson(
                        level = "WARN",
                        event = "gemini_request_rejected",
                        fields = mapOf("status" to response.code, "model" to model)
                    )
                    return@withContext AiChatResult(
                        success = false,
                        message = "Copilot request failed (HTTP ${response.code})."
                    )
                }
                geminiBreaker.recordSuccess()

                val responseJson = JSONObject(bodyString)
                val text = responseJson.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.takeIf { it.isNotBlank() }

                if (text != null) {
                    AiChatResult(success = true, message = text)
                } else {
                    AiChatResult(success = false, message = "No response generated from Copilot.")
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            geminiBreaker.recordFailure()
            NetworkTelemetry.logJson(
                level = "WARN",
                event = "gemini_request_unreachable",
                fields = mapOf("model" to model)
            )
            AiChatResult(success = false, message = "Unable to connect to Copilot right now.")
        }
    }

    suspend fun getLowLatencyResponse(prompt: String, systemInstruction: String): String =
        chat("low_latency", prompt, systemInstruction).message

    suspend fun getHighThinkingResponse(prompt: String, systemInstruction: String): String =
        chat("high_thinking", prompt, systemInstruction).message

    suspend fun getSearchGroundingResponse(prompt: String, systemInstruction: String, useMaps: Boolean): String =
        chat(if (useMaps) "maps" else "search", prompt, systemInstruction).message
}

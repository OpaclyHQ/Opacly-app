package io.opacly.app.data

// [SPEC VERIFIED: /.app/app_overview.md & /.app/app_product_requirements.md - AI Copilot via Gemini]
import android.util.Log
import io.opacly.app.BuildConfig
import io.opacly.app.data.network.TlsSecurityConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

object GeminiService {
    private const val TAG = "GeminiService"
    private val JSON_MEDIA_TYPE = "application/json".toMediaType()

    internal val client: OkHttpClient by lazy {
        TlsSecurityConfig.createSecureOkHttpClient(
            connectTimeoutSeconds = 60L,
            readTimeoutSeconds = 60L,
            writeTimeoutSeconds = 60L
        )
    }

    private suspend fun callGeminiApi(
        model: String,
        prompt: String,
        systemInstruction: String?,
        enableSearchGrounding: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey.isBlank() || apiKey == "MY_GEMINI_API_KEY") {
            Log.e(TAG, "Gemini API key is not set or is the placeholder.")
            return@withContext "Error: Gemini API key is not configured. Please add your API key in the Secrets panel."
        }

        try {
            // Build request payload using native JSON
            val requestJson = JSONObject()
            
            val contentsArray = JSONArray()
            val contentObj = JSONObject()
            val partsArray = JSONArray()
            val partObj = JSONObject()
            partObj.put("text", prompt)
            partsArray.put(partObj)
            contentObj.put("parts", partsArray)
            contentsArray.put(contentObj)
            requestJson.put("contents", contentsArray)

            if (!systemInstruction.isNullOrBlank()) {
                val sysObj = JSONObject()
                val sysParts = JSONArray()
                val sysPart = JSONObject()
                sysPart.put("text", systemInstruction)
                sysParts.put(sysPart)
                sysObj.put("parts", sysParts)
                requestJson.put("systemInstruction", sysObj)
            }

            if (enableSearchGrounding) {
                val toolsArray = JSONArray()
                val toolObj = JSONObject()
                toolObj.put("googleSearch", JSONObject())
                toolsArray.put(toolObj)
                requestJson.put("tools", toolsArray)
            }

            val configObj = JSONObject()
            configObj.put("temperature", 0.7)
            requestJson.put("generationConfig", configObj)

            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"

            val request = Request.Builder()
                .url(url)
                .post(requestJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            client.newCall(request).execute().use { response ->
                val bodyString = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    Log.e(TAG, "API call failed with code ${response.code}: $bodyString")
                    return@withContext "Error calling Gemini API: HTTP ${response.code}"
                }

                val responseJson = JSONObject(bodyString)
                val candidates = responseJson.optJSONArray("candidates")
                val firstCandidate = candidates?.optJSONObject(0)
                val contentElement = firstCandidate?.optJSONObject("content")
                val parts = contentElement?.optJSONArray("parts")
                val text = parts?.optJSONObject(0)?.optString("text")

                text ?: "No response generated from model."
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception during Gemini API call", e)
            "Error: Unable to connect to Gemini service (${e.localizedMessage})"
        }
    }

    suspend fun getLowLatencyResponse(prompt: String, systemInstruction: String): String {
        return callGeminiApi(
            model = "gemini-3.5-flash",
            prompt = prompt,
            systemInstruction = systemInstruction
        )
    }

    suspend fun getHighThinkingResponse(prompt: String, systemInstruction: String): String {
        return callGeminiApi(
            model = "gemini-3.1-pro-preview",
            prompt = prompt,
            systemInstruction = systemInstruction
        )
    }

    suspend fun getSearchGroundingResponse(prompt: String, systemInstruction: String, useMaps: Boolean): String {
        val searchPrompt = if (useMaps) {
            "$prompt (Include Google Maps locations/grounding info in India)"
        } else {
            prompt
        }
        return callGeminiApi(
            model = "gemini-3.5-flash",
            prompt = searchPrompt,
            systemInstruction = systemInstruction,
            enableSearchGrounding = true
        )
    }
}

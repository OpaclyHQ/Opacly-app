package com.example.data

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object GeminiService {

    private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    
    private val client = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Call Gemini for Low-Latency chat (uses gemini-3.1-flash-lite-preview)
     */
    suspend fun getLowLatencyResponse(prompt: String, systemInstruction: String? = null): String = withContext(Dispatchers.IO) {
        val model = "gemini-3.1-flash-lite-preview"
        callGeminiApi(model, prompt, systemInstruction, null, null)
    }

    /**
     * Call Gemini with High Thinking capability (uses gemini-3.1-pro-preview)
     * Sets thinkingLevel to HIGH.
     */
    suspend fun getHighThinkingResponse(prompt: String, systemInstruction: String? = null): String = withContext(Dispatchers.IO) {
        val model = "gemini-3.1-pro-preview"
        
        val generationConfig = JSONObject().apply {
            put("thinkingConfig", JSONObject().apply {
                put("thinkingLevel", "HIGH")
            })
            put("temperature", 1.0)
        }

        callGeminiApi(model, prompt, systemInstruction, generationConfig, null)
    }

    /**
     * Call Gemini with Search Grounding / Maps Grounding (uses gemini-3.5-flash with googleSearch/googleMaps tool)
     */
    suspend fun getSearchGroundingResponse(prompt: String, systemInstruction: String? = null, useMaps: Boolean = false): String = withContext(Dispatchers.IO) {
        val model = "gemini-3.5-flash"
        
        val toolType = if (useMaps) "googleMaps" else "googleSearch"
        val tools = JSONArray().apply {
            put(JSONObject().apply {
                put(toolType, JSONObject())
            })
        }

        callGeminiApi(model, prompt, systemInstruction, null, tools)
    }

    private fun callGeminiApi(
        model: String,
        prompt: String,
        systemInstructionText: String?,
        generationConfig: JSONObject?,
        tools: JSONArray?
    ): String {
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey == "MY_GEMINI_API_KEY" || apiKey.isBlank()) {
            return "Please configure your GEMINI_API_KEY in the Secrets panel or your local .env file."
        }

        val url = "$BASE_URL/$model:generateContent?key=$apiKey"

        try {
            val partText = JSONObject().put("text", prompt)
            val contentObject = JSONObject().put("parts", JSONArray().put(partText))
            val contentsArray = JSONArray().put(contentObject)

            val requestJson = JSONObject().apply {
                put("contents", contentsArray)
                
                if (systemInstructionText != null) {
                    val systemPart = JSONObject().put("text", systemInstructionText)
                    val systemContent = JSONObject().put("parts", JSONArray().put(systemPart))
                    put("systemInstruction", systemContent)
                }

                if (generationConfig != null) {
                    put("generationConfig", generationConfig)
                }

                if (tools != null) {
                    put("tools", tools)
                }
            }

            val requestBodyString = requestJson.toString()
            val body = requestBodyString.toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url(url)
                .post(body)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string() ?: "Unknown error"
                    return "Error: API call failed with code ${response.code}. Details: $errorBody"
                }

                val responseBody = response.body?.string() ?: return "Error: Received empty response"
                
                val jsonResponse = JSONObject(responseBody)
                val candidates = jsonResponse.optJSONArray("candidates")
                val firstCandidate = candidates?.optJSONObject(0)
                val content = firstCandidate?.optJSONObject("content")
                val parts = content?.optJSONArray("parts")
                val firstPart = parts?.optJSONObject(0)
                
                var text = firstPart?.optString("text", null)
                val thinkingText = firstPart?.optString("thought", null)
                
                if (thinkingText != null && text != null) {
                    text = "💡 **Thinking Process:**\n$thinkingText\n\n**Answer:**\n$text"
                }

                if (text == null && firstPart == null) {
                    text = "No content was returned. Grounding sources might be processing."
                }

                return text ?: "Received empty response content."
            }
        } catch (e: Exception) {
            return "Network Error: ${e.localizedMessage ?: "Failed to connect to Gemini API."}"
        }
    }
}

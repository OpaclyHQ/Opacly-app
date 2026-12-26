package io.opacly.app.data

import io.opacly.app.data.network.AiChatRequest
import io.opacly.app.data.network.ChangeFacility
import io.opacly.app.data.network.CircuitBreaker
import io.opacly.app.data.network.OpaclyPlatformApi
import io.opacly.app.data.network.PricingRecommendationResponse
import io.opacly.app.data.network.TlsSecurityConfig
import kotlinx.coroutines.CancellationException
import retrofit2.Response

internal class AiFailure(message: String) : Exception(message)

internal const val INVALID_PRICE = "Invalid or expired recommendation. Request a new rate."
private const val MAX_VALIDITY_MS = 15 * 60_000L
private val recommendationKey = Regex("[A-Za-z0-9_-]{1,128}")

// Only a typed proxy response can become a recommendation. Errors are never rates.
class PricingSuggestion private constructor(
    val recommendationId: String,
    val facilityId: String,
    val version: String,
    val expiresAt: Long,
    val recommendedRateInr: Double?,
    val rationale: String,
    val error: String?
) {
    val success get() = error == null

    internal fun change(row: FacilityRecord): ChangeFacility {
        val multiplier = requireNotNull(recommendedRateInr) / row.basePrice
        if (!multiplier.isFinite() || multiplier <= 1.0) throw FacilityFailure(INVALID_PRICE)
        return ChangeFacility(
            dynamic_multiplier = multiplier, recommendation_id = recommendationId
        )
    }

    internal fun validFor(row: FacilityRecord, now: Long): Boolean {
        val rate = recommendedRateInr ?: return false
        return success && facilityId == row.serverId.toString() && version == row.version &&
            expiresAt > now && expiresAt <= now + MAX_VALIDITY_MS &&
            rate in 1.0..10_000.0 && rate > row.basePrice && row.multiplier == 1.0
    }

    companion object {
        internal fun rejected(message: String) = PricingSuggestion("", "", "", 0, null, "", message)

        internal fun from(body: PricingRecommendationResponse, listingId: String): PricingSuggestion {
            val id = body.recommendation_id.orEmpty()
            val version = body.version.orEmpty()
            val rationale = body.rationale?.trim().orEmpty()
            val amount = body.rate_minor
            if (!body.success || !recommendationKey.matches(id) ||
                body.facility_id == null || body.facility_id <= 0 || body.facility_id.toString() != listingId ||
                version.isEmpty() || version.any { it !in '!'..'~' || it == '"' } ||
                body.currency != "INR" || body.unit != "hour" || amount == null || amount !in 100L..1_000_000L ||
                rationale.isBlank() || rationale.length > 2_000
            ) throw AiFailure(INVALID_PRICE)
            val expiry = try {
                instant(body.expires_at.orEmpty())
            } catch (_: Exception) {
                throw AiFailure(INVALID_PRICE)
            }
            // The payload carries the opaque value without HTTP's surrounding quotes.
            return PricingSuggestion(id, listingId, "\"$version\"", expiry, amount / 100.0, rationale, null)
        }
    }
}

object GeminiService {
    const val MAX_PROMPT_LENGTH = 2_000
    private val chatBreaker = CircuitBreaker(failureThreshold = 4, openDurationMs = 30_000L)
    private val pricingBreaker = CircuitBreaker(failureThreshold = 4, openDurationMs = 30_000L)

    internal fun resetBreakers() {
        chatBreaker.reset()
        pricingBreaker.reset()
    }

    // Keep the strict transport covered by TlsPqcSecurityTest. Only Retrofit sends requests.
    internal val client by lazy { TlsSecurityConfig.createSecureOkHttpClient() }

    private fun configured(api: OpaclyPlatformApi?) =
        api ?: throw AiFailure("AI service is unavailable. Try again later.")

    private fun <T> Response<T>.confirmed(breaker: CircuitBreaker): T {
        if (code() != 200) {
            if (code() == 429 || code() >= 500) breaker.recordFailure()
            val message = when (code()) {
                401 -> "Session rejected. Sign in again."
                403 -> "Your account cannot use this AI feature."
                404, 405, 501 -> "This AI feature is unavailable on the server."
                409, 412 -> "The facility changed. Refresh and request a new rate."
                429 -> "AI request limit reached. Try again later."
                else -> "AI request failed. Try again later."
            }
            throw AiFailure(message)
        }
        breaker.recordSuccess()
        return body() ?: throw AiFailure("Empty AI response. Try again.")
    }

    internal fun promptError(mode: String, prompt: String): String? = when {
        mode != "low_latency" && mode != "high_thinking" -> "This Copilot mode is unavailable."
        prompt.isBlank() || prompt.length > MAX_PROMPT_LENGTH ->
            "Enter a question of 1 to $MAX_PROMPT_LENGTH characters."
        else -> null
    }

    internal suspend fun chat(mode: String, prompt: String, platformApi: OpaclyPlatformApi?): String {
        promptError(mode, prompt)?.let { throw AiFailure(it) }
        val api = configured(platformApi)
        if (!chatBreaker.allowRequest()) throw AiFailure("AI service is cooling down. Try again shortly.")
        val response = try {
            api.aiChat(AiChatRequest(mode, prompt.trim())).confirmed(chatBreaker)
        } catch (c: CancellationException) {
            throw c
        } catch (e: AiFailure) {
            throw e
        } catch (e: Exception) {
            chatBreaker.recordFailure()
            throw e
        }
        return response.reply?.trim()?.takeIf { response.success && it.isNotBlank() }
            ?: throw AiFailure("Copilot did not return a verified reply. Try again.")
    }

    internal suspend fun requestPricingSuggestion(
        listingId: String,
        platformApi: OpaclyPlatformApi?
    ): PricingSuggestion {
        val api = configured(platformApi)
        if (!pricingBreaker.allowRequest()) throw AiFailure("AI service is cooling down. Try again shortly.")
        val body = try {
            api.getPricingRecommendation(listingId).confirmed(pricingBreaker)
        } catch (c: CancellationException) {
            throw c
        } catch (e: AiFailure) {
            throw e
        } catch (e: Exception) {
            pricingBreaker.recordFailure()
            throw e
        }
        return PricingSuggestion.from(body, listingId)
    }
}

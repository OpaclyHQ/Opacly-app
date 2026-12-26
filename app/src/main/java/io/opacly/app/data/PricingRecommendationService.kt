package io.opacly.app.data

import io.opacly.app.data.network.CircuitBreaker
import io.opacly.app.data.network.OpaclyPlatformApi
import kotlinx.coroutines.CancellationException

data class PricingSuggestion(
    val success: Boolean,
    val rationale: String,
    val recommendedRateInr: Double? = null,
    val error: String? = null
)

object PricingRecommendationService {
    private val pricingBreaker = CircuitBreaker(failureThreshold = 4, openDurationMs = 30_000L)

    suspend fun requestPricingSuggestion(
        listingId: String,
        platformApi: OpaclyPlatformApi? = null
    ): PricingSuggestion {
        if (platformApi == null) {
            return PricingSuggestion(
                success = false,
                rationale = "",
                error = "Pricing recommendation service is unavailable. Connect to the OPACLY server to fetch recommendations."
            )
        }

        if (!pricingBreaker.allowRequest()) {
            return PricingSuggestion(
                success = false,
                rationale = "",
                error = "Pricing recommendations are temporarily cooling down after repeated errors. Please try again shortly."
            )
        }

        return try {
            val resp = platformApi.getPricingRecommendation(listingId)
            if (resp.isSuccessful) {
                val body = resp.body()
                val rateMinor = body?.rate_minor
                if (rateMinor != null && rateMinor > 0) {
                    val rateInr = rateMinor / 100.0
                    if (rateInr.isFinite() && rateInr > 0.0) {
                        pricingBreaker.recordSuccess()
                        return PricingSuggestion(
                            success = true,
                            rationale = body.rationale?.takeIf { it.isNotBlank() }
                                ?: "Recommended rate based on current bay demand.",
                            recommendedRateInr = rateInr
                        )
                    }
                }
                pricingBreaker.recordFailure()
                PricingSuggestion(
                    success = false,
                    rationale = "",
                    error = body?.detail ?: "Invalid pricing recommendation returned."
                )
            } else {
                if (resp.code() == 429 || resp.code() >= 500) {
                    pricingBreaker.recordFailure()
                }
                PricingSuggestion(
                    success = false,
                    rationale = "",
                    error = "Pricing recommendation is unavailable right now (HTTP ${resp.code()})."
                )
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            pricingBreaker.recordFailure()
            PricingSuggestion(
                success = false,
                rationale = "",
                error = "Unable to connect to pricing recommendations right now."
            )
        }
    }
}

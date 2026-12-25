package io.opacly.app

import io.opacly.app.data.AiFailure
import io.opacly.app.data.FacilityRecord
import io.opacly.app.data.PricingSuggestion
import io.opacly.app.data.network.PricingRecommendationResponse
import io.opacly.app.data.utcTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal const val AI_NOW = 1_800_000_000_000L

private val validPrice = PricingRecommendationResponse(
    success = true, recommendation_id = "rec-1", facility_id = 1, version = "v1",
    rate_minor = 2500, currency = "INR", unit = "hour", rationale = "Demand",
    expires_at = utcTime(AI_NOW + 300_000)
)

internal fun fixturePrice(
    minor: Long = 2500,
    id: String = "rec-1",
    version: String = "v1",
    expires: Long = AI_NOW + 300_000
) = PricingSuggestion.from(
    validPrice.copy(rate_minor = minor, recommendation_id = id, version = version, expires_at = utcTime(expires)),
    "1"
)

class PricingApprovalTest {
    private val row = FacilityRecord(
        "owner@example.test", "OWNER", 1, "Station", 28.6, 77.2, 20.0,
        1.0, 4, 3, true, version = "\"v1\"", ownerId = 10
    )

    @Test fun rejectsMissingOrMalformedIdentityRatesCurrencyUnitsAndExpiry() {
        val invalid = listOf(
            validPrice.copy(success = false),
            validPrice.copy(recommendation_id = null),
            validPrice.copy(recommendation_id = "bad\nheader"),
            validPrice.copy(facility_id = 2),
            validPrice.copy(facility_id = null),
            validPrice.copy(rate_minor = null),
            validPrice.copy(rate_minor = -1),
            validPrice.copy(rate_minor = 0),
            validPrice.copy(rate_minor = 99),
            validPrice.copy(rate_minor = 1_000_001),
            validPrice.copy(rate_minor = Long.MAX_VALUE),
            validPrice.copy(unit = "day"),
            validPrice.copy(unit = null),
            validPrice.copy(currency = "USD"),
            validPrice.copy(currency = null),
            validPrice.copy(rationale = "  "),
            validPrice.copy(expires_at = null),
            validPrice.copy(expires_at = "not a date"),
            validPrice.copy(expires_at = "2030-02-31T12:00:00Z"),
            validPrice.copy(version = null),
            validPrice.copy(version = "W/\"v1\"")
        )
        invalid.forEach { payload ->
            assertTrue(runCatching { PricingSuggestion.from(payload, "1") }.exceptionOrNull() is AiFailure)
        }
    }

    @Test fun acceptsOnlyBoundedHourlyRatesAboveTheCurrentBase() {
        assertTrue(fixturePrice(minor = 100).validFor(row.copy(basePrice = 0.5), AI_NOW))
        assertTrue(fixturePrice(minor = 1_000_000).validFor(row, AI_NOW))
        assertFalse(fixturePrice(minor = 2000).validFor(row, AI_NOW))
        assertFalse(fixturePrice().validFor(row.copy(multiplier = 2.0), AI_NOW))
        assertFalse(fixturePrice().validFor(row.copy(basePrice = Double.NaN), AI_NOW))
    }

    @Test fun validatesTargetAndStrongVersionAndRejectsBothExpiredAndUnboundedPrices() {
        val suggestion = fixturePrice()
        assertTrue(suggestion.validFor(row, AI_NOW))
        assertFalse(suggestion.validFor(row.copy(serverId = 2), AI_NOW))
        assertFalse(suggestion.validFor(row.copy(version = null), AI_NOW))
        assertFalse(suggestion.validFor(row.copy(version = "\"v2\""), AI_NOW))
        assertFalse(suggestion.validFor(row, AI_NOW + 300_000))
        assertFalse(fixturePrice(expires = AI_NOW - 1).validFor(row, AI_NOW))
        assertFalse(fixturePrice(expires = AI_NOW + 900_001).validFor(row, AI_NOW))
    }
}

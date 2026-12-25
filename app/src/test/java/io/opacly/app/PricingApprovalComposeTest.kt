package io.opacly.app

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.PricingSuggestion
import io.opacly.app.data.network.PricingRecommendationResponse
import io.opacly.app.data.utcTime
import io.opacly.app.ui.owner.PricingApprovalDialog
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w420dp-h900dp")
class PricingApprovalComposeTest {
    @get:Rule val compose = createComposeRule()
    private val listing = ParkingListing("1", "Station", "Market Road", 28.6, 77.2, 20.0, 12, 3)
    private var now = 1_800_000_000_000L
    private val changed = mutableStateOf(false)
    private val busy = mutableStateOf(false)
    private val approvals = mutableListOf<Pair<String, String>>()
    private val dismissals = mutableListOf<Pair<String, String>>()
    private val applyRate get() = compose.onNodeWithText("Apply Rate")

    private fun show() {
        val recommendation = PricingSuggestion.from(
            PricingRecommendationResponse(
                success = true, recommendation_id = "rec-1", facility_id = 1,
                rate_minor = 2500, currency = "INR", unit = "hour",
                version = "v1", expires_at = utcTime(now + 5_000), rationale = "Demand"
            ),
            listing.id
        )
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                PricingApprovalDialog(
                    listing, recommendation, changed.value, busy.value,
                    onApprove = { id, key -> approvals.add(id to key) },
                    onDismiss = { id, key -> dismissals.add(id to key) },
                    nowMillis = { now }
                )
            }
        }
    }

    @Test fun approvalRequiresExplicitConsentAndSubmitsOnlyTheReviewedIdentityOnce() {
        show()
        compose.onNodeWithText("Station").assertIsDisplayed()
        compose.onNodeWithText("₹20.00/hr → ₹25.00/hr").assertIsDisplayed()
        compose.onNodeWithText("Demand").assertIsDisplayed()
        assertTrue(approvals.isEmpty())
        applyRate.assertIsEnabled().performClick()
        applyRate.assertIsNotEnabled()
        assertEquals(listOf("1" to "rec-1"), approvals)
        assertTrue(dismissals.isEmpty())
    }

    @Test fun dismissalDoesNotApplyARate() {
        show()
        compose.onNodeWithText("Dismiss").performClick()
        applyRate.assertIsNotEnabled()
        assertTrue(approvals.isEmpty())
        assertEquals(listOf("1" to "rec-1"), dismissals)
    }

    @Test fun pendingRefreshAndChangedFacilityBlockApproval() {
        show()
        compose.runOnIdle { busy.value = true }
        applyRate.assertIsNotEnabled()
        compose.runOnIdle {
            busy.value = false
            changed.value = true
        }
        compose.onNodeWithText("This facility changed.", substring = true).assertIsDisplayed()
        applyRate.assertIsNotEnabled()
        assertTrue(approvals.isEmpty())
    }

    @Test fun recommendationExpiresWhileDialogStaysOpen() {
        show()
        applyRate.assertIsEnabled()
        compose.mainClock.advanceTimeBy(6_000)
        applyRate.assertIsNotEnabled()
        compose.onNodeWithText("This recommendation expired.", substring = true).assertIsDisplayed()
        assertTrue(approvals.isEmpty())
    }

    @Test fun pressingApplyAfterClockAdvanceRechecksTheDeadlineImmediately() {
        show()
        applyRate.assertIsEnabled()
        compose.runOnIdle { now += 5_000 }
        applyRate.performClick()
        applyRate.assertIsNotEnabled()
        assertTrue(approvals.isEmpty())
    }
}

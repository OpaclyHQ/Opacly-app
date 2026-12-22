package io.opacly.app

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.opacly.app.data.NotificationItem
import io.opacly.app.ui.AnnouncementBanner
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.driver.BiometricLockSetting
import io.opacly.app.ui.driver.ReservationPaymentControls
import io.opacly.app.ui.driver.ReserveSlotButton
import io.opacly.app.ui.owner.PricingAction
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FeaturePolicyComposeTest {
    @get:Rule val compose = createComposeRule()
    private val allowed = FeaturePolicy(maintenance = false, escrow = true, pricing = true, biometricEnrollment = true)
    private val policy = mutableStateOf(allowed)
    private val confirm get() = compose.onNodeWithTag("confirm_booking_button")

    private fun bookingControls(onConfirm: (Boolean) -> Unit) {
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                Column {
                    ReserveSlotButton(policy.value) {}
                    ReservationPaymentControls(
                        policy.value, pending = false, hasVehicle = true,
                        walletBalance = 100.0, totalAmount = 20.0, onConfirm = onConfirm
                    )
                }
            }
        }
    }

    @Test
    fun announcementsRequireAnEnabledFlagAndDoNotExposePrivateMessageBodies() {
        val item = NotificationItem(title = "Reservation confirmed", message = "Private details", accountId = "driver")
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) { AnnouncementBanner(policy.value, item) }
        }
        compose.onNodeWithTag("announcement_banner").assertDoesNotExist()
        compose.runOnIdle { policy.value = allowed.copy(announcements = true) }
        compose.onNodeWithText(item.title).assertExists()
        compose.onNodeWithText(item.message).assertDoesNotExist()
        compose.runOnIdle { policy.value = allowed }
        compose.onNodeWithTag("announcement_banner").assertDoesNotExist()
    }

    @Test
    fun maintenanceBlocksBothNewReservationsAndAnOpenConfirmation() {
        bookingControls {}
        val reserve = compose.onNodeWithTag("reserve_slot_button")
        reserve.assertIsEnabled()
        confirm.assertIsEnabled()
        compose.runOnIdle { policy.value = allowed.copy(maintenance = true) }
        reserve.assertIsNotEnabled()
        confirm.assertIsNotEnabled()
    }

    @Test
    fun disablingEscrowMidBookingRequiresConsentBeforeDirectPayment() {
        val payments = mutableListOf<Boolean>()
        bookingControls { payments.add(it) }
        compose.onNodeWithTag("escrow_option").assertIsOn()
        confirm.performClick()
        compose.runOnIdle { policy.value = allowed.copy(escrow = false) }
        compose.onNodeWithTag("escrow_option").assertDoesNotExist()
        confirm.assertIsNotEnabled()
        compose.onNodeWithTag("direct_payment_consent").assertIsOff().performClick()
        confirm.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(true, false), payments) }
    }

    @Test
    fun disablingPricingHidesOptimizationButKeepsTheExistingRateReset() {
        val active = mutableStateOf(false)
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                PricingAction(policy.value, active.value, onDisable = { active.value = false }, onOptimize = {})
            }
        }
        val optimize = compose.onNodeWithText("Optimize Rate", ignoreCase = true)
        optimize.assertExists()
        compose.runOnIdle { policy.value = allowed.copy(pricing = false) }
        optimize.assertDoesNotExist()
        compose.runOnIdle { active.value = true }
        compose.onNodeWithText("Disable AI Rate", ignoreCase = true).performClick()
        optimize.assertDoesNotExist()
        compose.runOnIdle { assertEquals(false, active.value) }
    }

    @Test
    fun enrollmentRolloutNeverTurnsOffAnExistingLockOrBlocksVerifiedDisable() {
        val locked = mutableStateOf(false)
        val requests = mutableListOf<Boolean>()
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                BiometricLockSetting(policy.value, locked.value, busy = false) { requests.add(it) }
            }
        }
        val toggle = compose.onNodeWithTag("biometric_lock_switch")
        toggle.assertIsEnabled().performClick()
        compose.runOnIdle { policy.value = allowed.copy(biometricEnrollment = false) }
        toggle.assertIsNotEnabled().assertIsOff()
        compose.runOnIdle { locked.value = true }
        toggle.assertIsOn().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf(true, false), requests) }
    }
}

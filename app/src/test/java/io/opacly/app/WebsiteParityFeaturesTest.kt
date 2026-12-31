package io.opacly.app

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.SemanticsProperties
import io.opacly.app.data.Booking
import io.opacly.app.ui.auth.DemoDriverPortalScreen
import io.opacly.app.ui.auth.DemoDriverSandbox
import io.opacly.app.ui.auth.WatcherMood
import io.opacly.app.ui.auth.WelcomeContent
import io.opacly.app.ui.auth.resolveWatcherErrorQuote
import io.opacly.app.ui.auth.resolveWatcherQuote
import io.opacly.app.ui.components.ParkingReceiptDialog
import io.opacly.app.ui.components.formatParkingReceiptText
import io.opacly.app.ui.components.sanitizeReceiptFilename
import io.opacly.app.ui.driver.formatDisplayCoordinates
import io.opacly.app.ui.driver.googleMapsDirectionsUrl
import io.opacly.app.ui.driver.hasValidCoordinates
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WebsiteParityFeaturesTest {
    @get:Rule val compose = createComposeRule()

    private fun sampleBooking(
        vehicleNo: String = "DL01AB1234",
        serverId: Long? = 42L,
        entryOtp: String = "482913"
    ) = Booking(
        id = 7L,
        parkingId = "10",
        parkingName = "Metro Bay",
        vehicleNo = vehicleNo,
        fromTime = "10:00",
        toTime = "12:00",
        amount = 120.0,
        status = "ACTIVE",
        isEscrow = true,
        dateStr = "2026-12-28",
        entryOtp = entryOtp,
        accountId = "driver@example.test",
        serverId = serverId,
        paymentStatus = "paid"
    )

    @Test
    fun coordinateValidationRejectsZeroNaNAndOutOfRange() {
        assertFalse(hasValidCoordinates(0.0, 0.0))
        assertFalse(hasValidCoordinates(Double.NaN, 77.2))
        assertFalse(hasValidCoordinates(28.6, Double.POSITIVE_INFINITY))
        assertFalse(hasValidCoordinates(95.0, 77.2))
        assertFalse(hasValidCoordinates(28.6, 190.0))
        assertTrue(hasValidCoordinates(28.6139, 77.2090))

        assertNull(googleMapsDirectionsUrl(0.0, 0.0))
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=28.613900,77.209000",
            googleMapsDirectionsUrl(28.6139, 77.2090)
        )
        assertEquals("28.6139° N, 77.2090° E", formatDisplayCoordinates(28.6139, 77.2090))
        assertEquals("33.8688° S, 151.2093° E", formatDisplayCoordinates(-33.8688, 151.2093))
    }

    @Test
    fun receiptTextFormatsRealBookingFieldsAndEmptyVehicleFallback() {
        val text = formatParkingReceiptText(
            booking = sampleBooking(vehicleNo = ""),
            listingName = "Metro Bay",
            listingAddress = "Connaught Place",
            escrowLabel = "ESCROW LOCKED"
        )
        assertTrue(text.contains("Facility: Metro Bay"))
        assertTrue(text.contains("Address: Connaught Place"))
        assertTrue(text.contains("Reference: Booking #42"))
        assertTrue(text.contains("Vehicle: No vehicle added"))
        assertTrue(text.contains("Entry OTP: 482913"))
        assertTrue(text.contains("Escrow: ESCROW LOCKED"))
        assertTrue(text.contains("Total: ₹120.00"))
    }

    @Test
    fun receiptDialogRendersBookingSummaryAndActions() {
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                ParkingReceiptDialog(
                    booking = sampleBooking(),
                    listingName = "Metro Bay",
                    listingAddress = "Connaught Place",
                    escrowLabel = "ESCROW LOCKED",
                    onDismiss = {}
                )
            }
        }

        compose.onNodeWithTag("parking_receipt_dialog").assertIsDisplayed()
        compose.onNodeWithText("OPACLY RECEIPT").assertIsDisplayed()
        compose.onNodeWithText("Metro Bay").assertIsDisplayed()
        compose.onNodeWithText("#42").assertIsDisplayed()
        compose.onNodeWithText("482913").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("₹120.00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("receipt_save_png_button").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("receipt_save_pdf_button").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("receipt_copy_ref_button").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("receipt_share_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun receiptFilenameSanitizerStripsUnsafeCharacters() {
        assertEquals("pass-42-ok_1", sanitizeReceiptFilename("pass/42 ok_1!"))
        assertEquals("fallback", sanitizeReceiptFilename("///", "fallback"))
    }

    @Test
    fun loginWatcherQuotesCoverModesAndErrors() {
        assertEquals("Hi, welcome again!", resolveWatcherQuote(WatcherMood.IDLE, isRegisterMode = false))
        assertEquals("Hi, are you new here? Welcome aboard!", resolveWatcherQuote(WatcherMood.IDLE, isRegisterMode = true))
        assertEquals("Eyes shut! Your secret is safe.", resolveWatcherQuote(WatcherMood.PASSWORD, isRegisterMode = false))
        assertEquals("Peeking just to catch any typos...", resolveWatcherQuote(WatcherMood.PEEK, isRegisterMode = false))
        assertEquals("Hmm, check your email address.", resolveWatcherErrorQuote("Invalid email address"))
        assertEquals("Oh... wrong password. Try again.", resolveWatcherErrorQuote("Sign-in was rejected."))
        assertEquals("Make it a little stronger for safety.", resolveWatcherErrorQuote("Password is too weak"))
    }

    @Test
    fun welcomeScreenShowsLoginWatcherAndPasswordVisibilityToggle() {
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                WelcomeContent(
                    isDarkMode = false,
                    onToggleTheme = {},
                    quickFillEnabled = false,
                    onRegister = { _, _ -> },
                    onLogin = { _, _, _ -> }
                )
            }
        }

        compose.onNodeWithTag("login_watcher").performScrollTo().assertIsDisplayed()
        val passwordNode = compose.onNodeWithTag("password_input")
        assertTrue(passwordNode.fetchSemanticsNode().config.contains(SemanticsProperties.Password))
        compose.onNodeWithTag("password_visibility_toggle").performScrollTo().performClick()
        assertFalse(passwordNode.fetchSemanticsNode().config.contains(SemanticsProperties.Password))
        compose.onNodeWithTag("password_visibility_toggle").performClick()
        assertTrue(passwordNode.fetchSemanticsNode().config.contains(SemanticsProperties.Password))
    }

    @Test
    fun demoDriverSandboxStartsWithSixteenSpacesAndSupportsPreviewBooking() {
        val initial = DemoDriverSandbox.initialState()
        assertEquals(16, initial.spots.size)
        assertEquals(2500.0, initial.walletBalance, 0.001)
        assertTrue(initial.bookings.any { it.entryOtp.length == 6 && it.entryOtp.all(Char::isDigit) })

        val booked = DemoDriverSandbox.reserve(initial, "demo-spot-01", 2, "dl 01 xy 9999").getOrThrow()
        assertEquals(2420.0, booked.walletBalance, 0.001)
        assertEquals(17, booked.spots.first { it.id == "demo-spot-01" }.availableSlots)
        assertEquals("DL 01 XY 9999", booked.bookings.first().vehicleNo)
        assertTrue(booked.bookings.first().entryOtp.length == 6)

        assertTrue(DemoDriverSandbox.reserve(booked, "demo-spot-16", 1, "").isFailure)
        assertTrue(DemoDriverSandbox.reserve(booked, "demo-spot-06", 72, "").isFailure)

        val topped = DemoDriverSandbox.topUpWallet(booked, 500.0).getOrThrow()
        assertEquals(2920.0, topped.walletBalance, 0.001)
    }

    @Test
    fun welcomeScreenShowsDemoButtonAndInvokesCallback() {
        var enteredDemo = false
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                WelcomeContent(
                    isDarkMode = false,
                    onToggleTheme = {},
                    quickFillEnabled = false,
                    onRegister = { _, _ -> },
                    onLogin = { _, _, _ -> },
                    onTryDemo = { enteredDemo = true }
                )
            }
        }

        compose.onNodeWithTag("try_demo_driver_button").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(enteredDemo)
    }

    @Test
    fun demoDriverPortalRendersBannerAndExitsCleanly() {
        var exited = false
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                DemoDriverPortalScreen(onExit = { exited = true })
            }
        }

        compose.onNodeWithTag("demo_mode_banner").assertIsDisplayed()
        compose.onNodeWithTag("exit_demo_button").performClick()
        assertTrue(exited)
    }
}

package io.opacly.app

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import io.opacly.app.data.Booking
import io.opacly.app.data.ParkingListing
import io.opacly.app.ui.FacilityState
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.auth.WelcomeContent
import io.opacly.app.ui.components.ParkingReceiptDialog
import io.opacly.app.ui.driver.ExploreContent
import io.opacly.app.ui.theme.OpaclyAppTheme
import io.opacly.app.ui.theme.OpaclyTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Generates real Compose-rendered phone screenshots (1080x2400) for F-Droid Fastlane metadata.
 * Guarded by `-Dopacly.captureScreenshots=true` so normal unit test runs skip recording quickly.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
class FastlaneScreenshotsTest {
    @get:Rule val compose = createComposeRule()

    private val outDir = "../fastlane/metadata/android/en-US/images/phoneScreenshots"

    private fun shouldRecord(): Boolean =
        System.getProperty("opacly.captureScreenshots") == "true"

    @Test
    fun captureWelcomeLight() {
        if (!shouldRecord()) return
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                Surface(modifier = Modifier.fillMaxSize(), color = OpaclyTheme.colors.canvasEditorial) {
                    WelcomeContent(
                        isDarkMode = false,
                        onToggleTheme = {},
                        quickFillEnabled = false,
                        onRegister = { _, _ -> },
                        onLogin = { _, _, done -> done(null) }
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("$outDir/1.png")
    }

    @Test
    fun captureWelcomeDark() {
        if (!shouldRecord()) return
        compose.setContent {
            OpaclyAppTheme(darkTheme = true) {
                Surface(modifier = Modifier.fillMaxSize(), color = OpaclyTheme.colors.canvasEditorial) {
                    WelcomeContent(
                        isDarkMode = true,
                        onToggleTheme = {},
                        quickFillEnabled = false,
                        onRegister = { _, _ -> },
                        onLogin = { _, _, done -> done(null) }
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("$outDir/2.png")
    }

    @Test
    fun captureExploreWithDetails() {
        if (!shouldRecord()) return
        val listings = listOf(
            ParkingListing("101", "Central Plaza Parking", "MG Road, Sector 14", 28.6139, 77.2090, 60.0, 24, 9),
            ParkingListing("102", "City Mall Level 2", "Ring Road West", 28.6212, 77.2165, 90.0, 40, 14, isAiPricingEnabled = true),
            ParkingListing("103", "Metro Station Bay", "Station Approach", 28.6095, 77.2014, 35.0, 18, 6)
        )
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                Surface(modifier = Modifier.fillMaxSize(), color = OpaclyTheme.colors.canvasEditorial) {
                    ExploreContent(
                        listings = listings,
                        facilities = FacilityState(confirmed = true, available = setOf("101", "102", "103")),
                        policy = FeaturePolicy(maintenance = false),
                        searchQuery = "",
                        geocodeResults = emptyList(),
                        geocodeFailed = false,
                        configured = false,
                        onQuery = {},
                        onRefresh = {},
                        onBookListing = {}
                    )
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("facility_101").performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("$outDir/3.png")
    }

    @Test
    fun captureFacilityDetailsAndReceipt() {
        if (!shouldRecord()) return
        val sampleBooking = Booking(
            id = 12L,
            parkingId = "101",
            parkingName = "Central Plaza Parking",
            vehicleNo = "DL01AB1234",
            fromTime = "10:00",
            toTime = "12:00",
            amount = 120.0,
            status = "ACTIVE",
            isEscrow = true,
            dateStr = "2026-12-29",
            accountId = "driver@example.test",
            serverId = 4082L,
            paymentStatus = "paid"
        )
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(OpaclyTheme.colors.canvasEditorial),
                    contentAlignment = Alignment.Center
                ) {
                    ParkingReceiptDialog(
                        booking = sampleBooking,
                        listingName = "Central Plaza Parking",
                        listingAddress = "MG Road, Sector 14",
                        escrowLabel = "ESCROW LOCKED",
                        onDismiss = {}
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(600L)
        compose.waitForIdle()
        compose.onNode(isDialog()).captureRoboImage("$outDir/4.png")
    }
}

package io.opacly.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import io.opacly.app.ui.components.LiquidGlassLook
import io.opacly.app.ui.components.LiquidGlassSettings
import io.opacly.app.ui.components.LiquidGlassWelcomeOverlay
import io.opacly.app.ui.components.computeGlassFrame
import io.opacly.app.ui.components.computeSdfFromAlpha
import io.opacly.app.ui.components.glassSpring
import io.opacly.app.ui.theme.BrandChartreuseDark
import io.opacly.app.ui.theme.BrandPurpleLight
import io.opacly.app.ui.theme.EditorialCanvasDark
import io.opacly.app.ui.theme.EditorialCanvasLight
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LiquidGlassLogoRevealTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun sdfIsNegativeInsidePositiveOutsideAndFinite() {
        val size = 16
        val alpha = FloatArray(size * size)
        for (y in 4..11) {
            for (x in 4..11) {
                alpha[y * size + x] = 1f
            }
        }
        alpha[4 * size + 4] = 0.5f

        val sdf = computeSdfFromAlpha(alpha, size)
        assertEquals(size * size, sdf.size)
        assertTrue(sdf.all { it.isFinite() })
        assertTrue("Center should be inside (< 0)", sdf[8 * size + 8] < 0f)
        assertTrue("Corner should be outside (> 0)", sdf[0] > 0f)
        assertEquals(sdf[0], sdf[size - 1], 1e-5f)
        assertEquals(sdf[0], sdf[(size - 1) * size], 1e-5f)
    }

    @Test
    fun criticallyDampedSpringNeverOvershoots() {
        assertEquals(0f, glassSpring(-0.5f, 0.42f, 1f), 1e-6f)
        assertEquals(0f, glassSpring(0f, 0.42f, 1f), 1e-6f)
        val mid = glassSpring(0.2f, 0.42f, 1f)
        val late = glassSpring(2.0f, 0.42f, 1f)
        assertTrue("Mid response should rise above 0", mid > 0f)
        assertTrue("Critically damped spring should not overshoot 1", mid <= 1f && late <= 1f)
        assertTrue("Late response should settle near 1", late > 0.99f)
    }

    @Test
    fun timelineStartsAsZoomedDropletAndReleasesToBareLogo() {
        val settings = LiquidGlassSettings.forLook(LiquidGlassLook.LIGHT)
        val start = computeGlassFrame(0f, settings)
        val mid = computeGlassFrame(1.4f, settings)
        val end = computeGlassFrame(settings.endTime, settings)

        assertTrue("Starts near startSize", start.uPlateScale < 0.3f)
        assertTrue("Starts as a round droplet (shapeN ~ 2)", start.uShapeN < 2.2f)
        assertTrue("Starts zoomed in", start.uLogoHalf > settings.logoScale * 1.5f)
        assertEquals(0f, start.uBare, 1e-4f)

        assertTrue("Mid frame spreads to squircle", mid.uShapeN > 4.0f)
        assertTrue("Mid frame keeps optics active", mid.uOptics > 0.9f)

        assertTrue("End frame releases glass plate", end.uPlateAlpha < 0.05f)
        assertTrue("End frame disables refraction optics", end.uOptics < 0.05f)
        assertEquals(1f, end.uBare, 1e-3f)
    }

    @Test
    fun themePresetsMatchOpaclyEditorialPalette() {
        val light = LiquidGlassSettings.forLook(LiquidGlassLook.LIGHT)
        val dark = LiquidGlassSettings.forLook(LiquidGlassLook.DARK)
        assertEquals(EditorialCanvasLight, light.background)
        assertEquals(BrandPurpleLight, light.logoColor)
        assertEquals(EditorialCanvasDark, dark.background)
        assertEquals(BrandChartreuseDark, dark.logoColor)
    }

    @Test
    fun welcomeOverlayRendersFallbackAndRespectsReadinessOnTap() {
        var dismissed = false
        var ready by mutableStateOf(false)
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                LiquidGlassWelcomeOverlay(
                    isAppReady = ready,
                    visible = !dismissed,
                    onDismissed = { dismissed = true }
                )
            }
        }

        compose.onNodeWithTag("liquid_glass_welcome_overlay").assertIsDisplayed()
        compose.onNodeWithTag("liquid_glass_welcome_overlay").performClick()
        assertFalse("Should not dismiss before session/app readiness", dismissed)

        compose.runOnUiThread { ready = true }
        compose.waitForIdle()
        compose.onNodeWithTag("liquid_glass_welcome_overlay").performClick()
        assertTrue("Should dismiss on tap once app is ready", dismissed)
    }
}

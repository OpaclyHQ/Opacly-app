package io.opacly.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

@Immutable
data class OpaclyExtendedColors(
    val isDark: Boolean,
    val canvasEditorial: Color,
    val surfaceDefault: Color,
    val surfaceElevated: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val borderDefault: Color,
    val interactiveDefault: Color,
    val interactiveHover: Color,
    val brandPurple: Color,
    val brandPurpleText: Color,
    val brandPurpleLight: Color,
    val brandChartreuse: Color,
    val brandChartreuseFg: Color,
    val brandTeal: Color,
    val glassBase: Color,
    val glassHeavy: Color,
    val glassEdge: Color,
    val sysSuccess: Color,
    val sysWarning: Color,
    val sysError: Color,
    val sysInfo: Color
)

private val LightExtendedColors = OpaclyExtendedColors(
    isDark = false,
    canvasEditorial = EditorialCanvasLight,
    surfaceDefault = SurfaceWhite,
    surfaceElevated = Slate50,
    textPrimary = Slate900,
    textSecondary = Slate500,
    borderDefault = Slate200,
    interactiveDefault = Teal600,
    interactiveHover = Teal700,
    brandPurple = BrandPurpleLight,
    brandPurpleText = BrandPurpleLight,
    brandPurpleLight = BrandPurpleTintLight,
    brandChartreuse = BrandChartreuseLight,
    brandChartreuseFg = BrandChartreuseFgLight,
    brandTeal = BrandTeal,
    glassBase = GlassBaseLight,
    glassHeavy = GlassHeavyLight,
    glassEdge = GlassEdgeLight,
    sysSuccess = StatusSuccessLight,
    sysWarning = StatusWarningLight,
    sysError = StatusErrorLight,
    sysInfo = StatusInfoLight
)

private val DarkExtendedColors = OpaclyExtendedColors(
    isDark = true,
    canvasEditorial = EditorialCanvasDark,
    surfaceDefault = DeepGraphite,
    surfaceElevated = ElevatedNavy,
    textPrimary = Slate50,
    textSecondary = Slate400,
    borderDefault = Slate800,
    interactiveDefault = Emerald500,
    interactiveHover = Emerald600,
    brandPurple = BrandPurpleDark,
    brandPurpleText = BrandPurpleAccentTextDark,
    brandPurpleLight = BrandPurpleTintDark,
    brandChartreuse = BrandChartreuseDark,
    brandChartreuseFg = BrandChartreuseFgDark,
    brandTeal = Teal500,
    glassBase = GlassBaseDark,
    glassHeavy = GlassHeavyDark,
    glassEdge = GlassEdgeDark,
    sysSuccess = StatusSuccessDark,
    sysWarning = StatusWarningDark,
    sysError = StatusErrorDark,
    sysInfo = StatusInfoDark
)

val LocalOpaclyColors = staticCompositionLocalOf { LightExtendedColors }

object OpaclyTheme {
    val colors: OpaclyExtendedColors
        @Composable
        get() = LocalOpaclyColors.current
}

private val DarkColorScheme = darkColorScheme(
    primary = Emerald500,
    onPrimary = DeepGraphite,
    primaryContainer = BrandPurpleDark,
    onPrimaryContainer = Slate50,
    secondary = Teal500,
    onSecondary = DeepGraphite,
    tertiary = BrandChartreuseDark,
    onTertiary = BrandChartreuseFgDark,
    background = DeepGraphite,
    onBackground = Slate50,
    surface = ElevatedNavy,
    onSurface = Slate50,
    surfaceVariant = Slate800,
    onSurfaceVariant = Slate400,
    outline = Slate800,
    error = StatusErrorDark,
    onError = DeepGraphite
)

private val LightColorScheme = lightColorScheme(
    primary = Teal700,
    onPrimary = SurfaceWhite,
    primaryContainer = BrandPurpleLight,
    onPrimaryContainer = BrandChartreuseLight,
    secondary = Teal600,
    onSecondary = SurfaceWhite,
    tertiary = BrandTeal,
    onTertiary = SurfaceWhite,
    background = EditorialCanvasLight,
    onBackground = Slate900,
    surface = SurfaceWhite,
    onSurface = Slate900,
    surfaceVariant = Slate50,
    onSurfaceVariant = Slate500,
    outline = Slate200,
    error = StatusErrorLight,
    onError = SurfaceWhite
)

@Composable
fun OpaclyAppTheme(
    darkTheme: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalOpaclyColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = OpaclyTypography,
            content = content
        )
    }
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    OpaclyAppTheme(darkTheme = darkTheme, dynamicColor = dynamicColor, content = content)
}

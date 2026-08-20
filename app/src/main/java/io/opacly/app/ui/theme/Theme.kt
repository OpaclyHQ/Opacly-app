package io.opacly.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

// [SPEC VERIFIED: /.app/app_colors.md - Core Palette & Liquid Glass Theme]
private val DarkColorScheme = darkColorScheme(
    primary = Teal700,
    onPrimary = Slate50,
    primaryContainer = Teal600,
    onPrimaryContainer = Slate50,
    secondary = AccentInteractive,
    onSecondary = Slate950,
    tertiary = Teal500,
    onTertiary = Slate950,
    background = Slate950,
    onBackground = Slate50,
    surface = Slate900,
    onSurface = Slate50,
    surfaceVariant = Slate800,
    onSurfaceVariant = Slate400,
    error = StatusError,
    onError = Slate50
)

private val LightColorScheme = lightColorScheme(
    primary = Teal700,
    onPrimary = Slate50,
    primaryContainer = Teal500,
    onPrimaryContainer = Slate950,
    secondary = AccentInteractive,
    onSecondary = Slate950,
    tertiary = Teal600,
    onTertiary = Slate50,
    background = Slate50,
    onBackground = Slate950,
    surface = Slate50,
    onSurface = Slate950,
    surfaceVariant = Slate800,
    onSurfaceVariant = Slate400,
    error = StatusError,
    onError = Slate50
)

// [SPEC VERIFIED: /.app/app_ui_system.md - Liquid Glass Theme Container]
@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true, // Default to Liquid Glass Dark Mode as specified in app_colors.md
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

    MaterialTheme(
        colorScheme = colorScheme,
        typography = OpaclyTypography,
        content = content
    )
}

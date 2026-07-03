package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme =
  darkColorScheme(
    primary = OpaclySecondary,
    secondary = OpaclyAccent,
    tertiary = OpaclySuccess,
    background = OpaclyBackgroundDark,
    surface = OpaclySurfaceDark,
    onPrimary = OpaclyDarkBlue,
    onSecondary = OpaclyDarkBlue,
    onBackground = OpaclyTextLight,
    onSurface = OpaclyTextLight,
    error = OpaclyError
  )

private val LightColorScheme =
  lightColorScheme(
    primary = OpaclyPrimary,
    secondary = OpaclySecondary,
    tertiary = OpaclyAccent,
    background = OpaclyBackgroundLight,
    surface = OpaclySurfaceLight,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = OpaclyTextDark,
    onSurface = OpaclyTextDark,
    error = OpaclyError
  )

@Composable
fun MyApplicationTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  // Dynamic color is available on Android 12+ but disabled to enforce our theme
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      }

      darkTheme -> DarkColorScheme
      else -> LightColorScheme
    }

  MaterialTheme(colorScheme = colorScheme, typography = Typography, content = content)
}

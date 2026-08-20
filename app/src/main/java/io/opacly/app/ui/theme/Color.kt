package io.opacly.app.ui.theme

import androidx.compose.ui.graphics.Color

// [SPEC VERIFIED: /.app/app_colors.md - Core Palette (Dark Mode Base)]
val Slate950 = Color(0xFF020617) // Background Slate 950 (HSL: 222.2 84% 4.9%)
val Slate900 = Color(0xFF0F172A) // Dark Container Slate 900
val Slate800 = Color(0xFF1E293B) // Dark Surface Slate 800
val Slate400 = Color(0xFF94A3B8) // Secondary text Slate 400
val Slate50 = Color(0xFFF8FAFC)  // Foreground / Primary text Slate 50 (HSL: 210 40% 98%)

// [SPEC VERIFIED: /.app/app_colors.md - Primary (Brand)]
val Teal700 = Color(0xFF0F766E)  // Primary Brand Teal 700 (HSL: 175 84% 32%)
val Teal600 = Color(0xFF0D9488)  // Primary Active Teal 600
val Teal500 = Color(0xFF14B8A6)  // Primary Light Teal 500
val Teal400 = Color(0xFF2DD4BF)  // Teal Accent 400

// [SPEC VERIFIED: /.app/app_colors.md - UI States]
val AccentInteractive = Color(0xFF38BDF8) // Interactive Blue accent (Sky 400)
val StatusError = Color(0xFFEF4444)       // Destructive/Error Red (HSL: 0 84.2% 60.2%)
val StatusSuccess = Color(0xFF10B981)     // Success Emerald (Emerald 500)
val StatusPending = Color(0xFFF59E0B)     // Pending Amber (Amber 500)

// [SPEC VERIFIED: /.app/app_colors.md - Glass Overlays]
// Glass overlays: rgba(255, 255, 255, 0.05) to 0.1 for borders and surfaces
val GlassSurfaceSubtle = Color(0x0DFFFFFF) // 5% white overlay
val GlassSurface = Color(0x1AFFFFFF)       // 10% white overlay
val GlassSurfaceElevated = Color(0x26FFFFFF) // 15% white overlay
val GlassBorderSubtle = Color(0x1AFFFFFF)  // 10% white border
val GlassBorder = Color(0x26FFFFFF)        // 15% white border
val GlassBorderGlow = Color(0x4D0F766E)    // 30% Teal glow border

// Semantic compatibility aliases
val OpaclyPrimary = Teal700
val OpaclySecondary = AccentInteractive
val OpaclyAccent = Teal500
val OpaclyBackgroundLight = Slate50
val OpaclySuccess = StatusSuccess
val OpaclyError = StatusError
val OpaclySurfaceDark = Slate800
val OpaclyDarkBlue = Slate950

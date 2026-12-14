package io.opacly.app.ui.theme

import androidx.compose.ui.graphics.Color

// Website Light Theme Palette (tokens.css)
val EditorialCanvasLight = Color(0xFFFAF8F2)
val Slate50 = Color(0xFFF8FAFC)
val SurfaceWhite = Color(0xFFFFFFFF)
val Slate900 = Color(0xFF0F172A)
val Slate500 = Color(0xFF64748B)
val Slate200 = Color(0xFFE2E8F0)

val BrandPurpleLight = Color(0xFF4D3280)
val BrandPurpleHoverLight = Color(0xFF40286E)
val BrandPurpleTintLight = Color(0xFFF4EFFF)
val BrandChartreuseLight = Color(0xFFD5F329)
val BrandChartreuseFgLight = Color(0xFF0A4337)
val BrandTeal = Color(0xFF0E6356)

val Teal700 = Color(0xFF0F766E)
val Teal600 = Color(0xFF0D9488)
val Teal500 = Color(0xFF14B8A6)
val Teal400 = Color(0xFF2DD4BF)

// Website Dark Theme Palette (tokens.css .dark)
val EditorialCanvasDark = Color(0xFF0A0912)
val DeepGraphite = Color(0xFF090B10)
val ElevatedNavy = Color(0xFF11151F)
val Slate950 = Color(0xFF020617)
val Slate800 = Color(0xFF1E293B)
val Slate400 = Color(0xFF94A3B8)

val BrandPurpleDark = Color(0xFF6A44BF)
val BrandPurpleHoverDark = Color(0xFF7C56D4)
val BrandPurpleTintDark = Color(0xFF1A162B)
val BrandPurpleAccentTextDark = Color(0xFFC4B5FD)
val BrandChartreuseDark = Color(0xFFDCF734)
val BrandChartreuseFgDark = Color(0xFF052922)

val Emerald500 = Color(0xFF10B981)
val Emerald400 = Color(0xFF34D399)
val Emerald600 = Color(0xFF059669)

// System Status Colors
val StatusSuccessLight = Color(0xFF10B981)
val StatusSuccessDark = Color(0xFF34D399)
val StatusWarningLight = Color(0xFFF59E0B)
val StatusWarningDark = Color(0xFFFBBF24)
val StatusErrorLight = Color(0xFFEF4444)
val StatusErrorDark = Color(0xFFF87171)
val StatusInfoLight = Color(0xFF06B6D4)
val StatusInfoDark = Color(0xFF22D3EE)

// Glass Materials
val GlassBaseLight = Color(0xA6FFFFFF)      // rgba(255, 255, 255, 0.65)
val GlassHeavyLight = Color(0xD9FFFFFF)     // rgba(255, 255, 255, 0.85)
val GlassEdgeLight = Color(0x14000000)      // rgba(0, 0, 0, 0.08)

val GlassBaseDark = Color(0x660A0E17)       // rgba(10, 14, 23, 0.40)
val GlassHeavyDark = Color(0xA6080A10)      // rgba(8, 10, 16, 0.65)
val GlassEdgeDark = Color(0x1AFFFFFF)       // rgba(255, 255, 255, 0.10)

// Backward-compatible semantic aliases
val AccentInteractive = Color(0xFF38BDF8)
val StatusError = StatusErrorLight
val StatusSuccess = StatusSuccessLight
val StatusPending = StatusWarningLight
val GlassSurfaceSubtle = Color(0x0DFFFFFF)
val GlassSurface = GlassBaseDark
val GlassSurfaceElevated = Color(0x26FFFFFF)
val GlassBorderSubtle = GlassEdgeDark
val GlassBorder = Color(0x26FFFFFF)
val GlassBorderGlow = Color(0x4D0F766E)
val OpaclyPrimary = Teal700
val OpaclySecondary = AccentInteractive
val OpaclyAccent = Teal500
val OpaclyBackgroundLight = Slate50
val OpaclySuccess = StatusSuccessLight
val OpaclyError = StatusErrorLight
val OpaclySurfaceDark = ElevatedNavy
val OpaclyDarkBlue = DeepGraphite

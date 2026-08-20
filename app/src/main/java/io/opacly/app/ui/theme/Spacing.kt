package io.opacly.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// [SPEC VERIFIED: /.app/app_spacing.md - Spacing Scale]
object OpaclySpacing {
    val XS: Dp = 4.dp
    val S: Dp = 8.dp
    val M: Dp = 16.dp   // Default Screen Padding
    val L: Dp = 24.dp   // Section Gaps
    val XL: Dp = 32.dp
}

// [SPEC VERIFIED: /.app/app_spacing.md - Geometry & Border Radii]
object OpaclyShapes {
    val ButtonShapeSmall = RoundedCornerShape(12.dp)
    val ButtonShape = RoundedCornerShape(16.dp)
    val CardShape = RoundedCornerShape(16.dp)
    val CardShapeLarge = RoundedCornerShape(24.dp)
    val SheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val BadgeShape = RoundedCornerShape(8.dp)
}

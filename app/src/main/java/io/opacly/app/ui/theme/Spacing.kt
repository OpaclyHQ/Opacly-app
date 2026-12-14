package io.opacly.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object OpaclySpacing {
    val XS: Dp = 4.dp
    val S: Dp = 8.dp
    val M: Dp = 16.dp
    val L: Dp = 24.dp
    val XL: Dp = 32.dp
    val XXL: Dp = 48.dp
}

// Crisp architectural corner radii matching website tokens.css (4px - 14px)
object OpaclyShapes {
    val BadgeShape = RoundedCornerShape(6.dp)
    val InputShape = RoundedCornerShape(8.dp)
    val ButtonShapeSmall = RoundedCornerShape(8.dp)
    val ButtonShape = RoundedCornerShape(8.dp)
    val CardShape = RoundedCornerShape(12.dp)
    val CardShapeLarge = RoundedCornerShape(14.dp)
    val SheetShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
}

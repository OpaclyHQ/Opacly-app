package io.opacly.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.opacly.app.ui.theme.*

enum class OpaclyLogoSize(
    val markWidth: Dp,
    val markHeight: Dp,
    val framePadding: Dp,
    val wordmarkSize: TextUnit,
    val gap: Dp
) {
    XS(24.dp, 16.dp, 6.dp, 14.sp, 8.dp),
    SM(32.dp, 22.dp, 8.dp, 17.sp, 10.dp),
    MD(44.dp, 30.dp, 10.dp, 20.sp, 12.dp),
    LG(56.dp, 38.dp, 14.dp, 24.sp, 14.dp)
}

/**
 * OPACLY vector logo mark and wordmark lockup matching OpaclyLogo.jsx on the website.
 * Renders the horizontal architectural "O" parking-bay mark with centered slot bar and threshold dot.
 */
@Composable
fun OpaclyLogo(
    modifier: Modifier = Modifier,
    size: OpaclyLogoSize = OpaclyLogoSize.SM,
    framed: Boolean = true,
    showWordmark: Boolean = true,
    subtitle: String? = null
) {
    val colors = OpaclyTheme.colors
    val frameBg = if (colors.isDark) DeepGraphite else EditorialCanvasLight
    val frameBorder = if (colors.isDark) Color.White.copy(alpha = 0.15f) else BrandPurpleLight.copy(alpha = 0.22f)
    val bayColor = if (colors.isDark) BrandChartreuseLight else BrandPurpleLight
    val dotColor = if (colors.isDark) EditorialCanvasLight else BrandTeal
    val wordmarkColor = if (colors.isDark) EditorialCanvasLight else BrandPurpleLight

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(size.gap)
    ) {
        val mark: @Composable () -> Unit = {
            Canvas(
                modifier = Modifier
                    .width(size.markWidth)
                    .height(size.markHeight)
            ) {
                val sx = this.size.width / 64f
                val sy = this.size.height / 44f

                val bayPath = Path().apply {
                    moveTo(55f * sx, 14f * sy)
                    lineTo(55f * sx, 11f * sy)
                    cubicTo(55f * sx, 7.686f * sy, 52.314f * sx, 5f * sy, 49f * sx, 5f * sy)
                    lineTo(13f * sx, 5f * sy)
                    cubicTo(9.686f * sx, 5f * sy, 7f * sx, 7.686f * sy, 7f * sx, 11f * sy)
                    lineTo(7f * sx, 33f * sy)
                    cubicTo(7f * sx, 36.314f * sy, 9.686f * sx, 39f * sy, 13f * sx, 39f * sy)
                    lineTo(49f * sx, 39f * sy)
                    cubicTo(52.314f * sx, 39f * sy, 55f * sx, 36.314f * sy, 55f * sx, 33f * sy)
                    lineTo(55f * sx, 30f * sy)
                }

                drawPath(
                    path = bayPath,
                    color = bayColor,
                    style = Stroke(
                        width = 6.2f * ((sx + sy) / 2f),
                        cap = StrokeCap.Butt,
                        join = StrokeJoin.Round
                    )
                )

                drawRoundRect(
                    color = bayColor,
                    topLeft = Offset(20f * sx, 19f * sy),
                    size = Size(21f * sx, 6f * sy),
                    cornerRadius = CornerRadius(1.5f * sx, 1.5f * sy)
                )

                drawCircle(
                    color = dotColor,
                    radius = 3.6f * ((sx + sy) / 2f),
                    center = Offset(55f * sx, 22f * sy)
                )
            }
        }

        if (framed) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = frameBg,
                border = BorderStroke(1.dp, frameBorder),
                shadowElevation = 1.dp
            ) {
                Box(modifier = Modifier.padding(size.framePadding)) {
                    mark()
                }
            }
        } else {
            mark()
        }

        if (showWordmark) {
            Column {
                Text(
                    text = "OPACLY",
                    fontFamily = GeistFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = size.wordmarkSize,
                    letterSpacing = 3.2.sp,
                    color = wordmarkColor
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle.uppercase(),
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        letterSpacing = 1.6.sp,
                        color = colors.brandTeal
                    )
                }
            }
        }
    }
}

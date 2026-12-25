package io.opacly.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.opacly.app.ui.theme.*

/**
 * GlassCard: Primary surface container matching website tokens.css glass and crisp border rules.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = OpaclyShapes.CardShape,
    containerColor: Color = OpaclyTheme.colors.surfaceDefault,
    borderColor: Color = OpaclyTheme.colors.borderDefault,
    borderWidth: Dp = 1.dp,
    onClick: (() -> Unit)? = null,
    testTag: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val clickableModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else {
        Modifier
    }

    val tagModifier = if (testTag != null) {
        Modifier.testTag(testTag)
    } else {
        Modifier
    }

    Surface(
        modifier = modifier
            .then(tagModifier)
            .then(clickableModifier),
        shape = shape,
        color = containerColor,
        border = BorderStroke(borderWidth, borderColor),
        shadowElevation = if (OpaclyTheme.colors.isDark) 0.dp else 2.dp
    ) {
        Column(
            modifier = Modifier.padding(OpaclySpacing.M),
            content = content
        )
    }
}

/**
 * GlassButton: Primary CTA, outlined, and loading states matching website btn-primary and btn-outline.
 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    isOutlined: Boolean = false,
    containerColor: Color = OpaclyTheme.colors.interactiveDefault,
    contentColor: Color = Color.White,
    shape: Shape = OpaclyShapes.ButtonShape,
    testTag: String? = null
) {
    val colors = OpaclyTheme.colors
    val tagModifier = if (testTag != null) Modifier.testTag(testTag) else Modifier

    if (isOutlined) {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled && !isLoading,
            shape = shape,
            border = BorderStroke(1.dp, colors.borderDefault),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = colors.textPrimary,
                disabledContentColor = colors.textSecondary
            ),
            modifier = modifier
                .heightIn(min = 48.dp)
                .then(tagModifier)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = colors.interactiveDefault,
                    strokeWidth = 2.dp
                )
            } else {
                Text(
                    text = text,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }
    } else {
        Button(
            onClick = onClick,
            enabled = enabled && !isLoading,
            shape = shape,
            colors = ButtonDefaults.buttonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor = colors.borderDefault,
                disabledContentColor = colors.textSecondary
            ),
            modifier = modifier
                .heightIn(min = 48.dp)
                .then(tagModifier)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = contentColor,
                    strokeWidth = 2.dp
                )
            } else {
                Text(
                    text = text,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@Composable
fun GlowingBorderBox(
    modifier: Modifier = Modifier,
    shape: Shape = OpaclyShapes.CardShape,
    glowColor: Color = OpaclyTheme.colors.interactiveDefault,
    isGlowing: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = OpaclyTheme.colors
    val infiniteTransition = rememberInfiniteTransition(label = "GlowTransition")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "GlowAlpha"
    )

    val borderModifier = if (isGlowing) {
        Modifier.border(
            width = 1.5.dp,
            brush = Brush.radialGradient(
                colors = listOf(glowColor.copy(alpha = alpha), Color.Transparent)
            ),
            shape = shape
        )
    } else {
        Modifier.border(1.dp, colors.borderDefault, shape)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .then(borderModifier)
            .background(colors.glassBase),
        content = content
    )
}

@Composable
fun FeatureGuard(
    featureKey: String,
    featureFlags: Map<String, Boolean>,
    fallback: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val isEnabled = featureFlags[featureKey] ?: true
    if (isEnabled) {
        content()
    } else {
        fallback?.invoke()
    }
}

@Composable
fun ThemeToggle(
    isDarkMode: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = OpaclyTheme.colors
    Surface(
        modifier = modifier
            .clip(OpaclyShapes.ButtonShapeSmall)
            .clickable { onToggle(!isDarkMode) },
        shape = OpaclyShapes.ButtonShapeSmall,
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.borderDefault)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (isDarkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                contentDescription = if (isDarkMode) "Switch to Light Mode" else "Switch to Dark Mode",
                tint = colors.textPrimary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = if (isDarkMode) "Light" else "Dark",
                fontFamily = InterFontFamily,
                color = colors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/**
 * SkeletonCard: Pulsing placeholder shown during initial async fetches without layout jitter.
 */
@Composable
fun SkeletonCard(
    modifier: Modifier = Modifier,
    lines: Int = 2
) {
    val colors = OpaclyTheme.colors
    val infiniteTransition = rememberInfiniteTransition(label = "SkeletonPulse")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "SkeletonAlpha"
    )
    val placeholderColor = colors.borderDefault.copy(alpha = alpha)

    GlassCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(lines.coerceAtLeast(1)) { idx ->
                val widthFraction = if (idx == 0) 0.55f else 0.85f
                Box(
                    modifier = Modifier
                        .fillMaxWidth(widthFraction)
                        .height(if (idx == 0) 14.dp else 11.dp)
                        .clip(OpaclyShapes.BadgeShape)
                        .background(placeholderColor)
                )
            }
        }
    }
}

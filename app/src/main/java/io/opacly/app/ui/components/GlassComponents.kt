package io.opacly.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.opacly.app.ui.theme.*

// [SPEC VERIFIED: /.app/app_components.md & /.app/app_ui_system.md - GlassCard]
/**
 * GlassCard: Primary container for forms, maps, and lists with semi-transparent overlay
 * and subtle thin border (Liquid Glass).
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = OpaclyShapes.CardShape,
    containerColor: Color = GlassSurface,
    borderColor: Color = GlassBorder,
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
        border = BorderStroke(borderWidth, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(OpaclySpacing.M),
            content = content
        )
    }
}

// [SPEC VERIFIED: /.app/app_components.md & /.app/app_ui_system.md - GlassButton]
/**
 * GlassButton: Primary CTA, disabled state, loading state (spinner), outlined variant.
 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    isOutlined: Boolean = false,
    containerColor: Color = Teal700,
    contentColor: Color = Slate50,
    shape: Shape = OpaclyShapes.ButtonShape,
    testTag: String? = null
) {
    val tagModifier = if (testTag != null) Modifier.testTag(testTag) else Modifier

    if (isOutlined) {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled && !isLoading,
            shape = shape,
            border = BorderStroke(1.dp, Teal500),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = Teal400,
                disabledContentColor = Slate400
            ),
            modifier = modifier
                .heightIn(min = 48.dp) // [SPEC VERIFIED: /.app/app_accessibility.md - Touch target >= 44x44pt]
                .then(tagModifier)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Teal400,
                    strokeWidth = 2.dp
                )
            } else {
                Text(
                    text = text,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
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
                disabledContainerColor = Slate800,
                disabledContentColor = Slate400
            ),
            modifier = modifier
                .heightIn(min = 48.dp) // [SPEC VERIFIED: /.app/app_accessibility.md]
                .then(tagModifier)
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Slate50,
                    strokeWidth = 2.dp
                )
            } else {
                Text(
                    text = text,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
            }
        }
    }
}

// [SPEC VERIFIED: /.app/app_components.md - GlowingEffect]
/**
 * GlowingEffect: Animated glowing border on active interactive states.
 */
@Composable
fun GlowingBorderBox(
    modifier: Modifier = Modifier,
    shape: Shape = OpaclyShapes.CardShape,
    glowColor: Color = Teal500,
    isGlowing: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "GlowTransition")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 0.8f,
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
        Modifier.border(1.dp, GlassBorder, shape)
    }

    Box(
        modifier = modifier
            .clip(shape)
            .then(borderModifier)
            .background(GlassSurface),
        content = content
    )
}

// [SPEC VERIFIED: /.app/app_components.md & /.app/app_feature_flags.md - FeatureGuard]
/**
 * FeatureGuard: Conditionally renders UI based on feature flag evaluation.
 */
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

// [SPEC VERIFIED: /.app/app_components.md - ThemeToggle]
/**
 * ThemeToggle: Interactive switch for switching theme modes.
 */
@Composable
fun ThemeToggle(
    isDarkMode: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(OpaclyShapes.ButtonShapeSmall)
            .background(GlassSurface)
            .clickable { onToggle(!isDarkMode) }
            .padding(horizontal = OpaclySpacing.S, vertical = OpaclySpacing.XS),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (isDarkMode) "🌙 Dark" else "☀️ Light",
            color = Slate50,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

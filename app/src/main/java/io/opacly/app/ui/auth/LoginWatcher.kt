package io.opacly.app.ui.auth

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag as semanticsTestTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.opacly.app.ui.theme.InterFontFamily
import io.opacly.app.ui.theme.OpaclyTheme
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * Interactive mood states mirroring the OPACLY web LoginWatcher concierge character.
 */
enum class WatcherMood {
    IDLE,
    WATCHING,
    PASSWORD,
    PEEK,
    LOADING,
    SUCCESS,
    ERROR
}

internal fun resolveWatcherQuote(
    mood: WatcherMood,
    isRegisterMode: Boolean,
    errorText: String? = null
): String = when (mood) {
    WatcherMood.IDLE -> if (isRegisterMode) {
        "Hi, are you new here? Welcome aboard!"
    } else {
        "Hi, welcome again!"
    }
    WatcherMood.WATCHING -> "Looking good, take your time."
    WatcherMood.PASSWORD -> "Eyes shut! Your secret is safe."
    WatcherMood.PEEK -> "Peeking just to catch any typos..."
    WatcherMood.LOADING -> "Checking things carefully..."
    WatcherMood.SUCCESS -> "All set! Welcome aboard!"
    WatcherMood.ERROR -> resolveWatcherErrorQuote(errorText.orEmpty())
}

/**
 * Maps form validation / server auth errors to empathetic, concise LoginWatcher quotes.
 */
internal fun resolveWatcherErrorQuote(errorText: String): String {
    val msg = errorText.lowercase()
    if (msg.isBlank()) return "Oh... something did not match. Try again."
    return when {
        "email" in msg -> "Hmm, check your email address."
        "match" in msg || "confirm" in msg -> "Oh... those passwords do not match."
        listOf("weak", "at least 8", "uppercase", "symbol", "number", "strength", "policy").any { it in msg } ->
            "Make it a little stronger for safety."
        listOf("invalid", "incorrect", "wrong", "unauthorized", "rejected", "401").any { it in msg } ->
            "Oh... wrong password. Try again."
        "name" in msg -> "Oops, please check your name."
        listOf("too many", "locked", "wait").any { it in msg } ->
            "Let us pause a moment and retry."
        else -> "Oh... could not sign you in. Try again."
    }
}

/**
 * Native Jetpack Compose port of the OPACLY web LoginWatcher concierge portrait with
 * a responsive glass quote bubble positioned above the Sign In / Register card.
 *
 * Purely decorative (`clearAndSetSemantics {}`), honors system reduced-motion settings,
 * covers both eyes on masked passwords, peeks subtly when password visibility is enabled,
 * and shows empathetic brow/expression shifts on errors.
 */
@Composable
fun LoginWatcher(
    mood: WatcherMood,
    isRegisterMode: Boolean,
    errorText: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val reducedMotion = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        } catch (_: Throwable) {
            false
        }
    }

    val coveringEyes = mood == WatcherMood.PASSWORD
    val peeking = mood == WatcherMood.PEEK
    val isError = mood == WatcherMood.ERROR
    val isSuccess = mood == WatcherMood.SUCCESS
    val isLoading = mood == WatcherMood.LOADING

    val activeQuote = remember(mood, isRegisterMode, errorText) {
        resolveWatcherQuote(mood, isRegisterMode, errorText)
    }

    var blink by remember { mutableStateOf(false) }
    LaunchedEffect(reducedMotion, coveringEyes) {
        if (reducedMotion || coveringEyes) {
            blink = false
            return@LaunchedEffect
        }
        while (true) {
            delay(3000L + Random.nextLong(2200L))
            blink = true
            delay(145L)
            blink = false
        }
    }

    val animSpec = tween<Float>(durationMillis = if (reducedMotion) 0 else 280, easing = FastOutSlowInEasing)
    val leftHandY by animateFloatAsState(
        targetValue = when {
            coveringEyes || peeking -> -45f
            isSuccess -> -16f
            isError -> 4f
            else -> 0f
        },
        animationSpec = animSpec,
        label = "watcherLeftHandY"
    )
    val leftHandX by animateFloatAsState(
        targetValue = when {
            coveringEyes || peeking -> 29f
            isSuccess -> -6f
            isError -> 4f
            else -> 0f
        },
        animationSpec = animSpec,
        label = "watcherLeftHandX"
    )
    val rightHandY by animateFloatAsState(
        targetValue = when {
            coveringEyes -> -45f
            peeking -> -15f
            isSuccess -> -16f
            isError -> 4f
            else -> 0f
        },
        animationSpec = animSpec,
        label = "watcherRightHandY"
    )
    val rightHandX by animateFloatAsState(
        targetValue = when {
            coveringEyes -> -29f
            peeking -> -12f
            isSuccess -> 6f
            isError -> -4f
            else -> 0f
        },
        animationSpec = animSpec,
        label = "watcherRightHandX"
    )
    val eyeOffsetX by animateFloatAsState(
        targetValue = if (peeking) 2.6f else if (isError) -1.2f else 0f,
        animationSpec = animSpec,
        label = "watcherEyeX"
    )
    val eyeOffsetY by animateFloatAsState(
        targetValue = if (peeking) 2.6f else if (isError) 1.6f else 0.8f,
        animationSpec = animSpec,
        label = "watcherEyeY"
    )

    val pulseAlpha by rememberInfiniteTransition(label = "watcherPulse").animateFloat(
        initialValue = 0.65f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "watcherPulseAlpha"
    )

    val bubbleSurface = when {
        isError -> if (colors.isDark) Color(0xFF1E1216) else Color(0xFFFFF1F2)
        isSuccess -> if (colors.isDark) Color(0xFF0D1C17) else Color(0xFFECFDF5)
        else -> if (colors.isDark) Color(0xFF111620) else Color(0xFFFFFFFF)
    }
    val bubbleBorder = when {
        isError -> if (colors.isDark) Color(0x66FB7185) else Color(0x66F43F5E)
        isSuccess -> if (colors.isDark) Color(0x6634D399) else Color(0x6610B981)
        else -> colors.borderDefault
    }
    val bubbleText = when {
        isError -> if (colors.isDark) Color(0xFFFECDD3) else Color(0xFF9F1239)
        isSuccess -> if (colors.isDark) Color(0xFFA7F3D0) else Color(0xFF065F46)
        else -> colors.textPrimary
    }
    val dotColor = when {
        isError -> Color(0xFFF43F5E)
        isSuccess -> Color(0xFF10B981)
        isLoading -> Color(0xFFF59E0B).copy(alpha = if (reducedMotion) 1f else pulseAlpha)
        coveringEyes -> Color(0xFF14B8A6)
        else -> Color(0xFF10B981)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { semanticsTestTag = "login_watcher" },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Glass quote bubble above the portrait
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = bubbleSurface,
                border = BorderStroke(1.dp, bubbleBorder),
                shadowElevation = if (colors.isDark) 0.dp else 4.dp,
                modifier = Modifier.padding(horizontal = 12.dp)
            ) {
                AnimatedContent(
                    targetState = activeQuote,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            (fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = tween(180))) togetherWith
                                fadeOut(tween(120))
                        }
                    },
                    label = "watcherQuoteTransition"
                ) { quote ->
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = quote,
                            fontFamily = InterFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = bubbleText,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("login_watcher_quote")
                        )
                    }
                }
            }
            Canvas(modifier = Modifier.size(width = 12.dp, height = 6.dp)) {
                val tail = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width, 0f)
                    lineTo(size.width / 2f, size.height)
                    close()
                }
                drawPath(tail, color = bubbleSurface)
            }
        }

        // Concierge portrait perched on top of the login card rim
        Canvas(
            modifier = Modifier
                .width(164.dp)
                .height(104.dp)
                .offset(y = 6.dp)
        ) {
            val sx = size.width / 200f
            val sy = size.height / 128f
            val ledColor = when {
                isError -> Color(0xFFF43F5E)
                isLoading -> Color(0xFFF59E0B)
                else -> Color(0xFF10B981)
            }

            // Ambient mood aura
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(ledColor.copy(alpha = 0.25f), Color.Transparent),
                    center = Offset(100f * sx, 68f * sy),
                    radius = 70f * sx
                ),
                topLeft = Offset(30f * sx, 20f * sy),
                size = Size(140f * sx, 96f * sy)
            )

            // Tailored teal concierge blazer shoulders
            val jacket = Path().apply {
                moveTo(42f * sx, 128f * sy)
                cubicTo(44f * sx, 99f * sy, 64f * sx, 90f * sy, 100f * sx, 90f * sy)
                cubicTo(136f * sx, 90f * sy, 156f * sx, 99f * sy, 158f * sx, 128f * sy)
                close()
            }
            drawPath(
                path = jacket,
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF0F766E), Color(0xFF0B534D), Color(0xFF073B37)),
                    startY = 90f * sy,
                    endY = 128f * sy
                )
            )
            // Shirt V + emerald tie
            val shirt = Path().apply {
                moveTo(84f * sx, 91f * sy)
                lineTo(100f * sx, 118f * sy)
                lineTo(116f * sx, 91f * sy)
                close()
            }
            drawPath(shirt, color = Color(0xFFF8FAFC))
            val tie = Path().apply {
                moveTo(97f * sx, 99f * sy)
                lineTo(103f * sx, 99f * sy)
                lineTo(105f * sx, 123f * sy)
                lineTo(100f * sx, 128f * sy)
                lineTo(95f * sx, 123f * sy)
                close()
            }
            drawPath(tie, color = Color(0xFF10B981))
            drawCircle(Color(0xFF34D399), radius = 2.6f * sx, center = Offset(72f * sx, 112f * sy))

            // Neck + cast shadow
            drawRoundRect(
                color = Color(0xFFCF946D),
                topLeft = Offset(89f * sx, 83f * sy),
                size = Size(22f * sx, 16f * sy),
                cornerRadius = CornerRadius(6f * sx, 6f * sy)
            )

            // Ears
            drawOval(Color(0xFFE5B08B), topLeft = Offset(52f * sx, 53f * sy), size = Size(16f * sx, 21f * sy))
            drawOval(Color(0xFFE5B08B), topLeft = Offset(132f * sx, 53f * sy), size = Size(16f * sx, 21f * sy))

            // Headset band & glowing earpieces
            val band = Path().apply {
                moveTo(58f * sx, 58f * sy)
                cubicTo(58f * sx, 20f * sy, 142f * sx, 20f * sy, 142f * sx, 58f * sy)
            }
            drawPath(band, color = Color(0xFF1E293B), style = Stroke(width = 4f * sx, cap = StrokeCap.Round))
            drawRoundRect(
                color = Color(0xFF0F172A),
                topLeft = Offset(51f * sx, 54f * sy),
                size = Size(9.5f * sx, 20f * sy),
                cornerRadius = CornerRadius(4.7f * sx, 4.7f * sy)
            )
            drawRoundRect(
                color = ledColor,
                topLeft = Offset(51f * sx, 54f * sy),
                size = Size(9.5f * sx, 20f * sy),
                cornerRadius = CornerRadius(4.7f * sx, 4.7f * sy),
                style = Stroke(width = 1.3f * sx)
            )
            drawRoundRect(
                color = Color(0xFF0F172A),
                topLeft = Offset(139.5f * sx, 54f * sy),
                size = Size(9.5f * sx, 20f * sy),
                cornerRadius = CornerRadius(4.7f * sx, 4.7f * sy)
            )
            drawRoundRect(
                color = ledColor,
                topLeft = Offset(139.5f * sx, 54f * sy),
                size = Size(9.5f * sx, 20f * sy),
                cornerRadius = CornerRadius(4.7f * sx, 4.7f * sy),
                style = Stroke(width = 1.3f * sx)
            )

            // Face contour with warm multi-stop skin gradient
            val face = Path().apply {
                moveTo(62f * sx, 56f * sy)
                cubicTo(62f * sx, 29f * sy, 77f * sx, 20f * sy, 100f * sx, 20f * sy)
                cubicTo(123f * sx, 20f * sy, 138f * sx, 29f * sy, 138f * sx, 56f * sy)
                cubicTo(138f * sx, 78f * sy, 121f * sx, 94f * sy, 100f * sx, 94f * sy)
                cubicTo(79f * sx, 94f * sy, 62f * sx, 78f * sy, 62f * sx, 56f * sy)
                close()
            }
            drawPath(
                path = face,
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFDE0C8), Color(0xFFEFC29F), Color(0xFFD89F78)),
                    center = Offset(94f * sx, 46f * sy),
                    radius = 52f * sx
                )
            )

            // Subtle cheeks
            val cheekAlpha = if (isSuccess) 0.34f else if (isError) 0.14f else 0.22f
            drawOval(Color(0xFFEA8888).copy(alpha = cheekAlpha), Offset(67f * sx, 69f * sy), Size(16f * sx, 8f * sy))
            drawOval(Color(0xFFEA8888).copy(alpha = cheekAlpha), Offset(117f * sx, 69f * sy), Size(16f * sx, 8f * sy))

            // Hair + visor shadow + cap LED badge
            val hair = Path().apply {
                moveTo(61f * sx, 52f * sy)
                cubicTo(59f * sx, 24f * sy, 78f * sx, 16f * sy, 100f * sx, 16f * sy)
                cubicTo(122f * sx, 16f * sy, 141f * sx, 24f * sy, 139f * sx, 52f * sy)
                cubicTo(136f * sx, 42f * sy, 131f * sx, 38f * sy, 127f * sx, 37f * sy)
                cubicTo(115f * sx, 34f * sy, 88f * sx, 32f * sy, 73f * sx, 39f * sy)
                cubicTo(68f * sx, 41f * sy, 63f * sx, 45f * sy, 61f * sx, 52f * sy)
                close()
            }
            drawPath(hair, brush = Brush.linearGradient(listOf(Color(0xFF262C36), Color(0xFF0B0F17))))
            drawRoundRect(
                color = ledColor.copy(alpha = if (isLoading && !reducedMotion) pulseAlpha else 1f),
                topLeft = Offset(92f * sx, 24f * sy),
                size = Size(16f * sx, 7.5f * sy),
                cornerRadius = CornerRadius(3.7f * sx, 3.7f * sy)
            )
            drawCircle(Color.White.copy(alpha = 0.9f), radius = 1.7f * sx, center = Offset(100f * sx, 27.75f * sy))

            // Expressive eyebrows
            val leftBrowDeg = if (isError) -14f else 0f
            val rightBrowDeg = if (isError) 14f else if (peeking) -6f else 0f
            val browShiftY = if (isSuccess) -3.5f * sy else 0f
            rotate(degrees = leftBrowDeg, pivot = Offset(81.5f * sx, 52f * sy + browShiftY)) {
                val lb = Path().apply {
                    moveTo(73f * sx, 53f * sy + browShiftY)
                    quadraticTo(82f * sx, 48.5f * sy + browShiftY, 90f * sx, 52.5f * sy + browShiftY)
                }
                drawPath(lb, Color(0xFF1F2937), style = Stroke(width = 3f * sx, cap = StrokeCap.Round))
            }
            rotate(degrees = rightBrowDeg, pivot = Offset(118.5f * sx, 52f * sy + browShiftY)) {
                val rb = Path().apply {
                    moveTo(110f * sx, 52.5f * sy + browShiftY)
                    quadraticTo(118f * sx, 48.5f * sy + browShiftY, 127f * sx, 53f * sy + browShiftY)
                }
                drawPath(rb, Color(0xFF1F2937), style = Stroke(width = 3f * sx, cap = StrokeCap.Round))
            }

            // Left eye
            if (coveringEyes || blink) {
                val closedL = Path().apply {
                    moveTo(74f * sx, 63f * sy)
                    quadraticTo(82f * sx, 67f * sy, 90f * sx, 63f * sy)
                }
                drawPath(closedL, Color(0xFF1E293B), style = Stroke(width = 2.8f * sx, cap = StrokeCap.Round))
            } else {
                drawOval(
                    Color(0xFFFDFEFE),
                    topLeft = Offset(73f * sx, 55f * sy),
                    size = Size(18f * sx, if (isError) 14.8f * sy else 17.6f * sy)
                )
                val cxL = (82f + eyeOffsetX) * sx
                val cyL = (63f + eyeOffsetY) * sy
                drawCircle(Color(0xFF2C4347), radius = 5f * sx, center = Offset(cxL, cyL))
                drawCircle(Color(0xFF090B10), radius = 2.5f * sx, center = Offset(cxL, cyL))
                drawCircle(Color.White, radius = 1.5f * sx, center = Offset(cxL + 1.8f * sx, cyL - 1.8f * sy))
                if (isError) {
                    drawOval(Color(0x9960A5FA), Offset(73.4f * sx, 68.5f * sy), Size(3.2f * sx, 4.4f * sy))
                }
            }

            // Right eye (peeks when password is shown!)
            if (coveringEyes || (blink && !peeking)) {
                val closedR = Path().apply {
                    moveTo(110f * sx, 63f * sy)
                    quadraticTo(118f * sx, 67f * sy, 126f * sx, 63f * sy)
                }
                drawPath(closedR, Color(0xFF1E293B), style = Stroke(width = 2.8f * sx, cap = StrokeCap.Round))
            } else {
                drawOval(
                    Color(0xFFFDFEFE),
                    topLeft = Offset(109f * sx, if (peeking) 57f * sy else 55f * sy),
                    size = Size(18f * sx, if (peeking) 12f * sy else if (isError) 14.8f * sy else 17.6f * sy)
                )
                val cxR = (118f + eyeOffsetX) * sx
                val cyR = (63f + eyeOffsetY) * sy
                drawCircle(Color(0xFF2C4347), radius = if (peeking) 4.3f * sx else 5f * sx, center = Offset(cxR, cyR))
                drawCircle(Color(0xFF090B10), radius = 2.3f * sx, center = Offset(cxR, cyR))
                drawCircle(Color.White, radius = 1.4f * sx, center = Offset(cxR + 1.8f * sx, cyR - 1.8f * sy))
            }

            // Nose
            val nose = Path().apply {
                moveTo(98.5f * sx, 67f * sy)
                cubicTo(97.5f * sx, 73f * sy, 98.5f * sx, 76f * sy, 101f * sx, 76.2f * sy)
            }
            drawPath(nose, Color(0xFFC38760), style = Stroke(width = 1.6f * sx, cap = StrokeCap.Round))

            // Mouth
            val mouth = Path().apply {
                when {
                    isSuccess -> {
                        moveTo(86f * sx, 82f * sy)
                        quadraticTo(100f * sx, 96f * sy, 114f * sx, 82f * sy)
                    }
                    isError -> {
                        moveTo(89f * sx, 89f * sy)
                        quadraticTo(100f * sx, 80f * sy, 111f * sx, 89f * sy)
                    }
                    coveringEyes -> {
                        moveTo(92f * sx, 85f * sy)
                        quadraticTo(100f * sx, 85f * sy, 108f * sx, 85f * sy)
                    }
                    peeking -> {
                        moveTo(90f * sx, 84f * sy)
                        quadraticTo(101f * sx, 89f * sy, 111f * sx, 83f * sy)
                    }
                    isLoading -> {
                        moveTo(93f * sx, 85f * sy)
                        quadraticTo(100f * sx, 87.5f * sy, 107f * sx, 85f * sy)
                    }
                    else -> {
                        moveTo(88f * sx, 83f * sy)
                        quadraticTo(100f * sx, 91.5f * sy, 112f * sx, 83f * sy)
                    }
                }
            }
            drawPath(mouth, Color(0xFF633326), style = Stroke(width = 2.4f * sx, cap = StrokeCap.Round))

            // Articulated left hand
            translate(left = leftHandX * sx, top = leftHandY * sy) {
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Color(0xFFF9D8BE), Color(0xFFDEA780)), startY = 102f * sy, endY = 124f * sy),
                    topLeft = Offset(38f * sx, 102f * sy),
                    size = Size(30f * sx, 22f * sy),
                    cornerRadius = CornerRadius(10f * sx, 10f * sy)
                )
                drawRoundRect(
                    color = Color(0xFFBF8761),
                    topLeft = Offset(38f * sx, 102f * sy),
                    size = Size(30f * sx, 22f * sy),
                    cornerRadius = CornerRadius(10f * sx, 10f * sy),
                    style = Stroke(width = 0.9f * sx)
                )
                listOf(45f, 52.5f, 60f).forEach { fx ->
                    drawLine(
                        color = Color(0x99BD815A),
                        start = Offset(fx * sx, 103f * sy),
                        end = Offset(fx * sx, 114f * sy),
                        strokeWidth = 1.15f * sx,
                        cap = StrokeCap.Round
                    )
                }
            }

            // Articulated right hand
            translate(left = rightHandX * sx, top = rightHandY * sy) {
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(Color(0xFFF9D8BE), Color(0xFFDEA780)), startY = 102f * sy, endY = 124f * sy),
                    topLeft = Offset(132f * sx, 102f * sy),
                    size = Size(30f * sx, 22f * sy),
                    cornerRadius = CornerRadius(10f * sx, 10f * sy)
                )
                drawRoundRect(
                    color = Color(0xFFBF8761),
                    topLeft = Offset(132f * sx, 102f * sy),
                    size = Size(30f * sx, 22f * sy),
                    cornerRadius = CornerRadius(10f * sx, 10f * sy),
                    style = Stroke(width = 0.9f * sx)
                )
                listOf(140f, 147.5f, 155f).forEach { fx ->
                    drawLine(
                        color = Color(0x99BD815A),
                        start = Offset(fx * sx, 103f * sy),
                        end = Offset(fx * sx, 114f * sy),
                        strokeWidth = 1.15f * sx,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

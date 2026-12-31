package io.opacly.app.ui.components

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.opacly.app.ui.theme.BrandChartreuseDark
import io.opacly.app.ui.theme.BrandPurpleLight
import io.opacly.app.ui.theme.DeepGraphite
import io.opacly.app.ui.theme.EditorialCanvasDark
import io.opacly.app.ui.theme.EditorialCanvasLight
import io.opacly.app.ui.theme.OpaclyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentHashMap
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Native Android (OpenGL ES 3.0 + Jetpack Compose) port of the Liquid Glass Logo Reveal.
 * One GLSL ES 3.00 fragment pass, zero extra dependencies.
 * Original shader and spring timeline ported from zanwei/glass-icon-reveal (MIT):
 * https://github.com/zanwei/glass-icon-reveal
 * Adapted for the OPACLY architectural parking-bay emblem (see OpaclyLogo.kt).
 */

private const val TAG = "LiquidGlassReveal"

/** Texture size for the logo alpha + TinySDF field. 512 keeps boot latency low (~30ms) with crisp SDF interpolation. */
internal const val GLASS_TEX_SIZE = 512

/** Share of the texture width/height the logo fills (remaining margin gives room for the SDF). */
internal const val GLASS_BOX_FRAC = 0.75f

/** Seconds from glass release until everything rests cleanly. */
internal const val GLASS_TAIL_SECONDS = 1.1f

/** Loop outro blur duration in seconds. */
internal const val GLASS_OUTRO_SECONDS = 0.5f

enum class LiquidGlassLook {
    LIGHT,
    DARK
}

@Immutable
data class LiquidGlassTuning(
    val opticalDepth: Float = 1.1f,
    val dispersion: Float = 1.7f,
    val colorBleed: Float = 1.25f,
    val doubleBevel: Float = 1f,
    val bevelWidth: Float = 0.14f,
    val corner: Float = 4.8f,
    val cornerPull: Float = 2.1f,
    val cornerWidth: Float = 2.2f,
    val cornerFocus: Float = 0.58f,
    val edgeSmear: Float = 2.85f,
    val stretch: Float = 0f,
    val tilt: Float = 0.35f,
    val bulge: Float = 1f,
    val specular: Float = 1f,
    val halo: Float = 0f,
    val shadow: Float = 1f,
    val ripple: Float = 1f,
    val bounce: Float = 0f,
    val response: Float = 0.42f,
    val startSize: Float = 0.2f,
    val startZoom: Float = 2.3f,
    val glide: Float = 2.3f,
    val present: Float = 2.4f,
    val drift: Float = 0.12f,
    val swell: Float = 0.5f,
    val focus: Float = 1f,
    val sheen: Float = 1f,
    val lightTurn: Float = 0.9f
)

@Immutable
internal data class LiquidGlassSettings(
    val tileSizeDp: Float = 256f,
    val logoScale: Float = 0.62f,
    val finalScale: Float = 0.80f,
    val logoOffsetX: Float = 0f,
    val logoOffsetY: Float = 0f,
    val iconPlate: Boolean = false,
    val keepPlate: Boolean = false,
    val originalColors: Boolean = false,
    val background: Color = EditorialCanvasLight,
    val plateColor: Color = Color.White,
    val logoColor: Color = BrandPurpleLight,
    val hold: Float = 0.65f,
    val tuning: LiquidGlassTuning = LiquidGlassTuning()
) {
    val endTime: Float get() = tuning.present + GLASS_TAIL_SECONDS

    companion object {
        val Light = LiquidGlassSettings(
            tileSizeDp = 256f,
            logoScale = 0.62f,
            finalScale = 0.80f,
            iconPlate = false,
            keepPlate = false,
            originalColors = false,
            background = EditorialCanvasLight,
            plateColor = Color.White,
            logoColor = BrandPurpleLight,
            hold = 0.65f,
            tuning = LiquidGlassTuning()
        )

        val Dark = LiquidGlassSettings(
            tileSizeDp = 256f,
            logoScale = 0.66f,
            finalScale = 0.92f,
            iconPlate = true,
            keepPlate = false,
            originalColors = false,
            background = EditorialCanvasDark,
            plateColor = DeepGraphite,
            logoColor = BrandChartreuseDark,
            hold = 0.65f,
            tuning = LiquidGlassTuning(
                opticalDepth = 0.75f,
                dispersion = 0.9f,
                colorBleed = 0.45f,
                bevelWidth = 0.22f,
                corner = 5f,
                cornerPull = 1.4f,
                cornerWidth = 1.2f,
                cornerFocus = 0.4f,
                edgeSmear = 1.2f,
                tilt = 0f,
                halo = 1f,
                shadow = 0f,
                ripple = 0.5f,
                startZoom = 1.6f,
                drift = 0.05f
            )
        )

        fun forLook(look: LiquidGlassLook): LiquidGlassSettings =
            if (look == LiquidGlassLook.DARK) Dark else Light
    }
}

/* ------------------------------------------------------------------ *
 * Pure-Kotlin TinySDF (Felzenszwalb-Huttenlocher 2D EDT)
 * ------------------------------------------------------------------ */

/**
 * Computes a signed distance field from normalized alpha values in `[0f, 1f]`.
 * Output is in texture units: positive outside the glyph, negative inside.
 */
internal fun computeSdfFromAlpha(alpha: FloatArray, size: Int): FloatArray {
    val n = size * size
    require(alpha.size == n) { "alpha length ${alpha.size} must equal ${size}x${size}" }
    val inf = 1e20
    val outer = DoubleArray(n)
    val inner = DoubleArray(n)
    for (i in 0 until n) {
        val a = alpha[i].toDouble().coerceIn(0.0, 1.0)
        when {
            a >= 1.0 -> {
                outer[i] = 0.0
                inner[i] = inf
            }
            a <= 0.0 -> {
                outer[i] = inf
                inner[i] = 0.0
            }
            else -> {
                val dd = 0.5 - a
                outer[i] = if (dd > 0.0) dd * dd else 0.0
                inner[i] = if (dd < 0.0) dd * dd else 0.0
            }
        }
    }
    val f = DoubleArray(size)
    val z = DoubleArray(size + 1)
    val v = IntArray(size)
    edt2d(outer, size, f, v, z, inf)
    edt2d(inner, size, f, v, z, inf)
    val sdf = FloatArray(n)
    val invSize = 1.0 / size.toDouble()
    for (i in 0 until n) {
        sdf[i] = ((sqrt(outer[i]) - sqrt(inner[i])) * invSize).toFloat()
    }
    return sdf
}

private fun edt2d(
    grid: DoubleArray,
    size: Int,
    f: DoubleArray,
    v: IntArray,
    z: DoubleArray,
    inf: Double
) {
    for (x in 0 until size) edt1d(grid, x, size, size, f, v, z, inf)
    for (y in 0 until size) edt1d(grid, y * size, 1, size, f, v, z, inf)
}

private fun edt1d(
    grid: DoubleArray,
    offset: Int,
    stride: Int,
    size: Int,
    f: DoubleArray,
    v: IntArray,
    z: DoubleArray,
    inf: Double
) {
    v[0] = 0
    z[0] = -inf
    z[1] = inf
    f[0] = grid[offset]
    var k = 0
    for (q in 1 until size) {
        f[q] = grid[offset + q * stride]
        val q2 = q.toDouble() * q.toDouble()
        var s: Double
        while (true) {
            val r = v[k]
            s = (f[q] - f[r] + q2 - r.toDouble() * r.toDouble()) / (2.0 * (q - r))
            if (s <= z[k] && --k > -1) continue
            break
        }
        k++
        v[k] = q
        z[k] = s
        z[k + 1] = inf
    }
    k = 0
    for (q in 0 until size) {
        while (z[k + 1] < q.toDouble()) k++
        val r = v[k]
        val qr = q - r
        grid[offset + q * stride] = f[r] + qr.toDouble() * qr.toDouble()
    }
}

/* ------------------------------------------------------------------ *
 * Logo rasterization & texture cache
 * ------------------------------------------------------------------ */

private class LogoTextures(
    val size: Int,
    val sdf: FloatBuffer,
    val colorPremulRgba: ByteBuffer
)

private val textureCache = ConcurrentHashMap<Long, LogoTextures>()

/**
 * Renders the OPACLY architectural parking-bay emblem (matching OpaclyLogo.kt and ic_launcher_foreground.xml)
 * centered and scaled so its visible bounding box fills [GLASS_BOX_FRAC] of the texture.
 */
private fun buildOpaclyLogoTextures(size: Int, logoColorArgb: Int): LogoTextures {
    val cacheKey = (size.toLong() shl 32) or (logoColorArgb.toLong() and 0xFFFFFFFFL)
    textureCache[cacheKey]?.let { return it }

    val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val rawCanvas = Canvas(raw)
    drawOpaclyMark(rawCanvas, size.toFloat(), logoColorArgb)

    val pixels = IntArray(size * size)
    raw.getPixels(pixels, 0, size, 0, 0, size, size)

    var x0 = size
    var y0 = size
    var x1 = -1
    var y1 = -1
    for (y in 0 until size) {
        val row = y * size
        for (x in 0 until size) {
            val a = (pixels[row + x] ushr 24) and 0xFF
            if (a > 8) {
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
            }
        }
    }

    val fitted = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    if (x1 >= 0 && y1 >= 0) {
        val bw = (x1 - x0 + 1).toFloat()
        val bh = (y1 - y0 + 1).toFloat()
        val scale = (size * GLASS_BOX_FRAC) / max(bw, bh)
        val cx = x0 + bw * 0.5f
        val cy = y0 + bh * 0.5f
        val outCanvas = Canvas(fitted)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        outCanvas.save()
        outCanvas.translate(size * 0.5f - cx * scale, size * 0.5f - cy * scale)
        outCanvas.scale(scale, scale)
        outCanvas.drawBitmap(raw, 0f, 0f, paint)
        outCanvas.restore()
    }
    raw.recycle()

    fitted.getPixels(pixels, 0, size, 0, 0, size, size)
    fitted.recycle()

    val alphaNorm = FloatArray(size * size)
    val colorBuf = ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder())
    for (i in pixels.indices) {
        val c = pixels[i]
        val a = (c ushr 24) and 0xFF
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        alphaNorm[i] = a / 255f
        // Explicitly premultiply RGB by alpha for mipmap-safe GL_RGBA8 sampling.
        colorBuf.put(((r * a + 127) / 255).toByte())
        colorBuf.put(((g * a + 127) / 255).toByte())
        colorBuf.put(((b * a + 127) / 255).toByte())
        colorBuf.put(a.toByte())
    }
    colorBuf.position(0)

    val sdfArray = computeSdfFromAlpha(alphaNorm, size)
    val sdfBuf = ByteBuffer.allocateDirect(sdfArray.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    sdfBuf.put(sdfArray)
    sdfBuf.position(0)

    return LogoTextures(size, sdfBuf, colorBuf).also { textureCache[cacheKey] = it }
}

private fun drawOpaclyMark(canvas: Canvas, canvasSize: Float, colorArgb: Int) {
    val margin = canvasSize * 0.1f
    val drawW = canvasSize - margin * 2f
    val aspect = 44f / 64f
    val drawH = drawW * aspect
    val left = margin
    val top = (canvasSize - drawH) * 0.5f
    val sx = drawW / 64f
    val sy = drawH / 44f
    val avgS = (sx + sy) * 0.5f

    val bayPath = Path().apply {
        moveTo(left + 55f * sx, top + 14f * sy)
        lineTo(left + 55f * sx, top + 11f * sy)
        cubicTo(
            left + 55f * sx, top + 7.686f * sy,
            left + 52.314f * sx, top + 5f * sy,
            left + 49f * sx, top + 5f * sy
        )
        lineTo(left + 13f * sx, top + 5f * sy)
        cubicTo(
            left + 9.686f * sx, top + 5f * sy,
            left + 7f * sx, top + 7.686f * sy,
            left + 7f * sx, top + 11f * sy
        )
        lineTo(left + 7f * sx, top + 33f * sy)
        cubicTo(
            left + 7f * sx, top + 36.314f * sy,
            left + 9.686f * sx, top + 39f * sy,
            left + 13f * sx, top + 39f * sy
        )
        lineTo(left + 49f * sx, top + 39f * sy)
        cubicTo(
            left + 52.314f * sx, top + 39f * sy,
            left + 55f * sx, top + 36.314f * sy,
            left + 55f * sx, top + 33f * sy
        )
        lineTo(left + 55f * sx, top + 30f * sy)
    }

    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorArgb
        style = Paint.Style.STROKE
        strokeWidth = 6.2f * avgS
        strokeCap = Paint.Cap.BUTT
        strokeJoin = Paint.Join.ROUND
    }
    canvas.drawPath(bayPath, strokePaint)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorArgb
        style = Paint.Style.FILL
    }
    val slotRect = RectF(
        left + 20f * sx,
        top + 19f * sy,
        left + 41f * sx,
        top + 25f * sy
    )
    canvas.drawRoundRect(slotRect, 1.5f * sx, 1.5f * sy, fillPaint)
    canvas.drawCircle(left + 55f * sx, top + 22f * sy, 3.6f * avgS, fillPaint)
}

/* ------------------------------------------------------------------ *
 * Spring timeline math (exact port from liquid-glass-logo-reveal.tsx)
 * ------------------------------------------------------------------ */

internal data class GlassFrameUniforms(
    val uPlateScale: Float,
    val uShapeN: Float,
    val uCornerN: Float,
    val uOptics: Float,
    val uPlateAlpha: Float,
    val uLogoHalf: Float,
    val uLogoOffX: Float,
    val uLogoOffY: Float,
    val uKeep: Float,
    val uSheen: Float,
    val uSweep: Float,
    val uLightAng: Float,
    val uBold: Float,
    val uBlur: Float,
    val uFrost: Float,
    val uPinch: Float,
    val uTilt: Float,
    val uDome: Float,
    val uDrop: Float,
    val uRim: Float,
    val uHalo: Float,
    val uShadow: Float,
    val uGhost: Float,
    val uRipR: Float,
    val uRipA: Float,
    val uBare: Float,
    val uReach: Float,
    val uCornerPull: Float,
    val uStreak: Float,
    val uWiden: Float,
    val uSlab: Float,
    val uEtaSpread: Float,
    val uFocus: Float,
    val uFocusK: Float,
    val uFocusSplit: Float,
    val uRimLine: Float,
    val uCornerOn: Float,
    val uGlow: Float,
    val uFaceDisp: Float,
    val uVivid: Float,
    val uDissolve: Float,
    val uDisp: Float,
    val uDouble: Float,
    val uBevelW: Float,
    val uSpec: Float,
    val uIconPlate: Float,
    val uUseColor: Float,
    val uLightScene: Float,
    val uLightGlass: Float,
    val uBgR: Float,
    val uBgG: Float,
    val uBgB: Float,
    val uPlateR: Float,
    val uPlateG: Float,
    val uPlateB: Float,
    val uLogoR: Float,
    val uLogoG: Float,
    val uLogoB: Float
)

private val reachCache = ConcurrentHashMap<String, Float>()

internal fun clamp01(x: Float): Float = when {
    x < 0f -> 0f
    x > 1f -> 1f
    else -> x
}

private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun smooth(a: Float, b: Float, x: Float): Float {
    val t = clamp01((x - a) / (b - a))
    return t * t * (3f - 2f * t)
}

private fun smoother(a: Float, b: Float, x: Float): Float {
    val t = clamp01((x - a) / (b - a))
    return t * t * t * (t * (t * 6f - 15f) + 10f)
}

private fun luminance(c: Color): Float = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

internal fun glassSpring(t: Float, response: Float, damping: Float): Float {
    if (t <= 0f) return 0f
    val w = (2.0 * PI) / response.toDouble()
    val td = t.toDouble()
    if (damping >= 1f) {
        return (1.0 - exp(-w * td) * (1.0 + w * td)).toFloat()
    }
    val dd = damping.toDouble()
    val wd = w * sqrt(1.0 - dd * dd)
    return (1.0 - exp(-dd * w * td) * (cos(wd * td) + (dd * w / wd) * sin(wd * td))).toFloat()
}

private fun timeToReach(level: Float, response: Float, damping: Float): Float {
    val key = "$level/$response/$damping"
    reachCache[key]?.let { return it }
    var lo = 0f
    var hi = 3f
    for (i in 0 until 40) {
        val mid = (lo + hi) * 0.5f
        if (glassSpring(mid, response, damping) < level) lo = mid else hi = mid
    }
    reachCache[key] = hi
    return hi
}

internal fun computeGlassFrame(t: Float, p: LiquidGlassSettings, outro: Float = 0f): GlassFrameUniforms {
    val tn = p.tuning
    val tx = tn.present
    val keep = if (p.keepPlate) 1f else 0f
    val damping = (1f - tn.bounce).coerceAtLeast(0.05f)
    val grow = glassSpring(t + 0.01f, tn.response, damping)
    val tl = timeToReach(0.85f, tn.response, damping) - 0.01f
    val tm = timeToReach(0.92f, tn.response, damping) - 0.01f
    val morph = glassSpring(t - tm, 0.4f, 1f)
    val drop = 1f - smooth(0.05f, 1f, morph)
    val appear = smooth(0f, 0.08f, t)
    val drift = tn.drift * glassSpring(t - 0.3f, 2.2f, 1f)
    val zoomIn = 0.25f * glassSpring(t, 0.7f, 1f) + 0.75f * smoother(0f, tn.glide, t)
    val settle = glassSpring(t - 0.5f, 2.4f, 1f)
    val exit = glassSpring(t - tx, 0.95f, 1f)
    val release = glassSpring(t - tx - 0.05f, 0.65f, 1f)
    val dome = 0.15f * tn.bulge * (1f - smooth(0.4f, 0.95f, grow))
    val view = (1f + (tn.startZoom - 1f) * (1f - zoomIn)) *
        (1f - 0.045f * settle) *
        mix(1f, p.finalScale, exit) *
        (1f - 0.06f * outro)
    val bandW = mix(tn.bevelWidth, max(tn.bevelWidth, 0.4f), drop)
    val plateScale = mix(tn.startSize, 1f, grow) *
        (1f + drift) *
        (1f + 0.14f * release * (1f - keep)) *
        (1f - keep * (0.03f * release + 0.06f * outro))
    val bg = p.background
    val glassBack = if (p.iconPlate) p.plateColor else bg

    return GlassFrameUniforms(
        uPlateScale = plateScale,
        uShapeN = mix(2f, tn.corner, morph),
        uCornerN = tn.corner,
        uOptics = 1f - smooth(0.55f, 1f, release),
        uPlateAlpha = if (keep > 0.5f) appear * (1f - outro) else appear * (1f - smooth(0.45f, 1f, release)),
        uLogoHalf = p.logoScale * view,
        uLogoOffX = p.logoOffsetX * view,
        uLogoOffY = p.logoOffsetY * view,
        uKeep = keep,
        uSheen = tn.sheen,
        uSweep = mix(-1.6f, 1.6f, smoother(0.9f, tx - 0.1f, t)),
        uLightAng = tn.lightTurn * smoother(0.4f, tx + 0.4f, t),
        uBold = tn.swell * 0.03f * (1f - zoomIn),
        uBlur = tn.focus * 0.05f * (1f - smooth(0.3f, 0.95f, grow)) + 0.03f * outro,
        uFrost = tn.focus * (1f - smooth(0.5f, 0.95f, grow)),
        uPinch = 0.38f * tn.stretch * smooth(0.1f, 0.9f, morph) * smooth(0.75f, 0.97f, zoomIn),
        uTilt = tn.tilt,
        uDome = dome,
        uDrop = drop,
        uRim = 1f + 0.8f * drop,
        uHalo = tn.halo * (0.5f + 0.5f * drop) * (1f - keep * release),
        uShadow = max(
            tn.shadow * smooth(0.45f, 0.8f, grow) * (1f - smooth(0f, 0.6f, morph)),
            0.8f * tn.shadow * keep * release
        ),
        uGhost = smooth(0f, 0.03f, t) * (1f - smooth(0.04f, 0.08f, t)),
        uRipR = 1f + 0.9f * max(0f, t - tl),
        uRipA = tn.ripple * smooth(tl, tl + 0.06f, t) * exp(-max(0f, t - tl) / 0.6f),
        uBare = (1f - keep) * smooth(tx - 0.25f, tx, t) * (1f - outro),
        uReach = bandW * plateScale,
        uCornerPull = tn.cornerPull,
        uStreak = tn.edgeSmear,
        uWiden = tn.cornerWidth,
        uSlab = 0.3f * tn.opticalDepth,
        uEtaSpread = 0.06f,
        uFocus = tn.cornerFocus,
        uFocusK = 1.0f,
        uFocusSplit = 0.056f * tn.colorBleed,
        uRimLine = 0.09f,
        uCornerOn = smooth(0.35f, 1f, morph),
        uGlow = 0.012f * tn.colorBleed,
        uFaceDisp = 0.012f * tn.dispersion,
        uVivid = 0.85f,
        uDissolve = release,
        uDisp = tn.dispersion,
        uDouble = tn.doubleBevel,
        uBevelW = bandW * (1f - release),
        uSpec = tn.specular,
        uIconPlate = if (p.iconPlate) 1f else 0f,
        uUseColor = if (p.originalColors) 1f else 0f,
        uLightScene = if (luminance(bg) > 0.5f) 1f else 0f,
        uLightGlass = if (luminance(glassBack) > 0.5f) 1f else 0f,
        uBgR = bg.red,
        uBgG = bg.green,
        uBgB = bg.blue,
        uPlateR = p.plateColor.red,
        uPlateG = p.plateColor.green,
        uPlateB = p.plateColor.blue,
        uLogoR = p.logoColor.red,
        uLogoG = p.logoColor.green,
        uLogoB = p.logoColor.blue
    )
}

/* ------------------------------------------------------------------ *
 * GLSL ES 3.00 Shader (exact optical pass)
 * ------------------------------------------------------------------ */

private const val GLASS_VERT = """#version 300 es
in vec2 aPos;
void main() { gl_Position = vec4(aPos, 0.0, 1.0); }"""

private const val GLASS_FRAG = """#version 300 es
precision highp float;
out vec4 outColor;

uniform vec2 uCenter;
uniform float uTile;
uniform sampler2D uSdf;
uniform sampler2D uCol;
uniform float uTexSize;
uniform float uBoxFrac;

uniform float uPlateScale;
uniform float uShapeN;
uniform float uCornerN;
uniform float uOptics;
uniform float uPlateAlpha;
uniform float uLogoHalf;
uniform vec2 uLogoOff;
uniform float uBold;
uniform float uBlur;
uniform float uFrost;
uniform float uDome;
uniform float uDrop;
uniform float uPinch;
uniform float uTilt;
uniform float uRim;
uniform float uHalo;
uniform float uShadow;
uniform float uGhost;
uniform float uRipR;
uniform float uRipA;
uniform float uBare;
uniform float uReach;
uniform float uCornerPull;
uniform float uStreak;
uniform float uWiden;
uniform float uSlab;
uniform float uEtaSpread;
uniform float uFocus;
uniform float uFocusK;
uniform float uFocusSplit;
uniform float uRimLine;
uniform float uCornerOn;
uniform float uDissolve;
uniform float uGlow;
uniform float uFaceDisp;
uniform float uVivid;

uniform float uDisp;
uniform float uDouble;
uniform float uBevelW;
uniform float uSpec;
uniform float uIconPlate;
uniform float uUseColor;
uniform float uLightScene;
uniform float uLightGlass;
uniform float uKeep;
uniform float uSheen;
uniform float uSweep;
uniform float uLightAng;

uniform vec3 uBg;
uniform vec3 uPlateCol;
uniform vec3 uLogoCol;

float px;

vec2 rot(vec2 v, float a) { float c = cos(a), s = sin(a); return vec2(c * v.x - s * v.y, s * v.x + c * v.y); }

vec4 logoAt(vec2 q, float blur, float aa) {
  float L = uLogoHalf;
  float k = 0.5 * uBoxFrac / max(L, 1e-4);
  vec2 uv = vec2(0.5 + (q.x - uLogoOff.x) * k, 0.5 - (q.y - uLogoOff.y) * k);
  float d = texture(uSdf, uv).r / k;
  float w = 0.75 * aa + blur;
  float a = 1.0 - smoothstep(-w, w, d - uBold * L);
  vec3 c = uLogoCol;
  if (uUseColor > 0.5) {
    float lod = log2(max(1.0, w * k * uTexSize));
    vec4 c0 = textureLod(uCol, uv, lod);
    vec4 c1 = textureLod(uCol, uv, lod + 3.0);
    vec4 c2 = textureLod(uCol, uv, 7.0);
    c = c2.rgb / max(c2.a, 1e-4);
    c = mix(c, c1.rgb / max(c1.a, 1e-4), smoothstep(0.0, 0.06, c1.a));
    c = mix(c, c0.rgb / max(c0.a, 1e-4), smoothstep(0.02, 0.3, c0.a));
  }
  return vec4(c, a);
}

float shape(vec2 p, float scale, float n, out vec2 nOut, out float g, out vec2 dg) {
  vec2 pp = p / max(scale, 1e-4);
  vec2 a = max(abs(pp), vec2(1e-6));
  g = pow(pow(a.x, n) + pow(a.y, n), 1.0 / n);
  dg = sign(pp) * pow(a, vec2(n - 1.0)) * pow(max(g, 1e-6), 1.0 - n);
  float dgl = max(length(dg), 1e-6);
  nOut = dg / dgl;
  return (g - 1.0) / dgl * scale;
}

float contourRadius(vec2 p, float scale, float n) {
  vec2 a = max(abs(p / max(scale, 1e-4)), vec2(1e-4));
  vec2 a1 = pow(a, vec2(n - 1.0));
  vec2 a2 = pow(a, vec2(n - 2.0));
  float k = (n - 1.0) * (a2.x * a1.y * a1.y + a2.y * a1.x * a1.x) / pow(max(dot(a1, a1), 1e-30), 1.5);
  return scale / max(k, 1e-3);
}

vec2 refractSample(float x, float bwF, float eta, float R, vec2 dirOut, vec2 p, float dome, float offMul) {
  float u = clamp(1.0 - x, 0.0, 0.995);
  float safeEta = max(eta, 1.01);
  float th = asin(u), thr = asin(clamp(u / safeEta, -0.999, 0.999));
  float z = uSlab + bwF * sqrt(max(1.0 - u * u, 0.0));
  float off = offMul * z * tan(th - thr);
  off = off / (1.0 + off / max(6.0 * R, 1e-4));
  return p - (dirOut * off + p * dome) * uOptics;
}

float gauss(float x, float c, float w) { float d = (x - c) / w; return exp(-0.5 * d * d); }
float band(float x, float a, float b, float w) { return smoothstep(a - w, a, x) * (1.0 - smoothstep(b, b + w, x)); }

float bump(float x, float c, float w) { float d = (x - c) / w; return exp(-0.5 * d * d); }
vec3 spectrum(float x) {
  return vec3(bump(x, 0.34, 0.2) + 0.08 * bump(x, 0.93, 0.05), bump(x, 0.58, 0.1), bump(x, 0.8, 0.11));
}

float hash(vec2 p) { return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453); }

void main() {
  px = 2.0 / max(uTile, 1.0);
  vec2 p = (gl_FragCoord.xy - uCenter) * px;

  vec4 lg = logoAt(p, uBlur, px);
  vec3 plain = mix(uBg, lg.rgb, lg.a * uBare);

  vec2 nOut, dg; float g;
  float sd = shape(p, uPlateScale, uShapeN, nOut, g, dg);
  float s = -sd;
  float bw = max(uBevelW, 0.004) * uPlateScale;
  float x = clamp(s / bw, 0.0, 1.0);
  float R = contourRadius(p, uPlateScale, uShapeN);
  vec2 pq = p * p;
  float diag = 4.0 * pq.x * pq.y / max((pq.x + pq.y) * (pq.x + pq.y), 1e-6);
  float tilt = mix(1.0 - uTilt, 1.0, smoothstep(-0.02, 0.02, p.x * p.y));
  float pinchPart = uPinch * min(g * g, 1.0) * diag * diag * tilt;
  float dome = uDome * (1.0 - min(g * g, 1.0)) + pinchPart;
  vec2 dirOut = normalize(mix(nOut, p / max(length(p), 1e-4), 0.2));
  float cornerness = max(smoothstep(0.1, 0.9, 4.0 * nOut.x * nOut.x * nOut.y * nOut.y), smoothstep(0.15, 0.75, diag));
  float offMul = 1.0 + 0.4 * max(uCornerPull - 1.0, 0.0) * tilt * cornerness * uCornerOn;
  vec2 focus = sign(p) * (pow(0.5, 1.0 / uShapeN) - uFocus * 0.70710678) * uPlateScale;
  float focusW = tilt * cornerness * uOptics * uCornerOn;
  float bwF = max(uReach, 0.004) * (1.0 + uWiden * tilt * cornerness * uCornerOn);
  float xf = clamp(s / bwF, 0.0, 1.0);
  vec2 qc = refractSample(xf, bwF, 1.5, R, dirOut, p, dome, offMul);
  float foot = max(max(length(dFdx(qc)), length(dFdy(qc))), 0.25 * px);

  vec3 bg = uBg;
  vec3 lift = mix(uBg + vec3(0.06), mix(uBg, vec3(1.0), 0.55), uLightScene);
  if (uGhost > 0.001) {
    vec2 gn, gdg; float gg;
    float gsd = shape(p, 1.0, uCornerN, gn, gg, gdg);
    bg = mix(bg, lift, uGhost * 0.12 * (1.0 - smoothstep(-0.16, 0.14, gsd)));
    bg *= 1.0 - uGhost * 0.03 * uLightScene * exp(-max(gsd, 0.0) / 0.12) * step(0.0, gsd);
  }
  float outside = max(sd, 0.0);
  if (uRipA > 0.001) {
    float d0 = (uRipR - 1.0) * uPlateScale;
    float rx = (sd - d0) / 0.022;
    float ring = exp(-rx * rx);
    bg += uRipA * ring * (0.04 * (0.55 + 0.45 * dot(nOut, normalize(vec2(-0.5, 0.8))))) * mix(0.5, 1.0, uLightScene);
    bg -= uRipA * 0.016 * uLightScene * exp(-(rx - 1.6) * (rx - 1.6));
  }
  float shadowFall = max(sd, 0.0) / max(0.9 * uPlateScale, 1e-4);
  bg *= 1.0 - uShadow * 0.03 * exp(-shadowFall * shadowFall) * step(0.0, sd);
  vec3 haloCol = mix(vec3(0.62, 0.69, 0.80), vec3(1.0), uLightScene);
  bg = mix(bg, haloCol, clamp(uHalo * (0.30 * exp(-outside / max(0.025 * uPlateScale, 1e-4)) + 0.07 * exp(-outside / max(0.12 * uPlateScale, 1e-4))), 0.0, 1.0) * step(0.0, sd));

  vec3 col = bg;
  float soft = px + uBlur * 0.8 + 0.06 * uDissolve * (1.0 - uKeep) * uPlateScale;
  if (sd < soft) {
    float y1 = clamp(1.0 - x, 0.0, 1.0);
    const float K = 2.6;
    float base1 = max(1.0 - pow(max(y1, 1e-6), K), 1e-4);
    float db = min(pow(max(y1, 1e-6), K - 1.0) * pow(base1, 1.0 / K - 1.0), 25.0);
    float s1 = bw * 0.62;
    float w2 = bw * 0.22;
    float t2 = clamp((s - s1) / max(w2, 1e-4), -1.0, 1.0);
    float dh2 = uDouble * bw * 0.16;
    float dd = dh2 * 0.5 * cos(t2 * 1.5707963) * 1.5707963 / max(w2, 1e-4) * step(abs(t2), 0.999);
    vec2 gDome = -uDome * 2.0 * g * dg * step(g, 1.0);
    vec2 grad = -(db + dd) * nOut + gDome;

    vec3 back = mix(uBg, uPlateCol, uIconPlate);
    vec3 liftG = mix(back + vec3(0.06), mix(back, vec3(1.0), 0.55), uLightGlass);
    float rblur = uBlur + 0.05 * length(qc - p) + min(uGlow * uOptics * (1.0 - xf) * foot / px, 0.04);

    float cornerW = smoothstep(0.1, 0.9, 4.0 * nOut.x * nOut.x * nOut.y * nOut.y);
    float streak = 0.35 * uStreak * bw * mix(0.15, 1.0, cornerW) * pow(max(1.0 - xf, 0.0), 1.5) * uOptics;
    vec2 tangent = vec2(-nOut.y, nOut.x);
    vec3 acc = vec3(0.0), wsum = vec3(0.0);
    for (int i = 0; i < 20; i++) {
      float lam = (float(i) + 0.5) / 20.0;
      float c = uDisp * (1.0 - 2.0 * lam);
      vec2 along = tangent * (streak * 2.0 * (fract(float(i) * 0.618034 + 0.31) - 0.5));
      float cf = uDisp * (1.0 - 2.0 * lam) * (lam > 0.5 ? 1.0 : 0.5);
      vec2 sp = refractSample(xf, bwF, 1.5 + uEtaSpread * c, R, dirOut, p + along,
                              dome + pinchPart * 0.3 * c, offMul);
      vec2 focusL = focus - sign(p) * (0.70710678 * uFocusSplit * c * uPlateScale);
      float wFocus = pow(max(1.0 - xf, 0.0), uFocusK) * smoothstep(0.0, max(uRimLine * (1.0 + 0.6 * c), 1e-4), xf);
      sp = mix(sp, mix(p + along, focusL, wFocus), focusW);
      float faceOnly = smoothstep(0.7, 1.0, xf) * uOptics;
      sp *= 1.0 + uFaceDisp * cf * faceOnly;
      vec4 l = logoAt(sp, rblur + 0.12 * streak + uFaceDisp * 0.5 * max(c, 0.0) * faceOnly, foot);
      vec3 w = spectrum(lam);
      acc += mix(back, l.rgb, l.a) * w;
      wsum += w;
    }
    vec3 trans = acc / max(wsum, vec3(1e-4));
    float tl = dot(trans, vec3(0.2126, 0.7152, 0.0722));
    trans = clamp(tl + (trans - tl) * (1.0 + uVivid * uOptics), 0.0, 1.0);
    float hazeLum = dot(trans, vec3(0.2126, 0.7152, 0.0722));
    float hazeGate = mix(1.0 - smoothstep(0.25, 0.75, hazeLum), smoothstep(0.25, 0.75, hazeLum), uLightGlass);
    trans = mix(trans, liftG, uFrost * 0.45 * hazeGate);

    float glassAmt = pow(max(1.0 - uDissolve, 0.0), 1.5);
    float lit = uSpec * glassAmt;
    vec3 rimCol = mix(vec3(0.80, 0.87, 0.97), vec3(1.0), uLightGlass);

    float sc = uPlateScale;
    float tLum = dot(trans, vec3(0.2126, 0.7152, 0.0722));
    float lightOnly = smoothstep(0.35, 0.85, tLum);
    float hw = smoothstep(-0.85, 0.5, dot(nOut, rot(vec2(0.5, 0.866), uLightAng)));
    float tileBand = band(s, 0.016 * sc, 0.075 * sc, 0.022 * sc);
    float dropBand = (1.0 - smoothstep(0.06 * sc, 0.13 * sc, s)) * smoothstep(0.0, 0.004 * sc, s);
    float glow = mix(0.32 * tileBand, 0.75 * dropBand, uDrop) * lightOnly;
    float edgeLine = gauss(s, 0.005 * sc, 0.0045 * sc);
    float lip = gauss(s, 0.15 * sc, 0.007 * sc) * uDouble * (1.0 - uDrop);
    vec3 lightGlass = mix(trans, vec3(1.0), glow * glassAmt);
    lightGlass += (0.075 * hw * edgeLine + 0.06 * (0.4 + 0.6 * hw) * lip) * lit;
    lightGlass *= 1.0 - 0.05 * (1.0 - hw) * edgeLine * glassAmt * (1.0 - uDrop);
    lightGlass = mix(lightGlass, vec3(1.0), 0.55 * uDrop * glassAmt * edgeLine);

    vec3 Nl = normalize(vec3(-grad, 1.0));
    float edge = max(1.0 - Nl.z, 0.0);
    vec2 ldir = rot(normalize(vec2(-0.62, 0.78)), uLightAng);
    float side = dot(nOut, ldir);
    float fres = pow(edge, 1.5);
    vec3 rim = rimCol * fres * (0.35 + 0.65 * max(side, -side * 0.8)) * uRim * 0.65;
    vec3 Hv = normalize(normalize(vec3(-0.45, 0.6, 0.66)) + vec3(0.0, 0.0, 1.0));
    float spc = pow(max(dot(Nl, Hv), 0.0), 140.0) * 0.8 * smoothstep(0.0, 0.25, y1);
    vec3 darkGlass = trans * (1.0 - 0.25 * fres) + (rim + vec3(spc)) * lit;
    darkGlass = mix(darkGlass, rimCol, uDrop * 0.4 * uSpec * (1.0 - smoothstep(0.0, max(0.1 * uPlateScale, 1e-4), s)));
    vec3 glass = mix(darkGlass, lightGlass, uLightGlass);

    float sweepD = dot(p / max(uPlateScale, 1e-4), normalize(vec2(0.8, 0.6))) - uSweep;
    float sheen = uSheen * glassAmt * exp(-sweepD * sweepD / 0.03) * (0.55 + 0.45 * (1.0 - x));
    glass = mix(glass, vec3(1.0), sheen * mix(0.22, 0.42, uLightGlass));

    float cov = clamp(0.5 - sd / max(soft, 1e-4), 0.0, 1.0);
    col = mix(bg, glass, cov);
  }

  vec3 outc = mix(plain, col, uPlateAlpha);
  outc += (hash(gl_FragCoord.xy) - 0.5) / 255.0;
  outColor = vec4(outc, 1.0);
}"""

/* ------------------------------------------------------------------ *
 * OpenGL ES 3.0 Renderer
 * ------------------------------------------------------------------ */

private class LiquidGlassRenderer(
    @Volatile var settings: LiquidGlassSettings,
    @Volatile var loop: Boolean,
    @Volatile var speed: Float,
    @Volatile var density: Float,
    @Volatile var reducedMotion: Boolean,
    private val onRevealComplete: () -> Unit,
    private val onGlFailure: () -> Unit
) : GLSurfaceView.Renderer {

    private var program = 0
    private var sdfTex = 0
    private var colTex = 0
    private var vbo = 0
    private var hasLogo = false
    private var pendingTextures: LogoTextures? = null
    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var failed = false

    private var animTime = 0f
    private var pauseLeft = 0f
    private var outro = 0f
    private var playing = true
    private var notifiedComplete = false
    private var lastFrameNanos = 0L

    // Cached uniform locations (zero allocations per frame).
    private var uCenter = -1
    private var uTile = -1
    private var uSdf = -1
    private var uCol = -1
    private var uTexSize = -1
    private var uBoxFrac = -1
    private var uPlateScale = -1
    private var uShapeN = -1
    private var uCornerN = -1
    private var uOptics = -1
    private var uPlateAlpha = -1
    private var uLogoHalf = -1
    private var uLogoOff = -1
    private var uBold = -1
    private var uBlur = -1
    private var uFrost = -1
    private var uDome = -1
    private var uDrop = -1
    private var uPinch = -1
    private var uTilt = -1
    private var uRim = -1
    private var uHalo = -1
    private var uShadow = -1
    private var uGhost = -1
    private var uRipR = -1
    private var uRipA = -1
    private var uBare = -1
    private var uReach = -1
    private var uCornerPull = -1
    private var uStreak = -1
    private var uWiden = -1
    private var uSlab = -1
    private var uEtaSpread = -1
    private var uFocus = -1
    private var uFocusK = -1
    private var uFocusSplit = -1
    private var uRimLine = -1
    private var uCornerOn = -1
    private var uDissolve = -1
    private var uGlow = -1
    private var uFaceDisp = -1
    private var uVivid = -1
    private var uDisp = -1
    private var uDouble = -1
    private var uBevelW = -1
    private var uSpec = -1
    private var uIconPlate = -1
    private var uUseColor = -1
    private var uLightScene = -1
    private var uLightGlass = -1
    private var uKeep = -1
    private var uSheen = -1
    private var uSweep = -1
    private var uLightAng = -1
    private var uBg = -1
    private var uPlateCol = -1
    private var uLogoCol = -1

    fun setTextures(textures: LogoTextures) {
        pendingTextures = textures
        if (!reducedMotion) {
            animTime = 0f
            pauseLeft = 0f
            outro = 0f
            playing = true
            notifiedComplete = false
        } else {
            animTime = 1.4f
            playing = false
        }
        lastFrameNanos = SystemClock.elapsedRealtimeNanos()
    }

    fun replay() {
        animTime = 0f
        pauseLeft = 0f
        outro = 0f
        playing = true
        notifiedComplete = false
        lastFrameNanos = SystemClock.elapsedRealtimeNanos()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            val vert = compileShader(GLES30.GL_VERTEX_SHADER, GLASS_VERT)
            val frag = compileShader(GLES30.GL_FRAGMENT_SHADER, GLASS_FRAG)
            program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vert)
            GLES30.glAttachShader(program, frag)
            GLES30.glLinkProgram(program)
            GLES30.glDeleteShader(vert)
            GLES30.glDeleteShader(frag)

            val linked = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linked, 0)
            if (linked[0] == 0) {
                val info = GLES30.glGetProgramInfoLog(program)
                GLES30.glDeleteProgram(program)
                program = 0
                error("GL program link failed: $info")
            }

            GLES30.glUseProgram(program)
            val quad = ByteBuffer.allocateDirect(6 * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f))
                    position(0)
                }
            val bufs = IntArray(1)
            GLES30.glGenBuffers(1, bufs, 0)
            vbo = bufs[0]
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 6 * 4, quad, GLES30.GL_STATIC_DRAW)
            val posLoc = GLES30.glGetAttribLocation(program, "aPos")
            GLES30.glEnableVertexAttribArray(posLoc)
            GLES30.glVertexAttribPointer(posLoc, 2, GLES30.GL_FLOAT, false, 0, 0)

            cacheUniformLocations()

            val texIds = IntArray(2)
            GLES30.glGenTextures(2, texIds, 0)
            sdfTex = texIds[0]
            colTex = texIds[1]
            GLES30.glUniform1i(uSdf, 0)
            GLES30.glUniform1i(uCol, 1)

            lastFrameNanos = SystemClock.elapsedRealtimeNanos()
            hasLogo = false
            val pending = pendingTextures
            if (pending != null) {
                pendingTextures = null
                uploadTextures(pending)
                lastFrameNanos = SystemClock.elapsedRealtimeNanos()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Liquid glass GL init failed, switching to Compose fallback", t)
            failed = true
            onGlFailure()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = max(1, width)
        surfaceHeight = max(1, height)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        val p = settings
        val bg = p.background
        if (failed || program == 0) {
            GLES30.glClearColor(bg.red, bg.green, bg.blue, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }

        val pending = pendingTextures
        if (pending != null) {
            pendingTextures = null
            uploadTextures(pending)
            lastFrameNanos = SystemClock.elapsedRealtimeNanos()
        }

        if (!hasLogo) {
            GLES30.glClearColor(bg.red, bg.green, bg.blue, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            return
        }

        val now = SystemClock.elapsedRealtimeNanos()
        val dt = ((now - lastFrameNanos) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
        lastFrameNanos = now

        val end = p.endTime
        if (playing) {
            if (pauseLeft > 0f) {
                pauseLeft -= dt
                outro = clamp01(1f - pauseLeft / GLASS_OUTRO_SECONDS)
                if (pauseLeft <= 0f) {
                    pauseLeft = 0f
                    outro = 0f
                    animTime = 0f
                }
            } else {
                animTime += dt * speed
                if (animTime >= end) {
                    animTime = end
                    if (loop) {
                        pauseLeft = max(0.05f, p.hold) + GLASS_OUTRO_SECONDS
                    } else {
                        playing = false
                        if (!notifiedComplete) {
                            notifiedComplete = true
                            onRevealComplete()
                        }
                    }
                }
            }
        }

        val dpr = density.coerceIn(1f, 3f)
        val cw = surfaceWidth / dpr
        val ch = surfaceHeight / dpr
        val tileDp = min(p.tileSizeDp, min(cw, ch) / 1.75f)
        val tilePx = tileDp * dpr
        val fr = computeGlassFrame(min(animTime, end), p, outro)

        GLES30.glUseProgram(program)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES30.glUniform2f(uCenter, surfaceWidth * 0.5f, surfaceHeight * 0.5f)
        GLES30.glUniform1f(uTile, tilePx)
        GLES30.glUniform1f(uTexSize, GLASS_TEX_SIZE.toFloat())
        GLES30.glUniform1f(uBoxFrac, GLASS_BOX_FRAC)

        GLES30.glUniform1f(uPlateScale, fr.uPlateScale)
        GLES30.glUniform1f(uShapeN, fr.uShapeN)
        GLES30.glUniform1f(uCornerN, fr.uCornerN)
        GLES30.glUniform1f(uOptics, fr.uOptics)
        GLES30.glUniform1f(uPlateAlpha, fr.uPlateAlpha)
        GLES30.glUniform1f(uLogoHalf, fr.uLogoHalf)
        GLES30.glUniform2f(uLogoOff, fr.uLogoOffX, fr.uLogoOffY)
        GLES30.glUniform1f(uBold, fr.uBold)
        GLES30.glUniform1f(uBlur, fr.uBlur)
        GLES30.glUniform1f(uFrost, fr.uFrost)
        GLES30.glUniform1f(uDome, fr.uDome)
        GLES30.glUniform1f(uDrop, fr.uDrop)
        GLES30.glUniform1f(uPinch, fr.uPinch)
        GLES30.glUniform1f(uTilt, fr.uTilt)
        GLES30.glUniform1f(uRim, fr.uRim)
        GLES30.glUniform1f(uHalo, fr.uHalo)
        GLES30.glUniform1f(uShadow, fr.uShadow)
        GLES30.glUniform1f(uGhost, fr.uGhost)
        GLES30.glUniform1f(uRipR, fr.uRipR)
        GLES30.glUniform1f(uRipA, fr.uRipA)
        GLES30.glUniform1f(uBare, fr.uBare)
        GLES30.glUniform1f(uReach, fr.uReach)
        GLES30.glUniform1f(uCornerPull, fr.uCornerPull)
        GLES30.glUniform1f(uStreak, fr.uStreak)
        GLES30.glUniform1f(uWiden, fr.uWiden)
        GLES30.glUniform1f(uSlab, fr.uSlab)
        GLES30.glUniform1f(uEtaSpread, fr.uEtaSpread)
        GLES30.glUniform1f(uFocus, fr.uFocus)
        GLES30.glUniform1f(uFocusK, fr.uFocusK)
        GLES30.glUniform1f(uFocusSplit, fr.uFocusSplit)
        GLES30.glUniform1f(uRimLine, fr.uRimLine)
        GLES30.glUniform1f(uCornerOn, fr.uCornerOn)
        GLES30.glUniform1f(uDissolve, fr.uDissolve)
        GLES30.glUniform1f(uGlow, fr.uGlow)
        GLES30.glUniform1f(uFaceDisp, fr.uFaceDisp)
        GLES30.glUniform1f(uVivid, fr.uVivid)
        GLES30.glUniform1f(uDisp, fr.uDisp)
        GLES30.glUniform1f(uDouble, fr.uDouble)
        GLES30.glUniform1f(uBevelW, fr.uBevelW)
        GLES30.glUniform1f(uSpec, fr.uSpec)
        GLES30.glUniform1f(uIconPlate, fr.uIconPlate)
        GLES30.glUniform1f(uUseColor, fr.uUseColor)
        GLES30.glUniform1f(uLightScene, fr.uLightScene)
        GLES30.glUniform1f(uLightGlass, fr.uLightGlass)
        GLES30.glUniform1f(uKeep, fr.uKeep)
        GLES30.glUniform1f(uSheen, fr.uSheen)
        GLES30.glUniform1f(uSweep, fr.uSweep)
        GLES30.glUniform1f(uLightAng, fr.uLightAng)
        GLES30.glUniform3f(uBg, fr.uBgR, fr.uBgG, fr.uBgB)
        GLES30.glUniform3f(uPlateCol, fr.uPlateR, fr.uPlateG, fr.uPlateB)
        GLES30.glUniform3f(uLogoCol, fr.uLogoR, fr.uLogoG, fr.uLogoB)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun uploadTextures(textures: LogoTextures) {
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sdfTex)
        textures.sdf.position(0)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R16F,
            textures.size, textures.size, 0,
            GLES30.GL_RED, GLES30.GL_FLOAT, textures.sdf
        )
        applyClampParams(GLES30.GL_LINEAR)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colTex)
        textures.colorPremulRgba.position(0)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
            textures.size, textures.size, 0,
            GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, textures.colorPremulRgba
        )
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        applyClampParams(GLES30.GL_LINEAR_MIPMAP_LINEAR)

        val err = GLES30.glGetError()
        if (err != GLES30.GL_NO_ERROR) {
            Log.w(TAG, "GL texture upload error 0x${Integer.toHexString(err)}; using fallback")
            failed = true
            onGlFailure()
            return
        }
        hasLogo = true
    }

    private fun applyClampParams(minFilter: Int) {
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, minFilter)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val info = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            error("GL shader compile failed ($type): $info")
        }
        return shader
    }

    private fun cacheUniformLocations() {
        fun loc(name: String) = GLES30.glGetUniformLocation(program, name)
        uCenter = loc("uCenter")
        uTile = loc("uTile")
        uSdf = loc("uSdf")
        uCol = loc("uCol")
        uTexSize = loc("uTexSize")
        uBoxFrac = loc("uBoxFrac")
        uPlateScale = loc("uPlateScale")
        uShapeN = loc("uShapeN")
        uCornerN = loc("uCornerN")
        uOptics = loc("uOptics")
        uPlateAlpha = loc("uPlateAlpha")
        uLogoHalf = loc("uLogoHalf")
        uLogoOff = loc("uLogoOff")
        uBold = loc("uBold")
        uBlur = loc("uBlur")
        uFrost = loc("uFrost")
        uDome = loc("uDome")
        uDrop = loc("uDrop")
        uPinch = loc("uPinch")
        uTilt = loc("uTilt")
        uRim = loc("uRim")
        uHalo = loc("uHalo")
        uShadow = loc("uShadow")
        uGhost = loc("uGhost")
        uRipR = loc("uRipR")
        uRipA = loc("uRipA")
        uBare = loc("uBare")
        uReach = loc("uReach")
        uCornerPull = loc("uCornerPull")
        uStreak = loc("uStreak")
        uWiden = loc("uWiden")
        uSlab = loc("uSlab")
        uEtaSpread = loc("uEtaSpread")
        uFocus = loc("uFocus")
        uFocusK = loc("uFocusK")
        uFocusSplit = loc("uFocusSplit")
        uRimLine = loc("uRimLine")
        uCornerOn = loc("uCornerOn")
        uDissolve = loc("uDissolve")
        uGlow = loc("uGlow")
        uFaceDisp = loc("uFaceDisp")
        uVivid = loc("uVivid")
        uDisp = loc("uDisp")
        uDouble = loc("uDouble")
        uBevelW = loc("uBevelW")
        uSpec = loc("uSpec")
        uIconPlate = loc("uIconPlate")
        uUseColor = loc("uUseColor")
        uLightScene = loc("uLightScene")
        uLightGlass = loc("uLightGlass")
        uKeep = loc("uKeep")
        uSheen = loc("uSheen")
        uSweep = loc("uSweep")
        uLightAng = loc("uLightAng")
        uBg = loc("uBg")
        uPlateCol = loc("uPlateCol")
        uLogoCol = loc("uLogoCol")
    }
}

/* ------------------------------------------------------------------ *
 * Compose integration helpers
 * ------------------------------------------------------------------ */

private fun supportsOpenGlEs3(context: Context): Boolean = try {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    (am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0) >= 0x30000
} catch (_: Throwable) {
    false
}

private fun isReducedMotion(context: Context): Boolean = try {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f
    ) == 0f
} catch (_: Throwable) {
    false
}

/**
 * Full-bleed Liquid Glass Logo Reveal composable backed by a single OpenGL ES 3.0 fragment pass.
 * Automatically degrades to a smooth Compose fallback when OpenGL ES 3.0 is unavailable (e.g.
 * legacy devices or JVM unit tests) or when reduced motion is enabled.
 */
@Composable
fun LiquidGlassLogoReveal(
    modifier: Modifier = Modifier,
    look: LiquidGlassLook = if (OpaclyTheme.colors.isDark) LiquidGlassLook.DARK else LiquidGlassLook.LIGHT,
    background: Color? = null,
    logoColor: Color? = null,
    plateColor: Color? = null,
    iconPlate: Boolean? = null,
    keepPlate: Boolean? = null,
    originalColors: Boolean? = null,
    tileSize: Dp? = null,
    logoScale: Float? = null,
    finalScale: Float? = null,
    loop: Boolean = false,
    hold: Float? = null,
    speed: Float = 1f,
    tuning: LiquidGlassTuning? = null,
    label: String = "OPACLY",
    replayOnTap: Boolean = false,
    onRevealComplete: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnComplete by rememberUpdatedState(onRevealComplete)

    val base = remember(look) { LiquidGlassSettings.forLook(look) }
    val settings = remember(
        base, background, logoColor, plateColor, iconPlate, keepPlate,
        originalColors, tileSize, logoScale, finalScale, hold, tuning
    ) {
        base.copy(
            background = background ?: base.background,
            logoColor = logoColor ?: base.logoColor,
            plateColor = plateColor ?: base.plateColor,
            iconPlate = iconPlate ?: base.iconPlate,
            keepPlate = keepPlate ?: base.keepPlate,
            originalColors = originalColors ?: base.originalColors,
            tileSizeDp = tileSize?.value ?: base.tileSizeDp,
            logoScale = logoScale ?: base.logoScale,
            finalScale = finalScale ?: base.finalScale,
            hold = hold ?: base.hold,
            tuning = tuning ?: base.tuning
        )
    }

    val reducedMotion = remember(context) { isReducedMotion(context) }
    var useFallback by remember(context) { mutableStateOf(!supportsOpenGlEs3(context) || reducedMotion) }
    var glView by remember { mutableStateOf<GLSurfaceView?>(null) }

    val renderer = remember(context) {
        LiquidGlassRenderer(
            settings = settings,
            loop = loop,
            speed = speed,
            density = density,
            reducedMotion = reducedMotion,
            onRevealComplete = {
                glView?.post { currentOnComplete() } ?: currentOnComplete()
            },
            onGlFailure = {
                glView?.post { useFallback = true } ?: run { useFallback = true }
            }
        )
    }

    LaunchedEffect(settings, loop, speed, density, reducedMotion) {
        renderer.settings = settings
        renderer.loop = loop
        renderer.speed = speed
        renderer.density = density
        renderer.reducedMotion = reducedMotion
    }

    LaunchedEffect(settings.logoColor, useFallback) {
        if (useFallback) return@LaunchedEffect
        val textures = withContext(Dispatchers.Default) {
            buildOpaclyLogoTextures(GLASS_TEX_SIZE, settings.logoColor.toArgb())
        }
        val view = glView
        if (view != null) {
            view.queueEvent { renderer.setTextures(textures) }
        } else {
            renderer.setTextures(textures)
        }
    }

    DisposableEffect(lifecycleOwner, glView, useFallback) {
        if (useFallback) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glView?.onResume()
                Lifecycle.Event.ON_PAUSE -> glView?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    Box(
        modifier = modifier
            .background(settings.background)
            .semantics {
                contentDescription = label
                role = Role.Image
            }
            .then(
                if (replayOnTap && !useFallback) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        glView?.queueEvent { renderer.replay() }
                    }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (useFallback) {
            FallbackReveal(
                settings = settings,
                reducedMotion = reducedMotion,
                loop = loop,
                onRevealComplete = currentOnComplete
            )
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    GLSurfaceView(ctx).apply {
                        setEGLContextClientVersion(3)
                        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
                        preserveEGLContextOnPause = true
                        setRenderer(renderer)
                        renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                        glView = this
                    }
                },
                update = { view ->
                    glView = view
                },
                onRelease = {
                    glView = null
                }
            )
        }
    }
}

@Composable
private fun FallbackReveal(
    settings: LiquidGlassSettings,
    reducedMotion: Boolean,
    loop: Boolean,
    onRevealComplete: () -> Unit
) {
    val alpha = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val scale = remember { Animatable(if (reducedMotion) 1f else 1.25f) }

    LaunchedEffect(reducedMotion, loop) {
        if (reducedMotion) {
            delay(450L)
            if (!loop) onRevealComplete()
            return@LaunchedEffect
        }
        alpha.animateTo(1f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        scale.animateTo(1f, tween(durationMillis = 900, easing = FastOutSlowInEasing))
        delay(650L)
        if (!loop) onRevealComplete()
    }

    Box(
        modifier = Modifier
            .size((settings.tileSizeDp * settings.logoScale * settings.finalScale).dp)
            .alpha(alpha.value)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
        contentAlignment = Alignment.Center
    ) {
        OpaclyLogo(
            size = OpaclyLogoSize.LG,
            framed = false,
            showWordmark = false
        )
    }
}

/**
 * Full-screen edge-to-edge launch overlay that plays the Liquid Glass Logo Reveal while the
 * application initializes underneath, then fades out cleanly once both the reveal animation
 * finishes (or the user taps after readiness) and [isAppReady] becomes true.
 */
@Composable
fun LiquidGlassWelcomeOverlay(
    isAppReady: Boolean,
    visible: Boolean,
    onDismissed: () -> Unit,
    modifier: Modifier = Modifier
) {
    var animationFinished by remember { mutableStateOf(false) }
    val colors = OpaclyTheme.colors
    val look = if (colors.isDark) LiquidGlassLook.DARK else LiquidGlassLook.LIGHT

    LaunchedEffect(animationFinished, isAppReady, visible) {
        if (visible && animationFinished && isAppReady) {
            onDismissed()
        }
    }

    // Safety cap so a stalled frame callback can never block entry to the loaded app.
    LaunchedEffect(visible, isAppReady) {
        if (visible && isAppReady) {
            delay(5_000L)
            onDismissed()
        }
    }

    AnimatedVisibility(
        visible = visible,
        exit = fadeOut(animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LiquidGlassLogoReveal(
                look = look,
                background = colors.canvasEditorial,
                loop = false,
                replayOnTap = false,
                label = "OPACLY welcome animation",
                onRevealComplete = { animationFinished = true },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("liquid_glass_welcome_overlay")
                    .clickable(
                        enabled = isAppReady,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissed
                    )
            )
            if (isAppReady) {
                Surface(
                    shape = io.opacly.app.ui.theme.OpaclyShapes.ButtonShapeSmall,
                    color = colors.surfaceDefault.copy(alpha = 0.82f),
                    border = BorderStroke(1.dp, colors.borderDefault),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 12.dp, end = 16.dp)
                        .testTag("welcome_skip_button")
                        .clickable(onClick = onDismissed)
                ) {
                    Text(
                        text = "SKIP",
                        fontFamily = io.opacly.app.ui.theme.JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        letterSpacing = 1.2.sp,
                        color = colors.textPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

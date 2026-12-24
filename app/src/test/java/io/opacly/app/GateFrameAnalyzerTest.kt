package io.opacly.app

import android.app.Application
import android.graphics.ImageFormat
import android.graphics.Rect
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.opacly.app.data.security.GateCodeDecoder
import io.opacly.app.ui.scanner.processCameraFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.nio.ByteBuffer

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class GateFrameAnalyzerTest {
    private val reader = GateCodeDecoder.createReader()
    private val crop = Rect(20, 12, 186, 134)
    private val width = crop.right
    private val height = crop.bottom

    // Only model the public CameraX getters used by the analyzer. No native image is needed.
    private inline fun <reified T> proxy(crossinline value: (String) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            value(method.name)
        } as T

    private fun analyze(
        payload: String? = "0123",
        rotation: Int = 0,
        pixelStride: Int = 1,
        region: Rect = crop,
        truncated: Boolean = false,
        busy: Boolean = false,
        brokenPlane: Boolean = false
    ): List<String> {
        val offset = 7
        val stride = width * pixelStride + 13
        val last = offset + (height - 1) * stride + (width - 1) * pixelStride
        val bytes = ByteArray(last + 1) { 0x7F }
        if (payload != null) {
            val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, crop.width(), crop.height())
            for (y in 0 until crop.height()) {
                for (x in 0 until crop.width()) {
                    val index = offset + (crop.top + y) * stride + (crop.left + x) * pixelStride
                    bytes[index] = if (matrix[x, y]) 0.toByte() else 0xFF.toByte()
                }
            }
        }
        val length = bytes.size - offset - (if (truncated) 1 else 0)
        val buffer = ByteBuffer.wrap(bytes, offset, length).asReadOnlyBuffer()
        val plane = proxy<ImageProxy.PlaneProxy> {
            when (it) {
                "getRowStride" -> stride
                "getPixelStride" -> pixelStride
                "getBuffer" -> if (brokenPlane) error("Frame invalidated") else buffer
                else -> throw AssertionError(it)
            }
        }
        val info = proxy<ImageInfo> {
            if (it == "getRotationDegrees") rotation else throw AssertionError(it)
        }
        var closes = 0
        val frame = proxy<ImageProxy> {
            if (busy && it != "close") throw AssertionError("A busy analyzer accessed the frame")
            when (it) {
                "getWidth" -> width
                "getHeight" -> height
                "getFormat" -> ImageFormat.YUV_420_888
                "getPlanes" -> arrayOf(plane)
                "getCropRect" -> region
                "getImageInfo" -> info
                "close" -> { closes++; null }
                else -> throw AssertionError(it)
            }
        }
        val submitted = mutableListOf<String>()
        processCameraFrame(frame, reader, { !busy }) {
            assertEquals(1, closes)
            submitted.add(it)
        }
        assertEquals(1, closes)
        assertEquals(offset, buffer.position())
        return submitted
    }

    @Test
    fun croppedPaddedFramesDecodeAndCloseAtEverySensorRotation() {
        for (stride in listOf(1, 2)) {
            for (angle in listOf(0, 90, 180, 270)) {
                assertEquals(listOf("0123"), analyze(rotation = angle, pixelStride = stride))
            }
        }
    }

    @Test
    fun ignoredAndInvalidFramesCloseWithoutSubmitting() {
        assertTrue(analyze(busy = true).isEmpty())
        assertTrue(analyze(payload = null).isEmpty())
        assertTrue(analyze(payload = "unrelated-qr-content").isEmpty())
        assertTrue(analyze(rotation = 45).isEmpty())
        assertTrue(analyze(region = Rect(0, 0, crop.left, crop.top)).isEmpty())
        assertTrue(analyze(region = Rect(0, 0, width + 1, height)).isEmpty())
        assertTrue(analyze(truncated = true).isEmpty())
    }

    @Test
    fun invalidatedPlaneClosesAndNextFrameStillDecodes() {
        assertTrue(analyze(brokenPlane = true).isEmpty())
        assertEquals(listOf("0123"), analyze())
    }
}

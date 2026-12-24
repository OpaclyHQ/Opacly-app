package io.opacly.app.ui.scanner

import android.graphics.ImageFormat
import android.graphics.Rect
import androidx.camera.core.ImageProxy
import com.google.zxing.MultiFormatReader
import io.opacly.app.data.security.GateCodeDecoder

internal fun processCameraFrame(
    imageProxy: ImageProxy,
    reader: MultiFormatReader,
    shouldDecode: () -> Boolean,
    onDecoded: (String) -> Unit
) {
    val code = try {
        if (!shouldDecode() || imageProxy.format != ImageFormat.YUV_420_888) return
        val crop = imageProxy.cropRect
        val pixels = imageProxy.copyLuminance(crop) ?: return
        GateCodeDecoder.decodeLuminanceFrame(
            pixels, crop.width(), crop.height(), imageProxy.imageInfo.rotationDegrees, reader
        )
    } catch (_: RuntimeException) {
        // A malformed or invalidated camera buffer must not terminate the analyzer.
        null
    } finally {
        imageProxy.close()
    }
    if (code != null) onDecoded(code)
}

private fun ImageProxy.copyLuminance(crop: Rect): ByteArray? {
    if (crop.isEmpty || crop.left < 0 || crop.top < 0 || crop.right > width || crop.bottom > height) return null
    val y = planes.firstOrNull() ?: return null
    val rowStride = y.rowStride
    val pixelStride = y.pixelStride
    if (pixelStride <= 0 || (width - 1L) * pixelStride >= rowStride) return null

    // Respect the plane's position and limit. The last row may omit trailing padding.
    val source = y.buffer.slice()
    val last = (crop.bottom - 1L) * rowStride + (crop.right - 1L) * pixelStride
    if (last >= source.limit()) return null

    val w = crop.width()
    val packed = ByteArray(w * crop.height())
    for (row in 0 until crop.height()) {
        val start = (crop.top + row) * rowStride + crop.left * pixelStride
        if (pixelStride == 1) {
            source.position(start)
            source.get(packed, row * w, w)
        } else {
            for (column in 0 until w) {
                packed[row * w + column] = source.get(start + column * pixelStride)
            }
        }
    }
    return packed
}

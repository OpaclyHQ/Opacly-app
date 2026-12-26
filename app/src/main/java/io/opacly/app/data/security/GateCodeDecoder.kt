package io.opacly.app.data.security

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * Pure-Kotlin / ZXing QR code frame decoder and gate code input validator.
 * Keeps frame decoding strictly separate from server/repository gate authorization.
 */
object GateCodeDecoder {
    private val MANUAL_OTP_REGEX = Regex("[0-9]{4}")
    private val GATE_PASS_REGEX = Regex("PKV-[A-Z0-9]{4,16}|OPACLY:GATE:[A-Za-z0-9][A-Za-z0-9_.-]*:[0-9]{4}")

    fun isValidManualOtp(input: String): Boolean = MANUAL_OTP_REGEX.matches(input.trim())

    fun normalizeManualOtp(input: String): String? {
        val trimmed = input.trim()
        return trimmed.takeIf { isValidManualOtp(it) }
    }

    fun isValidScannedGateCode(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.length <= 128 && (MANUAL_OTP_REGEX.matches(trimmed) || GATE_PASS_REGEX.matches(trimmed))
    }

    fun createReader(): MultiFormatReader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true
            )
        )
    }

    /**
     * Decodes a YUV_420_888 luminance plane (or packed grayscale buffer) at 0/90/180/270 deg.
     */
    fun decodeLuminanceFrame(
        yPlaneBytes: ByteArray,
        width: Int,
        height: Int,
        rotationDegrees: Int = 0,
        reader: MultiFormatReader = createReader()
    ): String? {
        if (width <= 0 || height <= 0 || width.toLong() * height > yPlaneBytes.size) return null
        if (rotationDegrees !in 0..270 || rotationDegrees % 90 != 0) return null

        val rotated = rotateLuminance(yPlaneBytes, width, height, rotationDegrees)
        val targetWidth = if (rotationDegrees % 180 == 0) width else height
        val targetHeight = if (rotationDegrees % 180 == 0) height else width

        val source = PlanarYUVLuminanceSource(
            rotated,
            targetWidth,
            targetHeight,
            0,
            0,
            targetWidth,
            targetHeight,
            false
        )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return try {
            val result = reader.decodeWithState(bitmap)?.text?.trim()
            result?.takeIf { isValidScannedGateCode(it) }
        } catch (_: NotFoundException) {
            null
        } catch (_: RuntimeException) {
            null
        } finally {
            reader.reset()
        }
    }

    internal fun rotateLuminance(
        data: ByteArray,
        width: Int,
        height: Int,
        rotationDegrees: Int
    ): ByteArray {
        val norm = ((rotationDegrees % 360) + 360) % 360
        if (norm == 0) return data

        val out = ByteArray(width * height)
        when (norm) {
            90 -> {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        out[x * height + (height - 1 - y)] = data[y * width + x]
                    }
                }
            }
            180 -> {
                val total = width * height
                for (i in 0 until total) {
                    out[total - 1 - i] = data[i]
                }
            }
            270 -> {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        out[(width - 1 - x) * height + y] = data[y * width + x]
                    }
                }
            }
            else -> return data
        }
        return out
    }
}

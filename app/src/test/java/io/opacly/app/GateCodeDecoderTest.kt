package io.opacly.app

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.opacly.app.data.security.GateCodeDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GateCodeDecoderTest {

    @Test
    fun manualOtpValidationAcceptsOnlyFourDigits() {
        assertTrue(GateCodeDecoder.isValidManualOtp("0429"))
        assertTrue(GateCodeDecoder.isValidManualOtp(" 9182 "))
        assertEquals("9182", GateCodeDecoder.normalizeManualOtp(" 9182 "))

        assertFalse(GateCodeDecoder.isValidManualOtp(""))
        assertFalse(GateCodeDecoder.isValidManualOtp("123"))
        assertFalse(GateCodeDecoder.isValidManualOtp("12345"))
        assertFalse(GateCodeDecoder.isValidManualOtp("12AB"))
        assertFalse(GateCodeDecoder.isValidManualOtp("XXXX"))
    }

    @Test
    fun scannedGateCodeValidationRejectsPlaceholdersAndBlank() {
        assertFalse(GateCodeDecoder.isValidScannedGateCode(""))
        assertFalse(GateCodeDecoder.isValidScannedGateCode("   "))
        assertFalse(GateCodeDecoder.isValidScannedGateCode("XXXX"))
        assertFalse(GateCodeDecoder.isValidScannedGateCode("YYYY"))

        assertTrue(GateCodeDecoder.isValidScannedGateCode("4821"))
        assertTrue(GateCodeDecoder.isValidScannedGateCode("OPACLY:GATE:LOT-7:9912"))
    }

    @Test
    fun decodesGeneratedQrLuminanceAtZeroAndNinetyDegreesWithStridePadding() {
        val payload = "4821"
        val size = 128
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size)

        // Include rowStride > width to verify padding alignment handling
        val rowStride = size + 16
        val yPlane = ByteArray(rowStride * size) { 0xFF.toByte() }
        for (y in 0 until size) {
            for (x in 0 until size) {
                yPlane[y * rowStride + x] = if (matrix[x, y]) 0x00.toByte() else 0xFF.toByte()
            }
        }

        assertEquals(
            payload,
            GateCodeDecoder.decodeLuminanceFrame(
                luminance = yPlane,
                width = size,
                height = size,
                rowStride = rowStride,
                rotationDegrees = 0
            )
        )

        // Compact 90-degree rotated luminance frame
        val compact = ByteArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                compact[y * size + x] = if (matrix[x, y]) 0x00.toByte() else 0xFF.toByte()
            }
        }
        val rotated90 = GateCodeDecoder.rotateLuminance(compact, size, size, 90)
        assertEquals(
            payload,
            GateCodeDecoder.decodeLuminanceFrame(
                luminance = rotated90,
                width = size,
                height = size,
                rowStride = size,
                rotationDegrees = 270
            )
        )
    }

    @Test
    fun noiseFrameReturnsNullSafelyWithoutThrowing() {
        val blankFrame = ByteArray(96 * 96) { 0x80.toByte() }
        assertNull(
            GateCodeDecoder.decodeLuminanceFrame(
                luminance = blankFrame,
                width = 96,
                height = 96,
                rowStride = 96,
                rotationDegrees = 0
            )
        )
    }
}

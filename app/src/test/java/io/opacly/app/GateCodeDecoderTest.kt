package io.opacly.app

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.opacly.app.data.security.GateCodeDecoder
import org.junit.Assert.assertArrayEquals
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
        assertTrue(GateCodeDecoder.isValidScannedGateCode("PKV-AB1299"))
        assertTrue(GateCodeDecoder.isValidScannedGateCode("OPACLY:GATE:LOT-7:9912"))
    }

    @Test
    fun decodesGeneratedQrLuminanceAtZeroAndNinetyDegrees() {
        val payload = "4821"
        val size = 128
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size)

        val yPlane = ByteArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                yPlane[y * size + x] = if (matrix[x, y]) 0x00.toByte() else 0xFF.toByte()
            }
        }

        assertEquals(
            payload,
            GateCodeDecoder.decodeLuminanceFrame(
                yPlaneBytes = yPlane,
                width = size,
                height = size,
                rotationDegrees = 0
            )
        )

        val rotated90 = GateCodeDecoder.rotateLuminance(yPlane, size, size, 90)
        assertEquals(
            payload,
            GateCodeDecoder.decodeLuminanceFrame(
                yPlaneBytes = rotated90,
                width = size,
                height = size,
                rotationDegrees = 270
            )
        )
    }

    @Test
    fun noiseFrameReturnsNullSafelyWithoutThrowing() {
        val blankFrame = ByteArray(96 * 96) { 0x80.toByte() }
        assertNull(
            GateCodeDecoder.decodeLuminanceFrame(
                yPlaneBytes = blankFrame,
                width = 96,
                height = 96,
                rotationDegrees = 0
            )
        )
    }

    @Test
    fun malformedPayloadsCannotBecomeGateProofs() {
        assertEquals("0007", GateCodeDecoder.normalizeManualOtp("0007"))
        assertNull(GateCodeDecoder.normalizeManualOtp("１２３４"))
        for (input in listOf(
            "unrelated-qr-content", "https://example.test", "OPACLY:GATE::0123",
            "OPACLY:GATE:LOT-7:99123", "OPACLY:GATE:LOT-7:ABCD", "PKV-123",
            "OPACLY:GATE:" + "A".repeat(128) + ":0001"
        )) assertFalse(GateCodeDecoder.isValidScannedGateCode(input))
    }

    @Test
    fun sensorRotationMapsEveryPixelInARectangle() {
        // ZXing also reads sideways symbols. Check the transform independently of QR detection.
        val pixels = byteArrayOf(1, 2, 3, 4, 5, 6)
        assertArrayEquals(pixels, GateCodeDecoder.rotateLuminance(pixels, 3, 2, 0))
        assertArrayEquals(byteArrayOf(4, 1, 5, 2, 6, 3), GateCodeDecoder.rotateLuminance(pixels, 3, 2, 90))
        assertArrayEquals(byteArrayOf(6, 5, 4, 3, 2, 1), GateCodeDecoder.rotateLuminance(pixels, 3, 2, 180))
        assertArrayEquals(byteArrayOf(3, 6, 2, 5, 1, 4), GateCodeDecoder.rotateLuminance(pixels, 3, 2, 270))
        assertNull(GateCodeDecoder.decodeLuminanceFrame(pixels, 3, 2, 45))
        assertNull(GateCodeDecoder.decodeLuminanceFrame(pixels, Int.MAX_VALUE, 2, 90))
    }
}

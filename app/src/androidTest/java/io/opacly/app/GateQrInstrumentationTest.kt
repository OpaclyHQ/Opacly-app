package io.opacly.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.opacly.app.data.security.GateCodeDecoder
import io.opacly.app.ui.scanner.GateSubmissionGuard
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GateQrInstrumentationTest {
    @Test
    fun knownQrFramesSubmitOnceAcrossRotationsAndInvalidSymbolsDoNotSubmit() {
        val reader = GateCodeDecoder.createReader()
        val guard = GateSubmissionGuard()
        val submissions = mutableListOf<String>()
        for (payload in listOf("unrelated-qr-content", "OPACLY:GATE:LOT-7:0123")) {
            val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 192, 144)
            val plane = ByteArray(matrix.width * matrix.height) { index ->
                if (matrix[index % matrix.width, index / matrix.width]) 0.toByte() else 0xFF.toByte()
            }
            for (angle in listOf(0, 90, 180, 270)) {
                val code = GateCodeDecoder.decodeLuminanceFrame(plane, matrix.width, matrix.height, angle, reader)
                assertEquals(if (payload.startsWith("OPACLY:")) payload else null, code)
                if (code != null && guard.tryStart(code)) submissions.add(code)
            }
        }
        assertEquals(listOf("OPACLY:GATE:LOT-7:0123"), submissions)
    }
}

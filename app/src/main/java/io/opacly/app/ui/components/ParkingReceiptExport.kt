package io.opacly.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import io.opacly.app.data.Booking
import io.opacly.app.data.formatInr
import io.opacly.app.data.inrMinor
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Sanitizes receipt filename segments to safe ASCII alphanumerics, dashes, and underscores.
 */
internal fun sanitizeReceiptFilename(raw: String, fallback: String = "pass"): String {
    val cleaned = raw
        .trim()
        .replace(Regex("[^a-zA-Z0-9_-]+"), "-")
        .trim('-')
        .take(48)
    return cleaned.ifEmpty { fallback }
}

/**
 * Renders a crisp 3x HiDPI serrated thermal-paper receipt matching the OPACLY web
 * `receiptExport.js` digital twin using zero external dependencies.
 */
internal fun renderReceiptBitmap(
    booking: Booking,
    listingName: String,
    listingAddress: String? = null,
    escrowLabel: String? = null
): Bitmap {
    val scale = 3f
    val cardW = 320f
    val margin = 18f
    val padX = 24f
    val innerW = cardW - padX * 2f

    val safeStore = listingName.ifBlank { "OPACLY Parking" }.take(60)
    val safeAddress = listingAddress?.trim().orEmpty().ifBlank { "Verified Smart Parking" }.take(90)
    val reference = booking.serverId?.takeIf { it > 0L }?.let { "#$it" } ?: "LOCAL-${booking.id}"
    val vehicle = booking.vehicleNo.ifBlank { "No vehicle added" }
    val amountLabel = inrMinor(booking.amount)?.let(::formatInr) ?: "Amount unavailable"
    val paymentLabel = booking.paymentStatus?.uppercase() ?: "UNCONFIRMED"
    val otpValue = booking.entryOtp.trim().takeIf { it.length == 6 && it.all(Char::isDigit) }

    val rows = buildList {
        add("REFERENCE" to reference)
        add("STATUS" to booking.status)
        if (booking.dateStr.isNotBlank()) add("DATE" to booking.dateStr)
        add("WINDOW" to "${booking.fromTime} to ${booking.toTime}")
        add("VEHICLE" to vehicle)
        add("PAYMENT" to paymentLabel)
        if (otpValue != null) add("ENTRY OTP" to otpValue)
        if (escrowLabel != null) add("ESCROW" to escrowLabel)
    }

    val paperH = 290f + rows.size * 22f + (if (safeAddress.length > 36) 16f else 0f)
    val totalW = ((cardW + margin * 2f) * scale).toInt()
    val totalH = ((paperH + margin * 2f) * scale).toInt()

    val bitmap = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(scale, scale)

    // Neutral presentation mat
    canvas.drawColor(android.graphics.Color.rgb(0xE7, 0xEB, 0xF0))

    // Serrated thermal paper path
    val paperPath = buildZigzagPath(margin, margin, cardW, paperH, 10f, 6f)
    val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, margin, 0f, margin + paperH,
            intArrayOf(
                android.graphics.Color.rgb(0xF3, 0xEE, 0xE2),
                android.graphics.Color.rgb(0xFF, 0xFD, 0xF8),
                android.graphics.Color.rgb(0xF7, 0xF3, 0xE8)
            ),
            floatArrayOf(0f, 0.38f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawPath(paperPath, paperPaint)

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.8f
        color = android.graphics.Color.argb(38, 0x2A, 0x29, 0x26)
    }
    canvas.drawPath(paperPath, borderPaint)

    val left = margin + padX
    val right = margin + cardW - padX
    val centerX = margin + cardW / 2f
    val ink = android.graphics.Color.rgb(0x2A, 0x29, 0x26)
    val muted = android.graphics.Color.rgb(0x59, 0x55, 0x4E)
    val teal = android.graphics.Color.rgb(0x0D, 0x94, 0x88)

    val stampPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = teal
        textSize = 9f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textSize = 18f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    val addrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = muted
        textSize = 10.5f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
    }
    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = muted
        textSize = 10.5f
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
    }
    val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textSize = 10.5f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val totalLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textSize = 13f
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val totalValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textSize = 16f
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(95, 0x2A, 0x29, 0x26)
        strokeWidth = 1f
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
    }

    var y = margin + 32f
    canvas.drawText("OPACLY · VERIFIED PASS", centerX, y, stampPaint)
    y += 22f
    canvas.drawText(safeStore, centerX, y, titlePaint)
    y += 18f
    canvas.drawText(safeAddress.take(44), centerX, y, addrPaint)
    if (safeAddress.length > 44) {
        y += 14f
        canvas.drawText(safeAddress.drop(44), centerX, y, addrPaint)
    }
    y += 14f
    canvas.drawLine(left, y, right, y, dashPaint)
    y += 20f

    rows.forEach { (k, v) ->
        canvas.drawText(k, left, y, labelPaint)
        canvas.drawText(v, right, y, valPaint)
        y += 22f
    }

    y += 2f
    canvas.drawLine(left, y, right, y, dashPaint)
    y += 26f
    canvas.drawText("TOTAL", left, y, totalLabelPaint)
    canvas.drawText(amountLabel, right, y, totalValPaint)
    y += 22f

    // Deterministic barcode matching ReceiptPrinter
    val seed = reference.fold(7) { h, c -> (h * 31 + c.code) % 9973 }
    val barPaint = Paint().apply { color = ink }
    val barUnit = innerW / 220f
    val widths = floatArrayOf(1.3f, 2.6f, 1.3f, 3.2f, 0f, 2f)
    val bcTop = y
    val bcH = 34f
    for (i in 0 until 55) {
        val bw = widths[(i * 13 + seed + ((i * i) % 7)) % 6]
        if (bw > 0f) {
            val bx = left + i * 4f * barUnit
            canvas.drawRect(bx, bcTop, bx + bw * barUnit, bcTop + bcH, barPaint)
        }
    }
    y = bcTop + bcH + 20f

    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = muted
        textSize = 10f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
    }
    canvas.drawText("Present gate QR or OTP at entry and exit", centerX, y, footerPaint)
    y += 16f
    footerPaint.textSize = 8.5f
    footerPaint.color = android.graphics.Color.argb(140, 0x2A, 0x29, 0x26)
    canvas.drawText("Thank you for parking with OPACLY", centerX, y, footerPaint)

    return bitmap
}

internal fun renderReceiptPngBytes(
    booking: Booking,
    listingName: String,
    listingAddress: String? = null,
    escrowLabel: String? = null
): ByteArray {
    val bmp = renderReceiptBitmap(booking, listingName, listingAddress, escrowLabel)
    return ByteArrayOutputStream().use { out ->
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        out.toByteArray()
    }
}

internal fun renderReceiptPdfBytes(
    booking: Booking,
    listingName: String,
    listingAddress: String? = null,
    escrowLabel: String? = null
): ByteArray {
    val bmp = renderReceiptBitmap(booking, listingName, listingAddress, escrowLabel)
    val pageW = 360
    val pageH = max(240, (bmp.height.toFloat() / max(1, bmp.width) * pageW).toInt())
    val doc = PdfDocument()
    return try {
        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
        val page = doc.startPage(pageInfo)
        val dest = android.graphics.Rect(0, 0, pageW, pageH)
        page.canvas.drawBitmap(bmp, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
        doc.finishPage(page)
        ByteArrayOutputStream().use { out ->
            doc.writeTo(out)
            out.toByteArray()
        }
    } finally {
        doc.close()
        bmp.recycle()
    }
}

private fun buildZigzagPath(x: Float, y: Float, w: Float, h: Float, toothW: Float, toothH: Float): Path {
    val teeth = max(4, (w / toothW).toInt())
    val step = w / teeth
    return Path().apply {
        moveTo(x, y + toothH)
        for (i in 0 until teeth) {
            lineTo(x + step * (i + 0.5f), y)
            lineTo(x + step * (i + 1f), y + toothH)
        }
        lineTo(x + w, y + h - toothH)
        for (i in teeth - 1 downTo 0) {
            lineTo(x + step * (i + 0.5f), y + h)
            lineTo(x + step * i, y + h - toothH)
        }
        close()
    }
}

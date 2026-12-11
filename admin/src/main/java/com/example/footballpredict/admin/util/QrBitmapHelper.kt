package com.example.footballpredict.admin.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Generates razor-sharp QR code [Bitmap]s with proper white quiet zones and exact
 * integer module scaling so every black/white module has identical pixel dimensions.
 */
object QrBitmapHelper {
    fun createQrBitmap(
        content: String,
        sizePx: Int = 768,
        errorCorrectionLevel: ErrorCorrectionLevel = ErrorCorrectionLevel.L
    ): Bitmap? {
        if (content.isBlank()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 2,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to errorCorrectionLevel
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
            val mw = matrix.width
            val mh = matrix.height
            val scale = maxOf(1, sizePx / maxOf(mw, mh))
            val outW = mw * scale
            val outH = mh * scale
            val pixels = IntArray(outW * outH)
            for (y in 0 until mh) {
                for (x in 0 until mw) {
                    val color = if (matrix[x, y]) Color.BLACK else Color.WHITE
                    val baseY = y * scale
                    val baseX = x * scale
                    for (dy in 0 until scale) {
                        val rowOffset = (baseY + dy) * outW + baseX
                        for (dx in 0 until scale) {
                            pixels[rowOffset + dx] = color
                        }
                    }
                }
            }
            val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.RGB_565)
            bmp.setPixels(pixels, 0, outW, 0, 0, outW, outH)
            bmp
        }.getOrNull()
    }
}

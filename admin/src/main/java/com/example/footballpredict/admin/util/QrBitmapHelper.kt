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
        sizePx: Int = 512,
        errorCorrectionLevel: ErrorCorrectionLevel = ErrorCorrectionLevel.L
    ): Bitmap? {
        if (content.isBlank()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 4,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to errorCorrectionLevel
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
            val mw = matrix.width
            val mh = matrix.height
            val maxDim = maxOf(mw, mh)
            val scale = maxOf(1, (sizePx + maxDim - 1) / maxDim)
            val outW = mw * scale
            val outH = mh * scale
            val pixels = IntArray(outW * outH)
            for (y in 0 until mh) {
                val firstRowStart = y * scale * outW
                for (x in 0 until mw) {
                    val color = if (matrix[x, y]) Color.BLACK else Color.WHITE
                    val colStart = firstRowStart + x * scale
                    java.util.Arrays.fill(pixels, colStart, colStart + scale, color)
                }
                for (dy in 1 until scale) {
                    System.arraycopy(pixels, firstRowStart, pixels, firstRowStart + dy * outW, outW)
                }
            }
            val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.RGB_565)
            bmp.setPixels(pixels, 0, outW, 0, 0, outW, outH)
            bmp
        }.getOrNull()
    }
}

package com.example.footballpredict.admin.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Generates crisp QR code [Bitmap]s without per-pixel scaling loops.
 * Encoding with width=0, height=0 produces the minimal 1-px-per-module [BitMatrix],
 * fills a single IntArray with [Bitmap.setPixels], and scales with nearest-neighbor.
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
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to errorCorrectionLevel
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
            val mw = matrix.width
            val mh = matrix.height
            val pixels = IntArray(mw * mh)
            for (y in 0 until mh) {
                val offset = y * mw
                for (x in 0 until mw) {
                    pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            val raw = Bitmap.createBitmap(mw, mh, Bitmap.Config.RGB_565)
            raw.setPixels(pixels, 0, mw, 0, 0, mw, mh)
            if (mw >= sizePx) {
                raw
            } else {
                val scaled = Bitmap.createScaledBitmap(raw, sizePx, sizePx, false)
                if (scaled !== raw) raw.recycle()
                scaled
            }
        }.getOrNull()
    }
}

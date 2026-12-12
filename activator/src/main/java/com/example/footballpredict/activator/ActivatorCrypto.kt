package com.example.footballpredict.activator

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec

object ActivatorCrypto {

    // PKCS#8 ECDSA P-256 private key lives ONLY in the offline Activator companion app.
    // The Admin app embeds ONLY the matching X.509 public key and cannot mint activation codes.
    private const val ECDSA_PRIVATE_KEY_B64 =
        "MEECAQAwEwYHKoZIzj0CAQYIKoZIzj0DAQcEJzAlAgEBBCBJHeSesIisy+S68VMhkXMU5y3ujjufYvlzcltIVj1FZA=="

    const val REG_PREFIX = "FP_ADMIN_REG:"
    const val ACT_PREFIX = "FP_ADMIN_ACT:"

    private fun loadPrivateKey(): PrivateKey {
        val keyBytes = Base64.decode(ECDSA_PRIVATE_KEY_B64, Base64.DEFAULT)
        val spec = PKCS8EncodedKeySpec(keyBytes)
        return KeyFactory.getInstance("EC").generatePrivate(spec)
    }

    data class ParsedRegistration(
        val deviceId: String,
        val deviceName: String?
    )

    fun parseRegistrationInfo(raw: String): ParsedRegistration? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith(ACT_PREFIX, ignoreCase = true)) return null

        // Check for embedded FP_ADMIN_REG:... token anywhere inside pasted text (e.g. from SMS/WhatsApp)
        val regIdx = trimmed.indexOf(REG_PREFIX, ignoreCase = true)
        if (regIdx >= 0) {
            val afterPrefix = trimmed.substring(regIdx + REG_PREFIX.length)
                .lineSequence()
                .firstOrNull()
                ?.trim()
                .orEmpty()
            if (afterPrefix.isNotEmpty()) {
                val pipeIdx = afterPrefix.indexOf('|')
                return if (pipeIdx >= 0) {
                    val id = afterPrefix.substring(0, pipeIdx).trim()
                    val name = afterPrefix.substring(pipeIdx + 1).trim().takeIf { it.isNotEmpty() }
                    id.takeIf { it.isNotEmpty() }?.let { ParsedRegistration(it, name) }
                } else {
                    ParsedRegistration(afterPrefix, null)
                }
            }
        }

        // Handle multi-line or labeled copy-paste like "Device: Pixel 9\nSerial ID: abc123"
        val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var labeledId: String? = null
        var labeledName: String? = null
        lines.forEach { line ->
            when {
                line.startsWith("Serial ID:", ignoreCase = true) -> {
                    labeledId = line.substringAfter(":").trim().takeIf { it.isNotEmpty() }
                }
                line.startsWith("ID:", ignoreCase = true) -> {
                    labeledId = line.substringAfter(":").trim().takeIf { it.isNotEmpty() }
                }
                line.startsWith("Device:", ignoreCase = true) -> {
                    labeledName = line.substringAfter(":").trim().takeIf { it.isNotEmpty() }
                }
                line.startsWith("Device Name:", ignoreCase = true) -> {
                    labeledName = line.substringAfter(":").trim().takeIf { it.isNotEmpty() }
                }
            }
        }
        if (labeledId != null) {
            return ParsedRegistration(labeledId, labeledName)
        }

        val singleLine = lines.firstOrNull().orEmpty()
        if (singleLine.isEmpty()) return null
        val pipeIdx = singleLine.indexOf('|')
        return if (pipeIdx >= 0) {
            val id = singleLine.substring(0, pipeIdx).trim()
            val name = singleLine.substring(pipeIdx + 1).trim().takeIf { it.isNotEmpty() }
            id.takeIf { it.isNotEmpty() }?.let { ParsedRegistration(it, name) }
        } else {
            ParsedRegistration(singleLine, labeledName)
        }
    }

    fun parseRegistrationPayload(raw: String): String? {
        return parseRegistrationInfo(raw)?.deviceId
    }

    fun generateActivationKey(deviceId: String): String {
        val normalized = deviceId.trim()
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(loadPrivateKey())
        signer.update("ADMIN_ACTIVATE:$normalized".toByteArray(Charsets.UTF_8))
        val derSig = signer.sign()
        val p1363Sig = derToP1363(derSig)
        return Base64.encodeToString(p1363Sig, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun buildActivationQrPayload(deviceId: String): String {
        return "$ACT_PREFIX${generateActivationKey(deviceId)}"
    }

    private fun derToP1363(der: ByteArray): ByteArray {
        if (der.size < 8 || der[0] != 0x30.toByte()) return der
        var idx = 2
        if ((der[1].toInt() and 0x80) != 0) {
            idx = 2 + (der[1].toInt() and 0x7F)
        }
        if (idx >= der.size || der[idx] != 0x02.toByte()) return der
        val rLen = der[idx + 1].toInt() and 0xFF
        val rStart = idx + 2
        val sTagIdx = rStart + rLen
        if (sTagIdx + 1 >= der.size || der[sTagIdx] != 0x02.toByte()) return der
        val sLen = der[sTagIdx + 1].toInt() and 0xFF
        val sStart = sTagIdx + 2

        val out = ByteArray(64)
        copyUnsignedComponent(der, rStart, rLen, out, 0)
        copyUnsignedComponent(der, sStart, sLen, out, 32)
        return out
    }

    private fun copyUnsignedComponent(src: ByteArray, srcPos: Int, srcLen: Int, dst: ByteArray, dstPos: Int) {
        var offset = srcPos
        var len = srcLen
        while (len > 32 && offset < src.size && src[offset] == 0.toByte()) {
            offset++
            len--
        }
        val copyLen = len.coerceAtMost(32)
        val targetStart = dstPos + (32 - copyLen)
        System.arraycopy(src, offset + (len - copyLen), dst, targetStart, copyLen)
    }

    fun createQrBitmap(content: String, width: Int = 560, height: Int = 560): Bitmap? {
        return try {
            val writer = QRCodeWriter()
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
                EncodeHintType.MARGIN to 2
            )
            val bitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, width, height, hints)
            val bmp = createBitmap(width, height, Bitmap.Config.RGB_565)
            for (x in 0 until width) {
                for (y in 0 until height) {
                    bmp[x, y] = if (bitMatrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }
}

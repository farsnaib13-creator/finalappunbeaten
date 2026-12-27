package com.example.footballpredict.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class SafeClipboardCopyResult(
    val copied: Boolean,
    val compressed: Boolean = false,
    val tooLargeForClipboard: Boolean = false,
    val errorMessage: String? = null
)

object FncFileCodec {
    const val GZIP_TEXT_PREFIX = "FNCZ:"
    private const val COMPRESS_THRESHOLD_CHARS = 24_000
    // Conservative ceiling well below Android's 1 MB Binder IPC buffer across all OEMs
    const val SAFE_CLIPBOARD_MAX_CHARS = 240_000
    private const val MAX_DECOMPRESSED_BYTES = 12 * 1024 * 1024

    fun writeFncFile(file: File, jsonObject: JSONObject) {
        val rawJson = jsonObject.toString()
        val encoded = Base64.encodeToString(rawJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        file.writeText(encoded)
    }

    fun readFncFile(file: File): JSONObject {
        return decodeFncString(file.readText())
    }

    /**
     * Compresses large JSON payloads with GZIP+Base64 (`FNCZ:` prefix) so copying
     * hundreds of predictions stays tiny and never hits Android's Binder TransactionTooLargeException.
     */
    fun encodeForClipboard(rawJson: String): Pair<String, Boolean> {
        if (rawJson.length <= COMPRESS_THRESHOLD_CHARS) {
            return rawJson to false
        }
        val compressedBytes = gzipCompress(rawJson.toByteArray(Charsets.UTF_8))
        val encoded = GZIP_TEXT_PREFIX + Base64.encodeToString(compressedBytes, Base64.NO_WRAP)
        return if (encoded.length < rawJson.length) {
            encoded to true
        } else {
            rawJson to false
        }
    }

    /**
     * Copies a payload string to Android's clipboard safely without ever crashing on
     * TransactionTooLargeException or OEM Binder limits.
     */
    fun copyPayloadToClipboardSafely(
        context: Context,
        label: String,
        rawJson: String
    ): SafeClipboardCopyResult {
        if (rawJson.isBlank()) {
            return SafeClipboardCopyResult(copied = false, errorMessage = "No data to copy.")
        }
        val (textToCopy, compressed) = runCatching { encodeForClipboard(rawJson) }
            .getOrElse { rawJson to false }

        if (textToCopy.length > SAFE_CLIPBOARD_MAX_CHARS) {
            return SafeClipboardCopyResult(
                copied = false,
                compressed = compressed,
                tooLargeForClipboard = true,
                errorMessage = "Data is too large for Android's clipboard. Share as a .fnc file or via Wi-Fi instead."
            )
        }

        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(label, textToCopy))
            SafeClipboardCopyResult(copied = true, compressed = compressed)
        } catch (t: Throwable) {
            val isTooLarge = t.javaClass.name.contains("TransactionTooLarge", ignoreCase = true) ||
                t.cause?.javaClass?.name?.contains("TransactionTooLarge", ignoreCase = true) == true
            SafeClipboardCopyResult(
                copied = false,
                compressed = compressed,
                tooLargeForClipboard = isTooLarge,
                errorMessage = if (isTooLarge) {
                    "Data is too large for Android's clipboard. Share as a .fnc file or via Wi-Fi instead."
                } else {
                    "Could not copy to clipboard: ${t.localizedMessage ?: "please share as .fnc file."}"
                }
            )
        }
    }

    fun decodeFncString(content: String): JSONObject {
        val trimmed = content.trimStart('\uFEFF').trim()
        if (trimmed.startsWith(GZIP_TEXT_PREFIX)) {
            val b64 = trimmed.removePrefix(GZIP_TEXT_PREFIX).trim()
            val gzipBytes = Base64.decode(b64, Base64.DEFAULT)
            val rawJson = String(gzipDecompress(gzipBytes), Charsets.UTF_8).trimStart('\uFEFF').trim()
            return JSONObject(rawJson)
        }
        if (trimmed.startsWith("{")) {
            return JSONObject(trimmed)
        }
        val decodedString = runCatching {
            val decodedBytes = Base64.decode(trimmed, Base64.DEFAULT)
            val plain = if (decodedBytes.size >= 2 && decodedBytes[0] == 0x1f.toByte() && decodedBytes[1] == 0x8b.toByte()) {
                String(gzipDecompress(decodedBytes), Charsets.UTF_8)
            } else {
                String(decodedBytes, Charsets.UTF_8)
            }
            plain.trimStart('\uFEFF').trim()
        }.getOrNull()
        if (!decodedString.isNullOrBlank() && decodedString.startsWith("{")) {
            return JSONObject(decodedString)
        }
        return JSONObject(trimmed)
    }

    private fun gzipCompress(input: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        object : GZIPOutputStream(bos) {
            init {
                def.setLevel(Deflater.BEST_COMPRESSION)
            }
        }.use { gz ->
            gz.write(input)
        }
        return bos.toByteArray()
    }

    private fun gzipDecompress(compressed: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        GZIPInputStream(ByteArrayInputStream(compressed)).use { gz ->
            while (true) {
                val n = gz.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_DECOMPRESSED_BYTES) {
                    throw IllegalArgumentException("Compressed payload exceeds safety limit.")
                }
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }
}

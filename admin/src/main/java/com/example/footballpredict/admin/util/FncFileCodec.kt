package com.example.footballpredict.admin.util

import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

object FncFileCodec {
    const val GZIP_TEXT_PREFIX = "FNCZ:"
    private const val MAX_DECOMPRESSED_BYTES = 12 * 1024 * 1024

    fun writeFncFile(file: File, jsonObject: JSONObject) {
        val rawJson = jsonObject.toString()
        val encoded = Base64.encodeToString(rawJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        file.writeText(encoded)
    }

    fun readFncFile(file: File): JSONObject {
        return decodeFncString(file.readText())
    }

    fun encodeCompressedString(rawJson: String): String {
        val bos = ByteArrayOutputStream()
        object : GZIPOutputStream(bos) {
            init {
                def.setLevel(Deflater.BEST_COMPRESSION)
            }
        }.use { gz ->
            gz.write(rawJson.toByteArray(Charsets.UTF_8))
        }
        return GZIP_TEXT_PREFIX + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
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

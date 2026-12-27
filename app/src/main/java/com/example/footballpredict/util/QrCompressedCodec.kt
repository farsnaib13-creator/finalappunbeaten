package com.example.footballpredict.util

import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Compresses signed JSON payloads using raw DEFLATE (level 9) + URL-safe Base64 and splits them
 * into ultra-compact, low-density QR frames (`{"t":"FPZ",...}`) so large All Picks lists take
 * ~5-10x fewer QR frames while keeping every QR code crisp and effortless to scan.
 */
object QrCompressedCodec {
    const val FRAME_TYPE = "FPZ"
    private const val MAX_DECOMPRESSED_BYTES = 4 * 1024 * 1024

    sealed class AssemblyResult {
        data class Progress(val received: Int, val total: Int) : AssemblyResult()
        data class Complete(val payloadJson: JSONObject) : AssemblyResult()
        data class Error(val message: String) : AssemblyResult()
    }

    fun isCompressedFrame(json: JSONObject): Boolean =
        json.optString("t") == FRAME_TYPE && json.has("d")

    fun encodeToFrames(
        signedJson: String,
        batchTag: String,
        maxChunkChars: Int = 340
    ): List<String> {
        val compressed = deflateRaw(signedJson.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(
            compressed,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val safeBatch = batchTag.take(10).ifBlank { "b1" }
        val chunks = if (encoded.isEmpty()) listOf("") else encoded.chunked(maxChunkChars.coerceAtLeast(120))
        val total = chunks.size
        return chunks.mapIndexed { idx, chunk ->
            JSONObject().apply {
                put("t", FRAME_TYPE)
                put("b", safeBatch)
                put("f", idx + 1)
                put("n", total)
                put("d", chunk)
            }.toString()
        }
    }

    fun decodeCompressedPayload(encodedChunksInOrder: List<String>): JSONObject {
        val joined = encodedChunksInOrder.joinToString("")
        val compressed = Base64.decode(joined, Base64.URL_SAFE or Base64.NO_WRAP)
        val rawBytes = inflateRaw(compressed)
        return JSONObject(String(rawBytes, Charsets.UTF_8))
    }

    private fun deflateRaw(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(maxOf(64, input.size / 3))
            val buf = ByteArray(4096)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count > 0) out.write(buf, 0, count) else break
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflateRaw(compressed: ByteArray): ByteArray {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream(maxOf(256, compressed.size * 4))
            val buf = ByteArray(4096)
            var total = 0
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count > 0) {
                    total += count
                    if (total > MAX_DECOMPRESSED_BYTES) {
                        throw IllegalArgumentException("Compressed QR payload exceeds safety limit.")
                    }
                    out.write(buf, 0, count)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    break
                }
            }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    class FrameAssembler {
        private val batches = mutableMapOf<String, MutableMap<Int, String>>()

        fun clear() {
            batches.clear()
        }

        fun addFrame(json: JSONObject): AssemblyResult {
            val batch = json.optString("b", "default").ifBlank { "default" }
            val frameIdx = json.optInt("f", 1)
            val total = json.optInt("n", 1).coerceAtLeast(1)
            val data = json.optString("d", "")
            if (frameIdx < 1 || frameIdx > total || data.isEmpty()) {
                return AssemblyResult.Error("Invalid compressed QR frame.")
            }
            val key = "${batch}_$total"
            val map = batches.getOrPut(key) { mutableMapOf() }
            map[frameIdx] = data
            return if (map.size >= total) {
                val ordered = (1..total).mapNotNull { map[it] }
                batches.remove(key)
                if (ordered.size != total) {
                    AssemblyResult.Error("Missing compressed QR frame while assembling.")
                } else {
                    runCatching { decodeCompressedPayload(ordered) }
                        .fold(
                            onSuccess = { AssemblyResult.Complete(it) },
                            onFailure = { AssemblyResult.Error("Could not decompress QR payload: ${it.localizedMessage}") }
                        )
                }
            } else {
                AssemblyResult.Progress(received = map.size, total = total)
            }
        }
    }
}

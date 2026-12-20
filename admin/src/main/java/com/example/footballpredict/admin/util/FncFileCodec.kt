package com.example.footballpredict.admin.util

import android.util.Base64
import org.json.JSONObject
import java.io.File

object FncFileCodec {
    fun writeFncFile(file: File, jsonObject: JSONObject) {
        val rawJson = jsonObject.toString()
        val encoded = Base64.encodeToString(rawJson.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        file.writeText(encoded)
    }

    fun readFncFile(file: File): JSONObject {
        return decodeFncString(file.readText())
    }

    fun decodeFncString(content: String): JSONObject {
        val trimmed = content.trimStart('\uFEFF').trim()
        if (trimmed.startsWith("{")) {
            return JSONObject(trimmed)
        }
        val decodedString = runCatching {
            val decodedBytes = Base64.decode(trimmed, Base64.DEFAULT)
            String(decodedBytes, Charsets.UTF_8).trimStart('\uFEFF').trim()
        }.getOrNull()
        if (!decodedString.isNullOrBlank() && decodedString.startsWith("{")) {
            return JSONObject(decodedString)
        }
        return JSONObject(trimmed)
    }
}

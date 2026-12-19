package com.example.footballpredict.admin.util

import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic HMAC-SHA256 signer/verifier for offline transfers between
 * Unbeaten Admin and Unbeaten User apps.
 *
 * Uses separate domain secrets for official Admin exports vs. participant submissions
 * so user devices can never forge official Admin lock/fixture/standings payloads.
 */
object PayloadSigner {
    private const val ADMIN_DOMAIN_KEY = "Unbeaten-Admin-Official-Signing-Key-2026-v1"
    private const val USER_DOMAIN_KEY = "Unbeaten-User-Submission-Signing-Key-2026-v1"
    const val SIGNATURE_FIELD = "sig"

    fun signAdminPayload(json: JSONObject): JSONObject {
        json.remove(SIGNATURE_FIELD)
        val sig = computeHmac(ADMIN_DOMAIN_KEY, "ADMIN_V1|" + canonicalString(json))
        json.put(SIGNATURE_FIELD, sig)
        return json
    }

    fun verifyAdminPayload(json: JSONObject): Boolean {
        val sig = json.optString(SIGNATURE_FIELD, "")
        if (sig.isEmpty()) return false
        val expected = computeHmac(ADMIN_DOMAIN_KEY, "ADMIN_V1|" + canonicalStringWithoutSig(json))
        return MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.UTF_8),
            sig.toByteArray(StandardCharsets.UTF_8)
        )
    }

    fun signUserPayload(json: JSONObject): JSONObject {
        json.remove(SIGNATURE_FIELD)
        val sig = computeHmac(USER_DOMAIN_KEY, "USER_V1|" + canonicalString(json))
        json.put(SIGNATURE_FIELD, sig)
        return json
    }

    fun verifyUserPayload(json: JSONObject): Boolean {
        val sig = json.optString(SIGNATURE_FIELD, "")
        if (sig.isEmpty()) return false
        val expected = computeHmac(USER_DOMAIN_KEY, "USER_V1|" + canonicalStringWithoutSig(json))
        return MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.UTF_8),
            sig.toByteArray(StandardCharsets.UTF_8)
        )
    }

    private fun canonicalStringWithoutSig(json: JSONObject): String {
        val copy = JSONObject(json.toString())
        copy.remove(SIGNATURE_FIELD)
        return canonicalString(copy)
    }

    private fun canonicalString(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> {
            val keys = value.keys().asSequence().toList().sorted()
            keys.joinToString(prefix = "{", postfix = "}", separator = ",") { k ->
                JSONObject.quote(k) + ":" + canonicalString(value.opt(k))
            }
        }
        is JSONArray -> {
            (0 until value.length()).joinToString(prefix = "[", postfix = "]", separator = ",") { idx ->
                canonicalString(value.opt(idx))
            }
        }
        is String -> JSONObject.quote(value)
        is Number -> canonicalNumber(value)
        is Boolean -> value.toString()
        else -> JSONObject.quote(value.toString())
    }

    private fun canonicalNumber(value: Number): String {
        return when (value) {
            is Int, is Long, is Short, is Byte -> value.toString()
            else -> {
                val d = value.toDouble()
                if (!d.isFinite()) return "0"
                val bd = java.math.BigDecimal.valueOf(d).stripTrailingZeros()
                if (bd.compareTo(java.math.BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
            }
        }
    }

    private fun computeHmac(secret: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

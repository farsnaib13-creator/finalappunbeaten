package com.example.footballpredict.activator

import android.content.Context
import java.security.MessageDigest

object ActivatorAuthManager {

    private const val PREFS_NAME = "activator_auth_prefs"
    private const val KEY_OPERATOR_ACTIVATED = "operator_activated"
    private const val KEY_OPERATOR_PROOF = "operator_proof_hash"
    private const val SALT = "UNBEATEN_ACTIVATOR_VAULT_V2:"

    private val expectedUserBytes = byteArrayOf(
        70, 97, 114, 115, 78, 97, 105, 98
    )
    private val expectedPassBytes = byteArrayOf(
        102, 108, 97, 109, 98, 111, 121, 97, 110, 116, 49, 51
    )

    private fun expectedDigest(): ByteArray {
        val u = String(expectedUserBytes, Charsets.UTF_8)
        val p = String(expectedPassBytes, Charsets.UTF_8)
        return sha256("$SALT$u:$p")
    }

    private fun sha256(input: String): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    }

    private fun toHex(bytes: ByteArray): String {
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun verifyOperatorCredentials(username: String, password: String): Boolean {
        val candidate = sha256("$SALT${username.trim()}:${password.trim()}")
        return MessageDigest.isEqual(candidate, expectedDigest())
    }

    fun isOperatorActivated(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_OPERATOR_ACTIVATED, false)) return false
        val savedProof = prefs.getString(KEY_OPERATOR_PROOF, null) ?: return false
        val expectedProof = toHex(sha256("ACTIVATED_PROOF:" + toHex(expectedDigest())))
        return MessageDigest.isEqual(
            savedProof.toByteArray(Charsets.UTF_8),
            expectedProof.toByteArray(Charsets.UTF_8)
        )
    }

    fun activateOperator(context: Context, username: String, password: String): Boolean {
        if (!verifyOperatorCredentials(username, password)) return false
        val proof = toHex(sha256("ACTIVATED_PROOF:" + toHex(expectedDigest())))
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OPERATOR_ACTIVATED, true)
            .putString(KEY_OPERATOR_PROOF, proof)
            .apply()
        return true
    }

    fun signOutOperator(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}

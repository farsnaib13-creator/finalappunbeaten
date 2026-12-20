package com.example.footballpredict.admin.activation

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

class AdminActivationManager(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("admin_activation_prefs", Context.MODE_PRIVATE)
    private val activationProofFile: File
        get() = File(context.filesDir, "admin_activation.dat")

    // Embedded X.509 ECDSA P-256 Public Key ONLY — signing private key exists exclusively in Admin Activator app.
    private val activatorPublicKeyB64 =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEA8Er3MQP2sNfSo/Jao07WuG+OdUO3Y6C1jxssGk5ccFjYnqnR0p9vPToxX+B90BzO5Sx9yTTZpEWk5mwNfdnBQ=="

    private val _isActivated = MutableStateFlow(checkPersistedActivation())
    val isActivated: StateFlow<Boolean> = _isActivated

    private val fallbackDeviceIdFile: File
        get() = File(context.filesDir, "admin_device_id.dat")

    private fun loadPublicKey(): PublicKey {
        val keyBytes = Base64.decode(activatorPublicKeyB64, Base64.DEFAULT)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(keyBytes))
    }

    fun getDeviceId(): String {
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        if (!androidId.isNullOrBlank()) return androidId
        val cached = prefs.getString("fallback_device_id", null)
        if (!cached.isNullOrBlank()) {
            try { fallbackDeviceIdFile.writeText(cached) } catch (_: Exception) {}
            return cached
        }
        if (fallbackDeviceIdFile.exists()) {
            val fileId = try { fallbackDeviceIdFile.readText().trim() } catch (_: Exception) { "" }
            if (fileId.isNotBlank()) {
                prefs.edit().putString("fallback_device_id", fileId).apply()
                return fileId
            }
        }
        val generated = "ADMIN_DEV_${java.util.UUID.randomUUID().toString().take(8).uppercase()}"
        prefs.edit().putString("fallback_device_id", generated).apply()
        try { fallbackDeviceIdFile.writeText(generated) } catch (_: Exception) {}
        return generated
    }

    fun getDeviceDisplayName(): String {
        val sysName = runCatching {
            val key = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N_MR1) {
                Settings.Global.DEVICE_NAME
            } else {
                "device_name"
            }
            Settings.Global.getString(context.contentResolver, key)
        }.getOrNull()?.trim()
        val manufacturer = android.os.Build.MANUFACTURER?.trim().orEmpty()
        val model = android.os.Build.MODEL?.trim().orEmpty()
        val hwName = when {
            model.isNotEmpty() && manufacturer.isNotEmpty() && model.startsWith(manufacturer, ignoreCase = true) -> model
            manufacturer.isNotEmpty() && model.isNotEmpty() -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
            model.isNotEmpty() -> model
            else -> "Android Admin"
        }
        val raw = if (!sysName.isNullOrBlank() && !sysName.equals("unknown", ignoreCase = true)) {
            if (hwName.isNotBlank() && !sysName.contains(model, ignoreCase = true) && model.isNotEmpty()) {
                "$sysName ($hwName)"
            } else {
                sysName
            }
        } else {
            hwName
        }
        return raw.replace("|", "-").replace("\n", " ").trim().take(42).ifBlank { "Android Admin" }
    }

    fun verifyActivationSignature(token: String, deviceId: String = getDeviceId()): Boolean {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return false
        val cleanSig = if (trimmed.contains(":")) trimmed.substringAfter(":").trim() else trimmed
        if (cleanSig.isEmpty()) return false

        val rawBytes = tryDecodeTokenBytes(cleanSig) ?: return false
        val derSig = if (rawBytes.size == 64) p1363ToDer(rawBytes) else rawBytes

        return try {
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(loadPublicKey())
            verifier.update("ADMIN_ACTIVATE:${deviceId.trim()}".toByteArray(Charsets.UTF_8))
            verifier.verify(derSig)
        } catch (_: Exception) {
            false
        }
    }

    private fun tryDecodeTokenBytes(token: String): ByteArray? {
        return try {
            Base64.decode(token, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        } catch (_: Exception) {
            try {
                Base64.decode(token, Base64.DEFAULT)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun p1363ToDer(p1363: ByteArray): ByteArray {
        val rBytes = toDerIntBytes(p1363.copyOfRange(0, 32))
        val sBytes = toDerIntBytes(p1363.copyOfRange(32, 64))
        val seqLen = 2 + rBytes.size + 2 + sBytes.size
        val out = ByteArrayOutputStream()
        out.write(0x30)
        if (seqLen >= 0x80) {
            out.write(0x81)
        }
        out.write(seqLen)
        out.write(0x02)
        out.write(rBytes.size)
        out.write(rBytes)
        out.write(0x02)
        out.write(sBytes.size)
        out.write(sBytes)
        return out.toByteArray()
    }

    private fun toDerIntBytes(unsigned32: ByteArray): ByteArray {
        var start = 0
        while (start < unsigned32.size - 1 && unsigned32[start] == 0.toByte()) {
            start++
        }
        val slice = unsigned32.copyOfRange(start, unsigned32.size)
        return if ((slice[0].toInt() and 0x80) != 0) {
            byteArrayOf(0x00) + slice
        } else {
            slice
        }
    }

    private fun checkPersistedActivation(): Boolean {
        val deviceId = getDeviceId()

        // Verify persisted SharedPreferences ECDSA signature against public key
        val prefsFlag = prefs.getBoolean("is_admin_activated", false)
        val prefsSig = prefs.getString("activation_signature", null)
        if (prefsFlag && !prefsSig.isNullOrBlank() && verifyActivationSignature(prefsSig, deviceId)) {
            writeProofFile(deviceId, prefsSig)
            return true
        }

        // Fallback to signed proof file in internal filesDir (survives pref glitches across reboots)
        val file = activationProofFile
        if (file.exists()) {
            try {
                val parts = file.readText().trim().split("|")
                if (parts.size == 2 && parts[0] == deviceId && verifyActivationSignature(parts[1], deviceId)) {
                    prefs.edit()
                        .putBoolean("is_admin_activated", true)
                        .putString("activation_signature", parts[1])
                        .apply()
                    return true
                }
            } catch (_: Exception) {
            }
        }
        return false
    }

    fun verifyAndActivate(scannedKey: String): Boolean {
        val trimmed = scannedKey.trim()
        val cleanSig = if (trimmed.contains(":")) trimmed.substringAfter(":").trim() else trimmed
        val deviceId = getDeviceId()
        if (verifyActivationSignature(cleanSig, deviceId)) {
            prefs.edit()
                .putBoolean("is_admin_activated", true)
                .putString("activation_signature", cleanSig)
                .apply()
            writeProofFile(deviceId, cleanSig)
            _isActivated.value = true
            return true
        }
        return false
    }

    fun refreshActivationState(): Boolean {
        val state = checkPersistedActivation()
        _isActivated.value = state
        return state
    }

    private fun writeProofFile(deviceId: String, signature: String) {
        try {
            activationProofFile.writeText("$deviceId|$signature")
        } catch (_: Exception) {
        }
    }
}

package com.example.footballpredict.admin.util

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

data class AdminApkMetadata(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val sizeBytes: Long,
    val sha256: String,
    val fileName: String,
    val cachedApkFile: File
)

data class AdminAppUpdateQrInfo(
    val mode: String,
    val ssid: String,
    val passphrase: String,
    val host: String,
    val port: Int,
    val token: String,
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val sizeBytes: Long,
    val sha256: String
) {
    fun toQrJson(): String = JSONObject().apply {
        put("type", QR_TYPE)
        put("m", mode)
        put("s", ssid)
        put("p", passphrase)
        put("h", host)
        put("pt", port)
        put("tk", token)
        put("pkg", packageName)
        put("vc", versionCode)
        put("vn", versionName)
        put("sz", sizeBytes)
        put("sha", sha256)
    }.toString()

    companion object {
        const val QR_TYPE = "UNBEATEN_APK_UPDATE"

        fun isApkUpdateQr(raw: String): Boolean {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{") || !trimmed.contains(QR_TYPE)) return false
            return runCatching {
                JSONObject(trimmed).optString("type") == QR_TYPE
            }.getOrDefault(false)
        }

        fun parse(raw: String): AdminAppUpdateQrInfo? {
            return runCatching {
                val obj = JSONObject(raw.trim())
                if (obj.optString("type") != QR_TYPE) return null
                val port = obj.optInt("pt", -1)
                val token = obj.optString("tk", "")
                val sizeBytes = obj.optLong("sz", -1L)
                val sha = obj.optString("sha", "")
                if (port <= 0 || token.isBlank() || sizeBytes <= 0L || sha.isBlank()) return null
                AdminAppUpdateQrInfo(
                    mode = obj.optString("m", "hotspot"),
                    ssid = obj.optString("s", ""),
                    passphrase = obj.optString("p", ""),
                    host = obj.optString("h", ""),
                    port = port,
                    token = token,
                    packageName = obj.optString("pkg", AdminAppUpdateHelper.USER_APP_PACKAGE_NAME),
                    versionCode = obj.optLong("vc", 0L),
                    versionName = obj.optString("vn", ""),
                    sizeBytes = sizeBytes,
                    sha256 = sha
                )
            }.getOrNull()
        }
    }
}

object AdminAppUpdateHelper {
    const val USER_APP_PACKAGE_NAME = "com.unbeaten.footballpredict"

    /**
     * Streams a user-selected APK file into private cache, computes its SHA-256 checksum,
     * and validates via PackageManager that it is a valid Unbeaten User App APK.
     */
    suspend fun inspectAndStageApk(context: Context, uri: Uri): Result<AdminApkMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "staged_updates").apply { mkdirs() }
            val stagedFile = File(updatesDir, "unbeaten_user_update.apk")
            if (stagedFile.exists()) {
                stagedFile.delete()
            }

            val displayName = resolveDisplayName(context, uri) ?: "Unbeaten-User-Update.apk"
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L

            val inputStream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Could not open the selected file.")

            inputStream.use { input ->
                FileOutputStream(stagedFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        totalBytes += read
                    }
                    output.flush()
                }
            }

            if (totalBytes <= 0L) {
                stagedFile.delete()
                throw IllegalArgumentException("Selected APK file is empty.")
            }

            val sha256Hex = digest.digest().joinToString("") { "%02x".format(it) }
            val pkgInfo = readArchivePackageInfo(context, stagedFile)
                ?: run {
                    stagedFile.delete()
                    throw IllegalArgumentException("This file is not a valid Android .apk package.")
                }

            val pkgName = pkgInfo.packageName.orEmpty()
            if (pkgName != USER_APP_PACKAGE_NAME) {
                stagedFile.delete()
                throw IllegalArgumentException(
                    "Wrong app selected ($pkgName). Please choose the Unbeaten User App APK ($USER_APP_PACKAGE_NAME)."
                )
            }

            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            val vName = pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: "$vCode"

            AdminApkMetadata(
                packageName = pkgName,
                versionCode = vCode,
                versionName = vName,
                sizeBytes = totalBytes,
                sha256 = sha256Hex,
                fileName = displayName,
                cachedApkFile = stagedFile
            )
        }
    }

    /**
     * Computes SHA-256 checksum for any staged file (also useful in tests).
     */
    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f MB", mb)
    }

    private fun readArchivePackageInfo(context: Context, apkFile: File): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
        }.getOrNull()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }
}

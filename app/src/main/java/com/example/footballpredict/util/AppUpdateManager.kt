package com.example.footballpredict.util

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.util.Locale
import javax.net.SocketFactory

data class InstalledAppInfo(
    val packageName: String,
    val versionCode: Long,
    val versionName: String
)

data class AppUpdateQrInfo(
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

        fun parse(raw: String): AppUpdateQrInfo? = runCatching {
            val obj = JSONObject(raw.trim())
            if (obj.optString("type") != QR_TYPE) return null
            val port = obj.optInt("pt", -1)
            val token = obj.optString("tk", "").trim()
            val sizeBytes = obj.optLong("sz", -1L)
            val sha = obj.optString("sha", "").trim()
            if (port !in 1..65535 || token.isBlank() || sizeBytes <= 0L || sha.isBlank()) return null
            AppUpdateQrInfo(
                mode = obj.optString("m", "hotspot"),
                ssid = obj.optString("s", "").trim(),
                passphrase = obj.optString("p", "").trim(),
                host = obj.optString("h", "").trim(),
                port = port,
                token = token,
                packageName = obj.optString("pkg", "").trim(),
                versionCode = obj.optLong("vc", 0L),
                versionName = obj.optString("vn", "").trim(),
                sizeBytes = sizeBytes,
                sha256 = sha
            )
        }.getOrNull()
    }
}

data class VerifiedApkUpdate(
    val apkFile: File,
    val packageName: String,
    val currentVersionCode: Long,
    val currentVersionName: String,
    val newVersionCode: Long,
    val newVersionName: String,
    val sizeBytes: Long,
    val sha256: String
)

data class ApkDownloadResult(
    val success: Boolean,
    val apkFile: File? = null,
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val message: String
)

data class SelfApkMetadata(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val sizeBytes: Long,
    val sha256: String,
    val apkFile: File,
    val sourceLabel: String = "Installed app package"
)

object AppUpdateManager {

    private const val UPDATES_SUBDIR = "received_updates"
    private const val STAGED_UPDATE_FILENAME = "unbeaten_user_update.apk"

    fun getInstalledAppInfo(context: Context): InstalledAppInfo {
        val pkgName = context.packageName
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(pkgName, 0)
            }
        }.getOrNull()

        val vCode = if (pkgInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
        } else {
            1L
        }
        val vName = pkgInfo?.versionName?.takeIf { it.isNotBlank() } ?: "$vCode"
        return InstalledAppInfo(
            packageName = pkgName,
            versionCode = vCode,
            versionName = vName
        )
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun openInstallUnknownAppsSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val started = runCatching { context.startActivity(intent) }.isSuccess
            if (started) return
        }
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun createStagedUpdateFile(context: Context): File {
        val dir = File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        return File(dir, STAGED_UPDATE_FILENAME)
    }

    /**
     * Automatically locates this installed User App's APK file on the device (via ApplicationInfo
     * publicSourceDir / sourceDir, requiring zero storage permissions), verifies it is readable
     * and non-split, and computes its SHA-256 checksum so it can be shared directly to nearby players.
     */
    suspend fun locateInstalledSelfApk(context: Context): Result<SelfApkMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val installed = getInstalledAppInfo(context)
            val appInfo = context.applicationInfo
            val hasSplits = !appInfo.splitPublicSourceDirs.isNullOrEmpty() ||
                !appInfo.splitSourceDirs.isNullOrEmpty()

            if (hasSplits) {
                // If the user previously received a full monolithic APK for this exact installed version, reuse it
                val staged = createStagedUpdateFile(context)
                if (staged.exists() && staged.canRead() && staged.length() > 0L) {
                    val info = readArchivePackageInfo(context, staged)
                    val stagedCode = info?.let {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode
                        else @Suppress("DEPRECATION") it.versionCode.toLong()
                    }
                    if (info?.packageName == installed.packageName && stagedCode == installed.versionCode) {
                        val sha = computeSha256(staged)
                        return@runCatching SelfApkMetadata(
                            packageName = installed.packageName,
                            versionCode = installed.versionCode,
                            versionName = installed.versionName,
                            sizeBytes = staged.length(),
                            sha256 = sha,
                            apkFile = staged,
                            sourceLabel = "Cached full APK"
                        )
                    }
                }
                throw IllegalStateException(
                    "This device uses split APKs. Tap \"Pick .apk File\" below to share a full Unbeaten installer file."
                )
            }

            val candidatePaths = listOfNotNull(
                appInfo.publicSourceDir?.takeIf { it.isNotBlank() },
                appInfo.sourceDir?.takeIf { it.isNotBlank() }
            ).distinct()

            val apkFile = candidatePaths
                .map { File(it) }
                .firstOrNull { it.exists() && it.canRead() && it.length() > 0L }
                ?: throw IllegalStateException(
                    "Could not automatically locate the installed APK file on this device."
                )

            val sha256 = computeSha256(apkFile)
            SelfApkMetadata(
                packageName = installed.packageName,
                versionCode = installed.versionCode,
                versionName = installed.versionName,
                sizeBytes = apkFile.length(),
                sha256 = sha256,
                apkFile = apkFile,
                sourceLabel = "Auto-located installed app"
            )
        }
    }

    /**
     * Fallback helper if a user manually selects an Unbeaten .apk file from storage to share with peers.
     */
    suspend fun stageLocalApkForSharing(context: Context, uri: Uri): Result<SelfApkMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "shared_updates").apply { mkdirs() }
            val stagedFile = File(dir, "unbeaten_peer_share.apk")
            if (stagedFile.exists()) stagedFile.delete()

            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Could not open the selected .apk file.")

            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            input.use { stream ->
                FileOutputStream(stagedFile).use { fos ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        fos.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        totalBytes += read
                    }
                    fos.flush()
                }
            }
            if (totalBytes <= 0L) {
                stagedFile.delete()
                throw IllegalArgumentException("Selected APK file is empty.")
            }

            val archiveInfo = readArchivePackageInfo(context, stagedFile)
                ?: run {
                    stagedFile.delete()
                    throw IllegalArgumentException("This file is not a valid Android .apk package.")
                }

            val pkgName = archiveInfo.packageName.orEmpty()
            if (pkgName != context.packageName) {
                stagedFile.delete()
                throw IllegalArgumentException(
                    "Wrong app selected ($pkgName). Please select the Unbeaten User App (.apk)."
                )
            }

            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.versionCode.toLong()
            }
            val vName = archiveInfo.versionName?.takeIf { it.isNotBlank() } ?: "$vCode"
            val sha = digest.digest().joinToString("") { "%02x".format(it) }

            SelfApkMetadata(
                packageName = pkgName,
                versionCode = vCode,
                versionName = vName,
                sizeBytes = totalBytes,
                sha256 = sha,
                apkFile = stagedFile,
                sourceLabel = "Selected .apk file"
            )
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.1f MB", mb)
    }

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

    /**
     * Connects to the Admin's Hotspot / Wi-Fi Direct group (or same Wi-Fi LAN) encoded in
     * [qrInfo], streams the APK bytes with progress updates, and verifies SHA-256 + package metadata.
     */
    suspend fun connectAndDownloadApkFromQr(
        context: Context,
        qrInfo: AppUpdateQrInfo,
        onStatus: (String) -> Unit = {},
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<VerifiedApkUpdate> {
        val installed = getInstalledAppInfo(context)
        if (qrInfo.packageName.isNotBlank() && qrInfo.packageName != installed.packageName) {
            return Result.failure(
                IllegalArgumentException(
                    "This update QR is for a different app (${qrInfo.packageName})."
                )
            )
        }
        if (qrInfo.versionCode > 0L && qrInfo.versionCode <= installed.versionCode) {
            return Result.failure(
                IllegalStateException(
                    "You already have the latest version (v${installed.versionName}, Build ${installed.versionCode})."
                )
            )
        }

        val targetFile = createStagedUpdateFile(context)
        val downloadResult = performNetworkDownload(
            context = context,
            qrInfo = qrInfo,
            targetFile = targetFile,
            onStatus = onStatus,
            onProgress = onProgress
        )

        if (!downloadResult.success || downloadResult.apkFile == null) {
            return Result.failure(IllegalStateException(downloadResult.message))
        }

        onStatus("Verifying downloaded APK package & version...")
        return verifyApkFile(
            context = context,
            apkFile = downloadResult.apkFile,
            sha256Hex = downloadResult.sha256
        )
    }

    private suspend fun performNetworkDownload(
        context: Context,
        qrInfo: AppUpdateQrInfo,
        targetFile: File,
        onStatus: (String) -> Unit,
        onProgress: (Long, Long) -> Unit
    ): ApkDownloadResult {
        if (qrInfo.ssid.isBlank() || qrInfo.mode == "lan") {
            onStatus("Connecting to Admin at ${qrInfo.host}:${qrInfo.port}...")
            return downloadApkFromCandidates(
                hosts = listOf(qrInfo.host),
                port = qrInfo.port,
                token = qrInfo.token,
                expectedSize = qrInfo.sizeBytes,
                expectedSha256 = qrInfo.sha256,
                targetFile = targetFile,
                socketFactory = SocketFactory.getDefault(),
                rounds = 3,
                onProgress = onProgress
            )
        }

        // Android 10+ (API 29+): Auto-join Admin's Hotspot / P2P AP via WifiNetworkSpecifier
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val connectivityManager = runCatching {
                context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            }.getOrNull()
            if (connectivityManager != null) {
                onStatus("Joining Admin hotspot \"${qrInfo.ssid}\" — tap Connect if prompted...")
                val specifierBuilder = WifiNetworkSpecifier.Builder().setSsid(qrInfo.ssid)
                if (qrInfo.passphrase.isNotBlank()) {
                    specifierBuilder.setWpa2Passphrase(qrInfo.passphrase)
                }
                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(specifierBuilder.build())
                    .build()

                val networkDeferred = CompletableDeferred<Network?>()
                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        if (!networkDeferred.isCompleted) networkDeferred.complete(network)
                    }

                    override fun onUnavailable() {
                        if (!networkDeferred.isCompleted) networkDeferred.complete(null)
                    }
                }

                val requested = runCatching {
                    connectivityManager.requestNetwork(request, callback, 25_000)
                }.isSuccess

                if (requested) {
                    try {
                        val boundNetwork = withTimeoutOrNull(26_000L) { networkDeferred.await() }
                        if (boundNetwork != null) {
                            onStatus("Connected to \"${qrInfo.ssid}\"! Downloading v${qrInfo.versionName}...")
                            delay(80L)
                            val gatewayIp = extractGatewayIp(connectivityManager, boundNetwork)
                            val candidateHosts = buildList {
                                if (!gatewayIp.isNullOrBlank()) add(gatewayIp)
                                if (qrInfo.host.isNotBlank()) add(qrInfo.host)
                                add(if (qrInfo.mode == "p2p") "192.168.49.1" else "192.168.43.1")
                            }.distinct()
                            runCatching { connectivityManager.bindProcessToNetwork(boundNetwork) }
                            try {
                                return downloadApkFromCandidates(
                                    hosts = candidateHosts,
                                    port = qrInfo.port,
                                    token = qrInfo.token,
                                    expectedSize = qrInfo.sizeBytes,
                                    expectedSha256 = qrInfo.sha256,
                                    targetFile = targetFile,
                                    socketFactory = boundNetwork.socketFactory,
                                    rounds = 3,
                                    onProgress = onProgress
                                )
                            } finally {
                                runCatching { connectivityManager.bindProcessToNetwork(null) }
                            }
                        }
                    } finally {
                        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
                    }
                }
            }

            onStatus("Trying direct download from ${qrInfo.host}:${qrInfo.port}...")
            val directAttempt = downloadApkFromCandidates(
                hosts = listOf(qrInfo.host),
                port = qrInfo.port,
                token = qrInfo.token,
                expectedSize = qrInfo.sizeBytes,
                expectedSha256 = qrInfo.sha256,
                targetFile = targetFile,
                socketFactory = SocketFactory.getDefault(),
                rounds = 2,
                onProgress = onProgress
            )
            if (directAttempt.success) return directAttempt
            return ApkDownloadResult(
                success = false,
                message = "Could not auto-join \"${qrInfo.ssid}\". Tap Connect on the Wi-Fi prompt or join \"${qrInfo.ssid}\" (pass: ${qrInfo.passphrase}) and scan again."
            )
        }

        // Android 7–9 fallback
        onStatus("Connecting to Wi-Fi \"${qrInfo.ssid}\"...")
        @Suppress("DEPRECATION")
        runCatching {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiManager != null) {
                if (!wifiManager.isWifiEnabled) wifiManager.isWifiEnabled = true
                val conf = WifiConfiguration().apply {
                    SSID = "\"${qrInfo.ssid}\""
                    if (qrInfo.passphrase.isNotBlank()) {
                        preSharedKey = "\"${qrInfo.passphrase}\""
                    } else {
                        allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
                    }
                }
                val netId = wifiManager.addNetwork(conf)
                if (netId != -1) {
                    wifiManager.disconnect()
                    wifiManager.enableNetwork(netId, true)
                    wifiManager.reconnect()
                }
            }
        }
        delay(1200L)
        onStatus("Downloading update v${qrInfo.versionName}...")
        return downloadApkFromCandidates(
            hosts = listOf(qrInfo.host, if (qrInfo.mode == "p2p") "192.168.49.1" else "192.168.43.1"),
            port = qrInfo.port,
            token = qrInfo.token,
            expectedSize = qrInfo.sizeBytes,
            expectedSha256 = qrInfo.sha256,
            targetFile = targetFile,
            socketFactory = SocketFactory.getDefault(),
            rounds = 3,
            onProgress = onProgress
        )
    }

    suspend fun downloadApkFromCandidates(
        hosts: List<String>,
        port: Int,
        token: String,
        expectedSize: Long,
        expectedSha256: String,
        targetFile: File,
        socketFactory: SocketFactory = SocketFactory.getDefault(),
        rounds: Int = 3,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): ApkDownloadResult {
        val cleanHosts = hosts.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanHosts.isEmpty()) {
            return ApkDownloadResult(success = false, message = "No Admin IP address available.")
        }
        var lastError = "Unable to reach Admin update server on port $port."
        for (round in 1..rounds) {
            for (host in cleanHosts) {
                val res = downloadApkFromServer(
                    host = host,
                    port = port,
                    token = token,
                    expectedSize = expectedSize,
                    expectedSha256 = expectedSha256,
                    targetFile = targetFile,
                    socketFactory = socketFactory,
                    onProgress = onProgress
                )
                if (res.success) return res
                lastError = res.message
                // Stop retrying immediately if token was rejected or checksum mismatched
                if (lastError.contains("expired", ignoreCase = true) ||
                    lastError.contains("checksum", ignoreCase = true)
                ) {
                    return res
                }
            }
            if (round < rounds) delay(200L)
        }
        return ApkDownloadResult(success = false, message = lastError)
    }

    /**
     * Streams binary APK bytes over TCP from Admin's `startHotspotApkUpdateServer`.
     * Reads the single-line ASCII header byte-by-byte from a BufferedInputStream so zero binary
     * bytes are ever lost to over-buffering, then verifies exact byte length and SHA-256 hash.
     */
    suspend fun downloadApkFromServer(
        host: String,
        port: Int,
        token: String,
        expectedSize: Long,
        expectedSha256: String,
        targetFile: File,
        socketFactory: SocketFactory = SocketFactory.getDefault(),
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        var socket: Socket? = null
        try {
            targetFile.parentFile?.mkdirs()
            if (targetFile.exists()) targetFile.delete()

            socket = socketFactory.createSocket()
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host.trim(), port), 2_200)
            socket.soTimeout = 45_000

            val out = socket.getOutputStream()
            out.write("PULL_APK $token\n".toByteArray(Charsets.UTF_8))
            out.flush()

            val input = BufferedInputStream(socket.getInputStream(), 64 * 1024)
            val headerLine = readAsciiLine(input)
                ?: return@withContext ApkDownloadResult(false, message = "Admin closed connection before sending update.")

            if (headerLine == "ERR_UNAUTHORIZED") {
                return@withContext ApkDownloadResult(
                    success = false,
                    message = "Update QR session expired. Refresh the QR on the Admin phone."
                )
            }

            val parts = headerLine.split(" ")
            if (parts.size < 3 || parts[0] != "OK") {
                return@withContext ApkDownloadResult(
                    success = false,
                    message = "Unexpected response from Admin update server."
                )
            }
            val serverSize = parts[1].toLongOrNull() ?: -1L
            val serverSha = parts[2].trim()
            val totalToRead = if (serverSize > 0L) serverSize else expectedSize
            if (totalToRead <= 0L) {
                return@withContext ApkDownloadResult(false, message = "Invalid update file size reported.")
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var bytesReadTotal = 0L
            FileOutputStream(targetFile).use { fos ->
                val buffer = ByteArray(64 * 1024)
                while (bytesReadTotal < totalToRead) {
                    val remaining = (totalToRead - bytesReadTotal).coerceAtMost(buffer.size.toLong()).toInt()
                    val read = input.read(buffer, 0, remaining)
                    if (read <= 0) break
                    fos.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    bytesReadTotal += read
                    onProgress(bytesReadTotal, totalToRead)
                }
                fos.flush()
            }

            if (bytesReadTotal != totalToRead) {
                targetFile.delete()
                return@withContext ApkDownloadResult(
                    success = false,
                    message = "Download interrupted (${formatBytes(bytesReadTotal)} of ${formatBytes(totalToRead)} received). Try again."
                )
            }

            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            val requiredSha = expectedSha256.ifBlank { serverSha }
            if (!actualSha.equals(requiredSha, ignoreCase = true) ||
                (serverSha.isNotBlank() && !actualSha.equals(serverSha, ignoreCase = true))
            ) {
                targetFile.delete()
                return@withContext ApkDownloadResult(
                    success = false,
                    message = "APK checksum verification failed — file was corrupted during transfer."
                )
            }

            ApkDownloadResult(
                success = true,
                apkFile = targetFile,
                sha256 = actualSha,
                sizeBytes = bytesReadTotal,
                message = "Downloaded & verified (${formatBytes(bytesReadTotal)})!"
            )
        } catch (e: Exception) {
            runCatching { targetFile.delete() }
            ApkDownloadResult(
                success = false,
                message = "Download failed from $host:$port — ${e.localizedMessage ?: "unreachable"}"
            )
        } finally {
            runCatching { socket?.close() }
        }
    }

    /**
     * Imports a locally picked .apk file from Android's document picker into private cache,
     * computes SHA-256, and verifies package ID + version code + signature compatibility.
     */
    suspend fun importAndVerifyLocalApk(context: Context, uri: Uri): Result<VerifiedApkUpdate> =
        withContext(Dispatchers.IO) {
            runCatching {
                val targetFile = createStagedUpdateFile(context)
                if (targetFile.exists()) targetFile.delete()

                val input = context.contentResolver.openInputStream(uri)
                    ?: throw IllegalArgumentException("Could not open the selected APK file.")

                val digest = MessageDigest.getInstance("SHA-256")
                var totalBytes = 0L
                input.use { stream ->
                    FileOutputStream(targetFile).use { fos ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            fos.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            totalBytes += read
                        }
                        fos.flush()
                    }
                }
                if (totalBytes <= 0L) {
                    targetFile.delete()
                    throw IllegalArgumentException("Selected APK file is empty.")
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                verifyApkFile(context, targetFile, sha).getOrThrow()
            }
        }

    /**
     * Verifies a staged APK file on disk: valid Android archive, exact packageName match,
     * strictly higher versionCode, and matching signing certificate when readable.
     */
    suspend fun verifyApkFile(
        context: Context,
        apkFile: File,
        sha256Hex: String? = null
    ): Result<VerifiedApkUpdate> = withContext(Dispatchers.IO) {
        runCatching {
            if (!apkFile.exists() || apkFile.length() <= 0L) {
                throw IllegalArgumentException("Update APK file is missing or empty.")
            }

            val installed = getInstalledAppInfo(context)
            val archiveInfo = readArchivePackageInfo(context, apkFile)
                ?: run {
                    apkFile.delete()
                    throw IllegalArgumentException("This file is not a valid Android .apk package.")
                }

            val archivePkg = archiveInfo.packageName.orEmpty()
            if (archivePkg != installed.packageName) {
                apkFile.delete()
                throw IllegalArgumentException(
                    "Wrong app package ($archivePkg). Please select the Unbeaten User App update."
                )
            }

            val newVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.versionCode.toLong()
            }
            val newVersionName = archiveInfo.versionName?.takeIf { it.isNotBlank() } ?: "$newVersionCode"

            if (newVersionCode <= installed.versionCode) {
                apkFile.delete()
                throw IllegalStateException(
                    "Already up to date! Installed: v${installed.versionName} (Build ${installed.versionCode}), Selected: v$newVersionName (Build $newVersionCode)."
                )
            }

            // Verify signing certificate match when both installed & archive signatures are readable
            val installedSigs = readInstalledSignatureDigests(context)
            val archiveSigs = readArchiveSignatureDigests(context, apkFile)
            if (installedSigs.isNotEmpty() && archiveSigs.isNotEmpty() && installedSigs.intersect(archiveSigs).isEmpty()) {
                apkFile.delete()
                throw IllegalArgumentException(
                    "Signing key mismatch! This APK cannot update the installed app without reinstalling."
                )
            }

            val resolvedSha = sha256Hex?.takeIf { it.isNotBlank() } ?: computeSha256(apkFile)
            VerifiedApkUpdate(
                apkFile = apkFile,
                packageName = archivePkg,
                currentVersionCode = installed.versionCode,
                currentVersionName = installed.versionName,
                newVersionCode = newVersionCode,
                newVersionName = newVersionName,
                sizeBytes = apkFile.length(),
                sha256 = resolvedSha
            )
        }
    }

    /**
     * Installs a verified APK in-place using Android's official PackageInstaller session API
     * (preserving all Room/SharedPreferences user data). Falls back to FileProvider ACTION_VIEW
     * only if the system PackageInstaller session throws an unexpected exception.
     */
    suspend fun installVerifiedApk(
        context: Context,
        apkFile: File
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return@withContext Result.failure(IllegalArgumentException("Staged APK file not found."))
        }
        if (!canRequestPackageInstalls(context)) {
            return@withContext Result.failure(
                SecurityException("Please allow \"Install unknown apps\" for Unbeaten first.")
            )
        }

        AppUpdateInstallStateBus.update(
            AppUpdateInstallState.Installing("Loading update into Android Package Installer...")
        )

        val sessionResult = runCatching {
            val packageInstaller = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apkFile.length())
            }
            val sessionId = packageInstaller.createSession(params)
            packageInstaller.openSession(sessionId).use { session ->
                FileInputStream(apkFile).use { fis ->
                    session.openWrite("unbeaten_update", 0L, apkFile.length()).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = fis.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                        }
                        session.fsync(out)
                    }
                }

                val callbackIntent = Intent(context, AppUpdateInstallReceiver::class.java)
                val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    callbackIntent,
                    flags
                )
                session.commit(pendingIntent.intentSender)
            }
        }

        if (sessionResult.isSuccess) {
            Result.success(Unit)
        } else {
            // Fallback to FileProvider ACTION_VIEW installer intent
            val fallback = runCatching {
                val apkUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    apkFile
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(installIntent)
                AppUpdateInstallStateBus.update(AppUpdateInstallState.WaitingForUserConfirmation())
            }
            if (fallback.isSuccess) {
                Result.success(Unit)
            } else {
                val errMsg = sessionResult.exceptionOrNull()?.localizedMessage
                    ?: fallback.exceptionOrNull()?.localizedMessage
                    ?: "Could not start Android Package Installer."
                AppUpdateInstallStateBus.update(AppUpdateInstallState.Error(errMsg))
                Result.failure(IllegalStateException(errMsg))
            }
        }
    }

    private fun readAsciiLine(input: InputStream, maxLength: Int = 512): String? {
        val baos = ByteArrayOutputStream()
        while (baos.size() < maxLength) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8").trimEnd('\r')
            }
            if (b == '\n'.code) {
                return baos.toString("UTF-8").trimEnd('\r')
            }
            baos.write(b)
        }
        return baos.toString("UTF-8").trimEnd('\r')
    }

    private fun extractGatewayIp(connectivityManager: ConnectivityManager, network: Network): String? {
        return runCatching {
            val linkProps = connectivityManager.getLinkProperties(network) ?: return null
            val defaultGateway = linkProps.routes
                .firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address && !it.gateway!!.isAnyLocalAddress }
                ?.gateway?.hostAddress
            if (!defaultGateway.isNullOrBlank()) return defaultGateway
            linkProps.routes
                .mapNotNull { it.gateway as? Inet4Address }
                .firstOrNull { !it.isAnyLocalAddress && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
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

    private fun readInstalledSignatureDigests(context: Context): Set<String> {
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            }
            extractSignatureDigests(info)
        }.getOrDefault(emptySet())
    }

    private fun readArchiveSignatureDigests(context: Context, apkFile: File): Set<String> {
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
            }
            info?.let { extractSignatureDigests(it) }.orEmpty()
        }.getOrDefault(emptySet())
    }

    private fun extractSignatureDigests(pkgInfo: PackageInfo): Set<String> {
        val rawSigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            if (signingInfo != null) {
                if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
            } else {
                null
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        } ?: return emptySet()

        return rawSigs.mapNotNull { sig ->
            runCatching {
                val md = MessageDigest.getInstance("SHA-256")
                md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }.toSet()
    }
}

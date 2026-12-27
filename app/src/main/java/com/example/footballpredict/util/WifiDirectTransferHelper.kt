package com.example.footballpredict.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pDeviceList
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlin.coroutines.resume

data class TransferResult(
    val success: Boolean,
    val message: String
)

data class WifiAutoConnectStatus(
    val isWifiEnabled: Boolean,
    val isLocationEnabled: Boolean,
    val isLocationRequired: Boolean,
    val hasNearbyWifiPermission: Boolean
) {
    val isReadyForAutoConnect: Boolean
        get() = isWifiEnabled && hasNearbyWifiPermission && (!isLocationRequired || isLocationEnabled)

    fun missingRequirementsSummary(): String {
        val missing = mutableListOf<String>()
        if (!isWifiEnabled) missing.add("Wi-Fi")
        if (isLocationRequired && !isLocationEnabled) missing.add("Location")
        if (!hasNearbyWifiPermission) missing.add("Nearby Wi-Fi Permission")
        return missing.joinToString(" • ")
    }
}

data class DiscoveredWifiPeer(
    val serviceName: String,
    val hostAddress: String,
    val port: Int,
    val source: String
)

data class WifiDirectDevicePeer(
    val deviceName: String,
    val deviceAddress: String,
    val statusLabel: String,
    val isGroupOwner: Boolean = false
)

data class WifiQrInfo(
    val mode: String, // "hotspot", "p2p", or "lan"
    val ssid: String,
    val passphrase: String,
    val host: String,
    val port: Int,
    val token: String
) {
    fun toQrJson(): String = JSONObject().apply {
        put("t", QR_TYPE)
        put("m", mode)
        if (ssid.isNotBlank()) put("s", ssid)
        if (passphrase.isNotBlank()) put("p", passphrase)
        put("h", host)
        put("pt", port)
        put("k", token)
    }.toString()

    companion object {
        const val QR_TYPE = "FP_WQR"

        fun isWifiQrPayload(raw: String): Boolean {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{")) return false
            return runCatching {
                JSONObject(trimmed).optString("t") == QR_TYPE
            }.getOrDefault(false)
        }

        fun parse(raw: String): WifiQrInfo? = runCatching {
            val obj = JSONObject(raw.trim())
            if (obj.optString("t") != QR_TYPE) return null
            val host = obj.optString("h").trim()
            val port = obj.optInt("pt", 0)
            val token = obj.optString("k").trim()
            if (host.isBlank() || port !in 1..65535 || token.isBlank()) return null
            WifiQrInfo(
                mode = obj.optString("m", "lan"),
                ssid = obj.optString("s", "").trim(),
                passphrase = obj.optString("p", "").trim(),
                host = host,
                port = port,
                token = token
            )
        }.getOrNull()
    }
}

data class HotspotQrSessionState(
    val isStarting: Boolean = true,
    val mode: String = "starting",
    val ssid: String = "",
    val passphrase: String = "",
    val hostIp: String = "",
    val port: Int = 0,
    val qrJson: String? = null,
    val statusMessage: String = "Opening local hotspot & preparing QR...",
    val transferredCount: Int = 0,
    val errorMessage: String? = null,
    val needsManualHotspotPrompt: Boolean = false
)

data class FetchWifiQrResult(
    val success: Boolean,
    val payload: String? = null,
    val message: String
)

private data class HotspotCredentials(
    val mode: String,
    val ssid: String,
    val passphrase: String,
    val hostIp: String,
    val release: () -> Unit
)

object WifiDirectTransferHelper {

    const val DEFAULT_PORT = 8888
    const val SERVICE_TYPE = "_unbeaten._tcp."

    fun getLocalIpAddress(): String {
        return try {
            val candidates = mutableListOf<Pair<Int, String>>()
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val host = addr.hostAddress ?: continue
                        val priority = when {
                            name.contains("p2p") || host.startsWith("192.168.49.") -> 0
                            name.contains("ap") || name.contains("swlan") || host.startsWith("192.168.43.") -> 1
                            name.contains("wlan") -> 2
                            else -> 3
                        }
                        candidates.add(priority to host)
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second ?: "192.168.49.1"
        } catch (e: Exception) {
            e.printStackTrace()
            "192.168.49.1"
        }
    }

    fun findActiveHotspotIp(preferP2p: Boolean = false): String? {
        return try {
            val candidates = mutableListOf<Pair<Int, String>>()
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val host = addr.hostAddress ?: continue
                        val priority = if (preferP2p) {
                            when {
                                name.contains("p2p") || host.startsWith("192.168.49.") -> 0
                                else -> null
                            }
                        } else {
                            when {
                                name.contains("ap") || name.contains("swlan") || name.startsWith("softap") -> 0
                                host.startsWith("192.168.43.") || host.startsWith("192.168.137.") -> 1
                                name.contains("wlan") && host.endsWith(".1") -> 2
                                else -> null
                            }
                        }
                        if (priority != null) {
                            candidates.add(priority to host)
                        }
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second
        } catch (_: Exception) {
            null
        }
    }

    fun getHotspotIpAddress(preferP2p: Boolean = false): String {
        findActiveHotspotIp(preferP2p)?.let { return it }
        return try {
            val candidates = mutableListOf<Pair<Int, String>>()
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val host = addr.hostAddress ?: continue
                        val priority = if (preferP2p) {
                            when {
                                name.contains("p2p") || host.startsWith("192.168.49.") -> 0
                                name.contains("ap") || name.contains("swlan") || host.startsWith("192.168.43.") -> 1
                                name.contains("wlan") -> 2
                                else -> 3
                            }
                        } else {
                            when {
                                name.contains("ap") || name.contains("swlan") || name.startsWith("softap") -> 0
                                host.startsWith("192.168.43.") || host.startsWith("192.168.137.") -> 1
                                name.contains("wlan") && host.endsWith(".1") -> 2
                                name.contains("wlan") -> 3
                                name.contains("p2p") || host.startsWith("192.168.49.") -> 4
                                else -> 5
                            }
                        }
                        candidates.add(priority to host)
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second ?: if (preferP2p) "192.168.49.1" else "192.168.43.1"
        } catch (e: Exception) {
            e.printStackTrace()
            if (preferP2p) "192.168.49.1" else "192.168.43.1"
        }
    }

    private suspend fun awaitHotspotIpAddress(preferP2p: Boolean, maxWaitMs: Long = 900L): String {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            findActiveHotspotIp(preferP2p)?.let { return it }
            delay(50L)
        }
        return getHotspotIpAddress(preferP2p)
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

    /**
     * Automatically opens a Local-Only Hotspot (with Wi-Fi Direct Autonomous Group and Same-Wi-Fi LAN
     * fallbacks), starts a dynamic TCP payload server, and publishes a single compact QR code that
     * any receiver can scan to auto-connect and download the payload in one step.
     */
    suspend fun startHotspotQrTransferServer(
        context: Context,
        payloadJson: String,
        onStateChanged: (HotspotQrSessionState) -> Unit,
        onClientTransferred: (Int) -> Unit = {}
    ) {
        val singleLinePayload = payloadJson.replace("\r", "").replace("\n", "")
        val token = UUID.randomUUID().toString().replace("-", "").take(8)
        onStateChanged(
            HotspotQrSessionState(
                isStarting = true,
                statusMessage = "Starting Wi-Fi hotspot & transfer server..."
            )
        )

        coroutineScope {
            val serverSocket = try {
                withContext(Dispatchers.IO) {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(0))
                    }
                }
            } catch (e: Exception) {
                onStateChanged(
                    HotspotQrSessionState(
                        isStarting = false,
                        errorMessage = "Could not open transfer port: ${e.localizedMessage ?: "error"}",
                        statusMessage = "Failed to start local transfer server."
                    )
                )
                return@coroutineScope
            }

            val actualPort = serverSocket.localPort
            var releaseNetwork: () -> Unit = {}

            val watcher = launch {
                try {
                    awaitCancellation()
                } finally {
                    runCatching { serverSocket.close() }
                    runCatching { releaseNetwork() }
                }
            }

            try {
                withContext(Dispatchers.IO) { tryEnableWifiAutomatically(context) }
                val autoStatus = checkAutoConnectStatus(context)
                val canOpenAutoHotspot = autoStatus.hasNearbyWifiPermission &&
                    (!autoStatus.isLocationRequired || autoStatus.isLocationEnabled)
                // Step 1: Try Android Local-Only Hotspot (API 26+)
                var creds: HotspotCredentials? = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && canOpenAutoHotspot) {
                    creds = startLocalOnlyHotspotInternal(context)
                }
                // Step 2: Fallback to Wi-Fi Direct Autonomous Group (creates WPA2 AP at 192.168.49.1)
                if (creds == null && canOpenAutoHotspot) {
                    creds = startWifiDirectGroupInternal(context)
                }
                val autoHotspotFailed = creds == null
                // Step 3: Fallback to Same Wi-Fi / Existing Hotspot LAN mode
                val activeCreds = creds ?: HotspotCredentials(
                    mode = "lan",
                    ssid = "",
                    passphrase = "",
                    hostIp = withContext(Dispatchers.IO) { getLocalIpAddress() },
                    release = {}
                )
                releaseNetwork = activeCreds.release

                val qrInfo = WifiQrInfo(
                    mode = activeCreds.mode,
                    ssid = activeCreds.ssid,
                    passphrase = activeCreds.passphrase,
                    host = activeCreds.hostIp,
                    port = actualPort,
                    token = token
                )
                val statusLabel = when (activeCreds.mode) {
                    "hotspot" -> "Hotspot active! Receiver scans this QR to connect & transfer automatically."
                    "p2p" -> "Wi-Fi Direct Group active! Receiver scans this QR to connect & transfer."
                    else -> "Could not open Hotspot automatically. Turn on your Mobile Hotspot below or stay on the same Wi-Fi (${activeCreds.hostIp})."
                }
                val deliveredCounter = AtomicInteger(0)
                val baseState = HotspotQrSessionState(
                    isStarting = false,
                    mode = activeCreds.mode,
                    ssid = activeCreds.ssid,
                    passphrase = activeCreds.passphrase,
                    hostIp = activeCreds.hostIp,
                    port = actualPort,
                    qrJson = qrInfo.toQrJson(),
                    statusMessage = statusLabel,
                    transferredCount = 0,
                    needsManualHotspotPrompt = autoHotspotFailed
                )
                onStateChanged(baseState)

                // Serve payload to every receiver that scans the QR
                withContext(Dispatchers.IO) {
                    while (isActive && !serverSocket.isClosed) {
                        val socket = try {
                            serverSocket.accept()
                        } catch (e: Exception) {
                            if (!isActive || serverSocket.isClosed) break
                            continue
                        }
                        launch(Dispatchers.IO) {
                            try {
                                socket.tcpNoDelay = true
                                socket.soTimeout = 10_000
                                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8), 64 * 1024)
                                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8), 64 * 1024)
                                val request = reader.readLine()?.trim().orEmpty()
                                if (request == "PULL $token") {
                                    writer.write(singleLinePayload)
                                    writer.write("\n")
                                    writer.flush()
                                    val count = deliveredCounter.incrementAndGet()
                                    onStateChanged(
                                        baseState.copy(
                                            transferredCount = count,
                                            statusMessage = "Transferred successfully ($count device${if (count == 1) "" else "s"})! Ready for another scan."
                                        )
                                    )
                                    onClientTransferred(count)
                                } else {
                                    writer.write("ERR_UNAUTHORIZED\n")
                                    writer.flush()
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                            } finally {
                                runCatching { socket.close() }
                            }
                        }
                    }
                }
            } finally {
                watcher.cancel()
                runCatching { serverSocket.close() }
                runCatching { releaseNetwork() }
            }
        }
    }

    /**
     * Opens a Local-Only Hotspot (with Wi-Fi Direct Group & same-Wi-Fi LAN fallback) and streams
     * this device's auto-located User App APK in 64 KB chunks to any nearby player who scans the QR.
     */
    suspend fun startHotspotApkUpdateServer(
        context: Context,
        apkMeta: SelfApkMetadata,
        onStateChanged: (HotspotQrSessionState) -> Unit,
        onClientTransferred: (Int) -> Unit = {}
    ) {
        val token = UUID.randomUUID().toString().replace("-", "").take(8)
        onStateChanged(
            HotspotQrSessionState(
                isStarting = true,
                statusMessage = "Starting Wi-Fi hotspot & app update server..."
            )
        )

        coroutineScope {
            val serverSocket = try {
                withContext(Dispatchers.IO) {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(0))
                    }
                }
            } catch (e: Exception) {
                onStateChanged(
                    HotspotQrSessionState(
                        isStarting = false,
                        errorMessage = "Could not open update port: ${e.localizedMessage ?: "error"}",
                        statusMessage = "Failed to start local update server."
                    )
                )
                return@coroutineScope
            }

            val actualPort = serverSocket.localPort
            var releaseNetwork: () -> Unit = {}

            val watcher = launch {
                try {
                    awaitCancellation()
                } finally {
                    runCatching { serverSocket.close() }
                    runCatching { releaseNetwork() }
                }
            }

            try {
                tryEnableWifiAutomatically(context)
                var creds: HotspotCredentials? = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasWifiDirectPermission(context)) {
                    creds = startLocalOnlyHotspotInternal(context)
                }
                if (creds == null && hasWifiDirectPermission(context)) {
                    creds = startWifiDirectGroupInternal(context)
                }
                val autoHotspotFailed = creds == null
                val activeCreds = creds ?: HotspotCredentials(
                    mode = "lan",
                    ssid = "",
                    passphrase = "",
                    hostIp = getLocalIpAddress(),
                    release = {}
                )
                releaseNetwork = activeCreds.release

                val qrInfo = AppUpdateQrInfo(
                    mode = activeCreds.mode,
                    ssid = activeCreds.ssid,
                    passphrase = activeCreds.passphrase,
                    host = activeCreds.hostIp,
                    port = actualPort,
                    token = token,
                    packageName = apkMeta.packageName,
                    versionCode = apkMeta.versionCode,
                    versionName = apkMeta.versionName,
                    sizeBytes = apkMeta.sizeBytes,
                    sha256 = apkMeta.sha256
                )
                val statusLabel = when (activeCreds.mode) {
                    "hotspot" -> "Hotspot active! Other players scan this QR in Settings → App Update to get v${apkMeta.versionName}."
                    "p2p" -> "Wi-Fi Direct Group active! Other players scan this QR in Settings → App Update."
                    else -> "Could not open Hotspot automatically. Turn on your Mobile Hotspot below or stay on the same Wi-Fi (${activeCreds.hostIp})."
                }
                val deliveredCounter = AtomicInteger(0)
                val baseState = HotspotQrSessionState(
                    isStarting = false,
                    mode = activeCreds.mode,
                    ssid = activeCreds.ssid,
                    passphrase = activeCreds.passphrase,
                    hostIp = activeCreds.hostIp,
                    port = actualPort,
                    qrJson = qrInfo.toQrJson(),
                    statusMessage = statusLabel,
                    transferredCount = 0,
                    needsManualHotspotPrompt = autoHotspotFailed
                )
                onStateChanged(baseState)

                withContext(Dispatchers.IO) {
                    while (isActive && !serverSocket.isClosed) {
                        val socket = try {
                            serverSocket.accept()
                        } catch (e: Exception) {
                            if (!isActive || serverSocket.isClosed) break
                            continue
                        }
                        launch(Dispatchers.IO) {
                            try {
                                socket.tcpNoDelay = true
                                socket.soTimeout = 60_000
                                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8), 8 * 1024)
                                val out = socket.getOutputStream()
                                val request = reader.readLine()?.trim().orEmpty()
                                if (request == "PULL_APK $token" && apkMeta.apkFile.exists() && apkMeta.apkFile.canRead()) {
                                    val header = "OK ${apkMeta.sizeBytes} ${apkMeta.sha256}\n"
                                    out.write(header.toByteArray(Charsets.UTF_8))
                                    java.io.FileInputStream(apkMeta.apkFile).use { fis ->
                                        val buffer = ByteArray(64 * 1024)
                                        while (true) {
                                            val read = fis.read(buffer)
                                            if (read <= 0) break
                                            out.write(buffer, 0, read)
                                        }
                                    }
                                    out.flush()
                                    val count = deliveredCounter.incrementAndGet()
                                    onStateChanged(
                                        baseState.copy(
                                            transferredCount = count,
                                            statusMessage = "Shared v${apkMeta.versionName} with $count player${if (count == 1) "" else "s"}! Keep open for more players."
                                        )
                                    )
                                    onClientTransferred(count)
                                } else {
                                    out.write("ERR_UNAUTHORIZED\n".toByteArray(Charsets.UTF_8))
                                    out.flush()
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                            } finally {
                                runCatching { socket.close() }
                            }
                        }
                    }
                }
            } finally {
                watcher.cancel()
                runCatching { serverSocket.close() }
                runCatching { releaseNetwork() }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun startLocalOnlyHotspotInternal(context: Context): HotspotCredentials? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val wifiManager = runCatching {
            context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        }.getOrNull() ?: return null

        val rawCreds = withTimeoutOrNull(3500L) {
            suspendCancellableCoroutine<HotspotCredentials?> { cont ->
                try {
                    val callback = object : WifiManager.LocalOnlyHotspotCallback() {
                        override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation?) {
                            if (reservation == null) {
                                if (cont.isActive) cont.resume(null)
                                return
                            }
                            val (ssid, pass) = extractHotspotSsidAndPass(reservation)
                            if (ssid.isBlank()) {
                                runCatching { reservation.close() }
                                if (cont.isActive) cont.resume(null)
                                return
                            }
                            if (cont.isActive) {
                                cont.resume(
                                    HotspotCredentials(
                                        mode = "hotspot",
                                        ssid = ssid,
                                        passphrase = pass,
                                        hostIp = "",
                                        release = { runCatching { reservation.close() } }
                                    )
                                )
                            } else {
                                runCatching { reservation.close() }
                            }
                        }

                        override fun onStopped() {
                            if (cont.isActive) cont.resume(null)
                        }

                        override fun onFailed(reason: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                    wifiManager.startLocalOnlyHotspot(callback, Handler(Looper.getMainLooper()))
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        } ?: return null

        val resolvedIp = withContext(Dispatchers.IO) { awaitHotspotIpAddress(preferP2p = false) }
        return rawCreds.copy(hostIp = resolvedIp)
    }

    @Suppress("DEPRECATION")
    private fun extractHotspotSsidAndPass(
        reservation: WifiManager.LocalOnlyHotspotReservation
    ): Pair<String, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val softAp = reservation.softApConfiguration
            val ssid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val wifiSsid = softAp.wifiSsid
                val fromBytes = wifiSsid?.bytes?.let { bytes ->
                    if (bytes.isNotEmpty()) String(bytes, Charsets.UTF_8).trim('"') else ""
                }.orEmpty()
                fromBytes.ifBlank {
                    wifiSsid?.toString()?.trim('"') ?: softAp.ssid.orEmpty()
                }
            } else {
                softAp.ssid.orEmpty()
            }
            val pass = softAp.passphrase.orEmpty()
            if (ssid.isNotBlank()) return ssid to pass
        }
        val cfg = reservation.wifiConfiguration
        val ssid = cfg?.SSID?.trim('"').orEmpty()
        val pass = cfg?.preSharedKey?.trim('"').orEmpty()
        return ssid to pass
    }

    @SuppressLint("MissingPermission")
    private suspend fun startWifiDirectGroupInternal(context: Context): HotspotCredentials? {
        val manager = runCatching {
            context.applicationContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        }.getOrNull() ?: return null
        val channel = runCatching {
            manager.initialize(context.applicationContext, Looper.getMainLooper(), null)
        }.getOrNull() ?: return null

        return withTimeoutOrNull(3500L) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                val retryDelays = longArrayOf(100L, 150L, 250L, 400L)

                fun fetchGroupDetails(attempt: Int = 0) {
                    if (!cont.isActive) return
                    runCatching {
                        manager.requestGroupInfo(channel) { group ->
                            val ssid = group?.networkName.orEmpty()
                            val pass = group?.passphrase.orEmpty()
                            if (ssid.isNotBlank() && cont.isActive) {
                                val ip = getHotspotIpAddress(preferP2p = true)
                                cont.resume(
                                    HotspotCredentials(
                                        mode = "p2p",
                                        ssid = ssid,
                                        passphrase = pass,
                                        hostIp = ip,
                                        release = { runCatching { manager.removeGroup(channel, null) } }
                                    )
                                )
                            } else if (attempt < retryDelays.size && cont.isActive) {
                                handler.postDelayed({ fetchGroupDetails(attempt + 1) }, retryDelays[attempt])
                            } else if (cont.isActive) {
                                cont.resume(null)
                            }
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }

                runCatching {
                    manager.createGroup(channel, object : WifiP2pManager.ActionListener {
                        override fun onSuccess() {
                            handler.postDelayed({ fetchGroupDetails(0) }, 100L)
                        }

                        override fun onFailure(reason: Int) {
                            // Group might already exist — check if we can reuse it
                            fetchGroupDetails(retryDelays.size)
                        }
                    })
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    /**
     * Automatically connects to the sender's Hotspot / Wi-Fi Direct network encoded in the QR code
     * (using WifiNetworkSpecifier on Android 10+) and downloads the transfer payload in one step.
     */
    suspend fun connectAndFetchFromWifiQr(
        context: Context,
        qrInfo: WifiQrInfo,
        onStatus: (String) -> Unit = {}
    ): FetchWifiQrResult {
        // Same-Wi-Fi / LAN mode — pull directly without changing Wi-Fi
        if (qrInfo.ssid.isBlank() || qrInfo.mode == "lan") {
            onStatus("Connecting to sender at ${qrInfo.host}:${qrInfo.port}...")
            return pullPayloadWithRetries(
                host = qrInfo.host,
                port = qrInfo.port,
                token = qrInfo.token,
                socketFactory = SocketFactory.getDefault(),
                maxAttempts = 4
            )
        }

        // Android 10+ (API 29+): Auto-join sender's Hotspot/P2P AP via WifiNetworkSpecifier and bind socket!
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val connectivityManager = runCatching {
                context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            }.getOrNull()
            if (connectivityManager != null) {
                onStatus("Joining sender hotspot \"${qrInfo.ssid}\" — tap Connect if prompted...")
                val specifierBuilder = WifiNetworkSpecifier.Builder()
                    .setSsid(qrInfo.ssid)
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
                        if (!networkDeferred.isCompleted) {
                            networkDeferred.complete(network)
                        }
                    }

                    override fun onUnavailable() {
                        if (!networkDeferred.isCompleted) {
                            networkDeferred.complete(null)
                        }
                    }
                }

                val requested = runCatching {
                    connectivityManager.requestNetwork(request, callback, 25_000)
                }.isSuccess

                if (requested) {
                    try {
                        val boundNetwork = withTimeoutOrNull(26_000L) { networkDeferred.await() }
                        if (boundNetwork != null) {
                            onStatus("Connected to \"${qrInfo.ssid}\"! Downloading data...")
                            delay(80L) // Brief settle for SoftAP DHCP & route
                            val gatewayIp = extractGatewayIp(connectivityManager, boundNetwork)
                            val candidateHosts = buildList {
                                if (!gatewayIp.isNullOrBlank()) add(gatewayIp)
                                if (qrInfo.host.isNotBlank()) add(qrInfo.host)
                                add(if (qrInfo.mode == "p2p") "192.168.49.1" else "192.168.43.1")
                            }.distinct()
                            runCatching { connectivityManager.bindProcessToNetwork(boundNetwork) }
                            try {
                                val pullResult = pullPayloadFromCandidates(
                                    hosts = candidateHosts,
                                    port = qrInfo.port,
                                    token = qrInfo.token,
                                    socketFactory = boundNetwork.socketFactory,
                                    rounds = 4
                                )
                                return pullResult
                            } finally {
                                runCatching { connectivityManager.bindProcessToNetwork(null) }
                            }
                        }
                    } finally {
                        runCatching { connectivityManager.unregisterNetworkCallback(callback) }
                    }
                }
            }
            // Fallback: maybe user is already connected to the hotspot manually
            onStatus("Trying direct connection to ${qrInfo.host}:${qrInfo.port}...")
            val directAttempt = pullPayloadWithRetries(
                host = qrInfo.host,
                port = qrInfo.port,
                token = qrInfo.token,
                socketFactory = SocketFactory.getDefault(),
                maxAttempts = 2
            )
            if (directAttempt.success) return directAttempt
            return FetchWifiQrResult(
                success = false,
                message = "Could not auto-join \"${qrInfo.ssid}\". Tap Connect on the Wi-Fi prompt or join Wi-Fi \"${qrInfo.ssid}\" (pass: ${qrInfo.passphrase}) and scan again."
            )
        }

        // Android 8–9 (API 24–28): Attempt legacy WifiConfiguration join then pull
        onStatus("Connecting to Wi-Fi \"${qrInfo.ssid}\"...")
        @Suppress("DEPRECATION")
        runCatching {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiManager != null) {
                if (!wifiManager.isWifiEnabled) {
                    wifiManager.isWifiEnabled = true
                }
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
        onStatus("Downloading data from ${qrInfo.host}:${qrInfo.port}...")
        return pullPayloadWithRetries(
            host = qrInfo.host,
            port = qrInfo.port,
            token = qrInfo.token,
            socketFactory = SocketFactory.getDefault(),
            maxAttempts = 6
        )
    }

    suspend fun pullPayloadFromCandidates(
        hosts: List<String>,
        port: Int,
        token: String,
        socketFactory: SocketFactory = SocketFactory.getDefault(),
        rounds: Int = 3
    ): FetchWifiQrResult {
        val cleanHosts = hosts.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanHosts.isEmpty()) {
            return FetchWifiQrResult(false, null, "No sender host IP available.")
        }
        var lastError = "Unable to reach sender on port $port"
        for (round in 1..rounds) {
            val connectTimeoutMs = if (round == 1) 1400 else 2000
            if (cleanHosts.size == 1) {
                val result = pullPayloadFromServer(cleanHosts.first(), port, token, socketFactory, connectTimeoutMs)
                if (result.success) return result
                lastError = result.message
            } else {
                val roundWinner = probeHostsInParallel(
                    hosts = cleanHosts,
                    port = port,
                    token = token,
                    socketFactory = socketFactory,
                    connectTimeoutMs = connectTimeoutMs
                )
                if (roundWinner.success) return roundWinner
                lastError = roundWinner.message
            }
            if (round < rounds) {
                delay(150L)
            }
        }
        return FetchWifiQrResult(success = false, message = lastError)
    }

    private suspend fun probeHostsInParallel(
        hosts: List<String>,
        port: Int,
        token: String,
        socketFactory: SocketFactory,
        connectTimeoutMs: Int
    ): FetchWifiQrResult {
        val winner = CompletableDeferred<FetchWifiQrResult>()
        val remaining = AtomicInteger(hosts.size)
        val latestError = java.util.concurrent.atomic.AtomicReference("Unable to reach sender on port $port")
        val probeJob = kotlinx.coroutines.SupervisorJob()
        val probeScope = kotlinx.coroutines.CoroutineScope(probeJob + Dispatchers.IO)
        return try {
            hosts.forEach { host ->
                probeScope.launch {
                    val res = pullPayloadFromServer(host, port, token, socketFactory, connectTimeoutMs)
                    if (res.success) {
                        winner.complete(res)
                    } else {
                        latestError.set(res.message)
                        if (remaining.decrementAndGet() == 0) {
                            winner.complete(FetchWifiQrResult(false, null, latestError.get()))
                        }
                    }
                }
            }
            winner.await()
        } finally {
            probeJob.cancel()
        }
    }

    suspend fun pullPayloadWithRetries(
        host: String,
        port: Int,
        token: String,
        socketFactory: SocketFactory = SocketFactory.getDefault(),
        maxAttempts: Int = 4
    ): FetchWifiQrResult {
        var lastError = "Unable to reach sender at $host:$port"
        for (attempt in 1..maxAttempts) {
            val result = pullPayloadFromServer(host, port, token, socketFactory, connectTimeoutMs = 1800)
            if (result.success) return result
            lastError = result.message
            if (attempt < maxAttempts) {
                delay(200L)
            }
        }
        return FetchWifiQrResult(success = false, message = lastError)
    }

    suspend fun pullPayloadFromServer(
        host: String,
        port: Int,
        token: String,
        socketFactory: SocketFactory = SocketFactory.getDefault(),
        connectTimeoutMs: Int = 2000
    ): FetchWifiQrResult = withContext(Dispatchers.IO) {
        val socketRef = java.util.concurrent.atomic.AtomicReference<Socket?>(null)
        val completionHandle = coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { socketRef.get()?.close() }
            }
        }
        try {
            val socket = socketFactory.createSocket()
            socketRef.set(socket)
            if (!isActive) {
                runCatching { socket.close() }
                return@withContext FetchWifiQrResult(false, null, "Cancelled")
            }
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host.trim(), port), connectTimeoutMs)
            socket.soTimeout = 10_000

            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8), 64 * 1024)
            writer.write("PULL $token\n")
            writer.flush()

            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8), 64 * 1024)
            val payload = reader.readLine()
            when {
                payload.isNullOrBlank() -> FetchWifiQrResult(false, null, "Sender closed connection without data.")
                payload.trim() == "ERR_UNAUTHORIZED" -> FetchWifiQrResult(false, null, "Transfer session expired. Refresh QR on sender.")
                else -> FetchWifiQrResult(true, payload, "Data received via Wi-Fi Hotspot QR!")
            }
        } catch (e: Exception) {
            FetchWifiQrResult(false, null, "Connection failed to $host:$port — ${e.localizedMessage ?: "unreachable"}")
        } finally {
            completionHandle?.dispose()
            runCatching { socketRef.getAndSet(null)?.close() }
        }
    }

    suspend fun startServer(
        port: Int = DEFAULT_PORT,
        isAccepting: () -> Boolean = { true },
        onServerStarted: (Int) -> Unit = {},
        onDataReceived: (String) -> Unit
    ) {
        coroutineScope {
            val serverSocket = try {
                withContext(Dispatchers.IO) {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(port))
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                return@coroutineScope
            }

            onServerStarted(serverSocket.localPort)
            val watcher = launch {
                try {
                    awaitCancellation()
                } finally {
                    runCatching { serverSocket.close() }
                }
            }

            try {
                withContext(Dispatchers.IO) {
                    while (isActive && !serverSocket.isClosed) {
                        val socket = try {
                            serverSocket.accept()
                        } catch (e: Exception) {
                            if (!isActive || serverSocket.isClosed) break
                            throw e
                        }
                        try {
                            socket.tcpNoDelay = true
                            socket.soTimeout = 10_000
                            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8), 64 * 1024)
                            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8), 64 * 1024)
                            val line = reader.readLine()
                            if (!line.isNullOrBlank()) {
                                if (isAccepting()) {
                                    onDataReceived(line)
                                    writer.write("SUCCESS\n")
                                } else {
                                    writer.write("LOCKED\n")
                                }
                                writer.flush()
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        } finally {
                            runCatching { socket.close() }
                        }
                    }
                }
            } catch (e: Exception) {
                if (isActive) {
                    e.printStackTrace()
                }
            } finally {
                watcher.cancel()
                runCatching { serverSocket.close() }
            }
        }
    }

    suspend fun sendDataToIp(ip: String, port: Int = DEFAULT_PORT, jsonData: String): Boolean {
        return sendDataToIpWithStatus(ip, port, jsonData).success
    }

    suspend fun sendDataToIpWithStatus(
        ip: String,
        port: Int = DEFAULT_PORT,
        jsonData: String
    ): TransferResult {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) {
            return TransferResult(false, "Please enter a valid receiver IP address.")
        }
        return withContext(Dispatchers.IO) {
            var socket: Socket? = null
            try {
                socket = Socket()
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(cleanIp, port), 2500)
                socket.soTimeout = 5000

                val singleLinePayload = jsonData.replace("\r", "").replace("\n", "")
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8), 64 * 1024)
                writer.write(singleLinePayload)
                writer.write("\n")
                writer.flush()

                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8), 64 * 1024)
                val response = runCatching { reader.readLine() }.getOrNull()
                when (response?.trim()) {
                    "LOCKED" -> TransferResult(false, "Receiver has locked incoming transfers.")
                    "SUCCESS", null -> TransferResult(true, "Sent via Wi-Fi Direct to $cleanIp:$port")
                    else -> TransferResult(true, "Transfer delivered ($response)")
                }
            } catch (e: Exception) {
                e.printStackTrace()
                TransferResult(false, "Connection failed to $cleanIp:$port — ${e.localizedMessage ?: "unreachable"}")
            } finally {
                runCatching { socket?.close() }
            }
        }
    }

    fun registerNsdService(
        context: Context,
        serviceName: String,
        port: Int = DEFAULT_PORT
    ): () -> Unit {
        val nsdManager = runCatching {
            context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        }.getOrNull() ?: return {}

        val serviceInfo = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = SERVICE_TYPE
            this.port = port
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
        }

        runCatching {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }

        return {
            runCatching { nsdManager.unregisterService(listener) }
        }
    }

    fun discoverNsdPeers(context: Context): Flow<List<DiscoveredWifiPeer>> = callbackFlow {
        val nsdManager = runCatching {
            context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        }.getOrNull()

        if (nsdManager == null) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }

        val peers = linkedMapOf<String, DiscoveredWifiPeer>()
        val resolveQueue = ArrayDeque<NsdServiceInfo>()
        var isResolving = false

        fun resolveNext() {
            val nextService: NsdServiceInfo
            synchronized(resolveQueue) {
                if (isResolving || resolveQueue.isEmpty()) return
                isResolving = true
                nextService = resolveQueue.removeFirst()
            }
            val started = runCatching {
                @Suppress("DEPRECATION")
                nsdManager.resolveService(nextService, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        synchronized(resolveQueue) { isResolving = false }
                        resolveNext()
                    }
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val host = serviceInfo.host?.hostAddress
                        if (!host.isNullOrBlank()) {
                            val peer = DiscoveredWifiPeer(
                                serviceName = serviceInfo.serviceName,
                                hostAddress = host,
                                port = serviceInfo.port,
                                source = "Wi-Fi NSD"
                            )
                            synchronized(peers) {
                                peers[serviceInfo.serviceName] = peer
                                trySend(peers.values.toList())
                            }
                        }
                        synchronized(resolveQueue) { isResolving = false }
                        resolveNext()
                    }
                })
            }.isSuccess
            if (!started) {
                synchronized(resolveQueue) { isResolving = false }
                resolveNext()
            }
        }

        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                synchronized(peers) { trySend(peers.values.toList()) }
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}

            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_unbeaten")) return
                synchronized(resolveQueue) {
                    if (resolveQueue.none { it.serviceName == service.serviceName }) {
                        resolveQueue.addLast(service)
                    }
                }
                resolveNext()
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                synchronized(peers) {
                    peers.remove(service.serviceName)
                    trySend(peers.values.toList())
                }
            }
        }

        runCatching {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        }.onFailure {
            trySend(emptyList())
        }

        awaitClose {
            synchronized(resolveQueue) { resolveQueue.clear() }
            runCatching { nsdManager.stopServiceDiscovery(discoveryListener) }
        }
    }

    fun requiredWifiDirectPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            Manifest.permission.ACCESS_FINE_LOCATION
        }
    }

    fun hasWifiDirectPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, requiredWifiDirectPermission()) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun checkAutoConnectStatus(context: Context): WifiAutoConnectStatus {
        val wifiEnabled = runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wm?.isWifiEnabled ?: true
        }.getOrDefault(true)

        val locationRequired = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        val locationEnabled = runCatching {
            val lm = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            if (lm == null) {
                true
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        }.getOrDefault(true)

        return WifiAutoConnectStatus(
            isWifiEnabled = wifiEnabled,
            isLocationEnabled = locationEnabled,
            isLocationRequired = locationRequired,
            hasNearbyWifiPermission = hasWifiDirectPermission(context)
        )
    }

    /**
     * Automatically turns on Wi-Fi on Android < 10 (API 24–28). Returns true if Wi-Fi is already
     * enabled or was enabled programmatically; false on Android 10+ where OS requires the user panel.
     */
    @Suppress("DEPRECATION")
    fun tryEnableWifiAutomatically(context: Context): Boolean {
        return runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                ?: return false
            if (wm.isWifiEnabled) return true
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                wm.setWifiEnabled(true)
            } else {
                false
            }
        }.getOrDefault(false)
    }

    /**
     * Ensures Wi-Fi is turned on: turns it on directly when permitted by Android, otherwise opens
     * Android's floating Wi-Fi Quick Settings panel (API 29+) or Wi-Fi settings immediately.
     */
    fun ensureWifiEnabledOrPrompt(context: Context): Boolean {
        if (tryEnableWifiAutomatically(context)) return true
        openWifiSettings(context)
        return false
    }

    fun openWifiSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val started = runCatching { context.startActivity(intent) }.isSuccess
        if (!started) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    /**
     * Opens the device's Mobile Hotspot & Tethering settings screen so the host can turn on
     * Hotspot manually whenever Android/OEM restrictions block automatic Local-Only Hotspot.
     */
    fun openHotspotSettings(context: Context) {
        val intents = listOf(
            Intent().apply {
                setClassName("com.android.settings", "com.android.settings.TetherSettings")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent("android.settings.TETHER_SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        for (intent in intents) {
            val started = runCatching { context.startActivity(intent) }.isSuccess
            if (started) return
        }
    }

    fun openLocationSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun startWifiDirectDiscovery(
        context: Context,
        onPeersUpdated: (List<WifiDirectDevicePeer>) -> Unit,
        onGroupOwnerIp: (String) -> Unit,
        onStatus: (String) -> Unit
    ): () -> Unit {
        val manager = runCatching {
            context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        }.getOrNull()
        val channel = manager?.let { runCatching { it.initialize(context, Looper.getMainLooper(), null) }.getOrNull() }

        if (manager == null || channel == null) {
            onStatus("Wi-Fi Direct hardware unavailable; use Hotspot QR or direct IP.")
            return {}
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        if (hasWifiDirectPermission(context)) {
                            runCatching {
                                manager.requestPeers(channel) { peerList: WifiP2pDeviceList? ->
                                    val devices = peerList?.deviceList?.map { dev ->
                                        WifiDirectDevicePeer(
                                            deviceName = dev.deviceName.ifBlank { dev.deviceAddress },
                                            deviceAddress = dev.deviceAddress,
                                            statusLabel = p2pStatusLabel(dev.status),
                                            isGroupOwner = dev.isGroupOwner
                                        )
                                    } ?: emptyList()
                                    onPeersUpdated(devices)
                                }
                            }
                        }
                    }
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        runCatching {
                            manager.requestConnectionInfo(channel) { info ->
                                val host = info?.groupOwnerAddress?.hostAddress
                                if (!host.isNullOrBlank()) {
                                    onGroupOwnerIp(host)
                                    onStatus(
                                        if (info.isGroupOwner) "Wi-Fi Direct Group Owner ($host)"
                                        else "Connected to Wi-Fi Direct Host ($host)"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(receiver, filter)
            }
        }

        if (hasWifiDirectPermission(context)) {
            runCatching {
                manager.discoverPeers(channel, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        onStatus("Scanning Wi-Fi Direct peers & local network...")
                    }
                    override fun onFailure(reason: Int) {
                        onStatus("Wi-Fi Direct P2P scan code $reason — Hotspot QR / local IP ready.")
                    }
                })
            }
        } else {
            onStatus("Grant Nearby Wi-Fi Devices permission for Hotspot / P2P, or use local IP directly.")
        }

        return {
            runCatching { context.unregisterReceiver(receiver) }
            runCatching { manager.stopPeerDiscovery(channel, null) }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToWifiDirectPeer(
        context: Context,
        deviceAddress: String,
        onStatus: (String) -> Unit
    ) {
        val manager = runCatching {
            context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        }.getOrNull()
        val channel = manager?.let { runCatching { it.initialize(context, Looper.getMainLooper(), null) }.getOrNull() }
        if (manager == null || channel == null || !hasWifiDirectPermission(context)) {
            onStatus("Unable to initiate Wi-Fi Direct pairing on this device.")
            return
        }
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
        }
        runCatching {
            manager.connect(channel, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    onStatus("Wi-Fi Direct pairing requested...")
                }
                override fun onFailure(reason: Int) {
                    onStatus("Wi-Fi Direct connect failed ($reason). Use Hotspot QR instead.")
                }
            })
        }
    }

    private fun p2pStatusLabel(status: Int): String = when (status) {
        WifiP2pDevice.CONNECTED -> "Connected"
        WifiP2pDevice.INVITED -> "Invited"
        WifiP2pDevice.FAILED -> "Failed"
        WifiP2pDevice.AVAILABLE -> "Available"
        WifiP2pDevice.UNAVAILABLE -> "Unavailable"
        else -> "Nearby"
    }
}

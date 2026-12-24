package com.example.footballpredict.admin.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview as CameraPreview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.BorderStroke
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun AdminWifiDirectSendDialog(
    title: String,
    subtitle: String,
    payloadJson: String,
    onDismiss: () -> Unit,
    onSentSuccess: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var sessionKey by remember { mutableStateOf(0) }
    var hotspotState by remember { mutableStateOf(HotspotQrSessionState()) }
    var hotspotQrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showManualFallback by remember { mutableStateOf(false) }

    // Manual IP fallback state
    var localIp by remember { mutableStateOf(WifiDirectTransferHelper.getLocalIpAddress()) }
    var targetIp by remember { mutableStateOf("192.168.49.1") }
    var isSendingManual by remember { mutableStateOf(false) }
    var manualStatus by remember { mutableStateOf("Tap a discovered participant device or enter their Receiver IP.") }
    var manualSuccess by remember { mutableStateOf(false) }
    val nsdPeers by WifiDirectTransferHelper.discoverNsdPeers(context).collectAsState(initial = emptyList())

    val lifecycleOwner = LocalLifecycleOwner.current
    var autoConnectStatus by remember {
        mutableStateOf(WifiDirectTransferHelper.checkAutoConnectStatus(context))
    }
    var openedHotspotSettings by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
        if (granted) {
            sessionKey++
        } else {
            hotspotState = hotspotState.copy(
                statusMessage = "Nearby Wi-Fi permission declined — turn on Hotspot below or use same Wi-Fi.",
                needsManualHotspotPrompt = true
            )
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val prevReady = autoConnectStatus.isReadyForAutoConnect
                val updated = WifiDirectTransferHelper.checkAutoConnectStatus(context)
                autoConnectStatus = updated
                if ((!prevReady && updated.isReadyForAutoConnect) || openedHotspotSettings) {
                    openedHotspotSettings = false
                    sessionKey++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        var currentStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
        if (!currentStatus.isWifiEnabled) {
            WifiDirectTransferHelper.ensureWifiEnabledOrPrompt(context)
            currentStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
        }
        autoConnectStatus = currentStatus
        if (!currentStatus.hasNearbyWifiPermission) {
            permissionLauncher.launch(WifiDirectTransferHelper.requiredWifiDirectPermission())
        }
    }

    // Automatically open Hotspot + TCP server & publish single crisp Hotspot QR code
    LaunchedEffect(payloadJson, sessionKey) {
        WifiDirectTransferHelper.startHotspotQrTransferServer(
            context = context,
            payloadJson = payloadJson,
            onStateChanged = { newState ->
                hotspotState = newState
            },
            onClientTransferred = { count ->
                onSentSuccess("Sent via Wi-Fi Hotspot QR to $count participant${if (count == 1) "" else "s"}!")
            }
        )
    }

    LaunchedEffect(hotspotState.qrJson) {
        val raw = hotspotState.qrJson
        hotspotQrBitmap = if (!raw.isNullOrBlank()) {
            withContext(Dispatchers.Default) {
                QrBitmapHelper.createQrBitmap(raw, 640)
            }
        } else {
            null
        }
    }

    LaunchedEffect(showManualFallback) {
        if (showManualFallback) {
            while (true) {
                localIp = WifiDirectTransferHelper.getLocalIpAddress()
                delay(2000L)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.WifiTethering, contentDescription = "Wi-Fi Hotspot QR", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

                if (!autoConnectStatus.isReadyForAutoConnect) {
                    AdminWifiAutoConnectPromptCard(
                        status = autoConnectStatus,
                        onEnableWifi = { WifiDirectTransferHelper.ensureWifiEnabledOrPrompt(context) },
                        onEnableLocation = { WifiDirectTransferHelper.openLocationSettings(context) },
                        onRequestPermission = {
                            permissionLauncher.launch(WifiDirectTransferHelper.requiredWifiDirectPermission())
                        },
                        onRecheck = {
                            autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
                            if (autoConnectStatus.isReadyForAutoConnect) sessionKey++
                        }
                    )
                }

                if (!hotspotState.isStarting && hotspotState.needsManualHotspotPrompt) {
                    AdminManualHotspotPromptCard(
                        onOpenHotspotSettings = {
                            openedHotspotSettings = true
                            WifiDirectTransferHelper.openHotspotSettings(context)
                        },
                        onRetryAutoHotspot = {
                            if (!WifiDirectTransferHelper.hasWifiDirectPermission(context)) {
                                permissionLauncher.launch(WifiDirectTransferHelper.requiredWifiDirectPermission())
                            } else {
                                sessionKey++
                            }
                        }
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val modeLabel = when (hotspotState.mode) {
                            "hotspot" -> "Auto Hotspot Active: ${hotspotState.ssid}"
                            "p2p" -> "Wi-Fi Direct Group: ${hotspotState.ssid}"
                            "lan" -> "Same Wi-Fi Mode (${hotspotState.hostIp}:${hotspotState.port})"
                            else -> "Opening Hotspot..."
                        }
                        Text(
                            text = modeLabel,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("admin_wifi_hotspot_mode")
                        )
                        if (hotspotState.ssid.isNotBlank() && hotspotState.passphrase.isNotBlank()) {
                            Text(
                                text = "Password: ${hotspotState.passphrase} • ${hotspotState.hostIp}:${hotspotState.port}",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = hotspotState.errorMessage ?: hotspotState.statusMessage,
                            fontSize = 11.sp,
                            color = if (hotspotState.transferredCount > 0) Color(0xFF00C853) else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("admin_wifi_hotspot_status")
                        )
                    }
                }

                // Animated soccer ball spins while waiting for participant & scores into goal once connected
                AdminWifiGoalConnectionAnimation(
                    isConnected = hotspotState.transferredCount > 0 || manualSuccess,
                    pitchHeight = 112.dp,
                    connectingLabel = if (hotspotState.isStarting) {
                        "Opening Hotspot & QR..."
                    } else {
                        "Waiting for device to connect..."
                    },
                    shootingLabel = "Device connected!",
                    scoredLabel = "GOAL! Connected & Transferred"
                )

                // Single Crisp Hotspot QR Code
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .size(236.dp)
                        .testTag("admin_wifi_hotspot_qr_container")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp)
                    ) {
                        when {
                            hotspotState.isStarting || hotspotQrBitmap == null -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Text("Opening Hotspot & QR...", fontSize = 11.sp, color = Color(0xFF334155))
                                }
                            }
                            else -> {
                                Image(
                                    bitmap = hotspotQrBitmap!!.asImageBitmap(),
                                    contentDescription = "Admin Hotspot Transfer QR Code",
                                    filterQuality = FilterQuality.None,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("admin_wifi_hotspot_qr_image")
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Users tap Wi-Fi Direct → Scan Hotspot QR. Multiple users can scan this same QR one after another!",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                TextButton(
                    onClick = { showManualFallback = !showManualFallback },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("admin_wifi_toggle_manual_fallback")
                ) {
                    Text(
                        text = if (showManualFallback) "Hide Manual IP Fallback" else "Advanced: Send by Manual IP",
                        fontSize = 11.sp
                    )
                }

                if (showManualFallback) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Admin IP: $localIp • $manualStatus", fontSize = 10.sp, color = if (manualSuccess) Color(0xFF00C853) else MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(
                            value = targetIp,
                            onValueChange = { targetIp = it },
                            label = { Text("Participant Receiver IP") },
                            placeholder = { Text("192.168.49.x") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_wifi_target_ip_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        if (nsdPeers.isNotEmpty()) {
                            nsdPeers.forEach { peer ->
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            targetIp = peer.hostAddress
                                            manualStatus = "Selected ${peer.serviceName} (${peer.hostAddress})"
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(peer.serviceName, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        Text(peer.hostAddress, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                isSendingManual = true
                                manualSuccess = false
                                coroutineScope.launch {
                                    val res = WifiDirectTransferHelper.sendDataToIpWithStatus(
                                        ip = targetIp,
                                        port = WifiDirectTransferHelper.DEFAULT_PORT,
                                        jsonData = payloadJson
                                    )
                                    isSendingManual = false
                                    manualSuccess = res.success
                                    manualStatus = res.message
                                    if (res.success) onSentSuccess(res.message)
                                }
                            },
                            enabled = !isSendingManual,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("admin_wifi_manual_send_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isSendingManual) "Sending..." else "Send to IP", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        if (!WifiDirectTransferHelper.hasWifiDirectPermission(context)) {
                            permissionLauncher.launch(WifiDirectTransferHelper.requiredWifiDirectPermission())
                        } else {
                            sessionKey++
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("admin_wifi_send_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh Hotspot QR", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Refresh QR", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("admin_wifi_done_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Done", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    )
}

@Composable
fun AdminWifiDirectReceiveQrDialog(
    initialQrRaw: String? = null,
    onDismiss: () -> Unit,
    onPayloadReceived: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    var autoConnectStatus by remember {
        mutableStateOf(WifiDirectTransferHelper.checkAutoConnectStatus(context))
    }
    val nearbyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        var currentStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
        if (!currentStatus.isWifiEnabled) {
            WifiDirectTransferHelper.ensureWifiEnabledOrPrompt(context)
            currentStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
        }
        autoConnectStatus = currentStatus
        if (!currentStatus.hasNearbyWifiPermission) {
            nearbyPermissionLauncher.launch(WifiDirectTransferHelper.requiredWifiDirectPermission())
        }
    }

    var isConnecting by remember { mutableStateOf(false) }
    var receivedOk by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Scan a participant's Wi-Fi Hotspot QR code to auto-connect & receive their prediction.") }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun handleQr(raw: String) {
        if (isConnecting || receivedOk) return
        val qrInfo = WifiQrInfo.parse(raw)
        if (qrInfo == null) {
            errorText = "Not a Wi-Fi Hotspot QR. Ask the participant to open the Wi-Fi Direct tab on their prediction."
            return
        }
        isConnecting = true
        errorText = null
        coroutineScope.launch {
            val result = WifiDirectTransferHelper.connectAndFetchFromWifiQr(
                context = context,
                qrInfo = qrInfo,
                onStatus = { statusText = it }
            )
            isConnecting = false
            if (result.success && !result.payload.isNullOrBlank()) {
                receivedOk = true
                statusText = result.message
                // Allow the ball-to-goal celebration animation to finish before dismissing
                delay(950L)
                onPayloadReceived(result.payload)
            } else {
                errorText = result.message
                statusText = "Scan the participant's Hotspot QR again to retry."
            }
        }
    }

    LaunchedEffect(initialQrRaw) {
        if (!initialQrRaw.isNullOrBlank()) {
            handleQr(initialQrRaw)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .widthIn(max = 460.dp)
                .testTag("admin_wifi_receive_qr_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.QrCodeScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Receive via Hotspot QR", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!autoConnectStatus.isReadyForAutoConnect && !receivedOk) {
                        AdminWifiAutoConnectPromptCard(
                            status = autoConnectStatus,
                            onEnableWifi = { WifiDirectTransferHelper.ensureWifiEnabledOrPrompt(context) },
                            onEnableLocation = { WifiDirectTransferHelper.openLocationSettings(context) },
                            onRequestPermission = {
                                nearbyPermissionLauncher.launch(WifiDirectTransferHelper.requiredWifiDirectPermission())
                            },
                            onRecheck = {
                                autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
                            }
                        )
                    }
                    if (!isConnecting && !receivedOk) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF090D16)),
                            contentAlignment = Alignment.Center
                        ) {
                            AdminWifiQrCameraScanner(onQrScanned = { handleQr(it) })
                            Box(
                                modifier = Modifier
                                    .size(164.dp)
                                    .border(
                                        width = 2.dp,
                                        color = Color.White.copy(alpha = 0.75f),
                                        shape = RoundedCornerShape(16.dp)
                                    )
                            )
                        }
                    } else {
                        val isQrLinkConnected = receivedOk ||
                            statusText.contains("Connected", ignoreCase = true) ||
                            statusText.contains("Fetching", ignoreCase = true) ||
                            statusText.contains("Transferring", ignoreCase = true)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AdminWifiGoalConnectionAnimation(
                                    isConnected = isQrLinkConnected,
                                    pitchHeight = 136.dp,
                                    connectingLabel = statusText,
                                    shootingLabel = "Device connected!",
                                    scoredLabel = if (receivedOk) statusText else "GOAL! Connected & Received"
                                )
                            }
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorText ?: statusText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = when {
                                receivedOk -> Color(0xFF00C853)
                                errorText != null -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (receivedOk) "Done" else "Close", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun AdminWifiAutoConnectPromptCard(
    status: WifiAutoConnectStatus,
    onEnableWifi: () -> Unit,
    onEnableLocation: () -> Unit,
    onRequestPermission: () -> Unit,
    onRecheck: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_wifi_auto_connect_prompt")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Wifi,
                    contentDescription = "Enable Auto-Connection",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Enable Auto-Connection",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = "Turn on ${status.missingRequirementsSummary()} so devices can auto-connect when scanning the Hotspot QR.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!status.isWifiEnabled) {
                    Button(
                        onClick = onEnableWifi,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("admin_wifi_enable_wifi_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Turn On Wi-Fi", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (status.isLocationRequired && !status.isLocationEnabled) {
                    Button(
                        onClick = onEnableLocation,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("admin_wifi_enable_location_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Enable Location Services", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (!status.hasNearbyWifiPermission) {
                    Button(
                        onClick = onRequestPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("admin_wifi_grant_permission_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Allow Nearby Wi-Fi Auto-Connect", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(
                    onClick = onRecheck,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("admin_wifi_recheck_autoconnect_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("I Enabled It — Check Again", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
internal fun AdminManualHotspotPromptCard(
    onOpenHotspotSettings: () -> Unit,
    onRetryAutoHotspot: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_wifi_hotspot_prompt_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WifiTethering,
                    contentDescription = "Turn On Hotspot",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Turn On Mobile Hotspot",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Text(
                text = "Your phone couldn't open an automatic hotspot. Turn on your Mobile Hotspot so participants can connect & receive instantly.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = onOpenHotspotSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("admin_wifi_open_hotspot_settings_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Hotspot Settings", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onRetryAutoHotspot,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("admin_wifi_retry_hotspot_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Retry Auto Hotspot", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun AdminWifiQrCameraScanner(
    onQrScanned: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted -> hasCameraPermission = granted }
    )

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            launcher.launch(Manifest.permission.CAMERA)
        }
    }

    if (hasCameraPermission) {
        DisposableEffect(Unit) {
            onDispose {
                runCatching {
                    ProcessCameraProvider.getInstance(context).get().unbindAll()
                }
            }
        }
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = CameraPreview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val barcodeScanner = BarcodeScanning.getClient()
                    val executor = Executors.newSingleThreadExecutor()
                    val isProcessing = AtomicBoolean(false)
                    var lastRaw = ""
                    var lastAt = 0L

                    @SuppressLint("UnsafeOptInUsageError")
                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build().also { analysis ->
                            analysis.setAnalyzer(executor) { imageProxy ->
                                val mediaImage = imageProxy.image
                                if (mediaImage != null && isProcessing.compareAndSet(false, true)) {
                                    val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                    barcodeScanner.process(image)
                                        .addOnSuccessListener { barcodes ->
                                            val now = System.currentTimeMillis()
                                            for (barcode in barcodes) {
                                                barcode.rawValue?.let { raw ->
                                                    if (raw != lastRaw || now - lastAt >= 800L) {
                                                        lastRaw = raw
                                                        lastAt = now
                                                        onQrScanned(raw)
                                                    }
                                                }
                                            }
                                        }
                                        .addOnCompleteListener {
                                            isProcessing.set(false)
                                            imageProxy.close()
                                        }
                                } else {
                                    imageProxy.close()
                                }
                            }
                        }

                    try {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageAnalysis
                        )
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }, ContextCompat.getMainExecutor(context))
                previewView
            },
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(16.dp))
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(Icons.Default.QrCode, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
            Spacer(modifier = Modifier.height(8.dp))
            Text("Camera permission is required to scan Hotspot QR.", color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = { launcher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Grant Camera Permission", fontSize = 12.sp)
            }
        }
    }
}

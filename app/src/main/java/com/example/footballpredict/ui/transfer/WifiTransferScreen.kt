package com.example.footballpredict.ui.transfer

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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.util.DiscoveredWifiPeer
import com.example.footballpredict.util.HotspotQrSessionState
import com.example.footballpredict.util.QrBitmapHelper
import com.example.footballpredict.util.WifiAutoConnectStatus
import com.example.footballpredict.util.WifiDirectDevicePeer
import com.example.footballpredict.util.WifiDirectTransferHelper
import com.example.footballpredict.util.WifiQrInfo
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun WifiDirectSendPanel(
    payloadJson: String?,
    transferLabel: String = "Prediction Data",
    defaultTargetIp: String = "192.168.49.1",
    onTransferSuccess: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val successColor = if (isDark) Color(0xFF34D399) else Color(0xFF059669)

    var sessionKey by remember { mutableStateOf(0) }
    var hotspotState by remember { mutableStateOf(HotspotQrSessionState()) }
    var hotspotQrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showManualFallback by remember { mutableStateOf(false) }

    // Manual IP fallback state
    val initialManualStatus = AppStrings.get("wifi_send_initial_status")
    val preparingPayloadText = AppStrings.get("wifi_preparing_payload")
    var localIp by remember { mutableStateOf(WifiDirectTransferHelper.getLocalIpAddress()) }
    var targetIp by remember(defaultTargetIp) { mutableStateOf(defaultTargetIp) }
    var isSendingManual by remember { mutableStateOf(false) }
    var manualStatus by remember { mutableStateOf(initialManualStatus) }
    var manualSucceeded by remember { mutableStateOf(false) }
    var p2pPeers by remember { mutableStateOf<List<WifiDirectDevicePeer>>(emptyList()) }
    val nsdPeers by WifiDirectTransferHelper.discoverNsdPeers(context).collectAsState(initial = emptyList<DiscoveredWifiPeer>())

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

    // Automatically open Hotspot / Wi-Fi Direct group & serve payload for 1-scan QR transfer
    LaunchedEffect(payloadJson, sessionKey) {
        if (payloadJson.isNullOrBlank()) {
            hotspotQrBitmap = null
            hotspotState = HotspotQrSessionState(
                isStarting = true,
                statusMessage = preparingPayloadText
            )
            return@LaunchedEffect
        }
        WifiDirectTransferHelper.startHotspotQrTransferServer(
            context = context,
            payloadJson = payloadJson,
            onStateChanged = { newState ->
                hotspotState = newState
            },
            onClientTransferred = { count ->
                onTransferSuccess("Transferred via Wi-Fi Hotspot QR ($count device${if (count == 1) "" else "s"})!")
            }
        )
    }

    // Generate crisp single QR bitmap whenever qrJson is ready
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("wifi_hotspot_send_panel"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!autoConnectStatus.isReadyForAutoConnect) {
            WifiAutoConnectPromptCard(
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
            WifiManualHotspotPromptCard(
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

        // Clean themed header status card
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.WifiTethering,
                                contentDescription = "Auto Hotspot QR",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Text(
                        text = AppStrings.format("instant_hotspot_qr_header", transferLabel),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val modeBadge = when (hotspotState.mode) {
                    "hotspot" -> "Auto Hotspot Active: ${hotspotState.ssid}"
                    "p2p" -> "Wi-Fi Direct Group: ${hotspotState.ssid}"
                    "lan" -> "Same Wi-Fi Mode (${hotspotState.hostIp}:${hotspotState.port})"
                    else -> "Opening Hotspot..."
                }
                Text(
                    text = modeBadge,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("wifi_hotspot_mode_badge")
                )
                if (hotspotState.ssid.isNotBlank() && hotspotState.passphrase.isNotBlank()) {
                    Text(
                        text = "Password: ${hotspotState.passphrase} • ${hotspotState.hostIp}:${hotspotState.port}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = hotspotState.errorMessage ?: hotspotState.statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = if (hotspotState.transferredCount > 0) successColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("wifi_hotspot_status_text")
                )
            }
        }

        // Animated soccer ball rotates while waiting for connection & scores into goal once connected
        val isSendConnected = hotspotState.transferredCount > 0 || manualSucceeded
        WifiGoalConnectionAnimation(
            isConnected = isSendConnected,
            pitchHeight = 112.dp,
            connectingLabel = if (hotspotState.isStarting) {
                AppStrings.get("starting_hotspot_qr")
            } else {
                AppStrings.get("wifi_anim_waiting_device")
            },
            shootingLabel = AppStrings.get("wifi_anim_connected"),
            scoredLabel = AppStrings.get("wifi_anim_scored")
        )

        // Crisp Single Hotspot QR Code Card
        Surface(
            color = Color.White,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 2.dp,
            modifier = Modifier
                .size(224.dp)
                .testTag("wifi_hotspot_qr_container")
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
            ) {
                when {
                    hotspotState.isStarting || hotspotQrBitmap == null -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 3.dp
                            )
                            Text(
                                text = AppStrings.get("starting_hotspot_qr"),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF334155),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    else -> {
                        Image(
                            bitmap = hotspotQrBitmap!!.asImageBitmap(),
                            contentDescription = "Wi-Fi Hotspot Transfer QR Code",
                            filterQuality = FilterQuality.None,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("wifi_hotspot_qr_image")
                        )
                    }
                }
            }
        }

        Text(
            text = AppStrings.get("hotspot_qr_steps"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        // Primary Restart Hotspot / Refresh QR button
        Button(
            onClick = {
                if (!WifiDirectTransferHelper.hasWifiDirectPermission(context)) {
                    permissionLauncher.launch(WifiDirectTransferHelper.requiredWifiDirectPermission())
                } else {
                    sessionKey++
                }
            },
            enabled = !payloadJson.isNullOrBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("wifi_send_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Icon(Icons.Default.Refresh, contentDescription = "Restart Hotspot QR", modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (hotspotState.mode == "lan" && !WifiDirectTransferHelper.hasWifiDirectPermission(context)) {
                    AppStrings.get("enable_auto_hotspot_perm")
                } else {
                    AppStrings.get("refresh_hotspot_qr")
                },
                style = MaterialTheme.typography.labelLarge
            )
        }

        // Collapsible Manual IP / Nearby Peers Fallback
        TextButton(
            onClick = { showManualFallback = !showManualFallback },
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("wifi_toggle_manual_fallback")
        ) {
            Text(
                text = if (showManualFallback) AppStrings.get("hide_manual_ip_btn") else AppStrings.get("advanced_manual_ip_btn"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (showManualFallback) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${AppStrings.format("wifi_your_ip", localIp)} • $manualStatus",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (manualSucceeded) successColor else MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = targetIp,
                    onValueChange = { targetIp = it },
                    label = { Text(AppStrings.get("wifi_receiver_ip_label")) },
                    placeholder = { Text("192.168.49.1") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wifi_target_ip_input"),
                    shape = RoundedCornerShape(12.dp)
                )
                if (nsdPeers.isNotEmpty() || p2pPeers.isNotEmpty()) {
                    nsdPeers.forEach { peer ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { targetIp = peer.hostAddress }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(peer.serviceName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                                Text(peer.hostAddress, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        if (payloadJson.isNullOrBlank()) return@OutlinedButton
                        isSendingManual = true
                        manualSucceeded = false
                        coroutineScope.launch {
                            val result = WifiDirectTransferHelper.sendDataToIpWithStatus(
                                ip = targetIp,
                                port = WifiDirectTransferHelper.DEFAULT_PORT,
                                jsonData = payloadJson
                            )
                            isSendingManual = false
                            manualSucceeded = result.success
                            manualStatus = result.message
                            if (result.success) onTransferSuccess(result.message)
                        }
                    },
                    enabled = !isSendingManual && !payloadJson.isNullOrBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("wifi_manual_ip_send_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isSendingManual) AppStrings.get("wifi_sending") else AppStrings.get("wifi_send_btn"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
fun WifiDirectReceiveDialog(
    title: String = "",
    subtitle: String = "",
    serviceLabel: String = "Unbeaten-User",
    initialQrRaw: String? = null,
    onDismiss: () -> Unit,
    onDataReceived: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val successColor = if (isDark) Color(0xFF34D399) else Color(0xFF059669)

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

    // Automatically turn on Wi-Fi (or open Android's Wi-Fi toggle panel) on dialog open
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

    var localIp by remember { mutableStateOf(WifiDirectTransferHelper.getLocalIpAddress()) }
    val resolvedTitle = title.ifBlank { AppStrings.get("receive_via_wifi") }
    val resolvedSubtitle = subtitle.ifBlank { "Scan the sender's Hotspot QR code to auto-connect & transfer data instantly." }

    var receiveTab by remember { mutableStateOf(0) } // 0 = Scan Hotspot QR, 1 = Listen by IP
    var isConnectingQr by remember { mutableStateOf(false) }
    var qrTransferStatus by remember { mutableStateOf("Point camera at the sender's Hotspot QR code.") }
    var qrError by remember { mutableStateOf<String?>(null) }

    val initialServerStatus = AppStrings.format("wifi_listening_ip_port", localIp, WifiDirectTransferHelper.DEFAULT_PORT)
    val dataReceivedOkText = AppStrings.get("wifi_data_received_ok")
    var serverStatus by remember { mutableStateOf(initialServerStatus) }
    var receivedOk by remember { mutableStateOf(false) }
    var pendingPayload by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(receivedOk) {
        while (!receivedOk) {
            delay(2000L)
            autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
            val refreshed = WifiDirectTransferHelper.getLocalIpAddress()
            if (refreshed != localIp) {
                localIp = refreshed
            }
        }
    }

    LaunchedEffect(pendingPayload) {
        val raw = pendingPayload ?: return@LaunchedEffect
        // Allow the ball-to-goal celebration animation to finish before dismissing the dialog
        delay(950L)
        onDataReceived(raw)
    }

    // Keep background IP receiver active so legacy IP pushes also succeed seamlessly
    LaunchedEffect(Unit) {
        val unregisterNsd = WifiDirectTransferHelper.registerNsdService(context, serviceLabel)
        try {
            WifiDirectTransferHelper.startServer(WifiDirectTransferHelper.DEFAULT_PORT) { raw ->
                receivedOk = true
                serverStatus = dataReceivedOkText
                pendingPayload = raw
            }
        } finally {
            unregisterNsd()
        }
    }

    fun handleScannedQr(raw: String) {
        if (isConnectingQr || receivedOk) return
        val qrInfo = WifiQrInfo.parse(raw)
        if (qrInfo == null) {
            qrError = "Not a Wi-Fi Hotspot QR. Open Wi-Fi Direct on the sender phone first."
            return
        }
        isConnectingQr = true
        qrError = null
        coroutineScope.launch {
            val result = WifiDirectTransferHelper.connectAndFetchFromWifiQr(
                context = context,
                qrInfo = qrInfo,
                onStatus = { status -> qrTransferStatus = status }
            )
            isConnectingQr = false
            if (result.success && !result.payload.isNullOrBlank()) {
                receivedOk = true
                qrTransferStatus = result.message
                pendingPayload = result.payload
            } else {
                qrError = result.message
                qrTransferStatus = "Scan the sender's Hotspot QR again to retry."
            }
        }
    }

    LaunchedEffect(initialQrRaw) {
        if (!initialQrRaw.isNullOrBlank()) {
            receiveTab = 0
            handleScannedQr(initialQrRaw)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 520.dp)
                .wrapContentHeight(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Wifi,
                                    contentDescription = AppStrings.get("wifi_direct"),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = resolvedTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = AppStrings.get("close"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Body (cleanly separated sections; TextureView camera stays strictly inside its rounded frame)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = resolvedSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Mode Switcher: Scan Hotspot QR (Primary) vs Listen by IP (Fallback)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = receiveTab == 0,
                            onClick = { receiveTab = 0 },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("wifi_receive_qr_tab"),
                            leadingIcon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(AppStrings.get("scan_hotspot_qr_tab"), style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                        )
                        FilterChip(
                            selected = receiveTab == 1,
                            onClick = { receiveTab = 1 },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("wifi_receive_ip_tab"),
                            leadingIcon = { Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(AppStrings.get("manual_ip_tab"), style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                        )
                    }

                    if (!autoConnectStatus.isReadyForAutoConnect && !receivedOk) {
                        WifiAutoConnectPromptCard(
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

                    if (receiveTab == 0) {
                        if (!receivedOk && !isConnectingQr) {
                            // Strictly clipped rounded TextureView viewfinder — NEVER bleeds over surrounding UI
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(210.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF090D16))
                                    .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                                    .testTag("wifi_qr_scanner_box"),
                                contentAlignment = Alignment.Center
                            ) {
                                WifiQrCameraScanner(onQrScanned = { handleScannedQr(it) })
                                // Subtle centered scan guide frame inside the clipped box
                                Box(
                                    modifier = Modifier
                                        .size(144.dp)
                                        .border(
                                            width = 2.dp,
                                            color = Color.White.copy(alpha = 0.7f),
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                )
                            }
                        } else {
                            val isQrLinkConnected = receivedOk ||
                                qrTransferStatus.contains("Connected", ignoreCase = true) ||
                                qrTransferStatus.contains("Fetching", ignoreCase = true) ||
                                qrTransferStatus.contains("Transferring", ignoreCase = true)
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    WifiGoalConnectionAnimation(
                                        isConnected = isQrLinkConnected,
                                        pitchHeight = 136.dp,
                                        connectingLabel = qrTransferStatus,
                                        shootingLabel = AppStrings.get("wifi_anim_connected"),
                                        scoredLabel = if (receivedOk) qrTransferStatus else AppStrings.get("wifi_anim_scored")
                                    )
                                }
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = qrError ?: qrTransferStatus,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = when {
                                        receivedOk -> successColor
                                        qrError != null -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.testTag("wifi_receive_qr_status")
                                )
                                Text(
                                    text = AppStrings.get("android_hotspot_connect_hint"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    AppStrings.get("wifi_your_receiver_ip"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "$localIp:${WifiDirectTransferHelper.DEFAULT_PORT}",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("wifi_receiver_ip_text")
                                )
                                WifiGoalConnectionAnimation(
                                    isConnected = receivedOk,
                                    pitchHeight = 116.dp,
                                    connectingLabel = serverStatus,
                                    shootingLabel = AppStrings.get("wifi_anim_connected"),
                                    scoredLabel = dataReceivedOkText
                                )
                            }
                        }
                    }
                }

                // Footer action button
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("wifi_receive_done_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = if (receivedOk) AppStrings.get("done") else AppStrings.get("close"),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
internal fun WifiAutoConnectPromptCard(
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
            .testTag("wifi_auto_connect_prompt")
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
                    text = AppStrings.get("enable_auto_connect_title"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = AppStrings.format("enable_auto_connect_desc", status.missingRequirementsSummary()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!status.isWifiEnabled) {
                    Button(
                        onClick = onEnableWifi,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wifi_enable_wifi_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(AppStrings.get("turn_on_wifi_btn"), style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (status.isLocationRequired && !status.isLocationEnabled) {
                    Button(
                        onClick = onEnableLocation,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wifi_enable_location_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(AppStrings.get("enable_location_btn"), style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (!status.hasNearbyWifiPermission) {
                    Button(
                        onClick = onRequestPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wifi_grant_permission_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(AppStrings.get("allow_nearby_wifi_btn"), style = MaterialTheme.typography.labelLarge)
                    }
                }
                OutlinedButton(
                    onClick = onRecheck,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("wifi_recheck_autoconnect_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(AppStrings.get("recheck_enabled_btn"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
internal fun WifiManualHotspotPromptCard(
    onOpenHotspotSettings: () -> Unit,
    onRetryAutoHotspot: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("wifi_hotspot_prompt_card")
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
                    contentDescription = AppStrings.get("turn_on_hotspot_title"),
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = AppStrings.get("turn_on_hotspot_title"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Text(
                text = AppStrings.get("turn_on_hotspot_desc"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = onOpenHotspotSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("wifi_open_hotspot_settings_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.WifiTethering, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(AppStrings.get("open_hotspot_settings_btn"), style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onRetryAutoHotspot,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("wifi_retry_hotspot_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(AppStrings.get("retry_auto_hotspot_btn"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
internal fun WifiQrCameraScanner(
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

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            }
        }
    }

    if (hasCameraPermission) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    // COMPATIBLE uses TextureView so the camera strictly obeys Compose rounded clipping & dialog bounds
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
            Text(
                text = AppStrings.get("camera_permission_required"),
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = { launcher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(AppStrings.get("grant_camera_perm_btn"), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

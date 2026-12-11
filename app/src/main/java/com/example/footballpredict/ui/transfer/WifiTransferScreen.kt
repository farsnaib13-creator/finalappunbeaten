package com.example.footballpredict.ui.transfer

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.util.DiscoveredWifiPeer
import com.example.footballpredict.util.WifiDirectDevicePeer
import com.example.footballpredict.util.WifiDirectTransferHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WifiTransferScreen(
    onDataReceived: (String) -> Unit
) {
    val context = LocalContext.current
    val listeningInit = AppStrings.format("wifi_listening_port", WifiDirectTransferHelper.DEFAULT_PORT)
    val receivedMsg = AppStrings.get("wifi_received_stream")
    var serverStatus by remember(listeningInit) { mutableStateOf(listeningInit) }
    val localIp = remember { WifiDirectTransferHelper.getLocalIpAddress() }

    LaunchedEffect(Unit) {
        val unregisterNsd = WifiDirectTransferHelper.registerNsdService(context, "Unbeaten-User")
        try {
            WifiDirectTransferHelper.startServer(WifiDirectTransferHelper.DEFAULT_PORT) { rawData ->
                serverStatus = receivedMsg
                onDataReceived(rawData)
            }
        } finally {
            unregisterNsd()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Spacer(modifier = Modifier.height(20.dp))
        Icon(Icons.Default.Wifi, contentDescription = AppStrings.get("wifi_direct"), tint = Color(0xFF38BDF8), modifier = Modifier.size(56.dp))
        Text(AppStrings.get("wifi_screen_title"), fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Color.White)
        Text(AppStrings.get("wifi_screen_desc"), fontSize = 12.sp, color = Color.Gray, textAlign = TextAlign.Center)

        Spacer(modifier = Modifier.height(10.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(AppStrings.get("wifi_local_receiver_info"), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF38BDF8))
                Text(AppStrings.format("wifi_your_ip_port", localIp, WifiDirectTransferHelper.DEFAULT_PORT), fontSize = 13.sp, color = Color.White)
                Text(AppStrings.format("wifi_status_prefix", serverStatus), fontSize = 11.sp, color = Color(0xFF00C853))
            }
        }
    }
}

@Composable
fun WifiDirectSendPanel(
    payloadJson: String?,
    transferLabel: String = "Prediction Data",
    defaultTargetIp: String = "192.168.49.1",
    onTransferSuccess: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var localIp by remember { mutableStateOf(WifiDirectTransferHelper.getLocalIpAddress()) }
    var targetIp by remember(defaultTargetIp) { mutableStateOf(defaultTargetIp) }
    var isSending by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2000L)
            localIp = WifiDirectTransferHelper.getLocalIpAddress()
        }
    }

    val initialStatusMsg = AppStrings.get("wifi_send_initial_status")
    val permDeclinedMsg = AppStrings.get("wifi_perm_declined")
    val selectedPeerTemplate = AppStrings.get("wifi_selected_peer")
    val noPayloadMsg = AppStrings.get("wifi_no_payload")

    var statusText by remember(initialStatusMsg) { mutableStateOf(initialStatusMsg) }
    var transferSucceeded by remember { mutableStateOf(false) }
    var p2pPeers by remember { mutableStateOf<List<WifiDirectDevicePeer>>(emptyList()) }
    var scanTrigger by remember { mutableStateOf(0) }

    val nsdPeers by WifiDirectTransferHelper.discoverNsdPeers(context).collectAsState(initial = emptyList<DiscoveredWifiPeer>())

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scanTrigger++
        } else {
            statusText = permDeclinedMsg
        }
    }

    DisposableEffect(scanTrigger) {
        val cleanup = WifiDirectTransferHelper.startWifiDirectDiscovery(
            context = context,
            onPeersUpdated = { p2pPeers = it },
            onGroupOwnerIp = { goIp -> targetIp = goIp },
            onStatus = { statusText = it }
        )
        onDispose { cleanup() }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            color = Color(0xFF0F172A),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(AppStrings.format("wifi_transfer_header", transferLabel), fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color(0xFF38BDF8))
                Text(AppStrings.format("wifi_your_ip", localIp), fontSize = 11.sp, color = Color(0xFFCBD5E1))
                Text(
                    statusText,
                    fontSize = 11.sp,
                    color = if (transferSucceeded) Color(0xFF00C853) else Color(0xFF94A3B8)
                )
            }
        }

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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SuggestionChip(
                onClick = { targetIp = "192.168.49.1" },
                label = { Text(AppStrings.get("wifi_p2p_host"), fontSize = 10.sp) }
            )
            OutlinedButton(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !WifiDirectTransferHelper.hasWifiDirectPermission(context)
                    ) {
                        permissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
                    } else {
                        scanTrigger++
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("wifi_scan_peers_button"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = AppStrings.get("wifi_scan_peers"), modifier = Modifier.size(14.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(AppStrings.get("wifi_scan_peers"), fontSize = 11.sp)
            }
        }

        if (nsdPeers.isNotEmpty() || p2pPeers.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(AppStrings.get("wifi_nearby_devices"), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF38BDF8))
                nsdPeers.forEach { peer ->
                    Surface(
                        color = Color(0xFF334155),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                targetIp = peer.hostAddress
                                statusText = selectedPeerTemplate
                                    .replace("{0}", peer.serviceName)
                                    .replace("{1}", peer.hostAddress)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${peer.serviceName} (${peer.source})", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text(peer.hostAddress, fontSize = 11.sp, color = Color(0xFF38BDF8))
                        }
                    }
                }
                p2pPeers.forEach { p2p ->
                    Surface(
                        color = Color(0xFF334155),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                WifiDirectTransferHelper.connectToWifiDirectPeer(context, p2p.deviceAddress) {
                                    statusText = it
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(p2p.deviceName, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text(p2p.statusLabel, fontSize = 10.sp, color = Color(0xFFFFC107))
                        }
                    }
                }
            }
        }

        Button(
            onClick = {
                if (payloadJson.isNullOrBlank()) {
                    statusText = noPayloadMsg
                    return@Button
                }
                isSending = true
                transferSucceeded = false
                coroutineScope.launch {
                    val result = WifiDirectTransferHelper.sendDataToIpWithStatus(
                        ip = targetIp,
                        port = WifiDirectTransferHelper.DEFAULT_PORT,
                        jsonData = payloadJson
                    )
                    isSending = false
                    transferSucceeded = result.success
                    statusText = result.message
                    if (result.success) {
                        onTransferSuccess(result.message)
                    }
                }
            },
            enabled = !isSending && !payloadJson.isNullOrBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("wifi_send_button"),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7), contentColor = Color.White)
        ) {
            if (isSending) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text(AppStrings.get("wifi_sending"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            } else if (payloadJson.isNullOrBlank()) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text(AppStrings.get("wifi_preparing_payload"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            } else {
                Icon(Icons.Default.Send, contentDescription = AppStrings.get("wifi_send_btn"), modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(AppStrings.get("wifi_send_btn"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun WifiDirectReceiveDialog(
    title: String = "",
    subtitle: String = "",
    serviceLabel: String = "Unbeaten-User",
    onDismiss: () -> Unit,
    onDataReceived: (String) -> Unit
) {
    val context = LocalContext.current
    var localIp by remember { mutableStateOf(WifiDirectTransferHelper.getLocalIpAddress()) }
    val resolvedTitle = title.ifBlank { AppStrings.get("receive_via_wifi") }
    val resolvedSubtitle = subtitle.ifBlank { AppStrings.get("receive_picks_wifi_subtitle") }
    val listeningInit = AppStrings.format("wifi_listening_ip_port", localIp, WifiDirectTransferHelper.DEFAULT_PORT)
    val readyTemplate = AppStrings.get("wifi_ready_listening")
    val receivedOkMsg = AppStrings.get("wifi_data_received_ok")

    var serverStatus by remember(listeningInit) { mutableStateOf(listeningInit) }
    var receivedOk by remember { mutableStateOf(false) }
    var pendingPayload by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(receivedOk) {
        while (!receivedOk) {
            delay(2000L)
            val refreshed = WifiDirectTransferHelper.getLocalIpAddress()
            if (refreshed != localIp) {
                localIp = refreshed
            }
        }
    }

    LaunchedEffect(pendingPayload) {
        val raw = pendingPayload ?: return@LaunchedEffect
        delay(120L)
        onDataReceived(raw)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !WifiDirectTransferHelper.hasWifiDirectPermission(context)
        ) {
            permissionLauncher.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        val unregisterNsd = WifiDirectTransferHelper.registerNsdService(context, serviceLabel)
        val stopP2p = WifiDirectTransferHelper.startWifiDirectDiscovery(
            context = context,
            onPeersUpdated = {},
            onGroupOwnerIp = { goIp ->
                serverStatus = readyTemplate
                    .replace("{0}", goIp)
                    .replace("{1}", WifiDirectTransferHelper.DEFAULT_PORT.toString())
            },
            onStatus = {}
        )
        try {
            WifiDirectTransferHelper.startServer(WifiDirectTransferHelper.DEFAULT_PORT) { raw ->
                receivedOk = true
                serverStatus = receivedOkMsg
                pendingPayload = raw
            }
        } finally {
            stopP2p()
            unregisterNsd()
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
                    Icon(Icons.Default.Wifi, contentDescription = AppStrings.get("wifi_direct"), tint = Color(0xFF38BDF8), modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(resolvedTitle, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = AppStrings.get("close"))
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(resolvedSubtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(AppStrings.get("wifi_your_receiver_ip"), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "$localIp:${WifiDirectTransferHelper.DEFAULT_PORT}",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("wifi_receiver_ip_text")
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (receivedOk) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF00C853), modifier = Modifier.size(16.dp))
                            } else {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = Color(0xFF38BDF8)
                                )
                            }
                            Text(
                                text = serverStatus,
                                fontSize = 11.sp,
                                color = if (receivedOk) Color(0xFF00C853) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("wifi_receive_done_button"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (receivedOk) AppStrings.get("done") else AppStrings.get("close"), fontWeight = FontWeight.Bold)
            }
        }
    )
}

package com.example.footballpredict.ui.settings

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.ui.transfer.WifiAutoConnectPromptCard
import com.example.footballpredict.ui.transfer.WifiGoalConnectionAnimation
import com.example.footballpredict.ui.transfer.WifiManualHotspotPromptCard
import com.example.footballpredict.util.AppUpdateManager
import com.example.footballpredict.util.HotspotQrSessionState
import com.example.footballpredict.util.QrBitmapHelper
import com.example.footballpredict.util.SelfApkMetadata
import com.example.footballpredict.util.WifiDirectTransferHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun UserShareAppUpdateDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val successColor = if (isDark) Color(0xFF34D399) else Color(0xFF059669)

    var autoConnectStatus by remember {
        mutableStateOf(WifiDirectTransferHelper.checkAutoConnectStatus(context))
    }
    var openedHotspotSettings by remember { mutableStateOf(false) }
    var isLocatingApk by remember { mutableStateOf(true) }
    var locateError by remember { mutableStateOf<String?>(null) }
    var selfApk by remember { mutableStateOf<SelfApkMetadata?>(null) }
    var sessionKey by remember { mutableStateOf(0) }
    var hotspotState by remember { mutableStateOf(HotspotQrSessionState()) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val nearbyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
        if (granted && selfApk != null) {
            sessionKey++
        }
    }

    val fallbackApkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isLocatingApk = true
        locateError = null
        coroutineScope.launch {
            val result = AppUpdateManager.stageLocalApkForSharing(context, uri)
            isLocatingApk = false
            result.onSuccess { meta ->
                selfApk = meta
                sessionKey++
            }.onFailure { err ->
                locateError = err.localizedMessage ?: "Selected file is not a valid Unbeaten .apk."
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val prevReady = autoConnectStatus.isReadyForAutoConnect
                val updated = WifiDirectTransferHelper.checkAutoConnectStatus(context)
                autoConnectStatus = updated
                if (((!prevReady && updated.isReadyForAutoConnect) || openedHotspotSettings) && selfApk != null) {
                    openedHotspotSettings = false
                    sessionKey++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Automatically enable Wi-Fi & locate this app's installed APK file on open (zero file picking needed)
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
        isLocatingApk = true
        locateError = null
        val result = AppUpdateManager.locateInstalledSelfApk(context)
        isLocatingApk = false
        result.onSuccess { meta ->
            selfApk = meta
        }.onFailure { err ->
            locateError = err.localizedMessage ?: "Could not automatically locate the installed app package."
        }
    }

    // Start binary APK hotspot server as soon as installed APK is located
    LaunchedEffect(selfApk, sessionKey) {
        val meta = selfApk ?: return@LaunchedEffect
        qrBitmap = null
        WifiDirectTransferHelper.startHotspotApkUpdateServer(
            context = context,
            apkMeta = meta,
            onStateChanged = { state -> hotspotState = state }
        )
    }

    LaunchedEffect(hotspotState.qrJson) {
        val raw = hotspotState.qrJson
        qrBitmap = if (!raw.isNullOrBlank()) {
            withContext(Dispatchers.Default) {
                QrBitmapHelper.createQrBitmap(raw, 720)
            }
        } else {
            null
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
                .wrapContentHeight()
                .testTag("user_share_app_update_dialog"),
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
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = "Share App Update",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = AppStrings.get("share_app_update_title"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = AppStrings.get("share_app_update_subtitle"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = AppStrings.get("close"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 470.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!autoConnectStatus.isReadyForAutoConnect) {
                        WifiAutoConnectPromptCard(
                            status = autoConnectStatus,
                            onEnableWifi = { WifiDirectTransferHelper.ensureWifiEnabledOrPrompt(context) },
                            onEnableLocation = { WifiDirectTransferHelper.openLocationSettings(context) },
                            onRequestPermission = {
                                nearbyPermissionLauncher.launch(WifiDirectTransferHelper.requiredWifiDirectPermission())
                            },
                            onRecheck = {
                                autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
                                if (autoConnectStatus.isReadyForAutoConnect && selfApk != null) {
                                    sessionKey++
                                }
                            }
                        )
                    }

                    if (selfApk != null && !hotspotState.isStarting && hotspotState.needsManualHotspotPrompt) {
                        WifiManualHotspotPromptCard(
                            onOpenHotspotSettings = {
                                openedHotspotSettings = true
                                WifiDirectTransferHelper.openHotspotSettings(context)
                            },
                            onRetryAutoHotspot = {
                                if (!WifiDirectTransferHelper.hasWifiDirectPermission(context)) {
                                    nearbyPermissionLauncher.launch(WifiDirectTransferHelper.requiredWifiDirectPermission())
                                } else {
                                    sessionKey++
                                }
                            }
                        )
                    }

                    when {
                        isLocatingApk -> {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(22.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = AppStrings.get("locating_installed_app"),
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        selfApk != null -> {
                            val meta = selfApk!!
                            // Auto-located APK summary
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("user_share_apk_summary")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.VerifiedUser,
                                            contentDescription = "Auto-located APK",
                                            tint = successColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Unbeaten v${meta.versionName} (Build ${meta.versionCode})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = "${meta.sourceLabel} • ${AppUpdateManager.formatBytes(meta.sizeBytes)} • SHA-256 ${meta.sha256.take(12)}…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            // Hotspot mode & live delivery counter
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.WifiTethering,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        val modeBadge = when (hotspotState.mode) {
                                            "hotspot" -> "Auto Hotspot: ${hotspotState.ssid}"
                                            "p2p" -> "Wi-Fi Direct Group: ${hotspotState.ssid}"
                                            "lan" -> "Same Wi-Fi (${hotspotState.hostIp}:${hotspotState.port})"
                                            else -> "Opening Hotspot..."
                                        }
                                        Text(
                                            text = modeBadge,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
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
                                        modifier = Modifier.testTag("user_share_apk_status")
                                    )
                                }
                            }

                            WifiGoalConnectionAnimation(
                                isConnected = hotspotState.transferredCount > 0,
                                pitchHeight = 110.dp,
                                connectingLabel = if (hotspotState.isStarting) {
                                    AppStrings.get("preparing_update_qr")
                                } else {
                                    AppStrings.get("wifi_anim_waiting_device")
                                },
                                shootingLabel = AppStrings.get("wifi_anim_connected"),
                                scoredLabel = AppStrings.get("wifi_anim_scored")
                            )

                            // Update QR Code Card
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .size(224.dp)
                                    .testTag("user_share_apk_qr_container")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(12.dp)
                                ) {
                                    if (hotspotState.isStarting || qrBitmap == null) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                            Text(
                                                text = AppStrings.get("preparing_update_qr"),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color(0xFF334155),
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    } else {
                                        Image(
                                            bitmap = qrBitmap!!.asImageBitmap(),
                                            contentDescription = "Peer App Update QR Code",
                                            filterQuality = FilterQuality.None,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .testTag("user_share_apk_qr_image")
                                        )
                                    }
                                }
                            }

                            Text(
                                text = AppStrings.get("share_update_guide"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )

                            OutlinedButton(
                                onClick = { sessionKey++ },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("user_share_apk_refresh_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(AppStrings.get("refresh_hotspot_qr"), style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        else -> {
                            // Auto-locate failed (e.g. split APK device) — clear message + fallback .apk picker
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = locateError ?: "Could not locate installed app package automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                            Button(
                                onClick = {
                                    fallbackApkPicker.launch(
                                        arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("user_share_pick_apk_fallback_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(AppStrings.get("pick_apk_to_share"), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }

                // Footer Close button
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("user_share_apk_close_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(AppStrings.get("close"), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

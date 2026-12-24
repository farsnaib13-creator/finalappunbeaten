package com.example.footballpredict.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.example.footballpredict.ui.transfer.WifiQrCameraScanner
import com.example.footballpredict.util.AppUpdateInstallState
import com.example.footballpredict.util.AppUpdateInstallStateBus
import com.example.footballpredict.util.AppUpdateManager
import com.example.footballpredict.util.AppUpdateQrInfo
import com.example.footballpredict.util.VerifiedApkUpdate
import com.example.footballpredict.util.WifiDirectTransferHelper
import kotlinx.coroutines.launch

@Composable
internal fun InstallUnknownAppsPromptCard(
    onEnableClick: () -> Unit,
    onRecheckClick: () -> Unit,
    cardTag: String,
    buttonTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag(cardTag)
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
                    imageVector = Icons.Default.Security,
                    contentDescription = "Allow Install Unknown Apps",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = AppStrings.get("allow_install_unknown_title"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = AppStrings.get("allow_install_unknown_desc"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onEnableClick,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(buttonTag),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(
                        text = AppStrings.get("enable_permission"),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = onRecheckClick,
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Check permission again",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun UserAppUpdateDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val successColor = if (isDark) Color(0xFF34D399) else Color(0xFF059669)

    val installedInfo = remember { AppUpdateManager.getInstalledAppInfo(context) }
    var canInstallUnknownApps by remember {
        mutableStateOf(AppUpdateManager.canRequestPackageInstalls(context))
    }
    var autoConnectStatus by remember {
        mutableStateOf(WifiDirectTransferHelper.checkAutoConnectStatus(context))
    }

    var isDownloading by remember { mutableStateOf(false) }
    var bytesDownloaded by remember { mutableStateOf(0L) }
    var totalBytes by remember { mutableStateOf(0L) }
    var statusMessage by remember {
        mutableStateOf("Scan an Update QR from Admin or an updated player's phone (or pick a local .apk file).")
    }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var verifiedUpdate by remember { mutableStateOf<VerifiedApkUpdate?>(null) }
    var showPermissionPromptDialog by remember { mutableStateOf(false) }

    val installState by AppUpdateInstallStateBus.state.collectAsState()

    DisposableEffect(Unit) {
        AppUpdateInstallStateBus.reset()
        onDispose { AppUpdateInstallStateBus.reset() }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstallUnknownApps = AppUpdateManager.canRequestPackageInstalls(context)
                autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
                if (canInstallUnknownApps && showPermissionPromptDialog) {
                    showPermissionPromptDialog = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val nearbyPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        autoConnectStatus = WifiDirectTransferHelper.checkAutoConnectStatus(context)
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

    val apkPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        errorMessage = null
        verifiedUpdate = null
        isDownloading = true
        bytesDownloaded = 0L
        totalBytes = 0L
        statusMessage = "Inspecting & verifying selected .apk file..."
        coroutineScope.launch {
            val result = AppUpdateManager.importAndVerifyLocalApk(context, uri)
            isDownloading = false
            result.onSuccess { verified ->
                verifiedUpdate = verified
                statusMessage = "Update v${verified.newVersionName} verified and ready to install!"
            }.onFailure { err ->
                errorMessage = err.localizedMessage ?: "Selected file is not a valid Unbeaten update."
                statusMessage = "Try another .apk file or scan Admin's Update QR."
            }
        }
    }

    fun handleScannedUpdateQr(raw: String) {
        if (isDownloading || verifiedUpdate != null) return
        val qrInfo = AppUpdateQrInfo.parse(raw)
        if (qrInfo == null) {
            errorMessage = "Not an App Update QR. Open Send/Share App Update on Admin or an updated player's phone first."
            return
        }
        errorMessage = null
        isDownloading = true
        bytesDownloaded = 0L
        totalBytes = qrInfo.sizeBytes
        statusMessage = "Connecting to sender to download v${qrInfo.versionName}..."
        coroutineScope.launch {
            val result = AppUpdateManager.connectAndDownloadApkFromQr(
                context = context,
                qrInfo = qrInfo,
                onStatus = { msg -> statusMessage = msg },
                onProgress = { read, total ->
                    bytesDownloaded = read
                    totalBytes = total
                }
            )
            isDownloading = false
            result.onSuccess { verified ->
                verifiedUpdate = verified
                statusMessage = "Verified update v${verified.newVersionName} (${AppUpdateManager.formatBytes(verified.sizeBytes)})!"
            }.onFailure { err ->
                errorMessage = err.localizedMessage ?: "Could not download the app update."
                statusMessage = "Scan Admin's Update QR again to retry."
            }
        }
    }

    fun triggerInstall() {
        val update = verifiedUpdate ?: return
        canInstallUnknownApps = AppUpdateManager.canRequestPackageInstalls(context)
        if (!canInstallUnknownApps) {
            showPermissionPromptDialog = true
            return
        }
        coroutineScope.launch {
            val res = AppUpdateManager.installVerifiedApk(context, update.apkFile)
            res.onFailure { err ->
                errorMessage = err.localizedMessage ?: "Could not start installation."
            }
        }
    }

    if (showPermissionPromptDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionPromptDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = AppStrings.get("enable_install_unknown_title"),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = AppStrings.get("enable_install_unknown_desc")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPermissionPromptDialog = false
                        AppUpdateManager.openInstallUnknownAppsSettings(context)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("update_permission_dialog_open_settings")
                ) {
                    Text(AppStrings.get("open_settings"))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showPermissionPromptDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(AppStrings.get("not_now"))
                }
            },
            modifier = Modifier.testTag("update_permission_alert_dialog")
        )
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
                .testTag("user_app_update_dialog"),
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
                                    imageVector = Icons.Default.SystemUpdate,
                                    contentDescription = "App Update",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column {
                            Text(
                                text = AppStrings.get("update_unbeaten_title"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = AppStrings.format("installed_version_fmt", installedInfo.versionName, installedInfo.versionCode),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("update_dialog_close_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = AppStrings.get("close"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 470.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!canInstallUnknownApps) {
                        InstallUnknownAppsPromptCard(
                            onEnableClick = { AppUpdateManager.openInstallUnknownAppsSettings(context) },
                            onRecheckClick = {
                                canInstallUnknownApps = AppUpdateManager.canRequestPackageInstalls(context)
                            },
                            cardTag = "update_unknown_apps_prompt",
                            buttonTag = "update_enable_unknown_apps_button"
                        )
                    }

                    if (verifiedUpdate == null && !isDownloading && !autoConnectStatus.isReadyForAutoConnect) {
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

                    when {
                        verifiedUpdate != null -> {
                            val update = verifiedUpdate!!
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("update_verified_ready_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.VerifiedUser,
                                            contentDescription = "Verified APK",
                                            tint = successColor,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            text = AppStrings.get("verified_update_ready"),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Text(
                                        text = "v${update.currentVersionName} (Build ${update.currentVersionCode}) → v${update.newVersionName} (Build ${update.newVersionCode})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Package verified • ${AppUpdateManager.formatBytes(update.sizeBytes)} • SHA-256 ${update.sha256.take(12)}…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = AppStrings.get("update_preserved_note"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    when (val state = installState) {
                                        is AppUpdateInstallState.Installing -> {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                                Text(
                                                    text = state.message,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        is AppUpdateInstallState.WaitingForUserConfirmation -> {
                                            Text(
                                                text = state.message,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        is AppUpdateInstallState.Success -> {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.CheckCircle,
                                                    contentDescription = null,
                                                    tint = successColor,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = state.message,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = successColor
                                                )
                                            }
                                        }
                                        is AppUpdateInstallState.Error -> {
                                            Text(
                                                text = state.message,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        AppUpdateInstallState.Idle -> Unit
                                    }

                                    Button(
                                        onClick = { triggerInstall() },
                                        enabled = installState !is AppUpdateInstallState.Installing,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("update_install_now_button"),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SystemUpdate,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = if (canInstallUnknownApps) AppStrings.get("install_update_now") else AppStrings.get("allow_and_install_update"),
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }

                                    TextButton(
                                        onClick = {
                                            verifiedUpdate = null
                                            errorMessage = null
                                            AppUpdateInstallStateBus.reset()
                                            statusMessage = "Scan Admin's Update QR code (or pick a local .apk file)."
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Text(AppStrings.get("scan_another_update_qr"))
                                    }
                                }
                            }
                        }

                        isDownloading -> {
                            val isUpdateConnected = (totalBytes > 0L && bytesDownloaded > 0L) ||
                                statusMessage.contains("Connected", ignoreCase = true) ||
                                statusMessage.contains("Downloading", ignoreCase = true)
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    WifiGoalConnectionAnimation(
                                        isConnected = isUpdateConnected,
                                        pitchHeight = 124.dp,
                                        connectingLabel = statusMessage,
                                        shootingLabel = AppStrings.get("wifi_anim_connected"),
                                        scoredLabel = statusMessage
                                    )
                                    if (totalBytes > 0L && bytesDownloaded > 0L) {
                                        val progress = (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                        val pct = (progress * 100).toInt()
                                        LinearProgressIndicator(
                                            progress = { progress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(8.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                        )
                                        Text(
                                            text = "$pct%  •  ${AppUpdateManager.formatBytes(bytesDownloaded)} / ${AppUpdateManager.formatBytes(totalBytes)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }

                        else -> {
                            // Strictly clipped rounded TextureView QR scanner for Admin's Update QR
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(210.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF090D16))
                                    .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                                    .testTag("update_qr_scanner_box"),
                                contentAlignment = Alignment.Center
                            ) {
                                WifiQrCameraScanner(onQrScanned = { handleScannedUpdateQr(it) })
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.QrCodeScanner,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = errorMessage ?: statusMessage,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (errorMessage != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.testTag("update_status_text")
                                        )
                                    }
                                    Text(
                                        text = AppStrings.get("scan_update_qr_guide"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    apkPickerLauncher.launch(
                                        arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("update_pick_apk_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(AppStrings.get("select_apk_from_device"), style = MaterialTheme.typography.labelLarge)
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
                        .testTag("update_dialog_done_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(AppStrings.get("close"), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

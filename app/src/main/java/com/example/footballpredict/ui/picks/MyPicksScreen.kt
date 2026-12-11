package com.example.footballpredict.ui.picks

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CopyAll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.ui.transfer.WifiDirectReceiveDialog
import com.example.footballpredict.ui.transfer.WifiDirectSendPanel
import com.example.footballpredict.util.AllPicksPdfGenerator
import com.example.footballpredict.util.UsernameUtils
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyPicksScreen(
    viewModel: MyPicksViewModel,
    onNavigateToMatches: () -> Unit = {}
) {
    val context = LocalContext.current
    val activeMatchweek by viewModel.activeMatchweek.collectAsState()
    val participantPredictions by viewModel.participantPredictions.collectAsState()
    val currentUsername by viewModel.currentUsername.collectAsState()
    val scanMessage by viewModel.scanMessage.collectAsState()
    val animatedQrBitmaps by viewModel.animatedQrBitmaps.collectAsState()
    val singleQrBitmap by viewModel.singleQrBitmap.collectAsState()
    val allPicksPayloadJson by viewModel.allPicksPayloadJson.collectAsState()
    val isSharingAllUsers by viewModel.isSharingAllUsers.collectAsState()
    val sharingSingleUsername by viewModel.sharingSingleUsername.collectAsState()
    val isGeneratingQr by viewModel.isGeneratingQr.collectAsState()
    val isAdminLocked by viewModel.isAdminLocked.collectAsState()
    val adminLockedAt by viewModel.adminLockedAt.collectAsState()

    val localDeviceId = remember { viewModel.localDeviceId }
    var searchQuery by remember { mutableStateOf("") }

    val sortedParticipantPredictions = remember(participantPredictions, localDeviceId, searchQuery) {
        participantPredictions
            .filter { item ->
                searchQuery.isBlank() ||
                    item.username.contains(searchQuery, ignoreCase = true) ||
                    item.predictionsJson.contains(searchQuery, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<com.example.footballpredict.data.db.ParticipantPredictionEntity> {
                    it.deviceId == localDeviceId
                }.thenBy { it.username }
            )
    }

    val duplicateBaseNames = remember(participantPredictions) {
        participantPredictions
            .groupingBy { it.username.substringBefore(" (").trim().lowercase() }
            .eachCount()
            .filter { it.value > 1 }
            .keys
    }

    var showScannerDialog by remember { mutableStateOf(false) }
    var showReceiveOptionsDialog by remember { mutableStateOf(false) }
    var showTransferModal by remember { mutableStateOf(false) }
    var showWifiReceiveDialog by remember { mutableStateOf(false) }
    var showConfirmLockAllDialog by remember { mutableStateOf(false) }
    var pendingUnlockItem by remember { mutableStateOf<com.example.footballpredict.data.db.ParticipantPredictionEntity?>(null) }
    val scanComplete by viewModel.scanComplete.collectAsState()
    val scanProgressText by viewModel.scanProgressText.collectAsState()

    LaunchedEffect(scanComplete, showScannerDialog) {
        if (scanComplete && showScannerDialog) {
            showScannerDialog = false
            viewModel.resetScanCompletion()
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importPicksFromJsonUri(context, it)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val noPredsPdfMsg = AppStrings.get("no_preds_pdf")
    val copiedAllPicksLockedMsg = AppStrings.get("copied_all_picks_locked")
    val copiedPicksSharedMsg = AppStrings.get("copied_picks_shared")
    val undoLabel = AppStrings.get("undo")

    LaunchedEffect(scanMessage) {
        scanMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearScanMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("my_picks_list"),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                        Text(
                            text = AppStrings.format("all_picks_header", activeMatchweek),
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isAdminLocked) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = AppStrings.get("admin_locked_badge"),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // EXPORT Button (Yellow/Gold) - Exports real A4 PDF
                        Button(
                            onClick = {
                                val pdfUri = AllPicksPdfGenerator.generateAllPicksPdf(context, activeMatchweek, participantPredictions)
                                if (pdfUri != null) {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/pdf"
                                        putExtra(Intent.EXTRA_STREAM, pdfUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share All Picks PDF"))
                                } else {
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(noPredsPdfMsg)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFC107), contentColor = Color.Black)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(AppStrings.get("export_caps"), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                        }

                        if (isAdminLocked) {
                            Button(
                                onClick = {
                                    viewModel.generateAllPicksQrData(shareAllUsers = true)
                                    showTransferModal = true
                                },
                                modifier = Modifier
                                    .weight(2f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_share_peers_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853), contentColor = Color.White)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(AppStrings.get("share_to_peers_caps"), fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                            }
                        } else {
                            Button(
                                onClick = {
                                    viewModel.generateAllPicksQrData(shareAllUsers = false)
                                    showTransferModal = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_share_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFC107), contentColor = Color.Black)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(AppStrings.get("share_caps"), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                            }

                            Button(
                                onClick = { showReceiveOptionsDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_receive_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = Color.White)
                            ) {
                                Icon(Icons.Default.QrCode, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(AppStrings.get("receive_caps"), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }

                    if (!isAdminLocked && participantPredictions.isNotEmpty()) {
                        Button(
                            onClick = {
                                viewModel.generateAllPicksQrData(shareAllUsers = true)
                                showTransferModal = true
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("mypicks_share_all_lock_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853), contentColor = Color.White)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(AppStrings.get("share_all_lock_caps"), fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(AppStrings.get("search_picks_placeholder")) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = AppStrings.get("search_picks_placeholder")) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = AppStrings.get("clear_search"))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mypicks_search_input")
                )
            }

            item {
                Text(
                    text = AppStrings.format("saved_preds_count", sortedParticipantPredictions.size, participantPredictions.size),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp
                )
            }

            if (sortedParticipantPredictions.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 220.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) AppStrings.format("no_preds_match", searchQuery) else AppStrings.get("no_saved_preds"),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
            } else {
                items(sortedParticipantPredictions, key = { it.id }) { item ->
                        val initials = remember(item.username) {
                            UsernameUtils.initials(item.username)
                        }
                        val isThisDevice = remember(item.deviceId, localDeviceId) {
                            item.deviceId == localDeviceId
                        }
                        val isDupName = remember(item.username, duplicateBaseNames) {
                            item.username.substringBefore(" (").trim().lowercase() in duplicateBaseNames
                        }

                        val parsedPredictions = remember(item.predictionsJson) {
                            val list = mutableListOf<Pair<String, String>>()
                            try {
                                val arr = JSONArray(item.predictionsJson)
                                for (i in 0 until arr.length()) {
                                    val obj = arr.getJSONObject(i)
                                    val home = obj.optString("home", obj.optString("h", "Home")).ifBlank { "Home" }
                                    val away = obj.optString("away", obj.optString("a", "Away")).ifBlank { "Away" }
                                    val hScore = obj.optInt("homeScore", obj.optInt("hs", 0))
                                    val aScore = obj.optInt("awayScore", obj.optInt("as", 0))
                                    list.add("$home vs $away" to "$hScore - $aScore")
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                            list
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isThisDevice) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Surface(
                                            color = if (isThisDevice) Color(0xFFFFC107) else MaterialTheme.colorScheme.primaryContainer,
                                            shape = CircleShape,
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = initials,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp,
                                                    color = if (isThisDevice) Color.Black else MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "@${item.username}",
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.padding(top = 2.dp)
                                            ) {
                                                if (isThisDevice) {
                                                    Surface(
                                                        color = Color(0xFFFFC107),
                                                        shape = RoundedCornerShape(6.dp)
                                                    ) {
                                                        Text(
                                                            text = AppStrings.get("this_device"),
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 9.sp,
                                                            color = Color.Black,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                Surface(
                                                    color = when {
                                                        isAdminLocked -> MaterialTheme.colorScheme.errorContainer
                                                        item.isSharedToAdmin -> Color(0xFF0284C7)
                                                        else -> Color(0xFF00C853)
                                                    },
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = when {
                                                            isAdminLocked -> AppStrings.get("admin_locked")
                                                            item.isSharedToAdmin -> AppStrings.get("shared_locked")
                                                            else -> AppStrings.get("unshared")
                                                        },
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 9.sp,
                                                        color = if (isAdminLocked) MaterialTheme.colorScheme.onErrorContainer else Color.White,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                if (isDupName) {
                                                    Surface(
                                                        color = Color(0xFFF59E0B),
                                                        shape = RoundedCornerShape(6.dp)
                                                    ) {
                                                        Text(
                                                            text = "ID: ${item.deviceId.takeLast(4).uppercase()}",
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 9.sp,
                                                            color = Color.Black,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (!isAdminLocked) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = {
                                                    viewModel.generateSinglePickQrData(item)
                                                    showTransferModal = true
                                                },
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .testTag("mypicks_reshare_button_${item.id}")
                                            ) {
                                                Icon(
                                                    Icons.Default.Share,
                                                    contentDescription = AppStrings.get("reshare_pick"),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            if (!item.isSharedToAdmin) {
                                                IconButton(
                                                    onClick = {
                                                        viewModel.preparePickForEditing(item.id) {
                                                            onNavigateToMatches()
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .testTag("mypicks_edit_button_${item.id}")
                                                ) {
                                                    Icon(
                                                        Icons.Default.Edit,
                                                        contentDescription = AppStrings.get("edit_pick"),
                                                        tint = Color(0xFFF59E0B),
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { viewModel.deletePrediction(item.id) },
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .testTag("mypicks_delete_button_${item.id}")
                                                ) {
                                                    Icon(
                                                        Icons.Default.Delete,
                                                        contentDescription = AppStrings.get("delete"),
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            } else if (isThisDevice) {
                                                IconButton(
                                                    onClick = { pendingUnlockItem = item },
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .testTag("mypicks_unlock_shared_button_${item.id}")
                                                ) {
                                                    Icon(
                                                        Icons.Default.LockOpen,
                                                        contentDescription = AppStrings.get("unlock_shared"),
                                                        tint = Color(0xFFF59E0B),
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            } else {
                                                Icon(
                                                    Icons.Default.Lock,
                                                    contentDescription = AppStrings.get("locked"),
                                                    tint = MaterialTheme.colorScheme.outline,
                                                    modifier = Modifier.padding(horizontal = 8.dp).size(18.dp)
                                                )
                                            }
                                        }
                                    } else {
                                        Icon(
                                            Icons.Default.Lock,
                                            contentDescription = AppStrings.get("locked"),
                                            tint = MaterialTheme.colorScheme.outline,
                                            modifier = Modifier.padding(horizontal = 12.dp).size(18.dp)
                                        )
                                    }
                                }

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    parsedPredictions.forEach { (match, score) ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(match, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Text(
                                                    text = score,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    if (showReceiveOptionsDialog) {
        AlertDialog(
            onDismissRequest = { showReceiveOptionsDialog = false },
            title = { Text(AppStrings.get("receive_picks_title"), fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(AppStrings.get("receive_picks_subtitle"), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    Button(
                        onClick = {
                            showReceiveOptionsDialog = false
                            viewModel.resetScanCompletion()
                            showScannerDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(AppStrings.get("scan_qr_camera"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            showReceiveOptionsDialog = false
                            filePickerLauncher.launch(arrayOf("application/json", "*/*"))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(AppStrings.get("import_fnc_file"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            showReceiveOptionsDialog = false
                            showWifiReceiveDialog = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("mypicks_receive_wifi_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7), contentColor = Color.White)
                    ) {
                        Icon(Icons.Default.Wifi, contentDescription = AppStrings.get("receive_via_wifi"), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(AppStrings.get("receive_via_wifi"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showReceiveOptionsDialog = false }) {
                    Text(AppStrings.get("cancel"))
                }
            }
        )
    }

    if (showWifiReceiveDialog) {
        WifiDirectReceiveDialog(
            title = AppStrings.get("receive_picks_wifi_title"),
            subtitle = AppStrings.get("receive_picks_wifi_subtitle"),
            serviceLabel = "Unbeaten-AllPicks",
            onDismiss = { showWifiReceiveDialog = false },
            onDataReceived = { raw ->
                viewModel.processAdminSyncQr(raw)
                showWifiReceiveDialog = false
            }
        )
    }

    if (showTransferModal) {
        val lockAllMode = isSharingAllUsers || isAdminLocked
        val modalTitle = when {
            !sharingSingleUsername.isNullOrBlank() -> sharingSingleUsername ?: "User"
            lockAllMode -> "AllPicks_Game$activeMatchweek"
            else -> "DevicePicks_Game$activeMatchweek"
        }
        PredictionTransferModal(
            username = modalTitle,
            animatedBitmaps = animatedQrBitmaps,
            singleBitmap = singleQrBitmap,
            isLoadingQr = isGeneratingQr,
            payloadJson = allPicksPayloadJson,
            smsText = viewModel.buildSmsPredictionText(sharingSingleUsername),
            onDismiss = { showTransferModal = false },
            onMarkSharedAndDone = {
                if (lockAllMode && !isAdminLocked) {
                    showConfirmLockAllDialog = true
                } else if (lockAllMode) {
                    showTransferModal = false
                } else {
                    viewModel.markDevicePredictionsSharedToAdmin(sharingSingleUsername)
                    showTransferModal = false
                    coroutineScope.launch {
                        val res = snackbarHostState.showSnackbar(
                            message = copiedPicksSharedMsg,
                            actionLabel = undoLabel,
                            duration = SnackbarDuration.Long
                        )
                        if (res == SnackbarResult.ActionPerformed) {
                            viewModel.undoLastMarkShared()
                        }
                    }
                }
            },
            onWifiTransferSuccess = {
                if (lockAllMode && !isAdminLocked) {
                    showConfirmLockAllDialog = true
                } else if (!lockAllMode) {
                    viewModel.markDevicePredictionsSharedToAdmin(sharingSingleUsername)
                }
            },
            onSendSms = {
                viewModel.sendSmsPrediction(context, targetUsername = sharingSingleUsername)
            },
            onCopySmsText = {
                viewModel.copySmsPredictionToClipboard(context, targetUsername = sharingSingleUsername)
            },
            onShareFile = {
                val uri = viewModel.exportAllPicksFileUri(
                    context = context,
                    shareAllUsers = lockAllMode,
                    singleUsername = sharingSingleUsername
                )
                uri?.let {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "*/*"
                        putExtra(Intent.EXTRA_STREAM, it)
                        putExtra(Intent.EXTRA_SUBJECT, "${modalTitle}.fnc")
                        clipData = ClipData.newRawUri("Predictions FNC", it)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share Predictions FNC File"))
                }
            },
            onCopyData = {
                val payload = allPicksPayloadJson ?: viewModel.buildAllPicksJsonString(lockAllUsers = lockAllMode)
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val clip = ClipData.newPlainText("All Picks Data", payload)
                clipboard.setPrimaryClip(clip)
                if (!lockAllMode) {
                    viewModel.markDevicePredictionsSharedToAdmin(sharingSingleUsername)
                }
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        if (lockAllMode) copiedAllPicksLockedMsg else copiedPicksSharedMsg
                    )
                }
            }
        )
    }

    if (showConfirmLockAllDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmLockAllDialog = false },
            modifier = Modifier.testTag("mypicks_confirm_lock_all_dialog"),
            title = {
                Text(
                    AppStrings.format("confirm_lock_all_title", activeMatchweek),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    AppStrings.format("confirm_lock_all_body", activeMatchweek),
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmLockAllDialog = false
                        showTransferModal = false
                        viewModel.markAllPicksSharedAndLock()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("mypicks_confirm_lock_all_button")
                ) {
                    Text(AppStrings.get("confirm_lock_now"), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmLockAllDialog = false },
                    modifier = Modifier.testTag("mypicks_cancel_lock_all_button")
                ) {
                    Text(AppStrings.get("cancel"))
                }
            }
        )
    }

    pendingUnlockItem?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingUnlockItem = null },
            modifier = Modifier.testTag("mypicks_unlock_confirm_dialog"),
            title = {
                Text(AppStrings.get("unlock_shared_title"), fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    AppStrings.format("unlock_shared_body", target.username),
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val idToUnlock = target.id
                        pendingUnlockItem = null
                        viewModel.unmarkPredictionShared(idToUnlock)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B), contentColor = Color.Black),
                    modifier = Modifier.testTag("mypicks_unlock_confirm_yes")
                ) {
                    Text(AppStrings.get("unlock_shared"), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnlockItem = null }) {
                    Text(AppStrings.get("cancel"))
                }
            }
        )
    }

    if (showScannerDialog) {
        AlertDialog(
            onDismissRequest = {
                viewModel.resetScanCompletion()
                showScannerDialog = false
            },
            modifier = Modifier.testTag("mypicks_scan_dialog"),
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(AppStrings.get("scan_all_picks_qr_title"), fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        viewModel.resetScanCompletion()
                        showScannerDialog = false
                        filePickerLauncher.launch(arrayOf("application/json", "*/*"))
                    }) {
                        Text(AppStrings.get("import_file"))
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                            .background(Color.Black, shape = RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidCameraScannerView(
                            onQrScanned = { raw ->
                                viewModel.processAdminSyncQr(raw)
                            }
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = scanProgressText ?: AppStrings.get("scan_all_picks_prompt"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("mypicks_scan_progress")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.resetScanCompletion()
                        showScannerDialog = false
                    }
                ) {
                    Text(AppStrings.get("close"))
                }
            }
        )
    }
}

@Composable
fun PredictionTransferModal(
    username: String,
    animatedBitmaps: List<Bitmap>,
    singleBitmap: Bitmap?,
    isLoadingQr: Boolean = false,
    payloadJson: String? = null,
    smsText: String = "",
    onDismiss: () -> Unit,
    onMarkSharedAndDone: () -> Unit = onDismiss,
    onWifiTransferSuccess: () -> Unit = {},
    onSendSms: () -> Unit = {},
    onCopySmsText: () -> Unit = {},
    onShareFile: () -> Unit,
    onCopyData: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    var currentFrameIndex by remember(animatedBitmaps) { mutableStateOf(0) }
    var isPlaying by remember { mutableStateOf(true) }

    LaunchedEffect(isPlaying, animatedBitmaps, selectedTab) {
        if (selectedTab == 0 && isPlaying && animatedBitmaps.size > 1) {
            while (true) {
                delay(750L)
                currentFrameIndex = (currentFrameIndex + 1) % animatedBitmaps.size
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Wifi, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (username.startsWith("@")) username else "@$username",
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = Color.White
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = AppStrings.get("close"), tint = Color.White)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = when (selectedTab) {
                        4 -> AppStrings.get("transfer_hint_sms")
                        3 -> AppStrings.get("transfer_hint_wifi_peer")
                        2 -> AppStrings.get("transfer_hint_file_all")
                        else -> AppStrings.get("transfer_hint_qr")
                    },
                    fontSize = 11.sp,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0F172A), RoundedCornerShape(12.dp))
                        .padding(4.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = { Text(AppStrings.format("transfer_tab_anim", animatedBitmaps.size), fontSize = 10.sp) }
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = { Text(AppStrings.get("transfer_tab_single"), fontSize = 10.sp) }
                    )
                    FilterChip(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        label = { Text(AppStrings.get("transfer_tab_file"), fontSize = 10.sp) }
                    )
                    FilterChip(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        modifier = Modifier.testTag("mypicks_wifi_tab"),
                        label = { Text(AppStrings.get("transfer_tab_wifi"), fontSize = 10.sp) }
                    )
                    FilterChip(
                        selected = selectedTab == 4,
                        onClick = { selectedTab = 4 },
                        modifier = Modifier.testTag("mypicks_sms_tab"),
                        label = { Text(AppStrings.get("transfer_tab_sms"), fontSize = 10.sp) }
                    )
                }

                if (selectedTab == 4) {
                    val hasSmsText = smsText.isNotBlank()
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = AppStrings.get("sms_send_prompt"),
                            fontSize = 12.sp,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Surface(
                            color = Color(0xFF0F172A),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (hasSmsText) smsText else AppStrings.get("no_scored_device_sms"),
                                fontSize = 11.sp,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                color = if (hasSmsText) Color(0xFF38BDF8) else Color(0xFF94A3B8),
                                modifier = Modifier
                                    .padding(12.dp)
                                    .testTag("mypicks_sms_text")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onSendSms,
                                enabled = hasSmsText,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_send_sms_button"),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8B5CF6))
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(AppStrings.get("send_sms"), fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                            }

                            Button(
                                onClick = onCopySmsText,
                                enabled = hasSmsText,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_copy_sms_button"),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7))
                            ) {
                                Icon(Icons.Default.CopyAll, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(AppStrings.get("copy_text"), fontWeight = FontWeight.Bold, fontSize = 12.sp, color = Color.White)
                            }
                        }
                    }
                } else if (selectedTab == 3) {
                    WifiDirectSendPanel(
                        payloadJson = payloadJson,
                        transferLabel = AppStrings.get("all_picks"),
                        onTransferSuccess = { onWifiTransferSuccess() }
                    )
                } else if (selectedTab == 2) {
                    Surface(
                        color = Color(0xFF0F172A),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mypicks_file_tab_content")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.FolderOpen,
                                contentDescription = AppStrings.get("signed_offline_file"),
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = AppStrings.get("signed_offline_file"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White
                            )
                            Text(
                                text = AppStrings.get("signed_file_allpicks_desc"),
                                fontSize = 11.sp,
                                color = Color(0xFF94A3B8),
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onShareFile,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_file_export_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7), contentColor = Color.White)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(AppStrings.get("export_share_fnc"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = onCopyData,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_file_copy_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.CopyAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(AppStrings.get("copy_signed_payload"), fontSize = 12.sp, color = Color.White)
                            }
                        }
                    }
                } else {
                    if (selectedTab == 0) {
                        Surface(
                            color = Color(0xFF1E293B),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(modifier = Modifier.size(8.dp).background(Color(0xFF00C853), RoundedCornerShape(50)))
                                Text(
                                    text = AppStrings.format("frame_of_total", (currentFrameIndex % maxOf(1, animatedBitmaps.size)) + 1, animatedBitmaps.size),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFCBD5E1)
                                )
                            }
                        }
                    }

                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.size(240.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize().padding(12.dp)
                        ) {
                            val displayBmp = when (selectedTab) {
                                0 -> if (animatedBitmaps.isNotEmpty()) animatedBitmaps[currentFrameIndex % animatedBitmaps.size] else singleBitmap
                                else -> singleBitmap
                            }

                            when {
                                isLoadingQr -> {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(color = Color(0xFF0284C7))
                                        Text(AppStrings.get("generating_qr"), color = Color.Black, fontSize = 12.sp)
                                    }
                                }
                                displayBmp != null -> {
                                    Image(
                                        bitmap = displayBmp.asImageBitmap(),
                                        contentDescription = "QR Code",
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                else -> {
                                    Text(
                                        text = AppStrings.get("single_qr_too_large"),
                                        color = Color(0xFF334155),
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (selectedTab == 0 && animatedBitmaps.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { currentFrameIndex = (currentFrameIndex - 1 + animatedBitmaps.size) % animatedBitmaps.size }) {
                                Icon(Icons.Default.FastRewind, contentDescription = AppStrings.get("prev_frame"), tint = Color.White)
                            }
                            IconButton(
                                onClick = { isPlaying = !isPlaying },
                                modifier = Modifier
                                    .background(Color(0xFF38BDF8), RoundedCornerShape(50))
                                    .size(42.dp)
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = AppStrings.get("play_pause"),
                                    tint = Color.Black
                                )
                            }
                            IconButton(onClick = { currentFrameIndex = (currentFrameIndex + 1) % animatedBitmaps.size }) {
                                Icon(Icons.Default.FastForward, contentDescription = AppStrings.get("next_frame"), tint = Color.White)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = Color(0xFF334155),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "⏱ 0.75s",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF38BDF8),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = AppStrings.get("qr_scan_instruction"),
                            fontSize = 10.sp,
                            color = Color.Gray,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (selectedTab != 2) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCopyData,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.CopyAll, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(AppStrings.get("copy_data"), fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = onShareFile,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(AppStrings.get("share_file"), fontSize = 11.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(AppStrings.get("close"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    Button(
                        onClick = onMarkSharedAndDone,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("mypicks_mark_shared_done"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853), contentColor = Color.White)
                    ) {
                        Text(AppStrings.get("shared_and_done"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        },
        containerColor = Color(0xFF1E293B)
    )
}

@Composable
fun AndroidCameraScannerView(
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
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = CameraPreview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val barcodeScanner = BarcodeScanning.getClient()
                    val executor = Executors.newSingleThreadExecutor()
                    val isProcessingFrame = AtomicBoolean(false)
                    var lastScannedRaw = ""
                    var lastScannedAtMs = 0L

                    @SuppressLint("UnsafeOptInUsageError")
                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build().also { analysis ->
                            analysis.setAnalyzer(executor) { imageProxy ->
                                val mediaImage = imageProxy.image
                                if (mediaImage != null && isProcessingFrame.compareAndSet(false, true)) {
                                    val image = InputImage.fromMediaImage(
                                        mediaImage,
                                        imageProxy.imageInfo.rotationDegrees
                                    )
                                    barcodeScanner.process(image)
                                        .addOnSuccessListener { barcodes ->
                                            val now = System.currentTimeMillis()
                                            for (barcode in barcodes) {
                                                barcode.rawValue?.let { raw ->
                                                    if (raw != lastScannedRaw || now - lastScannedAtMs >= 250L) {
                                                        lastScannedRaw = raw
                                                        lastScannedAtMs = now
                                                        onQrScanned(raw)
                                                    }
                                                }
                                            }
                                        }
                                        .addOnCompleteListener {
                                            isProcessingFrame.set(false)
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
            modifier = Modifier.fillMaxSize()
        )
    } else {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(AppStrings.get("camera_permission_required"), color = Color.White)
        }
    }
}

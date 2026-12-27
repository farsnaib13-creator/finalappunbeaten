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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.example.footballpredict.util.WifiQrInfo
import com.example.footballpredict.util.showAutoDismissSnackbar
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    val fixturesForPicks by viewModel.fixturesForPicks.collectAsState()
    val parsedParticipantPicks by viewModel.parsedParticipantPicks.collectAsState()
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
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val sortedParticipantPicks = remember(parsedParticipantPicks, searchQuery) {
        val q = searchQuery.trim().lowercase()
        val filtered = if (q.isBlank()) {
            parsedParticipantPicks
        } else {
            parsedParticipantPicks.filter { it.searchableText.contains(q) }
        }
        filtered.sortedWith(
            compareByDescending<MyPicksViewModel.ParsedParticipantPick> { it.isOwnDevice }
                .thenBy { it.entity.username }
        )
    }

    val duplicateBaseNames = remember(parsedParticipantPicks) {
        parsedParticipantPicks
            .groupingBy { it.entity.username.substringBefore(" (").trim().lowercase() }
            .eachCount()
            .filter { it.value > 1 }
            .keys
    }

    var showScannerDialog by rememberSaveable { mutableStateOf(false) }
    var showReceiveOptionsDialog by rememberSaveable { mutableStateOf(false) }
    var showTransferModal by rememberSaveable { mutableStateOf(false) }
    var transferInitialTab by rememberSaveable { mutableStateOf(0) }
    var showWifiReceiveDialog by rememberSaveable { mutableStateOf(false) }
    var showImportSourceDialog by rememberSaveable { mutableStateOf(false) }
    var pendingWifiQrRaw by rememberSaveable { mutableStateOf<String?>(null) }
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
    val listState = rememberLazyListState()
    val showScrollToTop by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex >= 2
        }
    }
    val noPredsPdfMsg = AppStrings.get("no_preds_pdf")
    val copiedAllPicksLockedMsg = AppStrings.get("copied_all_picks_locked")
    val copiedPicksSharedMsg = AppStrings.get("copied_picks_shared")
    val undoLabel = AppStrings.get("undo")
    val wifiSentToastMsg = AppStrings.get("predictions_sent_wifi_toast")
    val scrollToTopDesc = AppStrings.get("scroll_to_top")

    LaunchedEffect(scanMessage) {
        scanMessage?.let {
            snackbarHostState.showAutoDismissSnackbar(it)
            viewModel.clearScanMessage()
        }
    }

    val localFixtureRefs = remember(fixturesForPicks) {
        fixturesForPicks.map {
            com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                id = it.fixtureId,
                homeTeam = it.homeTeamName,
                awayTeam = it.awayTeamName
            )
        }
    }
    com.example.footballpredict.ui.components.UserImportSourceDialog(
        visible = showImportSourceDialog,
        category = com.example.footballpredict.util.UsbTransferHelper.ImportCategory.ALL_PICKS,
        activeMatchweek = activeMatchweek,
        localFixtures = localFixtureRefs,
        onDismiss = { showImportSourceDialog = false },
        onAutoImportPayload = { _, rawContent ->
            viewModel.processAdminSyncQr(rawContent)
        },
        onSelectManualFile = {
            filePickerLauncher.launch(arrayOf("application/json", "*/*"))
        },
        onStatusMessage = { msg ->
            coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
        }
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            AnimatedVisibility(
                visible = showScrollToTop,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut()
            ) {
                FloatingActionButton(
                    onClick = {
                        coroutineScope.launch {
                            if (listState.firstVisibleItemIndex > 12) {
                                listState.scrollToItem(12)
                            }
                            listState.animateScrollToItem(0)
                            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                                listState.scrollToItem(0)
                            }
                        }
                    },
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("my_picks_scroll_to_top_fab")
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = scrollToTopDesc,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("my_picks_list"),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = AppStrings.format("all_picks_header", activeMatchweek),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (isAdminLocked) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = AppStrings.get("admin_locked_badge"),
                                    style = MaterialTheme.typography.labelSmall,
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
                        // EXPORT Button - Exports real A4 PDF
                        FilledTonalButton(
                            onClick = {
                                coroutineScope.launch {
                                    val fixtureTeamMap = fixturesForPicks.associate {
                                        it.fixtureId to (it.homeTeamName to it.awayTeamName)
                                    }
                                    val pdfUri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        AllPicksPdfGenerator.generateAllPicksPdf(
                                            context = context,
                                            matchweek = activeMatchweek,
                                            predictions = participantPredictions,
                                            fixtureTeamMap = fixtureTeamMap
                                        )
                                    }
                                    if (pdfUri != null) {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/pdf"
                                            putExtra(Intent.EXTRA_STREAM, pdfUri)
                                            putExtra(Intent.EXTRA_SUBJECT, "Game_${activeMatchweek}_All_Picks.pdf")
                                            clipData = ClipData.newRawUri("All Picks PDF", pdfUri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share All Picks PDF"))
                                    } else {
                                        snackbarHostState.showAutoDismissSnackbar(noPredsPdfMsg)
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(AppStrings.get("export_caps"), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }

                        if (isAdminLocked) {
                            Button(
                                onClick = {
                                    transferInitialTab = 0
                                    viewModel.generateAllPicksQrData(shareAllUsers = true)
                                    showTransferModal = true
                                },
                                modifier = Modifier
                                    .weight(2f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_share_peers_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(AppStrings.get("share_to_peers_caps"), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        } else {
                            FilledTonalButton(
                                onClick = {
                                    transferInitialTab = 0
                                    viewModel.generateAllPicksQrData(shareAllUsers = false)
                                    showTransferModal = true
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_share_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(AppStrings.get("share_caps"), style = MaterialTheme.typography.labelMedium, maxLines = 1)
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
                    text = AppStrings.format("saved_preds_count", sortedParticipantPicks.size, parsedParticipantPicks.size),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.sp
                )
            }

            if (sortedParticipantPicks.isEmpty()) {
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
                items(sortedParticipantPicks, key = { it.entity.id }) { parsedPick ->
                        val item = parsedPick.entity
                        val initials = remember(item.username) {
                            UsernameUtils.initials(item.username)
                        }
                        val isThisDevice = parsedPick.isOwnDevice
                        val isDupName = remember(item.username, duplicateBaseNames) {
                            item.username.substringBefore(" (").trim().lowercase() in duplicateBaseNames
                        }
                        val parsedPredictions = parsedPick.matchPicks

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
                                if (isThisDevice && !isAdminLocked) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            FilledTonalButton(
                                                onClick = {
                                                    transferInitialTab = 0
                                                    viewModel.generateSinglePickQrData(item)
                                                    showTransferModal = true
                                                },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("mypicks_pick_qr_button_${item.id}"),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = Color(0xFF0284C7).copy(alpha = 0.16f),
                                                    contentColor = Color(0xFF0284C7)
                                                )
                                            ) {
                                                Icon(
                                                    Icons.Default.QrCode,
                                                    contentDescription = "Share ${item.username} via QR",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(AppStrings.get("qr_short"), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                                            }

                                            FilledTonalButton(
                                                onClick = {
                                                    transferInitialTab = 4
                                                    viewModel.generateSinglePickQrData(item)
                                                    showTransferModal = true
                                                },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("mypicks_pick_sms_button_${item.id}"),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = Color(0xFF8B5CF6).copy(alpha = 0.16f),
                                                    contentColor = Color(0xFF8B5CF6)
                                                )
                                            ) {
                                                Icon(
                                                    Icons.Default.Sms,
                                                    contentDescription = "Share ${item.username} via SMS",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(AppStrings.get("sms_short"), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                                            }

                                            FilledTonalButton(
                                                onClick = {
                                                    transferInitialTab = 3
                                                    viewModel.generateSinglePickQrData(item)
                                                    showTransferModal = true
                                                },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("mypicks_pick_wifi_button_${item.id}"),
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = Color(0xFF00C853).copy(alpha = 0.16f),
                                                    contentColor = Color(0xFF00A152)
                                                )
                                            ) {
                                                Icon(
                                                    Icons.Default.Wifi,
                                                    contentDescription = "Share ${item.username} via Wi-Fi",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(AppStrings.get("wifi_short"), fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                }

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
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = "@${item.username}",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 15.sp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                if (isThisDevice) {
                                                    Surface(
                                                        color = MaterialTheme.colorScheme.primary,
                                                        shape = RoundedCornerShape(6.dp),
                                                        modifier = Modifier.testTag("mypicks_you_badge_${item.username}")
                                                    ) {
                                                        Text(
                                                            text = AppStrings.get("you_suffix").trim('(', ')'),
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = MaterialTheme.colorScheme.onPrimary,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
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
                                                    color = if (isAdminLocked) {
                                                        MaterialTheme.colorScheme.errorContainer
                                                    } else {
                                                        Color(0xFF00C853)
                                                    },
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Text(
                                                        text = if (isAdminLocked) {
                                                            AppStrings.get("admin_locked")
                                                        } else {
                                                            AppStrings.get("unshared")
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
                                                    viewModel.preparePickForEditing(item.id) {
                                                        onNavigateToMatches()
                                                    }
                                                },
                                                modifier = Modifier
                                                    .size(48.dp)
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
                                                    .size(48.dp)
                                                    .testTag("mypicks_delete_button_${item.id}")
                                            ) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = AppStrings.get("delete"),
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(20.dp)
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
                                    parsedPredictions.forEach { mp ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("${mp.homeName} vs ${mp.awayName}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Text(
                                                    text = "${mp.homeScore} - ${mp.awayScore}",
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
                            showImportSourceDialog = true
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
            initialQrRaw = pendingWifiQrRaw,
            onDismiss = {
                pendingWifiQrRaw = null
                showWifiReceiveDialog = false
            },
            onDataReceived = { raw ->
                pendingWifiQrRaw = null
                viewModel.processAdminSyncQr(raw)
                showWifiReceiveDialog = false
            }
        )
    }

    if (showTransferModal) {
        val lockAllMode = isSharingAllUsers && isAdminLocked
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
            smsText = if (isAdminLocked) "" else viewModel.buildSmsPredictionText(sharingSingleUsername),
            initialTab = if (isAdminLocked && transferInitialTab == 4) 0 else transferInitialTab,
            allowSmsTab = !isAdminLocked,
            onDismiss = { showTransferModal = false },
            onWifiTransferSuccess = {
                coroutineScope.launch {
                    snackbarHostState.showAutoDismissSnackbar(wifiSentToastMsg)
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
                coroutineScope.launch {
                    val payload = withContext(Dispatchers.Default) {
                        allPicksPayloadJson ?: viewModel.buildAllPicksJsonString(lockAllUsers = lockAllMode)
                    }
                    val safeResult = com.example.footballpredict.util.FncFileCodec.copyPayloadToClipboardSafely(
                        context = context,
                        label = "All Picks Data",
                        rawJson = payload
                    )
                    if (safeResult.copied) {
                        snackbarHostState.showAutoDismissSnackbar(
                            if (lockAllMode) copiedAllPicksLockedMsg else copiedPicksSharedMsg
                        )
                    } else {
                        snackbarHostState.showAutoDismissSnackbar(
                            safeResult.errorMessage ?: "Payload is too large for clipboard. Share as .fnc file instead."
                        )
                    }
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
                        showImportSourceDialog = true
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
                            .height(240.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF090D16)),
                        contentAlignment = Alignment.Center
                    ) {
                        AndroidCameraScannerView(
                            onQrScanned = { raw ->
                                if (WifiQrInfo.isWifiQrPayload(raw)) {
                                    viewModel.resetScanCompletion()
                                    showScannerDialog = false
                                    pendingWifiQrRaw = raw
                                    showWifiReceiveDialog = true
                                } else {
                                    viewModel.processAdminSyncQr(raw)
                                }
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
    initialTab: Int = 0,
    allowSmsTab: Boolean = true,
    onDismiss: () -> Unit,
    onWifiTransferSuccess: () -> Unit = {},
    onSendSms: () -> Unit = {},
    onCopySmsText: () -> Unit = {},
    onShareFile: () -> Unit,
    onCopyData: () -> Unit
) {
    var selectedTab by remember(initialTab, allowSmsTab) {
        mutableStateOf(if (!allowSmsTab && initialTab == 4) 0 else initialTab)
    }
    var currentFrameIndex by remember(username) { mutableStateOf(0) }
    var isPlaying by remember { mutableStateOf(true) }
    var speedSteps by remember { mutableStateOf(4) } // 2..8 -> 0.50x..2.00x in 0.25x steps (4 = 1.0x)
    val qrSpeed = speedSteps * 0.25f
    val qrFrameDelayMs = (750.0 / qrSpeed).toLong().coerceIn(300L, 2000L)

    LaunchedEffect(isPlaying, animatedBitmaps.size > 1, selectedTab, qrFrameDelayMs) {
        if (selectedTab == 0 && isPlaying && animatedBitmaps.size > 1) {
            while (true) {
                delay(qrFrameDelayMs)
                val count = animatedBitmaps.size
                if (count > 1) {
                    currentFrameIndex = (currentFrameIndex + 1) % count
                }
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
                    Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (username.startsWith("@")) username else "@$username",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = AppStrings.get("close"), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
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
                    if (allowSmsTab) {
                        FilterChip(
                            selected = selectedTab == 4,
                            onClick = { selectedTab = 4 },
                            modifier = Modifier.testTag("mypicks_sms_tab"),
                            label = { Text(AppStrings.get("transfer_tab_sms"), fontSize = 10.sp) }
                        )
                    }
                }

                if (selectedTab == 4 && allowSmsTab) {
                    val hasSmsText = smsText.isNotBlank()
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = AppStrings.get("sms_send_prompt"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (hasSmsText) smsText else AppStrings.get("no_scored_device_sms"),
                                fontSize = 11.sp,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                color = if (hasSmsText) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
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
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(AppStrings.get("send_sms"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }

                            FilledTonalButton(
                                onClick = onCopySmsText,
                                enabled = hasSmsText,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_copy_sms_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.CopyAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(AppStrings.get("copy_text"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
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
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp)
                            )
                            Text(
                                text = AppStrings.get("signed_offline_file"),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = AppStrings.get("signed_file_allpicks_desc"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onShareFile,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("mypicks_file_export_button"),
                                shape = RoundedCornerShape(12.dp)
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
                                Text(AppStrings.get("copy_signed_payload"), fontSize = 12.sp)
                            }
                        }
                    }
                } else {
                    if (selectedTab == 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isLoadingQr) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Box(modifier = Modifier.size(8.dp).background(Color(0xFF00C853), RoundedCornerShape(50)))
                                }
                                Text(
                                    text = AppStrings.format("frame_of_total", (currentFrameIndex % maxOf(1, animatedBitmaps.size)) + 1, animatedBitmaps.size),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.size(264.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize().padding(6.dp)
                        ) {
                            val displayBmp = when (selectedTab) {
                                0 -> if (animatedBitmaps.isNotEmpty()) animatedBitmaps[currentFrameIndex % animatedBitmaps.size] else singleBitmap
                                else -> singleBitmap
                            }

                            when {
                                displayBmp != null -> {
                                    Image(
                                        bitmap = displayBmp.asImageBitmap(),
                                        contentDescription = "QR Code",
                                        filterQuality = FilterQuality.None,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .testTag("mypicks_qr_image")
                                    )
                                }
                                isLoadingQr -> {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                        Text(AppStrings.get("generating_qr"), color = Color(0xFF0F172A), fontSize = 12.sp)
                                    }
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
                                Icon(Icons.Default.FastRewind, contentDescription = AppStrings.get("prev_frame"), tint = MaterialTheme.colorScheme.onSurface)
                            }
                            IconButton(
                                onClick = { isPlaying = !isPlaying }
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = AppStrings.get("play_pause"),
                                            tint = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { currentFrameIndex = (currentFrameIndex + 1) % animatedBitmaps.size }) {
                                Icon(Icons.Default.FastForward, contentDescription = AppStrings.get("next_frame"), tint = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = AppStrings.get("qr_speed_label"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(start = 6.dp)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { if (speedSteps > 2) speedSteps-- },
                                        enabled = speedSteps > 2,
                                        modifier = Modifier.testTag("qr_speed_decrease")
                                    ) {
                                        Text(
                                            text = "−",
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (speedSteps > 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                        )
                                    }
                                    Text(
                                        text = "${String.format(java.util.Locale.US, "%.2f", qrSpeed).trimEnd('0').trimEnd('.')}x (${String.format(java.util.Locale.US, "%.2f", qrFrameDelayMs / 1000.0)}s)",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(horizontal = 4.dp)
                                            .testTag("qr_speed_value")
                                    )
                                    IconButton(
                                        onClick = { if (speedSteps < 8) speedSteps++ },
                                        enabled = speedSteps < 8,
                                        modifier = Modifier.testTag("qr_speed_increase")
                                    ) {
                                        Text(
                                            text = "+",
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (speedSteps < 8) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            text = AppStrings.get("qr_scan_instruction"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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

                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("mypicks_transfer_close_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(AppStrings.get("close"), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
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

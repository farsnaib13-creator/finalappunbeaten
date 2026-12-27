package com.example.footballpredict.ui.predictions

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CopyAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SportsSoccer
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
import com.example.footballpredict.data.api.PremierLeagueApiRepository
import com.example.footballpredict.data.db.FixtureWithTeams
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.ui.transfer.WifiDirectReceiveDialog
import com.example.footballpredict.ui.transfer.WifiDirectSendPanel
import com.example.footballpredict.util.AllPicksReminderScheduler
import com.example.footballpredict.util.KickoffPhase
import com.example.footballpredict.util.UsernameUtils
import com.example.footballpredict.util.WifiQrInfo
import com.example.footballpredict.util.showAutoDismissSnackbar
import coil.compose.AsyncImage
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun TeamLogo(
    teamName: String,
    league: String = "Premier League",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val assetUrl = remember(teamName, league) {
        PremierLeagueApiRepository.getAssetLogoPath(context, teamName, league)
    }

    if (assetUrl != null) {
        AsyncImage(
            model = assetUrl,
            contentDescription = teamName,
            modifier = modifier
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(6.dp),
            modifier = modifier.size(28.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = teamName.take(2).uppercase(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PredictionsScreen(
    viewModel: PredictionsViewModel,
    onNavigateToStandings: () -> Unit
) {
    val context = LocalContext.current
    val selectedMatchweek by viewModel.selectedMatchweek.collectAsState()
    val fixtures by viewModel.fixtures.collectAsState()
    val predictorIdentity by viewModel.predictorIdentity.collectAsState()
    val predictionError by viewModel.predictionError.collectAsState()
    val submissionQrBitmap by viewModel.submissionQrBitmap.collectAsState()
    val animatedQrBitmaps by viewModel.animatedQrBitmaps.collectAsState()
    val singleQrBitmap by viewModel.singleQrBitmap.collectAsState()
    val isGeneratingQr by viewModel.isGeneratingQr.collectAsState()
    val showSubmissionModal by viewModel.showSubmissionModal.collectAsState()
    val isAdminLocked by viewModel.isAdminLocked.collectAsState()
    val adminLockedAt by viewModel.adminLockedAt.collectAsState()
    val lastSubmissionPayloadJson by viewModel.lastSubmissionPayloadJson.collectAsState()
    val lastSubmissionSmsText by viewModel.lastSubmissionSmsText.collectAsState()
    val lastLockedUsername by viewModel.lastLockedUsername.collectAsState()

    var usernameInput by rememberSaveable { mutableStateOf(predictorIdentity) }
    val pendingEditUsername by com.example.footballpredict.data.settings.AppSettings.pendingEditUsername.collectAsState()
    LaunchedEffect(pendingEditUsername) {
        if (!pendingEditUsername.isNullOrBlank()) {
            viewModel.consumePendingEditUsername()
        }
    }
    LaunchedEffect(predictorIdentity) {
        if (usernameInput != predictorIdentity) {
            usernameInput = predictorIdentity
        }
    }
    val isInputLocked = isAdminLocked

    var showTransferModal by rememberSaveable { mutableStateOf(false) }
    var showMatchesScanner by rememberSaveable { mutableStateOf(false) }
    var showWifiReceiveDialog by rememberSaveable { mutableStateOf(false) }
    var showImportSourceDialog by rememberSaveable { mutableStateOf(false) }
    var pendingWifiQrRaw by rememberSaveable { mutableStateOf<String?>(null) }
    val scanComplete by viewModel.scanComplete.collectAsState()
    val scanProgressText by viewModel.scanProgressText.collectAsState()

    LaunchedEffect(scanComplete, showMatchesScanner) {
        if (scanComplete && showMatchesScanner) {
            showMatchesScanner = false
            viewModel.resetScanCompletion()
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importFixturesFromJsonUri(context, it)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val copiedPayloadMsg = AppStrings.get("copied_payload_msg")
    val lockFirstCopyMsg = AppStrings.get("lock_first_copy_msg")
    val undoLabel = AppStrings.get("undo")

    val wifiSentToastMsg = AppStrings.get("prediction_sent_wifi_toast")

    LaunchedEffect(predictionError) {
        predictionError?.let {
            snackbarHostState.showAutoDismissSnackbar(it)
            viewModel.clearError()
        }
    }

    val localFixtureRefs = remember(fixtures) {
        fixtures.map {
            com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                id = it.fixtureId,
                homeTeam = it.homeTeamName,
                awayTeam = it.awayTeamName
            )
        }
    }
    com.example.footballpredict.ui.components.UserImportSourceDialog(
        visible = showImportSourceDialog,
        category = com.example.footballpredict.util.UsbTransferHelper.ImportCategory.MATCHES,
        activeMatchweek = selectedMatchweek,
        localFixtures = localFixtureRefs,
        onDismiss = { showImportSourceDialog = false },
        onAutoImportPayload = { _, rawContent ->
            viewModel.updateFixturesFromQr(rawContent)
        },
        onSelectManualFile = {
            filePickerLauncher.launch(arrayOf("application/json", "*/*"))
        },
        onStatusMessage = { msg ->
            coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
        }
    )

    LaunchedEffect(isAdminLocked) {
        if (isAdminLocked && showTransferModal) {
            showTransferModal = false
            viewModel.dismissQrDialog()
        }
    }

    val firstKickoffMillis = remember(fixtures) {
        fixtures.map { it.kickoffTimestamp }.filter { it > 0L }.minOrNull()
    }
    var notificationPermissionRequested by remember { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && firstKickoffMillis != null) {
            AllPicksReminderScheduler.scheduleOrTrigger(
                context = context,
                matchweek = selectedMatchweek,
                firstKickoffMillis = firstKickoffMillis,
                isAllPicksLocked = isAdminLocked
            )
        }
    }

    LaunchedEffect(firstKickoffMillis, selectedMatchweek, isAdminLocked) {
        if (firstKickoffMillis != null && !isAdminLocked) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationPermissionRequested) {
                val hasPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasPerm) {
                    notificationPermissionRequested = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            AllPicksReminderScheduler.scheduleOrTrigger(
                context = context,
                matchweek = selectedMatchweek,
                firstKickoffMillis = firstKickoffMillis,
                isAllPicksLocked = false
            )
        } else if (isAdminLocked) {
            AllPicksReminderScheduler.cancel(context, selectedMatchweek)
        }
    }

    var currentNowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(firstKickoffMillis, isAdminLocked) {
        if (firstKickoffMillis != null && !isAdminLocked) {
            while (true) {
                currentNowMillis = System.currentTimeMillis()
                if (currentNowMillis >= firstKickoffMillis + AllPicksReminderScheduler.TWO_HOURS_MS) {
                    AllPicksReminderScheduler.scheduleOrTrigger(
                        context = context,
                        matchweek = selectedMatchweek,
                        firstKickoffMillis = firstKickoffMillis,
                        isAllPicksLocked = false,
                        nowMillis = currentNowMillis
                    )
                    delay(15_000L)
                } else {
                    delay(1_000L)
                }
            }
        }
    }

    LaunchedEffect(showSubmissionModal, submissionQrBitmap) {
        if (showSubmissionModal || submissionQrBitmap != null) {
            showTransferModal = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("predictions_matches_list"),
            contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "header") {
                GameweekHeader(
                    matchweek = selectedMatchweek,
                    onImportFileClick = { showImportSourceDialog = true },
                    onScanQrClick = { viewModel.resetScanCompletion(); showMatchesScanner = true },
                    onWifiDirectClick = { showWifiReceiveDialog = true }
                )
            }

            if (isAdminLocked) {
                item(key = "admin_lock_banner") {
                    val lockTimeText = remember(adminLockedAt) {
                        adminLockedAt?.let {
                            SimpleDateFormat("MMM dd, yyyy • HH:mm:ss", Locale.getDefault()).format(Date(it))
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("predictions_admin_lock_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                            Column {
                                val lockBannerDesc = AppStrings.get("admin_lock_banner_desc")
                                val lockAtLine = lockTimeText?.let { "\n" + AppStrings.format("locked_at_prefix", it) }.orEmpty()
                                Text(
                                    text = AppStrings.format("admin_lock_banner_title", selectedMatchweek),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = lockBannerDesc + lockAtLine,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }

            if (!isAdminLocked && firstKickoffMillis != null) {
                item(key = "kickoff_countdown") {
                    val countdown = remember(firstKickoffMillis, currentNowMillis, selectedMatchweek) {
                        AllPicksReminderScheduler.computeCountdownState(
                            firstKickoffMillis = firstKickoffMillis,
                            nowMillis = currentNowMillis,
                            isAdminLocked = false,
                            matchweek = selectedMatchweek
                        )
                    }
                    val firstKickoffFormatted = remember(firstKickoffMillis) {
                        SimpleDateFormat("EEE, MMM d • HH:mm", Locale.getDefault()).format(Date(firstKickoffMillis))
                    }
                    val containerColor = when (countdown.phase) {
                        KickoffPhase.CLOSED_GET_ALL_PICKS -> MaterialTheme.colorScheme.tertiaryContainer
                        KickoffPhase.IN_WINDOW -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    }
                    val contentColor = when (countdown.phase) {
                        KickoffPhase.CLOSED_GET_ALL_PICKS -> MaterialTheme.colorScheme.onTertiaryContainer
                        KickoffPhase.IN_WINDOW -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .testTag("predictions_kickoff_countdown_card"),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = containerColor)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = if (countdown.phase == KickoffPhase.CLOSED_GET_ALL_PICKS) {
                                    Icons.Default.NotificationsActive
                                } else {
                                    Icons.Default.Schedule
                                },
                                contentDescription = "Kickoff countdown",
                                tint = contentColor,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = countdown.headline,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = contentColor,
                                    modifier = Modifier.testTag("predictions_kickoff_countdown_headline")
                                )
                                Text(
                                    text = countdown.subtitle,
                                    fontSize = 11.sp,
                                    color = contentColor.copy(alpha = 0.88f)
                                )
                                Text(
                                    text = AppStrings.format("first_kickoff_fmt", firstKickoffFormatted),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = contentColor.copy(alpha = 0.78f)
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = countdown.timerText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("predictions_kickoff_countdown_timer")
                                )
                            }
                        }
                    }
                }
            }

            // Compact Predictor Identity Card
            item(key = "predictor_identity") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                AppStrings.get("predictor_identity"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            TextButton(
                                enabled = !isInputLocked,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                onClick = {
                                    if (!isInputLocked) {
                                        val randomNum = (100..999).random()
                                        val generatedName = "UBmanager$randomNum"
                                        usernameInput = generatedName
                                        viewModel.updatePredictorIdentity(generatedName)
                                    }
                                }
                            ) {
                                Text(AppStrings.get("quick_demo_fill"), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedTextField(
                            value = usernameInput,
                            onValueChange = {
                                if (!isInputLocked) {
                                    val clamped = UsernameUtils.limitInput(it)
                                    usernameInput = clamped
                                    viewModel.updatePredictorIdentity(clamped)
                                }
                            },
                            enabled = !isInputLocked,
                            label = { Text(AppStrings.get("username_label"), fontSize = 12.sp) },
                            supportingText = {
                                Text(
                                    text = AppStrings.format(
                                        "username_max_chars_counter",
                                        UsernameUtils.characterCount(usernameInput),
                                        UsernameUtils.MAX_USERNAME_CHARS
                                    ),
                                    fontSize = 10.sp
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("predictions_username_input"),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
            }

            if (fixtures.isEmpty()) {
                item(key = "empty_matches") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.SportsSoccer, contentDescription = null, modifier = Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = AppStrings.get("no_matches_loaded_title"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = AppStrings.get("no_matches_loaded_desc"),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Button(
                                onClick = { viewModel.resetScanCompletion(); showMatchesScanner = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(AppStrings.get("scan_matches_qr_admin"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Button(
                                onClick = { showWifiReceiveDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("predictions_empty_wifi_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7), contentColor = Color.White)
                            ) {
                                Icon(Icons.Default.Wifi, contentDescription = AppStrings.get("receive_wifi_direct_caps"), modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(AppStrings.get("receive_wifi_direct_caps"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            } else {
                items(fixtures, key = { it.fixtureId }) { fixture ->
                    Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                        FixturePredictionCard(
                            fixture = fixture,
                            isLocked = isInputLocked,
                            onSubmit = { home, away ->
                                viewModel.submitPrediction(fixture, home, away)
                            }
                        )
                    }
                }
            }

            // Lock & Generate QR button inside the LazyColumn so fixtures get maximum screen space
            item(key = "lock_and_generate_action") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Button(
                        onClick = {
                            if (!isInputLocked) {
                                viewModel.updatePredictorIdentity(usernameInput)
                                viewModel.lockAndSavePredictions()
                            }
                        },
                        enabled = !isInputLocked && !isGeneratingQr,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("predictions_lock_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = Color.White
                        )
                    ) {
                        if (isGeneratingQr) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = AppStrings.get("generating_qr"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White
                            )
                        } else {
                            Icon(Icons.Default.QrCode, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isAdminLocked) AppStrings.get("locked_by_admin") else AppStrings.get("lock_generate_qr"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }

    if (showMatchesScanner) {
        AlertDialog(
            onDismissRequest = {
                viewModel.resetScanCompletion()
                showMatchesScanner = false
            },
            modifier = Modifier.testTag("predictions_scan_dialog"),
            title = { Text(AppStrings.get("scan_game_fixtures_qr"), fontWeight = FontWeight.Bold) },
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
                                    showMatchesScanner = false
                                    pendingWifiQrRaw = raw
                                    showWifiReceiveDialog = true
                                } else {
                                    viewModel.updateFixturesFromQr(raw)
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
                            text = scanProgressText ?: AppStrings.get("scan_fixtures_prompt"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("predictions_scan_progress")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.resetScanCompletion()
                        showMatchesScanner = false
                    }
                ) {
                    Text(AppStrings.get("close"))
                }
            }
        )
    }

    if (showWifiReceiveDialog) {
        WifiDirectReceiveDialog(
            title = AppStrings.get("receive_matches_wifi_title"),
            subtitle = AppStrings.get("receive_matches_wifi_subtitle"),
            serviceLabel = "Unbeaten-Matches",
            initialQrRaw = pendingWifiQrRaw,
            onDismiss = {
                pendingWifiQrRaw = null
                showWifiReceiveDialog = false
            },
            onDataReceived = { raw ->
                pendingWifiQrRaw = null
                viewModel.updateFixturesFromQr(raw)
                showWifiReceiveDialog = false
            }
        )
    }

    if (!isAdminLocked && showTransferModal && (isGeneratingQr || showSubmissionModal || submissionQrBitmap != null || animatedQrBitmaps.isNotEmpty() || !lastSubmissionPayloadJson.isNullOrBlank())) {
        val modalUser = lastLockedUsername ?: usernameInput
        PredictionTransferModal(
            username = modalUser,
            animatedBitmaps = animatedQrBitmaps,
            singleBitmap = singleQrBitmap,
            isLoadingQr = isGeneratingQr,
            payloadJson = lastSubmissionPayloadJson,
            smsText = lastSubmissionSmsText,
            onDismiss = {
                showTransferModal = false
                viewModel.dismissQrDialog()
            },
            onEditPicks = if (!isAdminLocked) {
                {
                    showTransferModal = false
                    viewModel.reopenLastSubmissionForEditing()
                }
            } else null,
            onWifiTransferSuccess = {
                coroutineScope.launch {
                    snackbarHostState.showAutoDismissSnackbar(wifiSentToastMsg)
                }
            },
            onSendSms = {
                viewModel.sendLastSubmissionViaSms(context)
            },
            onCopySmsText = {
                viewModel.copyLastSubmissionSmsText(context)
            },
            onShareFile = {
                val uri = viewModel.exportPredictionFileUri(context)
                uri?.let {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "*/*"
                        putExtra(Intent.EXTRA_STREAM, it)
                        putExtra(Intent.EXTRA_SUBJECT, "Prediction_${modalUser}_Game${selectedMatchweek}.fnc")
                        clipData = ClipData.newRawUri("Prediction FNC", it)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share Prediction FNC File"))
                }
            },
            onCopyData = {
                val payload = lastSubmissionPayloadJson
                if (!payload.isNullOrBlank()) {
                    coroutineScope.launch {
                        val result = com.example.footballpredict.util.FncFileCodec.copyPayloadToClipboardSafely(
                            context = context,
                            label = "Prediction Data",
                            rawJson = payload
                        )
                        snackbarHostState.showAutoDismissSnackbar(
                            if (result.copied) copiedPayloadMsg
                            else (result.errorMessage ?: "Payload too large for clipboard. Share as .fnc file instead.")
                        )
                    }
                } else {
                    coroutineScope.launch {
                        snackbarHostState.showAutoDismissSnackbar(lockFirstCopyMsg)
                    }
                }
            }
        )
    }
}

@Composable
fun GameweekHeader(
    matchweek: Int,
    onImportFileClick: () -> Unit,
    onScanQrClick: () -> Unit,
    onWifiDirectClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = AppStrings.format("unbeaten_game_header", matchweek),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = AppStrings.get("pick_scores_lock"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onScanQrClick,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(AppStrings.get("scan_qr_short"), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    FilledTonalButton(
                        onClick = onImportFileClick,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(AppStrings.get("import_file"), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    FilledTonalButton(
                        onClick = onWifiDirectClick,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("predictions_header_wifi_button"),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Wifi, contentDescription = AppStrings.get("wifi_direct"), modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(AppStrings.get("wifi_direct"), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        }
    }
}

@Composable
fun FixturePredictionCard(
    fixture: FixtureWithTeams,
    isLocked: Boolean,
    onSubmit: (Int, Int) -> Unit
) {
    var homeScore by remember(fixture.predictedHomeScore) {
        mutableStateOf(fixture.predictedHomeScore ?: 0)
    }
    var awayScore by remember(fixture.predictedAwayScore) {
        mutableStateOf(fixture.predictedAwayScore ?: 0)
    }
    var isSet by remember(fixture.predictedHomeScore, fixture.predictedAwayScore) {
        mutableStateOf(fixture.predictedHomeScore != null && fixture.predictedAwayScore != null)
    }

    val dateFormatter = remember {
        SimpleDateFormat("EEE, dd MMM • HH:mm", Locale.getDefault()).apply {
            timeZone = TimeZone.getTimeZone("GMT+3")
        }
    }
    val kickoffText = remember(fixture.kickoffTimestamp) {
        dateFormatter.format(Date(fixture.kickoffTimestamp))
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (isSet) Color(0xFF00C853) else MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (isSet) AppStrings.format("prediction_set_badge", homeScore, awayScore) else AppStrings.get("open_badge"),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }

                Text(
                    text = kickoffText.uppercase(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Row 1: Team badges and full readable names
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    TeamLogo(teamName = fixture.homeTeamName, league = fixture.league, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = fixture.homeTeamName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = fixture.homeTeamShort,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = "VS",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    TeamLogo(teamName = fixture.awayTeamName, league = fixture.league, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = fixture.awayTeamName,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = fixture.awayTeamShort,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Row 2: Enlarged, comfortable score steppers (48dp touch targets)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("fixture_score_stepper_row_${fixture.fixtureId}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                ScoreStepper(
                    value = homeScore,
                    onValueChange = {
                        if (!isLocked && !isSet) {
                            homeScore = it
                        }
                    },
                    enabled = !isLocked && !isSet,
                    testTagPrefix = "home_stepper_${fixture.fixtureId}"
                )
                Text(
                    text = ":",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 24.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
                ScoreStepper(
                    value = awayScore,
                    onValueChange = {
                        if (!isLocked && !isSet) {
                            awayScore = it
                        }
                    },
                    enabled = !isLocked && !isSet,
                    testTagPrefix = "away_stepper_${fixture.fixtureId}"
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (!isSet) {
                Button(
                    onClick = {
                        if (!isLocked) {
                            isSet = true
                            onSubmit(homeScore, awayScore)
                        }
                    },
                    enabled = !isLocked,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("fixture_set_button_${fixture.fixtureId}"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isLocked) AppStrings.get("locked_by_admin_btn") else AppStrings.get("set_score"), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White)
                }
            } else {
                Button(
                    onClick = {
                        if (!isLocked) {
                            isSet = false
                        }
                    },
                    enabled = !isLocked,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isLocked) AppStrings.get("locked_by_admin_btn") else AppStrings.get("edit_score"), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun ScoreStepper(
    value: Int,
    onValueChange: (Int) -> Unit,
    enabled: Boolean,
    testTagPrefix: String = "score_stepper"
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (enabled) 0.72f else 0.35f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            IconButton(
                onClick = { if (value > 0) onValueChange(value - 1) },
                enabled = enabled && value > 0,
                modifier = Modifier.testTag("${testTagPrefix}_minus")
            ) {
                Surface(
                    color = if (enabled && value > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "−",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 22.sp,
                            color = if (enabled && value > 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                    }
                }
            }
            Text(
                text = value.toString(),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 22.sp,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .widthIn(min = 32.dp)
                    .padding(horizontal = 2.dp)
                    .testTag("${testTagPrefix}_value")
            )
            IconButton(
                onClick = { onValueChange(value + 1) },
                enabled = enabled,
                modifier = Modifier.testTag("${testTagPrefix}_plus")
            ) {
                Surface(
                    color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    shape = CircleShape,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "+",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 22.sp,
                            color = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                    }
                }
            }
        }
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
    onEditPicks: (() -> Unit)? = null,
    onWifiTransferSuccess: () -> Unit = {},
    onSendSms: () -> Unit = {},
    onCopySmsText: () -> Unit = {},
    onShareFile: () -> Unit,
    onCopyData: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) }
    var currentFrameIndex by remember(animatedBitmaps) { mutableStateOf(0) }
    var isPlaying by remember { mutableStateOf(true) }
    var speedSteps by remember { mutableStateOf(4) } // 2..8 -> 0.50x..2.00x in 0.25x steps (4 = 1.0x)
    val qrSpeed = speedSteps * 0.25f
    val qrFrameDelayMs = (750.0 / qrSpeed).toLong().coerceIn(300L, 2000L)

    LaunchedEffect(isPlaying, animatedBitmaps, selectedTab, qrFrameDelayMs) {
        if (selectedTab == 0 && isPlaying && animatedBitmaps.size > 1) {
            while (true) {
                delay(qrFrameDelayMs)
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
                        3 -> AppStrings.get("transfer_hint_wifi")
                        2 -> AppStrings.get("transfer_hint_file")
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
                        modifier = Modifier.testTag("predictions_wifi_tab"),
                        label = { Text(AppStrings.get("transfer_tab_wifi"), fontSize = 10.sp) }
                    )
                    FilterChip(
                        selected = selectedTab == 4,
                        onClick = { selectedTab = 4 },
                        modifier = Modifier.testTag("predictions_sms_tab"),
                        label = { Text(AppStrings.get("transfer_tab_sms"), fontSize = 10.sp) }
                    )
                }

                if (selectedTab == 4) {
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
                                text = if (hasSmsText) smsText else AppStrings.get("sms_lock_first_hint"),
                                fontSize = 11.sp,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                color = if (hasSmsText) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(12.dp)
                                    .testTag("predictions_sms_text")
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
                                    .testTag("predictions_send_sms_button"),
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
                                    .testTag("predictions_copy_sms_button"),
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
                        transferLabel = if (username.startsWith("@")) username else "@$username",
                        onTransferSuccess = { onWifiTransferSuccess() }
                    )
                } else if (selectedTab == 2) {
                    val safeUname = username.trim().removePrefix("@").ifBlank { "User" }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("predictions_file_tab_content")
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
                                text = AppStrings.format("signed_file_user_desc", safeUname),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onShareFile,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("predictions_file_export_button"),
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
                                    .testTag("predictions_file_copy_button"),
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
                                Box(modifier = Modifier.size(8.dp).background(Color(0xFF00C853), RoundedCornerShape(50)))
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
                            modifier = Modifier.fillMaxSize().padding(10.dp)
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
                                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                        Text(AppStrings.get("generating_qr"), color = Color(0xFF0F172A), fontSize = 12.sp)
                                    }
                                }
                                displayBmp != null -> {
                                    Image(
                                        bitmap = displayBmp.asImageBitmap(),
                                        contentDescription = "QR Code",
                                        filterQuality = FilterQuality.None,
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
                        // QR Animation Speed Stepper (0.5x to 2.0x)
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
                                        text = "${String.format(Locale.US, "%.2f", qrSpeed).trimEnd('0').trimEnd('.')}x (${String.format(Locale.US, "%.2f", qrFrameDelayMs / 1000.0)}s)",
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

                if (onEditPicks != null) {
                    OutlinedButton(
                        onClick = onEditPicks,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("predictions_edit_mistake_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(AppStrings.get("mistake_edit_picks"), fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                    }
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("predictions_transfer_close_button"),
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

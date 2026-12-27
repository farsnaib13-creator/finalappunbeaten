package com.example.footballpredict.ui.standings

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.footballpredict.R
import com.example.footballpredict.data.api.PremierLeagueApiRepository
import com.example.footballpredict.data.db.LeaderboardEntity
import com.example.footballpredict.data.scoring.PredictionJsonCache
import com.example.footballpredict.data.scoring.PrizeCalculator
import com.example.footballpredict.data.scoring.ScoringCalculator
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.ui.transfer.WifiDirectReceiveDialog
import com.example.footballpredict.ui.transfer.WifiDirectSendPanel
import com.example.footballpredict.util.WifiQrInfo
import com.example.footballpredict.util.showAutoDismissSnackbar
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.launch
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
            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = modifier
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            shape = CircleShape,
            modifier = modifier
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = teamName.trim().split(Regex("\\s+")).take(2)
                        .joinToString("") { it.take(1) }
                        .ifEmpty { teamName.take(2) }
                        .uppercase(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun TeamCrestBadge(
    teamName: String,
    league: String,
    badgeSize: androidx.compose.ui.unit.Dp = 46.dp,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Surface(
        color = if (isDark) Color(0xFFF8FAFC) else Color.White,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (isDark) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.outlineVariant
        ),
        shadowElevation = if (isDark) 0.dp else 1.dp,
        modifier = modifier.size(badgeSize)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(5.dp)
        ) {
            TeamLogo(
                teamName = teamName,
                league = league,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StandingsScreen(
    viewModel: StandingsViewModel
) {
    val context = LocalContext.current
    val activeMatchweek by viewModel.activeMatchweek.collectAsState()
    val activePrizePools by viewModel.activePrizePools.collectAsState()
    val standingsSnapshot by viewModel.standingsSnapshot.collectAsState()
    val participantLeaderboard = standingsSnapshot.leaderboard
    val fixturesForStandings by viewModel.fixturesForStandings.collectAsState()
    val currentUsername by viewModel.currentUsername.collectAsState()
    val scanMessage by viewModel.scanMessage.collectAsState()
    val scanComplete by viewModel.scanComplete.collectAsState()
    val scanProgressText by viewModel.scanProgressText.collectAsState()
    val rankDeltas by viewModel.rankDeltas.collectAsState()
    val topThreeCelebration by viewModel.topThreeCelebration.collectAsState()
    val localDeviceId = remember { viewModel.localDeviceId }
    val coroutineScope = rememberCoroutineScope()
    val lazyListState = rememberLazyListState()

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var expandedUserIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var showScanDialog by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(scanComplete, showScanDialog) {
        if (scanComplete && showScanDialog) {
            showScanDialog = false
            viewModel.resetScanCompletion()
        }
    }
    var showScoresDialog by rememberSaveable { mutableStateOf(false) }
    var showWifiReceiveDialog by rememberSaveable { mutableStateOf(false) }
    var showImportSourceDialog by rememberSaveable { mutableStateOf(false) }
    var pendingWifiQrRaw by rememberSaveable { mutableStateOf<String?>(null) }
    var showExportShareDialog by rememberSaveable { mutableStateOf(false) }
    var standingsSharePayloadJson by remember { mutableStateOf<String?>(null) }
    var h2hTargetEntry by remember { mutableStateOf<Pair<Int, LeaderboardEntity>?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importStandingsAndResultsFromJson(context, it)
        }
    }

    val galleryQrLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { selectedUri ->
            try {
                val image = InputImage.fromFilePath(context, selectedUri)
                BarcodeScanning.getClient().process(image)
                    .addOnSuccessListener { barcodes ->
                        val raw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                        if (raw != null) {
                            viewModel.processScannedAdminResultsQr(raw)
                            showScanDialog = false
                        }
                    }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(scanMessage) {
        scanMessage?.let {
            snackbarHostState.showAutoDismissSnackbar(it)
            viewModel.clearScanMessage()
        }
    }

    val localFixtureRefs = remember(fixturesForStandings) {
        fixturesForStandings.map {
            com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                id = it.fixtureId,
                homeTeam = it.homeTeamName,
                awayTeam = it.awayTeamName
            )
        }
    }
    com.example.footballpredict.ui.components.UserImportSourceDialog(
        visible = showImportSourceDialog,
        category = com.example.footballpredict.util.UsbTransferHelper.ImportCategory.STANDINGS,
        activeMatchweek = activeMatchweek,
        localFixtures = localFixtureRefs,
        onDismiss = { showImportSourceDialog = false },
        onAutoImportPayload = { _, rawContent ->
            viewModel.processScannedAdminResultsQr(rawContent)
        },
        onSelectManualFile = {
            filePickerLauncher.launch(arrayOf("application/json", "*/*"))
        },
        onStatusMessage = { msg ->
            coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
        }
    )

    val allRankedLeaderboard = standingsSnapshot.rankedLeaderboard
    val sharesByRank = standingsSnapshot.sharesByRank
    val predictionsByDeviceAndName = standingsSnapshot.predictionsByDeviceAndName
    val predictionsByName = standingsSnapshot.predictionsByName
    val fixturesById = remember(fixturesForStandings) {
        fixturesForStandings.associateBy { it.fixtureId }
    }

    val rankedLeaderboard = remember(allRankedLeaderboard, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) {
            allRankedLeaderboard
        } else {
            allRankedLeaderboard.filter { (_, entry) ->
                entry.username.contains(q, ignoreCase = true)
            }
        }
    }

    val topLeader = allRankedLeaderboard.firstOrNull()?.second
    val totalPredictors = participantLeaderboard.size
    val finishedMatchesCount = fixturesForStandings.count { it.isFinished || it.isCanceled }
    val totalMatchesCount = fixturesForStandings.size.coerceAtLeast(1)

    val myDeviceRankedEntries = remember(allRankedLeaderboard, currentUsername, localDeviceId) {
        val byDevice = if (localDeviceId.isNotBlank()) {
            allRankedLeaderboard.filter { (_, entry) ->
                entry.deviceId.equals(localDeviceId, ignoreCase = true)
            }
        } else {
            emptyList()
        }
        val byName = if (currentUsername.isNotBlank()) {
            allRankedLeaderboard.filter { (_, entry) ->
                entry.username.equals(currentUsername, ignoreCase = true)
            }
        } else {
            emptyList()
        }
        (byDevice + byName).distinctBy { (_, entry) ->
            "${entry.deviceId.lowercase()}|${entry.username.lowercase()}"
        }
    }

    val userRankAndEntry = remember(myDeviceRankedEntries) {
        myDeviceRankedEntries.firstOrNull()
    }

    val myVisibleRowIndex = remember(rankedLeaderboard, currentUsername, localDeviceId) {
        rankedLeaderboard.indexOfFirst { (_, entry) ->
            (localDeviceId.isNotBlank() && entry.deviceId.equals(localDeviceId, ignoreCase = true)) ||
                (currentUsername.isNotBlank() && entry.username.equals(currentUsername, ignoreCase = true))
        }
    }
    val hasLivePrizeLabels = activePrizePools.hasAnyPositivePrize()
    val showFindMeFab = rankedLeaderboard.size >= 20 && myVisibleRowIndex >= 0
    val showScrollToTop by remember {
        derivedStateOf {
            lazyListState.firstVisibleItemIndex >= 3
        }
    }
    val scrollToTopDesc = AppStrings.get("scroll_to_top")

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnimatedVisibility(
                    visible = showScrollToTop,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut()
                ) {
                    FloatingActionButton(
                        onClick = {
                            coroutineScope.launch {
                                if (lazyListState.firstVisibleItemIndex > 12) {
                                    lazyListState.scrollToItem(12)
                                }
                                lazyListState.animateScrollToItem(0)
                                if (lazyListState.firstVisibleItemIndex > 0 || lazyListState.firstVisibleItemScrollOffset > 0) {
                                    lazyListState.scrollToItem(0)
                                }
                            }
                        },
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("standings_scroll_to_top_fab")
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = scrollToTopDesc,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                AnimatedVisibility(
                    visible = showFindMeFab,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut()
                ) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            expandedUserIndex = myVisibleRowIndex
                            coroutineScope.launch {
                                // Header card + optional live prize labels + search + section header + legend
                                val headerItemsCount = if (hasLivePrizeLabels) 5 else 4
                                lazyListState.animateScrollToItem(headerItemsCount + myVisibleRowIndex)
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("standings_find_me_fab"),
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(24.dp),
                        icon = {
                            Icon(
                                imageVector = Icons.Default.MyLocation,
                                contentDescription = AppStrings.get("find_me"),
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        text = {
                            val rankSuffix = userRankAndEntry?.first?.let { " (#$it)" } ?: ""
                            Text(
                                text = "${AppStrings.get("find_me")}$rankSuffix",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        val isDarkRowSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        val rankUpColor = if (isDarkRowSurface) Color(0xFF4ADE80) else Color(0xFF15803D)
        val rankDownColor = if (isDarkRowSurface) Color(0xFFF87171) else Color(0xFFDC2626)
        val rowPrizeColor = if (isDarkRowSurface) Color(0xFF4ADE80) else Color(0xFF15803D)

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        val isWideRow = maxWidth >= 440.dp
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("standings_scroll_container"),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 16.dp,
                end = 16.dp,
                bottom = if (showFindMeFab) 96.dp else 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Item 0: Official Leaderboard Card with 3 Action Buttons (SCAN QR, SCORES, EXPORT)
            item(key = "standings_header_card") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Assessment, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(AppStrings.get("official_leaderboard"), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text(AppStrings.format("standings_subtitle", activeMatchweek), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                    val prizeAccentColor = if (isDarkSurface) Color(0xFF4ADE80) else Color(0xFF15803D)
                    val leaderAccentColor = if (isDarkSurface) Color(0xFFFACC15) else Color(0xFFB45309)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // SCAN QR Button
                        Button(
                            onClick = {
                                viewModel.resetScanCompletion()
                                showScanDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("standings_scan_qr_button"),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = AppStrings.get("scan_qr_caps"),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // SCORES Button
                        FilledTonalButton(
                            onClick = { showScoresDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("standings_scores_button"),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = AppStrings.get("scores_caps"),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // EXPORT / SHARE Button
                        FilledTonalButton(
                            onClick = {
                                coroutineScope.launch {
                                    standingsSharePayloadJson = viewModel.buildStandingsShareJson()
                                    showExportShareDialog = true
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("standings_export_button"),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = AppStrings.get("export_caps"),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 3 Summary Metric Cards — single-line readable labels
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Max)
                            .testTag("standings_summary_metrics_row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Card 1: 1st Place Leader
                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = AppStrings.get("leader_caps"),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = leaderAccentColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = topLeader?.let { "@${it.username}" } ?: "---",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${topLeader?.points ?: 0} ${AppStrings.get("pts_caps")}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = prizeAccentColor,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        // Card 2: Matches Finished
                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = AppStrings.get("matches_caps"),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$finishedMatchesCount / $totalMatchesCount",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = if (finishedMatchesCount == totalMatchesCount) AppStrings.get("completed") else AppStrings.get("in_progress"),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Card 3: Total Predictors
                        Card(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = AppStrings.get("predictors_caps"),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.secondary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$totalPredictors",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Text(
                                    text = AppStrings.format("avg_pts", if (totalPredictors > 0) participantLeaderboard.sumOf { it.points } / totalPredictors else 0),
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Personal User Card
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(color = MaterialTheme.colorScheme.primary, shape = CircleShape, modifier = Modifier.size(34.dp)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Assessment, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                val bestEntry = userRankAndEntry
                                Text(
                                    text = if (myDeviceRankedEntries.size > 1 && bestEntry != null) {
                                        AppStrings.format("your_entries_summary", myDeviceRankedEntries.size, bestEntry.first, bestEntry.second.username)
                                    } else {
                                        "@${bestEntry?.second?.username ?: currentUsername.ifEmpty { "striker494" }}"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = AppStrings.format("total_points_val", bestEntry?.second?.points ?: 0),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = userRankAndEntry?.let { AppStrings.format("position_ranked", it.first) } ?: AppStrings.get("position_unranked"),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
            }

            // Admin Prize Share Labels (base 1st..5th %, no live tie-split division here)
            if (hasLivePrizeLabels) {
                item(key = "standings_admin_prize_shares") {
                    StandingsAdminPrizeSharesBanner(
                        activePrizePools = activePrizePools
                    )
                }
            }

            // Search Bar
            item(key = "standings_search_bar") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(AppStrings.get("search_predictor_placeholder")) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }

            // Item 3: Section Header: OFFICIAL LEADERBOARD (X ENTRIES)
            item(key = "standings_section_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = AppStrings.get("official_leaderboard_caps"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = AppStrings.format("entries_count", rankedLeaderboard.size),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }

            // Item 4: Compact Scoring Legend Bar
            item(key = "standings_legend_item") {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("standings_legend_bar")
                ) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        StandingsLegendDot(color = Color(0xFF15803D), label = AppStrings.get("badge_exact_pts"))
                        StandingsLegendDot(color = Color(0xFF7C3AED), label = AppStrings.get("badge_margin_pts"))
                        StandingsLegendDot(color = Color(0xFFD97706), label = AppStrings.get("badge_outcome_pts"))
                        StandingsLegendDot(color = Color(0xFFE11D48), label = AppStrings.get("badge_miss_pts"))
                    }
                }
            }

            if (rankedLeaderboard.isEmpty()) {
                item(key = "standings_empty_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) AppStrings.format("no_predictors_match", searchQuery) else AppStrings.get("no_leaderboard_entries"),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = rankedLeaderboard,
                    key = { index, (_, entry) -> "${entry.id}_${entry.deviceId}_${entry.username}_$index" },
                    contentType = { _, _ -> "standing_row" }
                ) { index, (rank, item) ->
                    val isYou = (localDeviceId.isNotBlank() && item.deviceId.equals(localDeviceId, ignoreCase = true)) ||
                        (currentUsername.isNotBlank() && item.username.equals(currentUsername, ignoreCase = true))
                    val isExpanded = expandedUserIndex == index
                    val rankDelta = rankDeltas[item.username.lowercase()] ?: 0
                    val rowSharePct = if (rank in 1..5 && (item.points > 0 || finishedMatchesCount > 0)) {
                        sharesByRank[rank] ?: 0.0
                    } else {
                        0.0
                    }
                    val rowShareLabel = if (rowSharePct > 0.0) {
                        PrizeCalculator.formatPercent(rowSharePct)
                    } else {
                        ""
                    }
                    val cardBorder = when (rank) {
                        1 -> BorderStroke(2.dp, Color(0xFFFFD700)) // Gold
                        2 -> BorderStroke(2.dp, Color(0xFFC0C0C0)) // Silver
                        3 -> BorderStroke(2.dp, Color(0xFFCD7F32)) // Bronze
                        else -> if (isYou) {
                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                        } else {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                        }
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("standings_row_${item.username}")
                            .clickable { expandedUserIndex = if (isExpanded) null else index },
                        shape = RoundedCornerShape(16.dp),
                        border = cardBorder,
                        colors = CardDefaults.cardColors(
                            containerColor = if (isYou) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = if (rank in 1..3) 4.dp else 2.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                                // Row 1: Rank badge + Rank Delta + Username (+ Points & % Prize on wide screens) + Expand Chevron
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val rankBadgeColor = when (rank) {
                                        1 -> Color(0xFFFFD700)
                                        2 -> Color(0xFFC0C0C0)
                                        3 -> Color(0xFFCD7F32)
                                        4 -> Color(0xFF10B981)
                                        5 -> Color(0xFF38BDF8)
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    }
                                    val rankTextColor = when (rank) {
                                        1, 2, 5 -> Color.Black
                                        3, 4 -> Color.White
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                    Surface(
                                        color = rankBadgeColor,
                                        shape = CircleShape,
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "$rank",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 13.sp,
                                                color = rankTextColor,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }

                                    if (rankDelta != 0) {
                                        val isUp = rankDelta > 0
                                        val deltaColor = if (isUp) rankUpColor else rankDownColor
                                        val deltaLabel = if (isUp) "▲$rankDelta" else "▼${-rankDelta}"
                                        Surface(
                                            color = deltaColor.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = deltaLabel,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = deltaColor,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                                    .testTag("standings_rank_delta_${item.username}")
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "@${item.username}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            color = if (isYou) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isYou) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary,
                                                shape = RoundedCornerShape(6.dp),
                                                modifier = Modifier.testTag("standings_you_badge_${item.username}")
                                            ) {
                                                Text(
                                                    text = AppStrings.get("you_suffix").trim('(', ')'),
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (isWideRow) {
                                        StandingsPointsAndShareRow(
                                            points = item.points,
                                            prizeShareLabel = rowShareLabel,
                                            username = item.username,
                                            prizeColor = rowPrizeColor
                                        )
                                    }

                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        contentDescription = if (isExpanded) "Collapse breakdown" else "Expand breakdown",
                                        tint = if (isYou) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                // Row 2: Points + Share (on compact screens) alongside Accuracy chips & Head-to-Head Compare button
                                if (!isWideRow) {
                                    FlowRow(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("standings_stats_row_${item.username}"),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(modifier = Modifier.align(Alignment.CenterVertically)) {
                                            StandingsPointsAndShareRow(
                                                points = item.points,
                                                prizeShareLabel = rowShareLabel,
                                                username = item.username,
                                                prizeColor = rowPrizeColor
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.align(Alignment.CenterVertically),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(color = Color(0xFF15803D), shape = RoundedCornerShape(6.dp)) {
                                                Text(
                                                    text = AppStrings.format("exact_chip", item.exactScores),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                                                )
                                            }
                                            Surface(color = Color(0xFF7C3AED), shape = RoundedCornerShape(6.dp)) {
                                                Text(
                                                    text = AppStrings.format("margin_chip", item.marginScores),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                                                )
                                            }
                                            Surface(color = Color(0xFFD97706), shape = RoundedCornerShape(6.dp)) {
                                                Text(
                                                    text = AppStrings.format("out_chip", item.outcomeScores),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)
                                                )
                                            }
                                            if (allRankedLeaderboard.size > 1) {
                                                IconButton(
                                                    onClick = { h2hTargetEntry = rank to item },
                                                    modifier = Modifier.testTag("standings_compare_button_${item.username}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                                                        contentDescription = "${AppStrings.get("compare")} @${item.username}",
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("standings_stats_row_${item.username}"),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Surface(color = Color(0xFF15803D), shape = RoundedCornerShape(6.dp)) {
                                                Text(
                                                    text = AppStrings.format("exact_chip", item.exactScores),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                )
                                            }
                                            Surface(color = Color(0xFF7C3AED), shape = RoundedCornerShape(6.dp)) {
                                                Text(
                                                    text = AppStrings.format("margin_chip", item.marginScores),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                )
                                            }
                                            Surface(color = Color(0xFFD97706), shape = RoundedCornerShape(6.dp)) {
                                                Text(
                                                    text = AppStrings.format("out_chip", item.outcomeScores),
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                )
                                            }
                                        }

                                        if (allRankedLeaderboard.size > 1) {
                                            TextButton(
                                                onClick = { h2hTargetEntry = rank to item },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("standings_compare_button_${item.username}"),
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                                                    contentDescription = "${AppStrings.get("compare")} @${item.username}",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(
                                                    text = AppStrings.get("compare"),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }

                                if (isExpanded) {
                                    val userPredEntity = predictionsByDeviceAndName["${item.deviceId.lowercase()}|${item.username.lowercase()}"]
                                        ?: predictionsByName[item.username.lowercase()]
                                    val breakdownRows = remember(userPredEntity?.predictionsJson, fixturesForStandings) {
                                        val rawPicks = PredictionJsonCache.parse(userPredEntity?.predictionsJson)
                                        val rows = ArrayList<StandingsBreakdownRowData>(rawPicks.size)
                                        for (i in rawPicks.indices) {
                                            val raw = rawPicks[i]
                                            val fixture = fixturesById[raw.fixtureId] ?: fixturesForStandings.getOrNull(i)
                                            val home = PredictionJsonCache.resolveHomeName(raw.home, fixture?.homeTeamName)
                                            val away = PredictionJsonCache.resolveAwayName(raw.away, fixture?.awayTeamName)
                                            val actualH = fixture?.homeScore
                                            val actualA = fixture?.awayScore
                                            val isMatchCanceled = fixture?.isCanceled == true
                                            val accuracyType = if (isMatchCanceled || (actualH != null && actualA != null)) {
                                                ScoringCalculator.getAccuracyType(
                                                    predHome = raw.homeScore,
                                                    predAway = raw.awayScore,
                                                    actualHome = actualH ?: 0,
                                                    actualAway = actualA ?: 0,
                                                    isCanceled = isMatchCanceled
                                                )
                                            } else {
                                                null
                                            }
                                            rows.add(
                                                StandingsBreakdownRowData(
                                                    home = home,
                                                    away = away,
                                                    homeScore = raw.homeScore,
                                                    awayScore = raw.awayScore,
                                                    actualHome = actualH,
                                                    actualAway = actualA,
                                                    isCanceled = isMatchCanceled,
                                                    accuracyType = accuracyType
                                                )
                                            )
                                        }
                                        rows
                                    }

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.match_breakdown_header),
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 11.sp,
                                            letterSpacing = 0.6.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        if (breakdownRows.isNotEmpty()) {
                                            breakdownRows.forEachIndexed { i, rowData ->
                                                StandingsMatchBreakdownBar(
                                                    rowData = rowData,
                                                    username = item.username,
                                                    index = i,
                                                    isDark = isDarkRowSurface
                                                )
                                            }
                                        } else {
                                            Text(AppStrings.get("no_breakdown"), fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            TopThreeCelebrationOverlay(
                celebration = topThreeCelebration,
                onDismiss = { viewModel.dismissTopThreeCelebration() },
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }

    // 1. Scan QR Dialog (4th Attached Picture)
    if (showScanDialog) {
        AlertDialog(
            onDismissRequest = {
                viewModel.resetScanCompletion()
                showScanDialog = false
            },
            modifier = Modifier.fillMaxWidth(0.95f),
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(AppStrings.get("scan_live_results"), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(AppStrings.get("scan_live_results_sub"), fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
                    }
                    TextButton(onClick = {
                        viewModel.resetScanCompletion()
                        showScanDialog = false
                    }) { Text("✕") }
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(235.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF090D16)),
                        contentAlignment = Alignment.Center
                    ) {
                        StandingsQrScanner(
                            onQrScanned = { raw ->
                                if (WifiQrInfo.isWifiQrPayload(raw)) {
                                    viewModel.resetScanCompletion()
                                    showScanDialog = false
                                    pendingWifiQrRaw = raw
                                    showWifiReceiveDialog = true
                                } else {
                                    viewModel.processScannedAdminResultsQr(raw)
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
                            text = scanProgressText
                                ?: AppStrings.get("scan_standings_prompt"),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("standings_scan_progress")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                galleryQrLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(AppStrings.get("gallery"), fontSize = 11.sp)
                        }
                        Button(
                            onClick = {
                                showScanDialog = false
                                showImportSourceDialog = true
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFC107), contentColor = Color.Black)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(AppStrings.get("open_file"), fontSize = 11.sp)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val clipText = runCatching {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                            }.getOrNull()
                            if (!clipText.isNullOrBlank()) {
                                viewModel.processScannedAdminResultsQr(clipText)
                                showScanDialog = false
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(AppStrings.get("paste_sync_payload"), fontSize = 11.sp)
                    }

                    Button(
                        onClick = { showWifiReceiveDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("standings_wifi_direct_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7), contentColor = Color.White)
                    ) {
                        Icon(Icons.Default.Wifi, contentDescription = AppStrings.get("receive_via_wifi"), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(AppStrings.get("receive_via_wifi"), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetScanCompletion()
                        showScanDialog = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(AppStrings.get("close"), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showWifiReceiveDialog) {
        WifiDirectReceiveDialog(
            title = AppStrings.get("receive_results_wifi_title"),
            subtitle = AppStrings.get("receive_results_wifi_sub"),
            serviceLabel = "Unbeaten-Standings",
            initialQrRaw = pendingWifiQrRaw,
            onDismiss = {
                pendingWifiQrRaw = null
                showWifiReceiveDialog = false
            },
            onDataReceived = { raw ->
                pendingWifiQrRaw = null
                viewModel.processScannedAdminResultsQr(raw)
                showWifiReceiveDialog = false
                showScanDialog = false
            }
        )
    }

    h2hTargetEntry?.let { target ->
        HeadToHeadComparisonDialog(
            targetRankedEntry = target,
            myDeviceRankedEntries = myDeviceRankedEntries,
            allRankedEntries = allRankedLeaderboard,
            participantPredictions = standingsSnapshot.predictions,
            fixtures = fixturesForStandings,
            onDismiss = { h2hTargetEntry = null }
        )
    }

    if (showExportShareDialog) {
        AlertDialog(
            onDismissRequest = { showExportShareDialog = false },
            title = { Text(AppStrings.format("export_share_standings_title", activeMatchweek), fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            coroutineScope.launch {
                                val pdfUri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    viewModel.exportStandingsPdfUri(context, allRankedLeaderboard)
                                }
                                if (pdfUri != null) {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/pdf"
                                        putExtra(Intent.EXTRA_STREAM, pdfUri)
                                        putExtra(Intent.EXTRA_SUBJECT, "Game_${activeMatchweek}_Standings.pdf")
                                        clipData = android.content.ClipData.newRawUri("Standings PDF", pdfUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share Standings PDF"))
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("standings_export_pdf_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFC107), contentColor = Color.Black)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(AppStrings.get("export_standings_pdf"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            coroutineScope.launch {
                                val fncUri = viewModel.exportStandingsFncFileUri(context)
                                if (fncUri != null) {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_STREAM, fncUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share Standings .fnc File"))
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("standings_export_fnc_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(AppStrings.get("share_standings_fnc"), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    HorizontalDivider()

                    WifiDirectSendPanel(
                        payloadJson = standingsSharePayloadJson,
                        transferLabel = "${AppStrings.format("game_num_short", activeMatchweek)} ${AppStrings.get("standings")}"
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportShareDialog = false }) {
                    Text(AppStrings.get("close"))
                }
            }
        )
    }

    // 2. Match Scores Dialog (SCORES button)
    if (showScoresDialog) {
        val fixturesList = fixturesForStandings
        val resultMap = remember(fixturesList) {
            mutableStateOf(
                fixturesList.associate { it.fixtureId to ((it.homeScore ?: 0) to (it.awayScore ?: 0)) }.toMutableMap()
            )
        }
        val statusMap = remember(fixturesList) {
            mutableStateOf(
                fixturesList.associate { it.fixtureId to (it.homeScore != null && !it.isCanceled) }.toMutableMap()
            )
        }
        val canceledMap = remember(fixturesList) {
            mutableStateOf(
                fixturesList.associate { it.fixtureId to it.isCanceled }.toMutableMap()
            )
        }

        val resolvedCount = statusMap.value.entries.count { it.value || canceledMap.value[it.key] == true }
        val progressFraction = if (fixturesList.isEmpty()) 0f else (resolvedCount.toFloat() / fixturesList.size).coerceIn(0f, 1f)
        val isDarkDialog = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        val fullTimeAccent = if (isDarkDialog) Color(0xFF34D399) else Color(0xFF059669)
        val canceledAccent = if (isDarkDialog) Color(0xFFFBBF24) else Color(0xFFD97706)

        Dialog(
            onDismissRequest = { showScoresDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.96f)
                    .widthIn(max = 600.dp)
                    .fillMaxHeight(0.90f)
                    .testTag("standings_scores_dialog"),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Header with live progress bar
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = AppStrings.get("enter_match_scores"),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            color = (if (resolvedCount == fixturesList.size && fixturesList.isNotEmpty()) fullTimeAccent else MaterialTheme.colorScheme.primary)
                                                .copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Text(
                                                text = AppStrings.format("scores_resolved_count", resolvedCount, fixturesList.size),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (resolvedCount == fixturesList.size && fixturesList.isNotEmpty()) fullTimeAccent else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { showScoresDialog = false }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = AppStrings.get("close"),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 10.dp)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = if (resolvedCount == fixturesList.size && fixturesList.isNotEmpty()) fullTimeAccent else MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    val newStatus = statusMap.value.toMutableMap()
                                    val newCanceled = canceledMap.value.toMutableMap()
                                    fixturesList.forEach {
                                        newStatus[it.fixtureId] = true
                                        newCanceled[it.fixtureId] = false
                                    }
                                    statusMap.value = newStatus
                                    canceledMap.value = newCanceled
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = fullTimeAccent.copy(alpha = 0.16f),
                                    contentColor = fullTimeAccent
                                )
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    AppStrings.get("mark_all_fulltime"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    val newStatus = statusMap.value.toMutableMap()
                                    val newCanceled = canceledMap.value.toMutableMap()
                                    fixturesList.forEach {
                                        newStatus[it.fixtureId] = false
                                        newCanceled[it.fixtureId] = false
                                    }
                                    statusMap.value = newStatus
                                    canceledMap.value = newCanceled
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    AppStrings.get("reset_all_pending"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = AppStrings.get("scores_explanation"),
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }

                        fixturesList.forEach { fixture ->
                            val fId = fixture.fixtureId
                            val isCanceled = canceledMap.value[fId] == true
                            val isFullTime = !isCanceled && statusMap.value[fId] == true
                            val (hScore, aScore) = resultMap.value[fId] ?: (0 to 0)
                            val cardBorderColor = when {
                                isCanceled -> canceledAccent.copy(alpha = 0.55f)
                                isFullTime -> fullTimeAccent.copy(alpha = 0.50f)
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                            }

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("scores_match_card_${fId}"),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, cardBorderColor),
                                tonalElevation = 2.dp
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    // Match metadata + tappable status chip
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${AppStrings.format("game_num_short", fixture.matchweek)} • ${fixture.league}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                                        )
                                        Surface(
                                            color = when {
                                                isCanceled -> canceledAccent
                                                isFullTime -> fullTimeAccent
                                                else -> MaterialTheme.colorScheme.surfaceVariant
                                            },
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(50))
                                                .clickable {
                                                    canceledMap.value = canceledMap.value.toMutableMap().apply { put(fId, false) }
                                                    statusMap.value = statusMap.value.toMutableMap().apply { put(fId, !isFullTime) }
                                                }
                                        ) {
                                            Text(
                                                text = when {
                                                    isCanceled -> AppStrings.get("canceled_status")
                                                    isFullTime -> AppStrings.get("fulltime_status")
                                                    else -> AppStrings.get("pending_status")
                                                },
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isFullTime || isCanceled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                            )
                                        }
                                    }

                                    // 3-column broadcast matchup hero: BOTH crests & full 2-line team names always 100% visible
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 4.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            TeamCrestBadge(
                                                teamName = fixture.homeTeamName,
                                                league = fixture.league,
                                                badgeSize = 46.dp,
                                                modifier = Modifier.testTag("scores_home_logo_${fId}")
                                            )
                                            Text(
                                                text = fixture.homeTeamName,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                lineHeight = 16.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("scores_home_name_${fId}")
                                            )
                                        }

                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp)
                                        ) {
                                            Surface(
                                                color = when {
                                                    isCanceled -> canceledAccent.copy(alpha = 0.16f)
                                                    isFullTime -> fullTimeAccent.copy(alpha = 0.16f)
                                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                border = BorderStroke(
                                                    1.dp,
                                                    when {
                                                        isCanceled -> canceledAccent.copy(alpha = 0.45f)
                                                        isFullTime -> fullTimeAccent.copy(alpha = 0.45f)
                                                        else -> MaterialTheme.colorScheme.outlineVariant
                                                    }
                                                )
                                            ) {
                                                Text(
                                                    text = when {
                                                        isCanceled -> "CANC"
                                                        isFullTime -> "$hScore - $aScore"
                                                        else -> AppStrings.get("vs_caps")
                                                    },
                                                    fontSize = if (isFullTime) 16.sp else 12.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = when {
                                                        isCanceled -> canceledAccent
                                                        isFullTime -> fullTimeAccent
                                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }

                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(start = 4.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            TeamCrestBadge(
                                                teamName = fixture.awayTeamName,
                                                league = fixture.league,
                                                badgeSize = 46.dp,
                                                modifier = Modifier.testTag("scores_away_logo_${fId}")
                                            )
                                            Text(
                                                text = fixture.awayTeamName,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                lineHeight = 16.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("scores_away_name_${fId}")
                                            )
                                        }
                                    }

                                    // Tactile Score Stepper Row
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        ScoreStepperSmall(
                                            value = hScore,
                                            enabled = !isCanceled,
                                            onValueChange = { newH ->
                                                resultMap.value = resultMap.value.toMutableMap().apply { put(fId, newH to aScore) }
                                                statusMap.value = statusMap.value.toMutableMap().apply { put(fId, true) }
                                            }
                                        )
                                        Text(
                                            text = ":",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 20.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 10.dp)
                                        )
                                        ScoreStepperSmall(
                                            value = aScore,
                                            enabled = !isCanceled,
                                            onValueChange = { newA ->
                                                resultMap.value = resultMap.value.toMutableMap().apply { put(fId, hScore to newA) }
                                                statusMap.value = statusMap.value.toMutableMap().apply { put(fId, true) }
                                            }
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            val nextCanceled = !isCanceled
                                            canceledMap.value = canceledMap.value.toMutableMap().apply { put(fId, nextCanceled) }
                                            if (nextCanceled) {
                                                statusMap.value = statusMap.value.toMutableMap().apply { put(fId, false) }
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("match_canceled_button_${fId}"),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = if (isCanceled) canceledAccent else Color.Transparent,
                                            contentColor = if (isCanceled) Color.White else canceledAccent
                                        ),
                                        border = BorderStroke(1.dp, canceledAccent.copy(alpha = 0.75f))
                                    ) {
                                        Text(
                                            text = if (isCanceled) AppStrings.get("match_canceled_checked") else AppStrings.get("match_canceled_btn"),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                showScoresDialog = false
                                viewModel.saveMatchScoresAndCalculateStandingsLocally(
                                    resultMap = resultMap.value,
                                    statusMap = statusMap.value,
                                    canceledMap = canceledMap.value
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .heightIn(min = 50.dp)
                                .testTag("standings_calculate_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                AppStrings.get("calculate_standings"),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class StandingsBreakdownRowData(
    val home: String,
    val away: String,
    val homeScore: Int,
    val awayScore: Int,
    val actualHome: Int?,
    val actualAway: Int?,
    val isCanceled: Boolean,
    val accuracyType: ScoringCalculator.AccuracyType?
)

@Composable
private fun StandingsMatchBreakdownBar(
    rowData: StandingsBreakdownRowData,
    username: String,
    index: Int,
    isDark: Boolean
) {
    val actualText = when {
        rowData.isCanceled -> AppStrings.get("match_breakdown_canceled_badge")
        rowData.actualHome != null && rowData.actualAway != null -> "${rowData.actualHome}-${rowData.actualAway}"
        else -> "---"
    }
    val pickText = if (rowData.homeScore == rowData.awayScore) {
        "${rowData.homeScore} - ${rowData.awayScore} ${AppStrings.get("match_breakdown_draw_suffix")}"
    } else {
        "${rowData.homeScore} - ${rowData.awayScore}"
    }

    val badgeLabel = when (rowData.accuracyType) {
        ScoringCalculator.AccuracyType.EXACT -> AppStrings.get("match_breakdown_exact_badge")
        ScoringCalculator.AccuracyType.MARGIN -> AppStrings.get("match_breakdown_margin_badge")
        ScoringCalculator.AccuracyType.OUTCOME -> if (rowData.homeScore == rowData.awayScore) {
            AppStrings.get("match_breakdown_draw_badge")
        } else {
            AppStrings.get("match_breakdown_winner_badge")
        }
        ScoringCalculator.AccuracyType.MISS -> AppStrings.get("match_breakdown_miss_badge")
        ScoringCalculator.AccuracyType.CANCELED -> AppStrings.get("match_breakdown_canceled_badge")
        null -> AppStrings.get("match_breakdown_pending_badge")
    }

    val badgeBorderColor: Color
    val badgeBgColor: Color
    val badgeTextColor: Color
    when (rowData.accuracyType) {
        ScoringCalculator.AccuracyType.EXACT -> {
            badgeBorderColor = if (isDark) Color(0xFF10B981) else Color(0xFF15803D)
            badgeBgColor = if (isDark) Color(0xFF065F46).copy(alpha = 0.55f) else Color(0xFFDCFCE7)
            badgeTextColor = if (isDark) Color(0xFF6EE7B7) else Color(0xFF166534)
        }
        ScoringCalculator.AccuracyType.MARGIN -> {
            badgeBorderColor = if (isDark) Color(0xFFA78BFA) else Color(0xFF7C3AED)
            badgeBgColor = if (isDark) Color(0xFF4C1D95).copy(alpha = 0.50f) else Color(0xFFEDE9FE)
            badgeTextColor = if (isDark) Color(0xFFDDD6FE) else Color(0xFF5B21B6)
        }
        ScoringCalculator.AccuracyType.OUTCOME -> {
            badgeBorderColor = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
            badgeBgColor = if (isDark) Color(0xFF78350F).copy(alpha = 0.55f) else Color(0xFFFEF3C7)
            badgeTextColor = if (isDark) Color(0xFFFDE68A) else Color(0xFF92400E)
        }
        ScoringCalculator.AccuracyType.MISS -> {
            badgeBorderColor = if (isDark) Color(0xFFEF4444) else Color(0xFFE11D48)
            badgeBgColor = if (isDark) Color(0xFF7F1D1D).copy(alpha = 0.55f) else Color(0xFFFFE4E6)
            badgeTextColor = if (isDark) Color(0xFFFCA5A5) else Color(0xFF9F1239)
        }
        ScoringCalculator.AccuracyType.CANCELED -> {
            badgeBorderColor = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
            badgeBgColor = if (isDark) Color(0xFF78350F).copy(alpha = 0.4f) else Color(0xFFFEF3C7)
            badgeTextColor = if (isDark) Color(0xFFFCD34D) else Color(0xFF92400E)
        }
        null -> {
            badgeBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
            badgeBgColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            badgeTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("standings_breakdown_row_${username}_$index")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "${rowData.home} vs ${rowData.away}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = AppStrings.format("match_breakdown_actual_pick", actualText, pickText),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                color = badgeBgColor,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.5.dp, badgeBorderColor),
                modifier = Modifier
                    .semantics { contentDescription = badgeLabel }
                    .testTag("standings_match_badge_${username}_$index")
            ) {
                Text(
                    text = badgeLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = badgeTextColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun StandingsLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun StandingsPointsAndShareRow(
    points: Int,
    prizeShareLabel: String,
    username: String,
    prizeColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        StandingsPointsPill(points = points)
        if (prizeShareLabel.isNotBlank()) {
            Surface(
                color = prizeColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, prizeColor.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("standings_prize_icon_$username")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = "Prize share: $prizeShareLabel",
                        tint = prizeColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = prizeShareLabel,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.sp,
                        color = prizeColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.testTag("standings_prize_$username")
                    )
                }
            }
        }
    }
}

@Composable
private fun StandingsPointsPill(
    points: Int
) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = "$points",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = AppStrings.get("pts_caps"),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun ScoreStepperSmall(
    value: Int,
    enabled: Boolean = true,
    onValueChange: (Int) -> Unit
) {
    Surface(
        color = if (enabled) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(
                onClick = { if (value > 0) onValueChange(value - 1) },
                enabled = enabled && value > 0
            ) {
                Text(
                    text = "−",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                    color = if (enabled && value > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                )
            }
            Text(
                text = value.toString(),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                textAlign = TextAlign.Center,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                modifier = Modifier.widthIn(min = 26.dp)
            )
            IconButton(
                onClick = { onValueChange(value + 1) },
                enabled = enabled
            ) {
                Text(
                    text = "+",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                    color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@Composable
fun StandingsQrScanner(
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
                                val rotation = imageProxy.imageInfo.rotationDegrees
                                if (mediaImage != null && isProcessingFrame.compareAndSet(false, true)) {
                                    val image = InputImage.fromMediaImage(mediaImage, rotation)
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
                }, ContextCompat.getMainExecutor(ctx))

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

fun calculate1224Ranks(list: List<LeaderboardEntity>): List<Pair<Int, LeaderboardEntity>> {
    val result = mutableListOf<Pair<Int, LeaderboardEntity>>()
    var currentRank = 1
    list.forEachIndexed { index, item ->
        if (index > 0) {
            val prev = list[index - 1]
            if (item.points == prev.points) {
                result.add(result.last().first to item)
            } else {
                currentRank = index + 1
                result.add(currentRank to item)
            }
        } else {
            result.add(1 to item)
        }
    }
    return result
}

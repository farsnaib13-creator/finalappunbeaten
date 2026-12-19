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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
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
import com.example.footballpredict.data.api.PremierLeagueApiRepository
import com.example.footballpredict.data.db.LeaderboardEntity
import com.example.footballpredict.data.scoring.PrizeCalculator
import com.example.footballpredict.data.scoring.ScoringCalculator
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.ui.transfer.WifiDirectReceiveDialog
import com.example.footballpredict.ui.transfer.WifiDirectSendPanel
import com.example.footballpredict.util.WifiQrInfo
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.launch
import org.json.JSONArray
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun StandingsScreen(
    viewModel: StandingsViewModel
) {
    val context = LocalContext.current
    val activeMatchweek by viewModel.activeMatchweek.collectAsState()
    val activePrizePools by viewModel.activePrizePools.collectAsState()
    val participantLeaderboard by viewModel.participantLeaderboard.collectAsState()
    val participantPredictions by viewModel.participantPredictions.collectAsState()
    val fixturesForStandings by viewModel.fixturesForStandings.collectAsState()
    val currentUsername by viewModel.currentUsername.collectAsState()
    val scanMessage by viewModel.scanMessage.collectAsState()
    val scanComplete by viewModel.scanComplete.collectAsState()
    val scanProgressText by viewModel.scanProgressText.collectAsState()
    val rankDeltas by viewModel.rankDeltas.collectAsState()
    val localDeviceId = remember { viewModel.localDeviceId }
    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val myRowBringIntoViewRequester = remember { BringIntoViewRequester() }

    var searchQuery by remember { mutableStateOf("") }
    var expandedUserIndex by remember { mutableStateOf<Int?>(null) }
    var showScanDialog by remember { mutableStateOf(false) }

    LaunchedEffect(scanComplete, showScanDialog) {
        if (scanComplete && showScanDialog) {
            showScanDialog = false
            viewModel.resetScanCompletion()
        }
    }
    var showScoresDialog by remember { mutableStateOf(false) }
    var showWifiReceiveDialog by remember { mutableStateOf(false) }
    var pendingWifiQrRaw by remember { mutableStateOf<String?>(null) }
    var showExportShareDialog by remember { mutableStateOf(false) }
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
            snackbarHostState.showSnackbar(it)
            viewModel.clearScanMessage()
        }
    }

    val allRankedLeaderboard = remember(participantLeaderboard) {
        PrizeCalculator.sortAndRankLeaderboard(participantLeaderboard)
    }

    val sharesByRank = remember(allRankedLeaderboard, activePrizePools) {
        PrizeCalculator.computePrizeShares(allRankedLeaderboard, activePrizePools)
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
    val showFindMeFab = rankedLeaderboard.size >= 20 && myVisibleRowIndex >= 0

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            AnimatedVisibility(
                visible = showFindMeFab,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut()
            ) {
                ExtendedFloatingActionButton(
                    onClick = {
                        expandedUserIndex = myVisibleRowIndex
                        coroutineScope.launch {
                            myRowBringIntoViewRequester.bringIntoView()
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
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(scrollState)
                .testTag("standings_scroll_container"),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Official Leaderboard Card with 3 Action Buttons (SCAN QR, SCORES, EXPORT)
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

            // Search Bar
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

            // Section Header: OFFICIAL LEADERBOARD (X ENTRIES)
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

            // Compact 1-Line Scoring Legend Bar
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("standings_legend_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(Color(0xFF15803D), CircleShape)
                        )
                        Text(
                            text = AppStrings.get("badge_exact_pts"),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Text(
                        text = " • ",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(Color(0xFF7C3AED), CircleShape)
                        )
                        Text(
                            text = AppStrings.get("badge_margin_pts"),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Text(
                        text = " • ",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(Color(0xFF0284C7), CircleShape)
                        )
                        Text(
                            text = AppStrings.get("badge_outcome_pts"),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            if (rankedLeaderboard.isEmpty()) {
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
            } else {
                val isDarkRowSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                val rowPrizeColor = if (isDarkRowSurface) Color(0xFF4ADE80) else Color(0xFF15803D)
                val rankUpColor = if (isDarkRowSurface) Color(0xFF4ADE80) else Color(0xFF15803D)
                val rankDownColor = if (isDarkRowSurface) Color(0xFFF87171) else Color(0xFFDC2626)

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rankedLeaderboard.forEachIndexed { index, (rank, item) ->
                        val isYou = (localDeviceId.isNotBlank() && item.deviceId.equals(localDeviceId, ignoreCase = true)) ||
                            (currentUsername.isNotBlank() && item.username.equals(currentUsername, ignoreCase = true))
                        val isExpanded = expandedUserIndex == index
                        val rankDelta = rankDeltas[item.username.lowercase()] ?: 0

                        val computedShare = if (activePrizePools.hasAnyPositivePrize()) {
                            sharesByRank[rank] ?: 0.0
                        } else {
                            0.0
                        }
                        val prizeBadgeText = when {
                            computedShare > 0.0 -> "${PrizeCalculator.formatAmount(computedShare)} Nfk"
                            !activePrizePools.hasAnyPositivePrize() && item.prizeText.isNotBlank() -> item.prizeText.removePrefix("🏆").trim()
                            !activePrizePools.hasAnyPositivePrize() && item.prizeAmount > 0 -> "${item.prizeAmount} Nfk"
                            else -> null
                        }

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (index == myVisibleRowIndex) {
                                        Modifier.bringIntoViewRequester(myRowBringIntoViewRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                                .testTag("standings_row_${item.username}")
                                .clickable { expandedUserIndex = if (isExpanded) null else index },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isYou) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Row 1: Rank badge + Username + Points + Prize Share (right of points) + Expand Chevron
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val rankBadgeColor = when (rank) {
                                        1 -> Color(0xFFFFD700)
                                        2 -> Color(0xFFC0D0D0)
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

                                    Surface(
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = "${item.points}",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 15.sp,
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

                                    if (prizeBadgeText != null) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(
                                                onClick = {
                                                    expandedUserIndex = index
                                                    coroutineScope.launch {
                                                        snackbarHostState.showSnackbar(
                                                            "@${item.username} • #$rank • $prizeBadgeText"
                                                        )
                                                    }
                                                },
                                                modifier = Modifier.testTag("standings_prize_icon_${item.username}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.EmojiEvents,
                                                    contentDescription = "Prize share: $prizeBadgeText",
                                                    tint = rowPrizeColor,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Surface(
                                                color = rowPrizeColor.copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(8.dp),
                                                border = BorderStroke(1.dp, rowPrizeColor.copy(alpha = 0.45f))
                                            ) {
                                                Text(
                                                    text = prizeBadgeText,
                                                    modifier = Modifier
                                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                                        .testTag("standings_prize_${item.username}"),
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    color = rowPrizeColor
                                                )
                                            }
                                        }
                                    }

                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        contentDescription = if (isExpanded) "Collapse breakdown" else "Expand breakdown",
                                        tint = if (isYou) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                // Row 2: Full-width single-line accuracy chips + Head-to-Head Compare button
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
                                        Surface(color = Color(0xFF0284C7), shape = RoundedCornerShape(6.dp)) {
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

                                AnimatedVisibility(visible = isExpanded) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = AppStrings.get("match_pred_breakdown"),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        val userPredEntity = participantPredictions.firstOrNull {
                                            it.deviceId == item.deviceId && it.username.equals(item.username, ignoreCase = true)
                                        } ?: participantPredictions.firstOrNull {
                                            it.username.equals(item.username, ignoreCase = true)
                                        }
                                        if (userPredEntity != null) {
                                            val arr = JSONArray(userPredEntity.predictionsJson)
                                            for (i in 0 until arr.length()) {
                                                val obj = arr.getJSONObject(i)
                                                val fixtureId = obj.optInt("fixtureId", obj.optInt("id", -1))
                                                val fixture = fixturesForStandings.firstOrNull { it.fixtureId == fixtureId }
                                                    ?: fixturesForStandings.getOrNull(i)
                                                val rawHome = obj.optString("home", obj.optString("h", "")).trim()
                                                val rawAway = obj.optString("away", obj.optString("a", "")).trim()
                                                val home = if (rawHome.isBlank() || rawHome.equals("Home", ignoreCase = true)) {
                                                    fixture?.homeTeamName?.takeIf { it.isNotBlank() } ?: "Home"
                                                } else rawHome
                                                val away = if (rawAway.isBlank() || rawAway.equals("Away", ignoreCase = true)) {
                                                    fixture?.awayTeamName?.takeIf { it.isNotBlank() } ?: "Away"
                                                } else rawAway
                                                val hScore = obj.optInt("homeScore", obj.optInt("hs", 0))
                                                val aScore = obj.optInt("awayScore", obj.optInt("as", 0))

                                                val actualH = fixture?.homeScore
                                                val actualA = fixture?.awayScore
                                                val isMatchCanceled = fixture?.isCanceled == true

                                                val accuracyType = if (isMatchCanceled || (actualH != null && actualA != null)) {
                                                    ScoringCalculator.getAccuracyType(
                                                        predHome = hScore,
                                                        predAway = aScore,
                                                        actualHome = actualH ?: 0,
                                                        actualAway = actualA ?: 0,
                                                        isCanceled = isMatchCanceled
                                                    )
                                                } else {
                                                    null
                                                }

                                                val badgeColor = when (accuracyType) {
                                                    ScoringCalculator.AccuracyType.EXACT -> Color(0xFF15803D) // Green
                                                    ScoringCalculator.AccuracyType.MARGIN -> Color(0xFF7C3AED) // Purple
                                                    ScoringCalculator.AccuracyType.OUTCOME -> Color(0xFF0284C7) // Sky Blue
                                                    ScoringCalculator.AccuracyType.MISS -> Color(0xFFE11D48) // Rose Red
                                                    ScoringCalculator.AccuracyType.CANCELED -> Color(0xFFD97706) // Amber
                                                    null -> MaterialTheme.colorScheme.surface
                                                }

                                                val textColor = when (accuracyType) {
                                                    null -> MaterialTheme.colorScheme.onSurface
                                                    else -> Color.White
                                                }

                                                val badgePillBg = if (accuracyType == null) {
                                                    MaterialTheme.colorScheme.surfaceVariant
                                                } else {
                                                    Color.Black.copy(alpha = 0.22f)
                                                }

                                                val compactLabel = when (accuracyType) {
                                                    ScoringCalculator.AccuracyType.EXACT -> AppStrings.get("badge_exact_pts")
                                                    ScoringCalculator.AccuracyType.MARGIN -> AppStrings.get("badge_margin_pts")
                                                    ScoringCalculator.AccuracyType.OUTCOME -> AppStrings.get("badge_outcome_pts")
                                                    ScoringCalculator.AccuracyType.MISS -> AppStrings.get("badge_miss_pts")
                                                    ScoringCalculator.AccuracyType.CANCELED -> AppStrings.get("badge_canceled_pts")
                                                    null -> AppStrings.get("badge_pending")
                                                }

                                                Surface(
                                                    color = badgeColor,
                                                    shape = RoundedCornerShape(8.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("standings_breakdown_row_${item.username}_$i")
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = home,
                                                            modifier = Modifier.weight(1f),
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = textColor,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.End
                                                        )
                                                        Surface(
                                                            color = badgePillBg,
                                                            shape = RoundedCornerShape(6.dp)
                                                        ) {
                                                            Text(
                                                                text = "$hScore-$aScore",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.ExtraBold,
                                                                color = textColor,
                                                                maxLines = 1,
                                                                softWrap = false,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                        Text(
                                                            text = away,
                                                            modifier = Modifier.weight(1f),
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = textColor,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            textAlign = TextAlign.Start
                                                        )
                                                        Surface(
                                                            color = badgePillBg,
                                                            shape = RoundedCornerShape(6.dp)
                                                        ) {
                                                            Text(
                                                                text = compactLabel,
                                                                fontSize = 9.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = textColor,
                                                                maxLines = 1,
                                                                softWrap = false,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            )
                                                        }
                                                    }
                                                }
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

            if (showFindMeFab) {
                Spacer(modifier = Modifier.height(72.dp))
            }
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
                                filePickerLauncher.launch(arrayOf("application/json", "*/*"))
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
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clipText = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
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
            participantPredictions = participantPredictions,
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
                            val pdfUri = viewModel.exportStandingsPdfUri(context, rankedLeaderboard)
                            if (pdfUri != null) {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/pdf"
                                    putExtra(Intent.EXTRA_STREAM, pdfUri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share Standings PDF"))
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

        Dialog(
            onDismissRequest = { showScoresDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.96f)
                    .fillMaxHeight(0.88f)
                    .testTag("standings_scores_dialog"),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(AppStrings.get("enter_match_scores"), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(
                                AppStrings.format("scores_resolved_count", resolvedCount, fixturesList.size),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        IconButton(
                            onClick = { showScoresDialog = false },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Text("✕", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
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
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(4.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(AppStrings.get("mark_all_fulltime"), fontSize = 11.sp)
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
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(4.dp)
                            ) {
                                Text(AppStrings.get("reset_all_pending"), fontSize = 11.sp)
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = AppStrings.get("scores_explanation"),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }

                        fixturesList.forEach { fixture ->
                            val fId = fixture.fixtureId
                            val isCanceled = canceledMap.value[fId] == true
                            val isFullTime = !isCanceled && statusMap.value[fId] == true
                            val (hScore, aScore) = resultMap.value[fId] ?: (0 to 0)

                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${AppStrings.format("game_num_short", fixture.matchweek)} • ${fixture.homeTeamShort} vs ${fixture.awayTeamShort}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.outline
                                        )
                                        Surface(
                                            color = when {
                                                isCanceled -> Color(0xFFF59E0B)
                                                isFullTime -> Color(0xFF00C853)
                                                else -> MaterialTheme.colorScheme.surfaceVariant
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.clickable {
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
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            TeamLogo(teamName = fixture.homeTeamName, league = fixture.league, modifier = Modifier.size(28.dp))
                                            Text(fixture.homeTeamName, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(AppStrings.get("vs_caps"), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 4.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(fixture.awayTeamName, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
                                            TeamLogo(teamName = fixture.awayTeamName, league = fixture.league, modifier = Modifier.size(28.dp))
                                        }
                                    }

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
                                        Text(" : ", fontWeight = FontWeight.Bold, fontSize = 18.sp)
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
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = if (isCanceled) Color(0xFFF59E0B) else Color.Transparent,
                                            contentColor = if (isCanceled) Color.White else Color(0xFFF59E0B)
                                        ),
                                        border = BorderStroke(1.dp, Color(0xFFF59E0B))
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
                            .heightIn(min = 48.dp)
                            .testTag("standings_calculate_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(AppStrings.get("calculate_standings"), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun ScoreStepperSmall(
    value: Int,
    enabled: Boolean = true,
    onValueChange: (Int) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(onClick = { if (value > 0) onValueChange(value - 1) }, enabled = enabled, modifier = Modifier.size(32.dp)) {
            Text("-", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Text(text = value.toString(), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        IconButton(onClick = { onValueChange(value + 1) }, enabled = enabled, modifier = Modifier.size(32.dp)) {
            Text("+", fontWeight = FontWeight.Bold, fontSize = 16.sp)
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
            if (item.points == prev.points && item.exactScores == prev.exactScores && item.marginScores == prev.marginScores && item.outcomeScores == prev.outcomeScores) {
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

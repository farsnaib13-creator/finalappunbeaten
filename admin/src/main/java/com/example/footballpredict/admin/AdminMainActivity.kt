package com.example.footballpredict.admin

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import com.example.footballpredict.admin.util.showAutoDismissSnackbar
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.zIndex
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.example.footballpredict.admin.activation.AdminActivationManager
import com.example.footballpredict.admin.activation.AdminActivationScreen
import com.example.footballpredict.admin.api.PremierLeagueApiRepository
import com.example.footballpredict.admin.db.AdminFixtureEntity
import com.example.footballpredict.admin.db.AdminMatchResultEntity
import com.example.footballpredict.admin.db.AdminPredictionEntity
import com.example.footballpredict.admin.scoring.AdminPredictionJsonCache
import com.example.footballpredict.admin.scoring.PrizeCalculator
import com.example.footballpredict.admin.scoring.PrizePools
import com.example.footballpredict.admin.scoring.ScoringCalculator
import com.example.footballpredict.admin.util.AdminBackupRestoreWindow
import com.example.footballpredict.admin.util.PdfGenerator
import com.example.footballpredict.admin.util.UsernameUtils
import com.example.footballpredict.admin.util.WifiDirectTransferHelper
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

val AdminLightColorScheme = lightColorScheme(
    primary = Color(0xFF0369A1),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = Color(0xFF475569),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE2E8F0),
    onSecondaryContainer = Color(0xFF1E293B),
    background = Color(0xFFF4F6FA),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEEF2F7),
    onSurface = Color(0xFF0F172A),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFFD8E0EC)
)

val AdminDarkColorScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF062030),
    primaryContainer = Color(0xFF16324A),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF283548),
    onSecondaryContainer = Color(0xFFE2E8F0),
    background = Color(0xFF0B1120),
    surface = Color(0xFF131C2E),
    surfaceVariant = Color(0xFF1E293B),
    onSurface = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFF2B394F)
)

class AdminMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val activationManager = AdminActivationManager(applicationContext)
        setContent {
            var isDarkTheme by rememberSaveable { mutableStateOf(true) }
            val isActivated by activationManager.isActivated.collectAsState()

            MaterialTheme(
                colorScheme = if (isDarkTheme) AdminDarkColorScheme else AdminLightColorScheme
            ) {
                if (!isActivated) {
                    AdminActivationScreen(
                        activationManager = activationManager,
                        onActivated = { activationManager.refreshActivationState() }
                    )
                } else {
                    AdminAppContent(
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = { isDarkTheme = !isDarkTheme }
                    )
                }
            }
        }
    }
}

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
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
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
fun AdminAppContent(
    viewModel: AdminViewModel = viewModel(),
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit
) {
    val context = LocalContext.current
    val selectedMatchweek by viewModel.selectedMatchweek.collectAsState()
    val allPredictions by viewModel.allPredictions.collectAsState()
    val currentMatchResults by viewModel.currentMatchResults.collectAsState()
    val currentFixtures by viewModel.currentFixtures.collectAsState()
    val preParsedPredictionDisplayById by viewModel.preParsedPredictionDisplayById.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val duplicateWarningMessage by viewModel.duplicateWarningMessage.collectAsState()
    val resultsQrBitmap by viewModel.resultsQrBitmap.collectAsState()
    val isMatchweekLocked by viewModel.isMatchweekLocked.collectAsState()
    val lockedAtTimestamp by viewModel.lockedAtTimestamp.collectAsState()
    val isAllPicksShared by viewModel.isAllPicksShared.collectAsState()
    val hasFallbackPasscode by viewModel.hasFallbackPasscode.collectAsState()
    val scanComplete by viewModel.scanComplete.collectAsState()
    val scanProgressText by viewModel.scanProgressText.collectAsState()
    val entryFee by viewModel.entryFee.collectAsState()

    val latestReceivingLocked by rememberUpdatedState(isMatchweekLocked)
    var selectedTab by rememberSaveable { mutableStateOf(0) } // 0: Fixtures, 1: Results, 2: Standings, 3: Predict, 4: Preds
    var showAdminScanner by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(scanComplete, showAdminScanner) {
        if (scanComplete && showAdminScanner) {
            showAdminScanner = false
            viewModel.resetScanCompletion()
        }
    }
    var showSmsImportDialog by rememberSaveable { mutableStateOf(false) }
    var showAdminWifiReceiveQrDialog by rememberSaveable { mutableStateOf(false) }
    var pendingAdminWifiQrRaw by rememberSaveable { mutableStateOf<String?>(null) }
    var wifiStatusText by remember { mutableStateOf("Listening on port ${WifiDirectTransferHelper.DEFAULT_PORT}") }
    var localIp by remember { mutableStateOf(WifiDirectTransferHelper.getLocalIpAddress()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(2500L)
            val refreshed = WifiDirectTransferHelper.getLocalIpAddress()
            if (refreshed != localIp) {
                localIp = refreshed
            }
        }
    }

    // Lock confirmation & device credential / passcode verification state
    var showLockConfirmDialog by remember { mutableStateOf(false) }
    var showFallbackPasswordDialog by remember { mutableStateOf(false) }
    var pendingAfterLockAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // Share All Predictions & Backup Window state
    val coroutineScope = rememberCoroutineScope()
    var isGeneratingAllPicksQr by remember { mutableStateOf(false) }
    var animatedAllPicksQrBitmaps by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var wifiAllPicksPayload by remember { mutableStateOf<String?>(null) }
    var pendingAllPicksShareAction by remember { mutableStateOf<String?>(null) }
    var showBackupRestoreWindow by remember { mutableStateOf(false) }
    var showSendAppUpdateDialog by remember { mutableStateOf(false) }
    var predictionPendingDelete by remember { mutableStateOf<AdminPredictionEntity?>(null) }
    var pendingAllPicksFncExport by remember { mutableStateOf<com.example.footballpredict.admin.util.PendingAdminFncExport?>(null) }

    fun executeAllPicksShare(action: String) {
        when (action) {
            "QR" -> {
                coroutineScope.launch {
                    isGeneratingAllPicksQr = true
                    try {
                        val bitmaps = viewModel.generateAllPredictionsAnimatedQrBitmaps()
                        if (bitmaps.isNotEmpty()) {
                            animatedAllPicksQrBitmaps = bitmaps
                        }
                    } finally {
                        isGeneratingAllPicksQr = false
                    }
                }
            }
            "FILE" -> {
                coroutineScope.launch {
                    val payloadStr = viewModel.generateAllPredictionsExportPayloadJson()
                    if (payloadStr != null) {
                        val mw = selectedMatchweek
                        pendingAllPicksFncExport = com.example.footballpredict.admin.util.PendingAdminFncExport(
                            kind = com.example.footballpredict.admin.util.UsbTransferHelper.ExportKind.ALL_PICKS,
                            matchweek = mw,
                            suggestedFileName = "FootballPredict_Game${mw}_All_Predictions.fnc",
                            payloadJson = org.json.JSONObject(payloadStr),
                            onShareViaChooser = {
                                coroutineScope.launch {
                                    val uri = viewModel.generateAllPredictionsExportFile(context)
                                    uri?.let {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "*/*"
                                            putExtra(Intent.EXTRA_STREAM, it)
                                            putExtra(Intent.EXTRA_SUBJECT, "FootballPredict_Game${mw}_All_Predictions.fnc")
                                            clipData = android.content.ClipData.newRawUri("All Picks FNC", it)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(intent, "Share All Predictions (.fnc)"))
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
            "WIFI" -> {
                coroutineScope.launch {
                    val payload = viewModel.generateAllPredictionsExportPayloadJson()
                    if (payload != null) {
                        wifiAllPicksPayload = payload
                    }
                }
            }
        }
    }

    fun requestAllPicksShare(action: String) {
        if (!viewModel.hasSavedPrizes()) {
            pendingAllPicksShareAction = action
        } else {
            executeAllPicksShare(action)
        }
    }

    val deviceCredentialLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.lockMatchweekPermanently()
            val after = pendingAfterLockAction
            pendingAfterLockAction = null
            after?.invoke()
        } else {
            pendingAfterLockAction = null
        }
    }

    fun startLockFlow(onLockedSuccess: (() -> Unit)? = null) {
        pendingAfterLockAction = onLockedSuccess
        showLockConfirmDialog = true
    }

    LaunchedEffect(Unit) {
        val unregisterNsd = WifiDirectTransferHelper.registerNsdService(context, "Unbeaten-Admin")
        try {
            WifiDirectTransferHelper.startServer(
                port = WifiDirectTransferHelper.DEFAULT_PORT,
                isAccepting = { !latestReceivingLocked },
                onServerStarted = { actualPort ->
                    val curIp = WifiDirectTransferHelper.getLocalIpAddress()
                    localIp = curIp
                    wifiStatusText = "Wi-Fi Direct Receiver Ready ($curIp:$actualPort)"
                },
                onDataReceived = { rawPayload ->
                    wifiStatusText = "Received participant picks via Wi-Fi Direct!"
                    viewModel.processScannedQrCode(rawPayload, isLocked = latestReceivingLocked)
                }
            )
        } finally {
            unregisterNsd()
        }
    }

    val adminFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            if (!isMatchweekLocked) {
                viewModel.importPredictionsFromJsonUri(context, it)
            }
        }
    }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    BackHandler(enabled = drawerState.isOpen) {
        coroutineScope.launch { drawerState.close() }
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            val result = snackbarHostState.showAutoDismissSnackbar(
                message = msg,
                actionLabel = if (msg.contains("predictions", ignoreCase = true) || msg.contains("saved", ignoreCase = true)) "View" else null
            )
            if (result == SnackbarResult.ActionPerformed) {
                selectedTab = 4 // Jump to Preds tab
            }
            viewModel.clearStatusMessage()
        }
    }

    com.example.footballpredict.admin.util.AdminExportDestinationDialog(
        pendingExport = pendingAllPicksFncExport,
        onDismiss = { pendingAllPicksFncExport = null },
        onResultMessage = { msg ->
            coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
        }
    )

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(300.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Unbeaten Admin",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Game #$selectedMatchweek • Management",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    )

                    val drawerItemColors = NavigationDrawerItemDefaults.colors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurface
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.SportsSoccer, contentDescription = null) },
                        label = { Text("Fixtures Publisher") },
                        selected = selectedTab == 0,
                        colors = drawerItemColors,
                        onClick = {
                            selectedTab = 0
                            coroutineScope.launch { drawerState.close() }
                        }
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.EmojiEvents, contentDescription = null) },
                        label = { Text("Results & Points") },
                        selected = selectedTab == 1,
                        colors = drawerItemColors,
                        onClick = {
                            selectedTab = 1
                            coroutineScope.launch { drawerState.close() }
                        }
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.BarChart, contentDescription = null) },
                        label = { Text("Standings") },
                        selected = selectedTab == 2,
                        colors = drawerItemColors,
                        onClick = {
                            selectedTab = 2
                            coroutineScope.launch { drawerState.close() }
                        }
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        label = { Text("Place Admin Prediction") },
                        selected = selectedTab == 3,
                        colors = drawerItemColors,
                        onClick = {
                            selectedTab = 3
                            coroutineScope.launch { drawerState.close() }
                        }
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Star, contentDescription = null) },
                        label = { Text("Received Predictions (${allPredictions.size})") },
                        selected = selectedTab == 4,
                        colors = drawerItemColors,
                        onClick = {
                            selectedTab = 4
                            coroutineScope.launch { drawerState.close() }
                        }
                    )

                    val drawerPaidCount = remember(allPredictions) { allPredictions.count { it.isPaid } }
                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.Payments, contentDescription = null) },
                        label = { Text("Payment Tracker ($drawerPaidCount/${allPredictions.size})") },
                        selected = selectedTab == 5,
                        colors = drawerItemColors,
                        modifier = Modifier.testTag("admin_drawer_payments_tab"),
                        onClick = {
                            selectedTab = 5
                            coroutineScope.launch { drawerState.close() }
                        }
                    )

                    NavigationDrawerItem(
                        icon = { Icon(Icons.Default.SystemUpdate, contentDescription = null) },
                        label = { Text("Send User App Update") },
                        selected = false,
                        colors = drawerItemColors,
                        modifier = Modifier.testTag("admin_drawer_send_update"),
                        onClick = {
                            coroutineScope.launch { drawerState.close() }
                            showSendAppUpdateDialog = true
                        }
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.fn_dev_logo),
                            contentDescription = "FN_coding Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                        )
                        Text(
                            text = "FN_coding",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    TopAppBar(
                        title = {
                            Text(
                                text = "Unbeaten Admin Console",
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = { coroutineScope.launch { drawerState.open() } },
                                modifier = Modifier.testTag("admin_menu_drawer_button")
                            ) {
                                Icon(
                                    Icons.Default.Menu,
                                    contentDescription = "Menu Drawer",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = onToggleTheme) {
                                Icon(
                                    imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                    contentDescription = "Toggle Theme",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    )
                }
            },
            bottomBar = {
                Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                    HorizontalDivider(
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        val navColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        )

                        NavigationBarItem(
                            icon = { Icon(Icons.Default.SportsSoccer, contentDescription = null, modifier = Modifier.size(20.dp)) },
                            label = {
                                Text(
                                    "Fixtures",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 10.sp
                                )
                            },
                            selected = selectedTab == 0,
                            colors = navColors,
                            onClick = { selectedTab = 0 }
                        )
                        NavigationBarItem(
                            icon = { Icon(Icons.Default.EmojiEvents, contentDescription = null, modifier = Modifier.size(20.dp)) },
                            label = {
                                Text(
                                    "Results",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 10.sp
                                )
                            },
                            selected = selectedTab == 1,
                            colors = navColors,
                            onClick = { selectedTab = 1 }
                        )
                        NavigationBarItem(
                            icon = { Icon(Icons.Default.BarChart, contentDescription = null, modifier = Modifier.size(20.dp)) },
                            label = {
                                Text(
                                    "Standings",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 10.sp
                                )
                            },
                            selected = selectedTab == 2,
                            colors = navColors,
                            onClick = { selectedTab = 2 }
                        )
                        NavigationBarItem(
                            icon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(20.dp)) },
                            label = {
                                Text(
                                    "Predict",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 10.sp
                                )
                            },
                            selected = selectedTab == 3,
                            colors = navColors,
                            onClick = { selectedTab = 3 }
                        )
                        NavigationBarItem(
                            icon = { Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(20.dp)) },
                            label = {
                                Text(
                                    "Preds (${allPredictions.size})",
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 10.sp
                                )
                            },
                            selected = selectedTab == 4,
                            colors = navColors,
                            onClick = { selectedTab = 4 }
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isMatchweekLocked) {
                    val formattedTime = remember(lockedAtTimestamp) {
                        val ts = lockedAtTimestamp ?: System.currentTimeMillis()
                        SimpleDateFormat("MMM dd, yyyy • HH:mm:ss", Locale.getDefault()).format(Date(ts))
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_top_lock_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = "Locked",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Column {
                                    Text(
                                        text = "🔒 Game #$selectedMatchweek PERMANENTLY LOCKED",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = "Locked at: $formattedTime",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                                    )
                                }
                            }
                            if (isAllPicksShared) {
                                Surface(
                                    color = MaterialTheme.colorScheme.error,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "SHARED",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onError,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                when (selectedTab) {
                    0 -> {
                        AdminFixturePublisherTab(
                            viewModel = viewModel,
                            selectedMatchweek = selectedMatchweek,
                            allPredictions = allPredictions,
                            matchResults = currentMatchResults
                        )
                    }
                    1 -> {
                        AdminMatchResultsTab(
                            viewModel = viewModel,
                            selectedMatchweek = selectedMatchweek,
                            currentMatchResults = currentMatchResults,
                            onDoneCalculated = { selectedTab = 2 }
                        )
                    }
                    2 -> {
                        AdminStandingsTab(
                            viewModel = viewModel,
                            selectedMatchweek = selectedMatchweek,
                            allPredictions = allPredictions,
                            currentMatchResults = currentMatchResults,
                            fixtures = currentFixtures
                        )
                    }
                    3 -> {
                        AdminSelfPredictTab(
                            viewModel = viewModel,
                            selectedMatchweek = selectedMatchweek,
                            isMatchweekLocked = isMatchweekLocked,
                            lockedAtTimestamp = lockedAtTimestamp
                        )
                    }
                    4 -> {
                        val duplicateCount = remember(allPredictions) {
                            allPredictions.count { it.isDuplicateUsername }
                        }
                        val paidCount = remember(allPredictions) {
                            allPredictions.count { it.isPaid }
                        }
                        val unpaidCount = allPredictions.size - paidCount
                        val feePerPlayer = entryFee.toIntOrNull() ?: 0
                        val collectedAmount = paidCount * feePerPlayer
                        val pendingAmount = unpaidCount * feePerPlayer
                        var paymentFilter by rememberSaveable(selectedMatchweek) { mutableStateOf("ALL") }
                        var entryFeeDraft by rememberSaveable(selectedMatchweek, entryFee) { mutableStateOf(entryFee) }
                        val filteredPredictions = remember(allPredictions, paymentFilter) {
                            when (paymentFilter) {
                                "PAID" -> allPredictions.filter { it.isPaid }
                                "UNPAID" -> allPredictions.filter { !it.isPaid }
                                else -> allPredictions
                            }
                        }
                        val receivedPredsListState = rememberLazyListState()
                        val showReceivedPredsScrollToTop by remember {
                            derivedStateOf {
                                receivedPredsListState.firstVisibleItemIndex >= 2
                            }
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = receivedPredsListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("admin_received_preds_list"),
                            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item {
                                val isDarkPreds = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(18.dp),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (!isMatchweekLocked) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "Receiving Predictions Open",
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 14.sp,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = "Ready to receive participant picks via QR, File, or Wi-Fi Direct.",
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Button(
                                                    onClick = { startLockFlow() },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = MaterialTheme.colorScheme.error,
                                                        contentColor = MaterialTheme.colorScheme.onError
                                                    ),
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .heightIn(min = 48.dp)
                                                        .testTag("admin_lock_matchweek_button")
                                                ) {
                                                    Icon(Icons.Default.Lock, contentDescription = "Lock Matchweek", modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Lock Week", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                                }
                                            }
                                        } else {
                                            val lockedStr = remember(lockedAtTimestamp) {
                                                SimpleDateFormat("MMM dd, yyyy • HH:mm:ss", Locale.getDefault())
                                                    .format(Date(lockedAtTimestamp ?: System.currentTimeMillis()))
                                            }
                                            Surface(
                                                color = MaterialTheme.colorScheme.errorContainer,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("admin_locked_status_card")
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "🔒 Game #$selectedMatchweek Permanently Locked",
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 13.sp,
                                                        color = MaterialTheme.colorScheme.onErrorContainer
                                                    )
                                                    Text(
                                                        text = "Locked at: $lockedStr\nCannot be unlocked. Finish all matches and use 'Clear & New' in Fixtures to open the next game.",
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                                                    )
                                                }
                                            }
                                        }

                                        if (!isMatchweekLocked) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Button(
                                                    onClick = {
                                                        viewModel.resetScanCompletion()
                                                        showAdminScanner = true
                                                    },
                                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("admin_scan_qr_button"),
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 6.dp)
                                                ) {
                                                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Text("Scan QR", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                }

                                                FilledTonalButton(
                                                    onClick = { adminFilePicker.launch(arrayOf("application/json", "*/*")) },
                                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                                        contentColor = MaterialTheme.colorScheme.onSurface
                                                    )
                                                ) {
                                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Text("File", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                }

                                                FilledTonalButton(
                                                    onClick = { showSmsImportDialog = true },
                                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("admin_sms_import_button"),
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 6.dp),
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                                        contentColor = MaterialTheme.colorScheme.onSurface
                                                    )
                                                ) {
                                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Text("SMS Text", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                }
                                            }
                                        }

                                        if (allPredictions.isNotEmpty()) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                                            if (isMatchweekLocked) {
                                                Text(
                                                    text = "Share All Predictions (Game #$selectedMatchweek Locked)",
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Button(
                                                        onClick = { requestAllPicksShare("QR") },
                                                        enabled = !isGeneratingAllPicksQr,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .heightIn(min = 48.dp)
                                                            .testTag("admin_share_all_qr_button"),
                                                        shape = RoundedCornerShape(10.dp),
                                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                                    ) {
                                                        if (isGeneratingAllPicksQr) {
                                                            CircularProgressIndicator(
                                                                modifier = Modifier.size(14.dp),
                                                                strokeWidth = 2.dp,
                                                                color = MaterialTheme.colorScheme.onPrimary
                                                            )
                                                            Spacer(modifier = Modifier.width(4.dp))
                                                            Text("...", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                                                        } else {
                                                            Icon(Icons.Default.QrCode, contentDescription = null, modifier = Modifier.size(15.dp))
                                                            Spacer(modifier = Modifier.width(3.dp))
                                                            Text("QR", fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
                                                        }
                                                    }

                                                    FilledTonalButton(
                                                        onClick = { requestAllPicksShare("FILE") },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .heightIn(min = 48.dp)
                                                            .testTag("admin_share_all_file_button"),
                                                        shape = RoundedCornerShape(10.dp),
                                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                                        colors = ButtonDefaults.filledTonalButtonColors(
                                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                                            contentColor = MaterialTheme.colorScheme.onSurface
                                                        ),
                                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                                    ) {
                                                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                                        Spacer(modifier = Modifier.width(3.dp))
                                                        Text(".FNC", fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1)
                                                    }

                                                    FilledTonalButton(
                                                        onClick = { requestAllPicksShare("WIFI") },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .heightIn(min = 48.dp)
                                                            .testTag("admin_share_all_wifi_button"),
                                                        shape = RoundedCornerShape(10.dp),
                                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                                        colors = ButtonDefaults.filledTonalButtonColors(
                                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                                            contentColor = MaterialTheme.colorScheme.onSurface
                                                        ),
                                                        contentPadding = PaddingValues(horizontal = 6.dp)
                                                    ) {
                                                        Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(15.dp))
                                                        Spacer(modifier = Modifier.width(3.dp))
                                                        Text("Wi-Fi", fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1)
                                                    }
                                                }
                                            } else {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .testTag("admin_share_locked_hint")
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Default.Lock,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(14.dp),
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                        Text(
                                                            text = "Lock Game #$selectedMatchweek above to reveal Share QR, .FNC File, and Wi-Fi.",
                                                            fontSize = 11.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }

                                            var isExportingPredictionsPdf by remember { mutableStateOf(false) }
                                            OutlinedButton(
                                                onClick = {
                                                    coroutineScope.launch {
                                                        isExportingPredictionsPdf = true
                                                        try {
                                                            val uri = viewModel.generatePredictionsMatrixPdf(context)
                                                            uri?.let {
                                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                                    type = "application/pdf"
                                                                    putExtra(Intent.EXTRA_STREAM, it)
                                                                    putExtra(Intent.EXTRA_SUBJECT, "Game_${selectedMatchweek}_Predictions.pdf")
                                                                    clipData = android.content.ClipData.newRawUri("Predictions PDF", it)
                                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                                }
                                                                runCatching {
                                                                    context.startActivity(Intent.createChooser(intent, "Export Predictions Table PDF"))
                                                                }
                                                            }
                                                        } finally {
                                                            isExportingPredictionsPdf = false
                                                        }
                                                    }
                                                },
                                                enabled = !isExportingPredictionsPdf,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 48.dp)
                                                    .testTag("admin_export_predictions_pdf_button"),
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                            ) {
                                                if (isExportingPredictionsPdf) {
                                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("Generating Predictions PDF...", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                                } else {
                                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("Export Predictions PDF Table", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                                }
                                            }
                                        }

                                        OutlinedButton(
                                            onClick = { showBackupRestoreWindow = true },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("admin_open_backup_restore_button"),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                        ) {
                                            Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "Backup & Restore Predictions",
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 12.sp
                                            )
                                        }

                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (isDarkPreds) 0.65f else 0.75f),
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(10.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Icon(Icons.Default.Wifi, contentDescription = "Wi-Fi Direct Receiver", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                                    Column {
                                                        Text(
                                                            text = if (isMatchweekLocked) "Wi-Fi Direct Receiver Paused (Locked)" else wifiStatusText,
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                        Text(
                                                            text = "Manual Fallback IP: $localIp:${WifiDirectTransferHelper.DEFAULT_PORT}",
                                                            fontSize = 10.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                FilledTonalButton(
                                                    onClick = {
                                                        pendingAdminWifiQrRaw = null
                                                        showAdminWifiReceiveQrDialog = true
                                                    },
                                                    enabled = !isMatchweekLocked,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp)
                                                        .testTag("admin_wifi_scan_user_qr_button"),
                                                    shape = RoundedCornerShape(10.dp),
                                                    colors = ButtonDefaults.filledTonalButtonColors(
                                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                ) {
                                                    Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan User Hotspot QR", modifier = Modifier.size(18.dp))
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text("Scan User Hotspot QR (Wi-Fi Direct)", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                val isDarkPay = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                val paidAccent = if (isDarkPay) Color(0xFF34D399) else Color(0xFF15803D)
                                val unpaidAccent = if (isDarkPay) Color(0xFFFBBF24) else Color(0xFFB45309)
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("admin_payment_tracker_card"),
                                    shape = RoundedCornerShape(18.dp),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Payments,
                                                    contentDescription = "Entry Payment Tracker",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Text(
                                                    text = "Entry Payment Tracker",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 15.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            val allPaid = allPredictions.isNotEmpty() && unpaidCount == 0
                                            Surface(
                                                color = if (allPaid) {
                                                    paidAccent.copy(alpha = 0.16f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant
                                                },
                                                shape = RoundedCornerShape(8.dp)
                                            ) {
                                                Text(
                                                    text = "$paidCount / ${allPredictions.size} Paid",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (allPaid) paidAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = entryFeeDraft,
                                                onValueChange = { raw ->
                                                    entryFeeDraft = raw.filter { it.isDigit() }.take(7)
                                                },
                                                label = { Text("Entry Fee (Nfk)", fontSize = 12.sp) },
                                                placeholder = { Text("e.g. 100") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("admin_entry_fee_input"),
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                            FilledTonalButton(
                                                onClick = { viewModel.setEntryFee(entryFeeDraft) },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("admin_save_entry_fee_button"),
                                                shape = RoundedCornerShape(10.dp),
                                                colors = ButtonDefaults.filledTonalButtonColors(
                                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            ) {
                                                Text("Save Fee", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Surface(
                                                color = paidAccent.copy(alpha = 0.12f),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Text(
                                                        text = "Paid ($paidCount)",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = paidAccent
                                                    )
                                                    Text(
                                                        text = if (feePerPlayer > 0) "$collectedAmount Nfk" else "$paidCount players",
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.testTag("admin_payment_collected_text")
                                                    )
                                                }
                                            }
                                            Surface(
                                                color = unpaidAccent.copy(alpha = 0.12f),
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Text(
                                                        text = "Unpaid ($unpaidCount)",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = unpaidAccent
                                                    )
                                                    Text(
                                                        text = if (feePerPlayer > 0) "$pendingAmount Nfk" else "$unpaidCount players",
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.testTag("admin_payment_pending_text")
                                                    )
                                                }
                                            }
                                        }

                                    }
                                }
                            }

                            item(key = "admin_payment_filter_row") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = paymentFilter == "ALL",
                                        onClick = { paymentFilter = "ALL" },
                                        label = { Text("All (${allPredictions.size})", fontSize = 11.sp, maxLines = 1) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("admin_payment_filter_all")
                                    )
                                    FilterChip(
                                        selected = paymentFilter == "PAID",
                                        onClick = { paymentFilter = "PAID" },
                                        label = { Text("Paid ($paidCount)", fontSize = 11.sp, maxLines = 1) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("admin_payment_filter_paid")
                                    )
                                    FilterChip(
                                        selected = paymentFilter == "UNPAID",
                                        onClick = { paymentFilter = "UNPAID" },
                                        label = { Text("Unpaid ($unpaidCount)", fontSize = 11.sp, maxLines = 1) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("admin_payment_filter_unpaid")
                                    )
                                }
                            }

                            item {
                                val isDarkDup = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                val dupAccent = if (isDarkDup) Color(0xFFFBBF24) else Color(0xFFB45309)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Received Participant Predictions (${allPredictions.size})",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (duplicateCount > 0) {
                                        Surface(
                                            color = dupAccent.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = "⚠ $duplicateCount Duplicate(s)",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = dupAccent,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            if (allPredictions.isEmpty()) {
                                item {
                                    Box(modifier = Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                                        Text("No predictions received yet.\nUse Scan QR, Import File, Wi-Fi Direct, or the Predict tab!", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            } else if (filteredPredictions.isEmpty()) {
                                item {
                                    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (paymentFilter == "PAID") "No predictions marked as Paid yet." else "Everyone has paid! No unpaid predictions left.",
                                            textAlign = TextAlign.Center,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else {
                                items(filteredPredictions, key = { it.id }) { pred ->
                                    AdminPredictionCard(
                                        pred = pred,
                                        fixtures = currentFixtures,
                                        preParsedPicks = preParsedPredictionDisplayById[pred.id],
                                        isLocked = isMatchweekLocked,
                                        entryFee = feePerPlayer,
                                        onTogglePaid = { viewModel.togglePredictionPaid(pred) },
                                        onDeleteClick = {
                                            if (isMatchweekLocked) {
                                                coroutineScope.launch {
                                                    snackbarHostState.showAutoDismissSnackbar("Game #$selectedMatchweek is locked. Predictions cannot be deleted after locking.")
                                                }
                                            } else {
                                                predictionPendingDelete = pred
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        AdminScrollToTopFab(
                            visible = showReceivedPredsScrollToTop,
                            testTag = "admin_all_picks_scroll_to_top_fab",
                            onClick = {
                                coroutineScope.launch {
                                    if (receivedPredsListState.firstVisibleItemIndex > 12) {
                                        receivedPredsListState.scrollToItem(12)
                                    }
                                    receivedPredsListState.animateScrollToItem(0)
                                    if (receivedPredsListState.firstVisibleItemIndex > 0 || receivedPredsListState.firstVisibleItemScrollOffset > 0) {
                                        receivedPredsListState.scrollToItem(0)
                                    }
                                }
                            },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(16.dp)
                        )
                        }
                    }
                    5 -> {
                        AdminPaymentsTab(
                            selectedMatchweek = selectedMatchweek,
                            allPredictions = allPredictions,
                            entryFee = entryFee,
                            onSaveEntryFee = { viewModel.setEntryFee(it) },
                            onTogglePaid = { viewModel.togglePredictionPaid(it) }
                        )
                    }
                }
            }
        }
    }

    predictionPendingDelete?.let { targetPred ->
        AlertDialog(
            onDismissRequest = { predictionPendingDelete = null },
            modifier = Modifier.testTag("admin_delete_prediction_dialog"),
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = "Delete Warning",
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = "Delete Prediction?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to delete @${targetPred.username}'s prediction for Game #${targetPred.matchweek}?\n\nThis action cannot be undone.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deletePrediction(targetPred)
                        predictionPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("admin_delete_prediction_confirm")
                ) {
                    Text("Yes, Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { predictionPendingDelete = null },
                    modifier = Modifier.testTag("admin_delete_prediction_cancel")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingAllPicksShareAction?.let { actionToRun ->
        AlertDialog(
            onDismissRequest = { pendingAllPicksShareAction = null },
            modifier = Modifier.testTag("admin_missing_prize_warning_dialog"),
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = "Missing Prizes Warning",
                    tint = Color(0xFFF59E0B)
                )
            },
            title = {
                Text(
                    text = "Prizes Not Set Yet",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "You haven't entered and saved the prizes for Game #$selectedMatchweek yet.\n\nIf you enter and save prizes first, they will be transferred automatically with All Picks so users can see the live prize splits on their Standings screen.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingAllPicksShareAction = null
                        selectedTab = 2
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("admin_warning_go_to_prizes_button")
                ) {
                    Text("Enter Prizes First", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingAllPicksShareAction = null
                        executeAllPicksShare(actionToRun)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("admin_warning_share_anyway_button")
                ) {
                    Text("Share Anyway")
                }
            }
        )
    }

    if (showLockConfirmDialog) {
        AlertDialog(
            onDismissRequest = {
                showLockConfirmDialog = false
                pendingAfterLockAction = null
            },
            modifier = Modifier.testTag("admin_lock_confirm_dialog"),
            title = { Text("Lock Game #$selectedMatchweek Predictions?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Do you want to lock predictions for Game #$selectedMatchweek?\n\n" +
                        "Once locked, you CANNOT unlock it. Neither participants nor Admin can add or change predictions until all matches finish and a new game is posted.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLockConfirmDialog = false
                        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                        if (keyguardManager?.isDeviceSecure == true) {
                            @Suppress("DEPRECATION")
                            val credentialIntent = keyguardManager.createConfirmDeviceCredentialIntent(
                                "Admin Lock Verification",
                                "Enter your device password/PIN to lock Game #$selectedMatchweek predictions permanently."
                            )
                            if (credentialIntent != null) {
                                runCatching {
                                    deviceCredentialLauncher.launch(credentialIntent)
                                }.onFailure {
                                    showFallbackPasswordDialog = true
                                }
                            } else {
                                showFallbackPasswordDialog = true
                            }
                        } else {
                            showFallbackPasswordDialog = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("admin_lock_confirm_yes")
                ) {
                    Text("Yes, Lock Predictions", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showLockConfirmDialog = false
                        pendingAfterLockAction = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showFallbackPasswordDialog) {
        var passwordInput by remember { mutableStateOf("") }
        var confirmInput by remember { mutableStateOf("") }
        var passwordError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = {
                showFallbackPasswordDialog = false
                pendingAfterLockAction = null
            },
            modifier = Modifier.testTag("admin_lock_password_dialog"),
            title = {
                Text(
                    text = if (hasFallbackPasscode) "Enter Device / Admin Password" else "Set Device / Admin Lock Password",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (hasFallbackPasscode) {
                            "Enter your Admin lock password to permanently lock Game #$selectedMatchweek predictions."
                        } else {
                            "No OS screen lock detected on this device. Create a password (min 4 characters) to permanently lock Game #$selectedMatchweek."
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            passwordInput = it
                            passwordError = null
                        },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_password_input")
                    )
                    if (!hasFallbackPasscode) {
                        OutlinedTextField(
                            value = confirmInput,
                            onValueChange = {
                                confirmInput = it
                                passwordError = null
                            },
                            label = { Text("Confirm Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_password_confirm_input")
                        )
                    }
                    passwordError?.let { err ->
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("admin_password_error")
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (hasFallbackPasscode) {
                            val ok = viewModel.verifyFallbackPasscodeAndLock(passwordInput)
                            if (ok) {
                                showFallbackPasswordDialog = false
                                val after = pendingAfterLockAction
                                pendingAfterLockAction = null
                                after?.invoke()
                            } else {
                                passwordError = "Incorrect password. Please try again."
                            }
                        } else {
                            if (passwordInput.trim().length < 4) {
                                passwordError = "Password must be at least 4 characters."
                            } else if (passwordInput != confirmInput) {
                                passwordError = "Passwords do not match."
                            } else {
                                val err = viewModel.setFallbackPasscodeAndLock(passwordInput)
                                if (err != null) {
                                    passwordError = err
                                } else {
                                    showFallbackPasswordDialog = false
                                    val after = pendingAfterLockAction
                                    pendingAfterLockAction = null
                                    after?.invoke()
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("admin_password_verify_button")
                ) {
                    Text("Verify & Lock", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showFallbackPasswordDialog = false
                        pendingAfterLockAction = null
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (animatedAllPicksQrBitmaps.isNotEmpty()) {
        var frameIdx by remember(animatedAllPicksQrBitmaps) { mutableStateOf(0) }
        var isPlaying by remember(animatedAllPicksQrBitmaps) { mutableStateOf(true) }
        var speedSteps by remember(animatedAllPicksQrBitmaps) { mutableStateOf(4) } // 2..8 -> 0.5x..2.0x
        val qrSpeed = speedSteps * 0.25f
        val qrFrameDelayMs = (750.0 / qrSpeed).toLong().coerceIn(300L, 2000L)
        LaunchedEffect(isPlaying, animatedAllPicksQrBitmaps, qrFrameDelayMs) {
            if (isPlaying && animatedAllPicksQrBitmaps.size > 1) {
                while (true) {
                    delay(qrFrameDelayMs)
                    frameIdx = (frameIdx + 1) % animatedAllPicksQrBitmaps.size
                }
            }
        }
        AlertDialog(
            onDismissRequest = { animatedAllPicksQrBitmaps = emptyList() },
            title = { Text("All Predictions Animated QR (Game #$selectedMatchweek)", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Users scanning this QR receive all ${allPredictions.size} predictions (1 match pick per frame for crisp clarity) and are locked until the next game.",
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.size(264.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(10.dp)) {
                            Image(
                                bitmap = animatedAllPicksQrBitmaps[frameIdx % animatedAllPicksQrBitmaps.size].asImageBitmap(),
                                contentDescription = "All Predictions QR Frame",
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Text(
                        "Frame ${(frameIdx % animatedAllPicksQrBitmaps.size) + 1} of ${animatedAllPicksQrBitmaps.size} • ⏱ ${String.format(java.util.Locale.US, "%.2f", qrFrameDelayMs / 1000.0)}s",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (animatedAllPicksQrBitmaps.size > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    isPlaying = false
                                    frameIdx = (frameIdx - 1 + animatedAllPicksQrBitmaps.size) % animatedAllPicksQrBitmaps.size
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous Frame")
                            }
                            IconButton(onClick = { isPlaying = !isPlaying }) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play"
                                )
                            }
                            IconButton(
                                onClick = {
                                    isPlaying = false
                                    frameIdx = (frameIdx + 1) % animatedAllPicksQrBitmaps.size
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next Frame")
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp),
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
                                    text = "Animation Speed",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 6.dp)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { if (speedSteps > 2) speedSteps-- },
                                        enabled = speedSteps > 2,
                                        modifier = Modifier.testTag("admin_allpicks_qr_speed_decrease")
                                    ) {
                                        Text("−", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                    Text(
                                        text = "${String.format(java.util.Locale.US, "%.2f", qrSpeed).trimEnd('0').trimEnd('.')}x",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(horizontal = 4.dp)
                                            .testTag("admin_allpicks_qr_speed_value")
                                    )
                                    IconButton(
                                        onClick = { if (speedSteps < 8) speedSteps++ },
                                        enabled = speedSteps < 8,
                                        modifier = Modifier.testTag("admin_allpicks_qr_speed_increase")
                                    ) {
                                        Text("+", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { animatedAllPicksQrBitmaps = emptyList() }) {
                    Text("Done")
                }
            }
        )
    }

    wifiAllPicksPayload?.let { payload ->
        com.example.footballpredict.admin.util.AdminWifiDirectSendDialog(
            title = "Share All Predictions via Wi-Fi Direct",
            subtitle = "Send all ${allPredictions.size} Game #$selectedMatchweek predictions directly to participants and lock editing.",
            payloadJson = payload,
            onDismiss = { wifiAllPicksPayload = null },
            onSentSuccess = { msg ->
                coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
            }
        )
    }

    if (showAdminScanner) {
        AlertDialog(
            onDismissRequest = {
                viewModel.resetScanCompletion()
                showAdminScanner = false
            },
            modifier = Modifier.testTag("admin_scan_dialog"),
            title = { Text("Scan Participant / All Picks QR", fontWeight = FontWeight.Bold) },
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
                        AdminQrScanner(
                            onQrCodeScanned = { raw ->
                                if (!isMatchweekLocked) {
                                    if (com.example.footballpredict.admin.util.WifiQrInfo.isWifiQrPayload(raw)) {
                                        viewModel.resetScanCompletion()
                                        showAdminScanner = false
                                        pendingAdminWifiQrRaw = raw
                                        showAdminWifiReceiveQrDialog = true
                                    } else {
                                        viewModel.processScannedQrCode(raw)
                                    }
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
                                ?: "Point camera at QR — stays open automatically until every animated frame is scanned.",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("admin_scan_progress")
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.resetScanCompletion()
                        showAdminScanner = false
                    }
                ) {
                    Text("Close")
                }
            }
        )
    }

    if (showAdminWifiReceiveQrDialog && !isMatchweekLocked) {
        com.example.footballpredict.admin.util.AdminWifiDirectReceiveQrDialog(
            initialQrRaw = pendingAdminWifiQrRaw,
            onDismiss = {
                showAdminWifiReceiveQrDialog = false
                pendingAdminWifiQrRaw = null
            },
            onPayloadReceived = { raw ->
                viewModel.processScannedQrCode(raw)
                showAdminWifiReceiveQrDialog = false
                pendingAdminWifiQrRaw = null
            }
        )
    }

    if (showBackupRestoreWindow) {
        AdminBackupRestoreWindow(
            viewModel = viewModel,
            selectedMatchweek = selectedMatchweek,
            currentPredictionCount = allPredictions.size,
            onDismiss = { showBackupRestoreWindow = false }
        )
    }

    if (showSendAppUpdateDialog) {
        com.example.footballpredict.admin.util.AdminAppUpdateDialog(
            onDismiss = { showSendAppUpdateDialog = false }
        )
    }

    duplicateWarningMessage?.let { dupMsg ->
        AlertDialog(
            onDismissRequest = { viewModel.clearDuplicateWarning() },
            modifier = Modifier.testTag("admin_duplicate_warning_dialog"),
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = "Duplicate prediction warning",
                    tint = Color(0xFFF59E0B),
                    modifier = Modifier.size(32.dp)
                )
            },
            title = {
                Text(
                    text = "Duplicate Prediction Blocked",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
            },
            text = {
                Text(
                    text = dupMsg,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.clearDuplicateWarning() },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("admin_duplicate_warning_dismiss"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("OK", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showSmsImportDialog) {
        var smsTextInput by remember { mutableStateOf("") }
        var smsErrorText by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showSmsImportDialog = false },
            title = { Text("Import Prediction via SMS / Text", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Paste incoming SMS prediction text (e.g. UNB GN26 CoachSam 2-1 1-0 ...) or copied prediction payload:",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = smsTextInput,
                        onValueChange = {
                            smsTextInput = it
                            smsErrorText = null
                        },
                        placeholder = { Text("UNB GN26 CoachSam 2-1 1-0 ...") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .testTag("admin_sms_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                    smsErrorText?.let { err ->
                        Text(text = err, color = MaterialTheme.colorScheme.error, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.parseAndSaveSmsPrediction(smsTextInput) { ok, msg ->
                            if (ok) {
                                showSmsImportDialog = false
                                coroutineScope.launch {
                                    snackbarHostState.showAutoDismissSnackbar(msg)
                                }
                            } else {
                                smsErrorText = msg
                            }
                        }
                    },
                    modifier = Modifier.testTag("admin_sms_submit_button")
                ) {
                    Text("Parse & Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSmsImportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    resultsQrBitmap?.let { bmp ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissResultsDialog() },
            title = { Text("Game #$selectedMatchweek Sync & Standings QR", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Scan this QR code in the User App to sync published fixtures, match scores, and leaderboard updates!",
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Game Sync QR Code",
                        filterQuality = FilterQuality.None,
                        modifier = Modifier
                            .size(264.dp)
                            .background(Color.White, RoundedCornerShape(16.dp))
                            .padding(10.dp)
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.dismissResultsDialog() }) {
                    Text("Done")
                }
            }
        )
    }
}

data class LeaderboardRow(
    val username: String,
    val deviceId: String,
    val points: Int,
    val exact: Int,
    val margin: Int,
    val outcome: Int,
    val predictionRows: List<Triple<String, String, ScoringCalculator.AccuracyType?>> = emptyList(),
    val isDuplicateUsername: Boolean = false,
    val predictionsJson: String = ""
)

private data class AdminMatchBreakdownRow(
    val home: String,
    val away: String,
    val predHome: Int,
    val predAway: Int,
    val actualHome: Int?,
    val actualAway: Int?,
    val isCanceled: Boolean,
    val accuracyType: ScoringCalculator.AccuracyType?
)

private fun parseAdminPredictionBreakdownRows(
    predictionsJson: String,
    matchResultsMap: Map<Int, AdminMatchResultEntity>,
    fixturesById: Map<Int, AdminFixtureEntity>,
    fixtures: List<AdminFixtureEntity>
): List<AdminMatchBreakdownRow> {
    if (predictionsJson.isBlank()) return emptyList()
    val rawPicks = AdminPredictionJsonCache.parse(predictionsJson)
    if (rawPicks.isEmpty()) return emptyList()
    val predRows = ArrayList<AdminMatchBreakdownRow>(rawPicks.size)
    for (i in rawPicks.indices) {
        val raw = rawPicks[i]
        val fixture = fixturesById[raw.fixtureId] ?: fixtures.getOrNull(i)
        val home = AdminPredictionJsonCache.resolveHomeName(raw.home, fixture?.homeTeamName)
        val away = AdminPredictionJsonCache.resolveAwayName(raw.away, fixture?.awayTeamName)
        val actual = matchResultsMap[raw.fixtureId]
        val accuracyType = if (actual != null) {
            ScoringCalculator.getAccuracyType(
                predHome = raw.homeScore,
                predAway = raw.awayScore,
                actualHome = actual.homeScore,
                actualAway = actual.awayScore,
                isCanceled = actual.isCanceled
            )
        } else {
            null
        }
        predRows.add(
            AdminMatchBreakdownRow(
                home = home,
                away = away,
                predHome = raw.homeScore,
                predAway = raw.awayScore,
                actualHome = actual?.takeIf { !it.isCanceled }?.homeScore,
                actualAway = actual?.takeIf { !it.isCanceled }?.awayScore,
                isCanceled = actual?.isCanceled == true,
                accuracyType = accuracyType
            )
        )
    }
    return predRows
}

@Composable
fun AdminStandingsTab(
    viewModel: AdminViewModel,
    selectedMatchweek: Int,
    allPredictions: List<AdminPredictionEntity>,
    currentMatchResults: List<AdminMatchResultEntity>,
    fixtures: List<AdminFixtureEntity> = emptyList()
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val matchResultsMap = remember(currentMatchResults) {
        currentMatchResults.filter { !it.isPending }.associateBy { it.fixtureId }
    }
    val fixturesById = remember(fixtures) {
        fixtures.associateBy { it.id }
    }
    var expandedUserKey by rememberSaveable { mutableStateOf<String?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var pendingStandingsFncExport by remember { mutableStateOf<com.example.footballpredict.admin.util.PendingAdminFncExport?>(null) }

    val firstPrize by viewModel.firstPrize.collectAsState()
    val secondPrize by viewModel.secondPrize.collectAsState()
    val thirdPrize by viewModel.thirdPrize.collectAsState()
    val fourthPrize by viewModel.fourthPrize.collectAsState()
    val fifthPrize by viewModel.fifthPrize.collectAsState()
    val prizeMode by viewModel.prizeMode.collectAsState()
    val adminTake by viewModel.adminTake.collectAsState()
    val entryFee by viewModel.entryFee.collectAsState()

    var tempFirst by rememberSaveable(selectedMatchweek, firstPrize) { mutableStateOf(firstPrize) }
    var tempSecond by rememberSaveable(selectedMatchweek, secondPrize) { mutableStateOf(secondPrize) }
    var tempThird by rememberSaveable(selectedMatchweek, thirdPrize) { mutableStateOf(thirdPrize) }
    var tempFourth by rememberSaveable(selectedMatchweek, fourthPrize) { mutableStateOf(fourthPrize) }
    var tempFifth by rememberSaveable(selectedMatchweek, fifthPrize) { mutableStateOf(fifthPrize) }
    var tempPrizeMode by rememberSaveable(selectedMatchweek, prizeMode) { mutableStateOf(prizeMode) }
    var tempAdminTake by rememberSaveable(selectedMatchweek, adminTake) { mutableStateOf(adminTake) }
    var showConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var wifiStandingsPayload by remember { mutableStateOf<String?>(null) }

    val effectiveEntryFee = remember(entryFee) {
        entryFee.trim().toIntOrNull()?.takeIf { it > 0 } ?: PrizePools.DEFAULT_ENTRY_FEE_NAKFA
    }
    val enteredUsersCount = allPredictions.size
    val totalCollectedNfk = remember(effectiveEntryFee, enteredUsersCount) {
        (effectiveEntryFee * enteredUsersCount).toDouble()
    }

    val hasUnsavedPrizeEdits = remember(
        tempFirst, tempSecond, tempThird, tempFourth, tempFifth, tempPrizeMode, tempAdminTake,
        firstPrize, secondPrize, thirdPrize, fourthPrize, fifthPrize, prizeMode, adminTake
    ) {
        tempFirst != firstPrize ||
            tempSecond != secondPrize ||
            tempThird != thirdPrize ||
            tempFourth != fourthPrize ||
            tempFifth != fifthPrize ||
            tempPrizeMode != prizeMode ||
            tempAdminTake != adminTake
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val precomputedStandings by viewModel.precomputedStandings.collectAsState()
    val usesPrecomputed = precomputedStandings.sourcePredictions === allPredictions &&
        precomputedStandings.sourceResults === currentMatchResults

    val fallbackRankedLeaderboard by produceState<List<Pair<Int, LeaderboardRow>>>(
        initialValue = if (!usesPrecomputed && allPredictions.size <= 40) {
            AdminViewModel.computeRankedStandings(allPredictions, currentMatchResults)
        } else {
            emptyList()
        },
        key1 = usesPrecomputed,
        key2 = allPredictions,
        key3 = currentMatchResults
    ) {
        if (!usesPrecomputed) {
            value = if (allPredictions.size <= 40) {
                AdminViewModel.computeRankedStandings(allPredictions, currentMatchResults)
            } else {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    AdminViewModel.computeRankedStandings(allPredictions, currentMatchResults)
                }
            }
        }
    }

    val rankedLeaderboard = if (usesPrecomputed) {
        precomputedStandings.rankedLeaderboard
    } else {
        fallbackRankedLeaderboard
    }

    val savedPools = remember(
        firstPrize, secondPrize, thirdPrize, fourthPrize, fifthPrize, prizeMode, adminTake, totalCollectedNfk
    ) {
        PrizePools.fromStrings(
            first = firstPrize,
            second = secondPrize,
            third = thirdPrize,
            fourth = fourthPrize,
            fifth = fifthPrize,
            mode = prizeMode,
            adminTake = adminTake,
            totalCollected = totalCollectedNfk
        )
    }

    val hasScoredMatches = remember(rankedLeaderboard, currentMatchResults) {
        rankedLeaderboard.any { it.second.points > 0 } ||
            currentMatchResults.any { !it.isPending && !it.isCanceled }
    }

    val sharesByRank = remember(rankedLeaderboard, savedPools, hasScoredMatches) {
        if (hasScoredMatches) {
            PrizeCalculator.computePrizeShares(rankedLeaderboard, savedPools)
        } else {
            emptyMap()
        }
    }

    val topFive = remember(rankedLeaderboard) {
        rankedLeaderboard.filter { entry -> entry.first <= 5 }
    }

    val filteredLeaderboard = remember(rankedLeaderboard, searchQuery, sharesByRank, savedPools) {
        val q = searchQuery.trim()
        if (q.isBlank()) {
            rankedLeaderboard
        } else {
            val qNoPrefix = q.removePrefix("#").removePrefix("@")
            rankedLeaderboard.filter { (rank, row) ->
                row.username.contains(qNoPrefix, ignoreCase = true) ||
                    "#$rank".equals(q, ignoreCase = true) ||
                    rank.toString() == qNoPrefix ||
                    "${row.points} pts".contains(q, ignoreCase = true) ||
                    (sharesByRank[rank]?.takeIf { it > 0.0 }?.let {
                        PrizeCalculator.formatShareBadge(it, savedPools.isPercentMode).contains(q, ignoreCase = true)
                    } == true)
            }
        }
    }

    val standingsListState = rememberLazyListState()
    val showStandingsScrollToTop by remember {
        derivedStateOf {
            standingsListState.firstVisibleItemIndex >= 2
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent,
        floatingActionButton = {
            AdminScrollToTopFab(
                visible = showStandingsScrollToTop,
                testTag = "admin_standings_scroll_to_top_fab",
                onClick = {
                    coroutineScope.launch {
                        if (standingsListState.firstVisibleItemIndex > 12) {
                            standingsListState.scrollToItem(12)
                        }
                        standingsListState.animateScrollToItem(0)
                        if (standingsListState.firstVisibleItemIndex > 0 || standingsListState.firstVisibleItemScrollOffset > 0) {
                            standingsListState.scrollToItem(0)
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        val isWideRow = maxWidth >= 458.dp
        val isDarkRowSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
        val rowPrizeColor = if (isDarkRowSurface) Color(0xFF4ADE80) else Color(0xFF15803D)
        LazyColumn(
            state = standingsListState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("admin_standings_list"),
            contentPadding = PaddingValues(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "admin_prize_setup") {
                val isDarkCardSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                val adminPrizeColor = if (isDarkCardSurface) Color(0xFF4ADE80) else Color(0xFF15803D)
                val warnAmberColor = if (isDarkCardSurface) Color(0xFFFBBF24) else Color(0xFFB45309)
                val isPercentInputMode = tempPrizeMode == PrizePools.MODE_PERCENT
                val p1Val = tempFirst.toDoubleOrNull() ?: 0.0
                val p2Val = tempSecond.toDoubleOrNull() ?: 0.0
                val p3Val = tempThird.toDoubleOrNull() ?: 0.0
                val p4Val = tempFourth.toDoubleOrNull() ?: 0.0
                val p5Val = tempFifth.toDoubleOrNull() ?: 0.0
                val adminTakeVal = tempAdminTake.toDoubleOrNull() ?: 0.0
                val liveTotalPool = p1Val + p2Val + p3Val + p4Val + p5Val
                val hasAnyText = listOf(tempFirst, tempSecond, tempThird, tempFourth, tempFifth, tempAdminTake).any { it.isNotBlank() }

                val availablePlayerPoolNfk = if (isPercentInputMode) {
                    totalCollectedNfk * (100.0 - adminTakeVal).coerceAtLeast(0.0) / 100.0
                } else {
                    (totalCollectedNfk - adminTakeVal).coerceAtLeast(0.0)
                }
                val availablePlayerPct = if (isPercentInputMode) {
                    (100.0 - adminTakeVal).coerceAtLeast(0.0)
                } else if (totalCollectedNfk > 0.0) {
                    (availablePlayerPoolNfk * 100.0 / totalCollectedNfk).coerceIn(0.0, 100.0)
                } else {
                    0.0
                }
                val effectiveGrossTotal = if (isPercentInputMode) {
                    100.0
                } else {
                    maxOf(totalCollectedNfk, liveTotalPool + adminTakeVal)
                }
                val totalAllocatedPct = liveTotalPool + adminTakeVal
                val isOver100Percent = isPercentInputMode && totalAllocatedPct > 100.001
                val isOverPlayerPoolNakfa = !isPercentInputMode && totalCollectedNfk > 0.0 && liveTotalPool > availablePlayerPoolNfk + 0.001
                val remainingNakfa = (availablePlayerPoolNfk - liveTotalPool).coerceAtLeast(0.0)

                val adminTakeSubtitle = when {
                    isPercentInputMode && adminTakeVal > 0.0 && totalCollectedNfk > 0.0 -> {
                        val takeNfk = totalCollectedNfk * adminTakeVal / 100.0
                        "${PrizeCalculator.formatNakfaCompact(takeNfk)} • Hidden"
                    }
                    isPercentInputMode && adminTakeVal > 0.0 -> {
                        "${PrizeCalculator.formatPercent(adminTakeVal)} • Hidden"
                    }
                    !isPercentInputMode && adminTakeVal > 0.0 && effectiveGrossTotal > 0.0 -> {
                        val takePct = (adminTakeVal * 100.0) / effectiveGrossTotal
                        "${PrizeCalculator.formatPercent(takePct)} of total • Hidden"
                    }
                    else -> "Deducted before prizes"
                }

                // Prize Pool Setup Card (Collection + Admin Take + 1st - 5th)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.EmojiEvents,
                                        contentDescription = "Prize Pool",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Prize Pool Setup",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Game #$selectedMatchweek • $enteredUsersCount players × $effectiveEntryFee Nfk",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (hasUnsavedPrizeEdits) {
                                Surface(
                                    color = warnAmberColor.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, warnAmberColor.copy(alpha = 0.4f))
                                ) {
                                    Text(
                                        text = "UNSAVED",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = warnAmberColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            } else if (savedPools.hasAnyPositivePrize()) {
                                Surface(
                                    color = adminPrizeColor.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, adminPrizeColor.copy(alpha = 0.35f))
                                ) {
                                    Text(
                                        text = "SAVED",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = adminPrizeColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        // Unified 3-Column Financial Summary Panel + Segmented Allocation Bar
                        val bannerAccent = when {
                            isOver100Percent -> MaterialTheme.colorScheme.error
                            isOverPlayerPoolNakfa -> warnAmberColor
                            else -> adminPrizeColor
                        }
                        Surface(
                            color = bannerAccent.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, bannerAccent.copy(alpha = 0.28f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_prize_total_banner")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Column 1: Total Collected
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("admin_prize_collected_summary"),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = "COLLECTED",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.4.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = PrizeCalculator.formatNakfaCompact(totalCollectedNfk),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$enteredUsersCount × $effectiveEntryFee Nfk",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp)
                                            .width(1.dp)
                                            .height(34.dp)
                                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                    )

                                    // Column 2: Net Player Pool (After Admin Take)
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("admin_prize_player_pool_summary"),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = "PLAYER POOL",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.4.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isPercentInputMode) {
                                                PrizeCalculator.formatPercent(availablePlayerPct)
                                            } else {
                                                PrizeCalculator.formatNakfaCompact(availablePlayerPoolNfk)
                                            },
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = adminPrizeColor,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = when {
                                                isPercentInputMode && totalCollectedNfk > 0.0 ->
                                                    PrizeCalculator.formatNakfaCompact(availablePlayerPoolNfk)
                                                !isPercentInputMode && totalCollectedNfk > 0.0 ->
                                                    "${PrizeCalculator.formatPercent(availablePlayerPct)} of total"
                                                else -> "After take"
                                            },
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp)
                                            .width(1.dp)
                                            .height(34.dp)
                                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                                    )

                                    // Column 3: Allocated Prizes
                                    val userTotalPct = if (isPercentInputMode) {
                                        liveTotalPool
                                    } else if (effectiveGrossTotal > 0.0) {
                                        liveTotalPool * 100.0 / effectiveGrossTotal
                                    } else {
                                        0.0
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = if (isPercentInputMode) "ALLOCATED" else "PRIZES SET",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.4.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isPercentInputMode) {
                                                PrizeCalculator.formatPercent(totalAllocatedPct)
                                            } else {
                                                PrizeCalculator.formatNakfaCompact(liveTotalPool)
                                            },
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = bannerAccent,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = when {
                                                isPercentInputMode ->
                                                    "${PrizeCalculator.formatPercent(liveTotalPool)} to users"
                                                liveTotalPool > 0.0 && effectiveGrossTotal > 0.0 ->
                                                    "${PrizeCalculator.formatPercent(userTotalPct)} to users"
                                                else -> "Set tiers"
                                            },
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                val barDenom = if (isPercentInputMode) 100.0 else effectiveGrossTotal
                                if (barDenom > 0.0 && (liveTotalPool > 0.0 || adminTakeVal > 0.0)) {
                                    val segTake = (adminTakeVal / barDenom).toFloat().coerceIn(0f, 1f)
                                    val seg1 = (p1Val / barDenom).toFloat().coerceIn(0f, 1f)
                                    val seg2 = (p2Val / barDenom).toFloat().coerceIn(0f, 1f)
                                    val seg3 = (p3Val / barDenom).toFloat().coerceIn(0f, 1f)
                                    val seg45 = ((p4Val + p5Val) / barDenom).toFloat().coerceIn(0f, 1f)
                                    val usedSum = segTake + seg1 + seg2 + seg3 + seg45
                                    val scaleFactor = if (usedSum > 1f) 1f / usedSum else 1f
                                    val remWeight = (1f - usedSum).coerceAtLeast(0f)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                        horizontalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        if (segTake > 0.001f) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .weight((segTake * scaleFactor).coerceAtLeast(0.001f))
                                                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                                            )
                                        }
                                        if (seg1 > 0.001f) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .weight((seg1 * scaleFactor).coerceAtLeast(0.001f))
                                                    .background(Color(0xFFD4AF37))
                                            )
                                        }
                                        if (seg2 > 0.001f) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .weight((seg2 * scaleFactor).coerceAtLeast(0.001f))
                                                    .background(Color(0xFF94A3B8))
                                            )
                                        }
                                        if (seg3 > 0.001f) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .weight((seg3 * scaleFactor).coerceAtLeast(0.001f))
                                                    .background(Color(0xFFB87333))
                                            )
                                        }
                                        if (seg45 > 0.001f) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxHeight()
                                                    .weight((seg45 * scaleFactor).coerceAtLeast(0.001f))
                                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))
                                            )
                                        }
                                        if (remWeight > 0.001f) {
                                            Spacer(modifier = Modifier.weight(remWeight))
                                        }
                                    }
                                }

                                val statusSubtext = when {
                                    isOver100Percent ->
                                        "Admin Take + Prizes (${PrizeCalculator.formatPercent(totalAllocatedPct)}) exceed 100%. Adjust to 100% or less."
                                    isOverPlayerPoolNakfa ->
                                        "Exceeds net player pool by ${PrizeCalculator.formatNakfaCompact(liveTotalPool - availablePlayerPoolNfk)}"
                                    isPercentInputMode && (liveTotalPool > 0.0 || adminTakeVal > 0.0) && (100.0 - totalAllocatedPct) > 0.001 ->
                                        "Unallocated share: ${PrizeCalculator.formatPercent((100.0 - totalAllocatedPct).coerceAtLeast(0.0))}"
                                    !isPercentInputMode && totalCollectedNfk > 0.0 && remainingNakfa > 0.001 && (liveTotalPool > 0.0 || adminTakeVal > 0.0) ->
                                        "Remaining in player pool: ${PrizeCalculator.formatNakfaCompact(remainingNakfa)}"
                                    else -> null
                                }
                                if (statusSubtext != null) {
                                    Text(
                                        text = statusSubtext,
                                        fontSize = 11.sp,
                                        fontWeight = if (isOver100Percent || isOverPlayerPoolNakfa) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isOver100Percent || isOverPlayerPoolNakfa) bannerAccent else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        // Mode Toggle: Nakfa (Nfk) vs Percent (%)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = !isPercentInputMode,
                                onClick = {
                                    tempPrizeMode = PrizePools.MODE_NAKFA
                                    tempAdminTake = tempAdminTake.filter { it.isDigit() }
                                },
                                label = {
                                    Text(
                                        "Nakfa (Nfk)",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_prize_mode_nakfa")
                            )
                            FilterChip(
                                selected = isPercentInputMode,
                                onClick = { tempPrizeMode = PrizePools.MODE_PERCENT },
                                label = {
                                    Text(
                                        "Percent (%)",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_prize_mode_percent")
                            )
                        }

                        // Admin Take Input Row (Private — never shown in User App)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f),
                                    shape = CircleShape,
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Payments,
                                            contentDescription = "Admin Take",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(1.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "Admin Take",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Surface(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = "PRIVATE",
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = adminTakeSubtitle,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                AdminCompactNumberField(
                                    value = tempAdminTake,
                                    onValueChange = { tempAdminTake = it },
                                    isPercentMode = isPercentInputMode,
                                    inputTestTag = "admin_prize_take_input"
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AdminPrizeTierInputRow(
                                rankNumber = 1,
                                placeLabel = "1st Place",
                                badgeColor = Color(0xFFD4AF37),
                                badgeTextColor = Color.Black,
                                value = tempFirst,
                                onValueChange = { tempFirst = it },
                                grossTotal = effectiveGrossTotal,
                                totalCollected = totalCollectedNfk,
                                isPercentMode = isPercentInputMode,
                                inputTestTag = "admin_prize_1st_input"
                            )
                            AdminPrizeTierInputRow(
                                rankNumber = 2,
                                placeLabel = "2nd Place",
                                badgeColor = Color(0xFF94A3B8),
                                badgeTextColor = Color.Black,
                                value = tempSecond,
                                onValueChange = { tempSecond = it },
                                grossTotal = effectiveGrossTotal,
                                totalCollected = totalCollectedNfk,
                                isPercentMode = isPercentInputMode,
                                inputTestTag = "admin_prize_2nd_input"
                            )
                            AdminPrizeTierInputRow(
                                rankNumber = 3,
                                placeLabel = "3rd Place",
                                badgeColor = Color(0xFFB87333),
                                badgeTextColor = Color.White,
                                value = tempThird,
                                onValueChange = { tempThird = it },
                                grossTotal = effectiveGrossTotal,
                                totalCollected = totalCollectedNfk,
                                isPercentMode = isPercentInputMode,
                                inputTestTag = "admin_prize_3rd_input"
                            )
                            AdminPrizeTierInputRow(
                                rankNumber = 4,
                                placeLabel = "4th Place",
                                badgeColor = MaterialTheme.colorScheme.surfaceVariant,
                                badgeTextColor = MaterialTheme.colorScheme.onSurface,
                                value = tempFourth,
                                onValueChange = { tempFourth = it },
                                grossTotal = effectiveGrossTotal,
                                totalCollected = totalCollectedNfk,
                                isPercentMode = isPercentInputMode,
                                inputTestTag = "admin_prize_4th_input"
                            )
                            AdminPrizeTierInputRow(
                                rankNumber = 5,
                                placeLabel = "5th Place",
                                badgeColor = MaterialTheme.colorScheme.surfaceVariant,
                                badgeTextColor = MaterialTheme.colorScheme.onSurface,
                                value = tempFifth,
                                onValueChange = { tempFifth = it },
                                grossTotal = effectiveGrossTotal,
                                totalCollected = totalCollectedNfk,
                                isPercentMode = isPercentInputMode,
                                inputTestTag = "admin_prize_5th_input"
                            )
                        }

                        Text(
                            text = "User app displays each place's % of total collected ($effectiveEntryFee Nfk × players). Admin Take is private and never shown to users.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    tempFirst = ""
                                    tempSecond = ""
                                    tempThird = ""
                                    tempFourth = ""
                                    tempFifth = ""
                                    tempAdminTake = ""
                                },
                                enabled = hasAnyText,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_clear_prizes_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Clear", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                            Button(
                                onClick = {
                                    showConfirmDialog = true
                                },
                                enabled = !isOver100Percent,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_save_prizes_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save Prizes", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            item(key = "admin_standings_actions_bar") {
                val totalPredictors = rankedLeaderboard.size

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_standings_share_export_card"),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Game #$selectedMatchweek Standings",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "$totalPredictors players",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_standings_compact_actions_row"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = {
                                    coroutineScope.launch {
                                        if (hasUnsavedPrizeEdits) {
                                            viewModel.setPrizes(tempFirst, tempSecond, tempThird, tempFourth, tempFifth, tempPrizeMode, tempAdminTake)
                                        }
                                        val payloadJson = viewModel.generateGameweekSyncJsonPayload(requirePrizes = false)
                                        if (payloadJson != null) {
                                            val mw = selectedMatchweek
                                            pendingStandingsFncExport = com.example.footballpredict.admin.util.PendingAdminFncExport(
                                                kind = com.example.footballpredict.admin.util.UsbTransferHelper.ExportKind.STANDINGS,
                                                matchweek = mw,
                                                suggestedFileName = "FootballPredict_Game${mw}_StandingsAndResults.fnc",
                                                payloadJson = payloadJson,
                                                onShareViaChooser = {
                                                    coroutineScope.launch {
                                                        val uri = viewModel.generateGameweekSyncJsonFile(context)
                                                        if (uri != null) {
                                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                                type = "application/json"
                                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                            }
                                                            context.startActivity(Intent.createChooser(intent, "Share Standings & Results FNC File via Quick Share"))
                                                        } else {
                                                            snackbarHostState.showAutoDismissSnackbar("Unable to prepare Standings & Results .fnc file.")
                                                        }
                                                    }
                                                }
                                            )
                                        } else {
                                            snackbarHostState.showAutoDismissSnackbar("Unable to prepare Standings & Results .fnc file.")
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_share_standings_fnc_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Icon(Icons.Default.Share, contentDescription = "Share Standings FNC", modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Share FNC",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            com.example.footballpredict.admin.util.AdminExportDestinationDialog(
                                pendingExport = pendingStandingsFncExport,
                                onDismiss = { pendingStandingsFncExport = null },
                                onResultMessage = { msg ->
                                    coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
                                }
                            )

                            FilledTonalButton(
                                onClick = {
                                    coroutineScope.launch {
                                        if (hasUnsavedPrizeEdits) {
                                            viewModel.setPrizes(tempFirst, tempSecond, tempThird, tempFourth, tempFifth, tempPrizeMode, tempAdminTake)
                                        }
                                        val effectiveP1 = if (hasUnsavedPrizeEdits) tempFirst else firstPrize
                                        val effectiveP2 = if (hasUnsavedPrizeEdits) tempSecond else secondPrize
                                        val effectiveP3 = if (hasUnsavedPrizeEdits) tempThird else thirdPrize
                                        val effectiveP4 = if (hasUnsavedPrizeEdits) tempFourth else fourthPrize
                                        val effectiveP5 = if (hasUnsavedPrizeEdits) tempFifth else fifthPrize
                                        val effectiveMode = if (hasUnsavedPrizeEdits) tempPrizeMode else prizeMode
                                        val uri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                            val fullLeaderboard = if (rankedLeaderboard.size >= allPredictions.size && rankedLeaderboard.isNotEmpty()) {
                                                rankedLeaderboard
                                            } else {
                                                AdminViewModel.computeRankedStandings(allPredictions, currentMatchResults)
                                            }
                                            PdfGenerator.generateStandingsPdf(
                                                context = context,
                                                matchweek = selectedMatchweek,
                                                leaderboard = fullLeaderboard,
                                                firstPrize = effectiveP1,
                                                secondPrize = effectiveP2,
                                                thirdPrize = effectiveP3,
                                                fourthPrize = effectiveP4,
                                                fifthPrize = effectiveP5,
                                                prizeMode = effectiveMode
                                            )
                                        }
                                        uri?.let {
                                            viewModel.markStandingsPdfSaved()
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "application/pdf"
                                                putExtra(Intent.EXTRA_STREAM, it)
                                                putExtra(Intent.EXTRA_SUBJECT, "Game_${selectedMatchweek}_Standings.pdf")
                                                clipData = android.content.ClipData.newRawUri("Standings PDF", it)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Share Standings PDF"))
                                        } ?: snackbarHostState.showAutoDismissSnackbar("Unable to export Standings PDF file.")
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_export_standings_pdf_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                )
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = "Export Standings PDF", modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Export PDF",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            FilledTonalButton(
                                onClick = {
                                    coroutineScope.launch {
                                        if (hasUnsavedPrizeEdits) {
                                            viewModel.setPrizes(tempFirst, tempSecond, tempThird, tempFourth, tempFifth, tempPrizeMode, tempAdminTake)
                                        }
                                        val payload = viewModel.generateGameweekSyncJsonPayload(requirePrizes = false)?.toString()
                                        if (payload != null) {
                                            wifiStandingsPayload = payload
                                        } else {
                                            snackbarHostState.showAutoDismissSnackbar("Unable to prepare standings payload.")
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_share_standings_wifi_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                )
                            ) {
                                Icon(Icons.Default.Wifi, contentDescription = "Share Standings via Wi-Fi Direct", modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Wi-Fi",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (rankedLeaderboard.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No participant predictions received yet.\nPublish fixtures and receive predictions to calculate standings!",
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
            } else {
                item {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search standings by username or rank (#1)...") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = "Search standings"
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.testTag("admin_standings_search_clear")
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_standings_search_input")
                    )
                }

                if (searchQuery.isNotBlank()) {
                    item {
                        Text(
                            text = "Showing ${filteredLeaderboard.size} of ${rankedLeaderboard.size} participants",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("admin_standings_search_count")
                        )
                    }
                }

                if (topFive.isNotEmpty() && searchQuery.isBlank()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "TOP WINNERS (TOP 5)",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    letterSpacing = 0.8.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                androidx.compose.foundation.lazy.LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    items(topFive) { pair ->
                                        val rank = pair.first
                                        val row = pair.second
                                        val share = sharesByRank[rank] ?: 0.0
                                        val badgeColor = when (rank) {
                                            1 -> Color(0xFFD4AF37)
                                            2 -> Color(0xFF94A3B8)
                                            3 -> Color(0xFFB87333)
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        }
                                        val prizeLabel = if (share > 0.0) {
                                            PrizeCalculator.formatShareBadge(share, savedPools.isPercentMode)
                                        } else {
                                            if (savedPools.isPercentMode) "0%" else "0.00 Nfk"
                                        }
                                        AdminPodiumItem(rank = rank, row = row, prize = prizeLabel, badgeColor = badgeColor, prizeColor = rowPrizeColor)
                                    }
                                }
                            }
                        }
                    }
                }

                // Slim 1-line accuracy legend
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_standings_legend_bar")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AdminAccuracyLegendDot(Color(0xFF15803D), "Exact +3")
                            AdminAccuracyLegendDot(Color(0xFF7C3AED), "Margin +2")
                            AdminAccuracyLegendDot(Color(0xFFD97706), "Out +1")
                            AdminAccuracyLegendDot(Color(0xFFE11D48), "Miss 0")
                        }
                    }
                }

                if (filteredLeaderboard.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp)
                                .testTag("admin_standings_search_empty"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No participants match \"$searchQuery\".",
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }

                items(
                    items = filteredLeaderboard,
                    key = { pair -> "${pair.first}_${pair.second.deviceId}_${pair.second.username}" },
                    contentType = { "admin_standing_row" }
                ) { pair ->
                    val rank = pair.first
                    val item = pair.second
                    val rowKey = "${item.deviceId}_${item.username}"
                    val isExpanded = expandedUserKey == rowKey

                    val cardBorder = when (rank) {
                        1 -> BorderStroke(1.5.dp, Color(0xFFD4AF37).copy(alpha = 0.85f)) // Refined Gold
                        2 -> BorderStroke(1.5.dp, Color(0xFF94A3B8).copy(alpha = 0.85f)) // Refined Silver
                        3 -> BorderStroke(1.5.dp, Color(0xFFB87333).copy(alpha = 0.85f)) // Refined Bronze
                        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_standings_row_${item.username}")
                            .clickable {
                                expandedUserKey = if (isExpanded) null else rowKey
                            },
                        shape = RoundedCornerShape(16.dp),
                        border = cardBorder,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = if (rank in 1..3) 3.dp else 1.dp)
                    ) {
                        val shareNearPoints = sharesByRank[rank] ?: 0.0
                        val rankBadgeColor = when (rank) {
                            1 -> Color(0xFFD4AF37)
                            2 -> Color(0xFF94A3B8)
                            3 -> Color(0xFFB87333)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                        val rankTextColor = when (rank) {
                            1, 2 -> Color.Black
                            3 -> Color.White
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        val prizeShareLabel = if (shareNearPoints > 0.0) {
                            PrizeCalculator.formatShareBadge(shareNearPoints, savedPools.isPercentMode)
                        } else {
                            ""
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                                // Row 1: Rank badge + Username (+ Points & Prize on wide screens) + Chevron (matches User app)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        color = rankBadgeColor,
                                        shape = CircleShape,
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "#$rank",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = if (rank >= 100) 10.sp else 12.sp,
                                                color = rankTextColor,
                                                maxLines = 1,
                                                softWrap = false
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
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (item.isDuplicateUsername) {
                                            val dupTint = if (isDarkRowSurface) Color(0xFFFBBF24) else Color(0xFFB45309)
                                            Surface(
                                                color = dupTint.copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(6.dp),
                                                border = BorderStroke(1.dp, dupTint.copy(alpha = 0.35f))
                                            ) {
                                                Text(
                                                    text = "DUP • ${item.deviceId.takeLast(4).uppercase()}",
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = dupTint,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (isWideRow) {
                                        AdminPointsAndPrizeRow(
                                            points = item.points,
                                            prizeShareLabel = prizeShareLabel,
                                            username = item.username,
                                            rowPrizeColor = rowPrizeColor,
                                            onPrizeClick = {
                                                expandedUserKey = rowKey
                                                coroutineScope.launch {
                                                    snackbarHostState.showAutoDismissSnackbar(
                                                        "${item.username} • #$rank • $prizeShareLabel"
                                                    )
                                                }
                                            }
                                        )
                                    }

                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        contentDescription = if (isExpanded) "Collapse breakdown" else "Expand breakdown",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                // Row 2: Points + Prize on the left, subtle tonal accuracy chips on the right (matches User app)
                                if (!isWideRow) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AdminPointsAndPrizeRow(
                                            points = item.points,
                                            prizeShareLabel = prizeShareLabel,
                                            username = item.username,
                                            rowPrizeColor = rowPrizeColor,
                                            onPrizeClick = {
                                                expandedUserKey = rowKey
                                                coroutineScope.launch {
                                                    snackbarHostState.showAutoDismissSnackbar(
                                                        "${item.username} • #$rank • $prizeShareLabel"
                                                    )
                                                }
                                            }
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AdminAccuracyStatChip("EX:${item.exact}", Color(0xFF15803D), isDarkRowSurface)
                                            AdminAccuracyStatChip("MG:${item.margin}", Color(0xFF7C3AED), isDarkRowSurface)
                                            AdminAccuracyStatChip("OT:${item.outcome}", Color(0xFFD97706), isDarkRowSurface)
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AdminAccuracyStatChip("EX: ${item.exact}", Color(0xFF15803D), isDarkRowSurface)
                                        AdminAccuracyStatChip("MG: ${item.margin}", Color(0xFF7C3AED), isDarkRowSurface)
                                        AdminAccuracyStatChip("OT: ${item.outcome}", Color(0xFFD97706), isDarkRowSurface)
                                    }
                                }

                                if (isExpanded) {
                                    val expandedPredRows = remember(rowKey, item.predictionsJson, matchResultsMap, fixturesById, fixtures) {
                                        parseAdminPredictionBreakdownRows(
                                            predictionsJson = item.predictionsJson,
                                            matchResultsMap = matchResultsMap,
                                            fixturesById = fixturesById,
                                            fixtures = fixtures
                                        )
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

                                        expandedPredRows.forEachIndexed { idx, rowData ->
                                            AdminMatchBreakdownBar(
                                                rowData = rowData,
                                                username = item.username,
                                                index = idx,
                                                isDark = isDarkRowSurface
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

    if (showConfirmDialog) {
        val isPctConfirm = tempPrizeMode == PrizePools.MODE_PERCENT
        val p1 = tempFirst.toDoubleOrNull() ?: 0.0
        val p2 = tempSecond.toDoubleOrNull() ?: 0.0
        val p3 = tempThird.toDoubleOrNull() ?: 0.0
        val p4 = tempFourth.toDoubleOrNull() ?: 0.0
        val p5 = tempFifth.toDoubleOrNull() ?: 0.0
        val confirmTake = tempAdminTake.toDoubleOrNull() ?: 0.0
        val confirmTotal = p1 + p2 + p3 + p4 + p5
        val confirmGross = if (isPctConfirm) 100.0 else maxOf(totalCollectedNfk, confirmTotal + confirmTake)
        val confirmTiers = listOf(
            Triple(1, "1st Place", p1) to Pair(Color(0xFFEAB308), Color.Black),
            Triple(2, "2nd Place", p2) to Pair(Color(0xFF94A3B8), Color.Black),
            Triple(3, "3rd Place", p3) to Pair(Color(0xFFB87333), Color.White),
            Triple(4, "4th Place", p4) to Pair(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface),
            Triple(5, "5th Place", p5) to Pair(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface)
        )
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.EmojiEvents,
                    contentDescription = null,
                    tint = Color(0xFFD97706)
                )
            },
            title = { Text("Confirm Prize Pool", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Review Game #$selectedMatchweek breakdown ($enteredUsersCount players × $effectiveEntryFee Nfk).",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Total Collected",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = PrizeCalculator.formatNakfaCompact(totalCollectedNfk),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            if (confirmTake > 0.0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Admin Take (Private)",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    val takeLabel = if (isPctConfirm) {
                                        if (totalCollectedNfk > 0.0) {
                                            "${PrizeCalculator.formatPercent(confirmTake)} (${PrizeCalculator.formatNakfaCompact(totalCollectedNfk * confirmTake / 100.0)})"
                                        } else {
                                            PrizeCalculator.formatPercent(confirmTake)
                                        }
                                    } else {
                                        val takePct = if (confirmGross > 0.0) confirmTake * 100.0 / confirmGross else 0.0
                                        "${PrizeCalculator.formatNakfaCompact(confirmTake)} (${PrizeCalculator.formatPercent(takePct)})"
                                    }
                                    Text(
                                        text = takeLabel,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                    confirmTiers.forEach { (tier, colors) ->
                        val (rankNum, label, amount) = tier
                        val (bg, fg) = colors
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(color = bg, shape = CircleShape, modifier = Modifier.size(24.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("$rankNum", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = fg, maxLines = 1, softWrap = false)
                                    }
                                }
                                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                            val tierText = when {
                                isPctConfirm && amount > 0.0 && totalCollectedNfk > 0.0 ->
                                    "${PrizeCalculator.formatPercent(amount)} (${PrizeCalculator.formatNakfaCompact(totalCollectedNfk * amount / 100.0)})"
                                isPctConfirm -> PrizeCalculator.formatPercent(amount)
                                amount > 0.0 && confirmGross > 0.0 ->
                                    "${PrizeCalculator.formatNakfaCompact(amount)} (${PrizeCalculator.formatPercent(amount * 100.0 / confirmGross)})"
                                else -> PrizeCalculator.formatNakfaCompact(amount)
                            }
                            Text(
                                text = tierText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (amount > 0.0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Player Prizes",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val totalText = if (isPctConfirm) {
                            PrizeCalculator.formatPercent(confirmTotal)
                        } else if (confirmTotal > 0.0 && confirmGross > 0.0) {
                            "${PrizeCalculator.formatNakfaCompact(confirmTotal)} (${PrizeCalculator.formatPercent(confirmTotal * 100.0 / confirmGross)})"
                        } else {
                            PrizeCalculator.formatNakfaCompact(confirmTotal)
                        }
                        Text(
                            text = totalText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setPrizes(tempFirst, tempSecond, tempThird, tempFourth, tempFifth, tempPrizeMode, tempAdminTake)
                        showConfirmDialog = false
                        coroutineScope.launch {
                            snackbarHostState.showAutoDismissSnackbar("Prizes saved for Game #$selectedMatchweek!")
                        }
                    },
                    modifier = Modifier.testTag("admin_confirm_save_prizes_button")
                ) {
                    Text("Save Prizes", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    wifiStandingsPayload?.let { payload ->
        com.example.footballpredict.admin.util.AdminWifiDirectSendDialog(
            title = "Send Standings via Wi-Fi Direct",
            subtitle = "Send Game #$selectedMatchweek standings, results, and all picks directly to participant devices (locks user predictions).",
            payloadJson = payload,
            onDismiss = { wifiStandingsPayload = null },
            onSentSuccess = { msg ->
                coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
            }
        )
    }
}

@Composable
private fun AdminMatchBreakdownBar(
    rowData: AdminMatchBreakdownRow,
    username: String,
    index: Int,
    isDark: Boolean
) {
    val actualText = when {
        rowData.isCanceled -> stringResource(R.string.match_breakdown_canceled_badge)
        rowData.actualHome != null && rowData.actualAway != null -> "${rowData.actualHome}-${rowData.actualAway}"
        else -> "---"
    }
    val pickText = if (rowData.predHome == rowData.predAway) {
        "${rowData.predHome} - ${rowData.predAway} ${stringResource(R.string.match_breakdown_draw_suffix)}"
    } else {
        "${rowData.predHome} - ${rowData.predAway}"
    }

    val badgeLabel = when (rowData.accuracyType) {
        ScoringCalculator.AccuracyType.EXACT -> stringResource(R.string.match_breakdown_exact_badge)
        ScoringCalculator.AccuracyType.MARGIN -> stringResource(R.string.match_breakdown_margin_badge)
        ScoringCalculator.AccuracyType.OUTCOME -> if (rowData.predHome == rowData.predAway) {
            stringResource(R.string.match_breakdown_draw_badge)
        } else {
            stringResource(R.string.match_breakdown_winner_badge)
        }
        ScoringCalculator.AccuracyType.MISS -> stringResource(R.string.match_breakdown_miss_badge)
        ScoringCalculator.AccuracyType.CANCELED -> stringResource(R.string.match_breakdown_canceled_badge)
        null -> stringResource(R.string.match_breakdown_pending_badge)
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
            .testTag("admin_standings_pred_row_${username}_$index")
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
                    text = stringResource(R.string.match_breakdown_actual_pick, actualText, pickText),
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
                    .testTag("admin_standings_match_badge_${username}_$index")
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
private fun AdminAccuracyLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, CircleShape)
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun AdminAccuracyStatChip(text: String, color: Color, isDark: Boolean = false) {
    val accentText = if (isDark) {
        when (color) {
            Color(0xFF15803D) -> Color(0xFF6EE7B7)
            Color(0xFF7C3AED) -> Color(0xFFC4B5FD)
            Color(0xFFD97706) -> Color(0xFFFCD34D)
            else -> color
        }
    } else {
        color
    }
    Surface(
        color = accentText.copy(alpha = if (isDark) 0.14f else 0.10f),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, accentText.copy(alpha = 0.30f))
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = accentText,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun AdminPointsAndPrizeRow(
    points: Int,
    prizeShareLabel: String,
    username: String,
    rowPrizeColor: Color,
    onPrizeClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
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
                    text = "$points",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "PTS",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (prizeShareLabel.isNotBlank()) {
            Surface(
                onClick = onPrizeClick,
                color = rowPrizeColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, rowPrizeColor.copy(alpha = 0.45f)),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("admin_standings_prize_icon_$username")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = "Prize share: $prizeShareLabel",
                        tint = rowPrizeColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = prizeShareLabel,
                        modifier = Modifier.testTag("admin_standings_prize_$username"),
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false,
                        color = rowPrizeColor
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminCompactNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    isPercentMode: Boolean,
    inputTestTag: String,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    val borderColor = if (isFocused) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val borderWidth = if (isFocused) 1.5.dp else 1.dp

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(borderWidth, borderColor),
        modifier = modifier
            .width(108.dp)
            .heightIn(min = 48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                focusRequester.requestFocus()
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterEnd
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = "0",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        maxLines = 1,
                        softWrap = false
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = { raw ->
                        val cleaned = if (isPercentMode) {
                            val sb = StringBuilder()
                            var dot = false
                            for (c in raw) {
                                if (c.isDigit()) sb.append(c)
                                else if (c == '.' && !dot) {
                                    dot = true
                                    sb.append(c)
                                }
                            }
                            sb.toString()
                        } else {
                            raw.filter { c -> c.isDigit() }
                        }
                        onValueChange(cleaned)
                    },
                    singleLine = true,
                    textStyle = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.End
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (isPercentMode) KeyboardType.Decimal else KeyboardType.Number
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused }
                        .testTag(inputTestTag)
                )
            }
            Text(
                text = if (isPercentMode) "%" else "Nfk",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun AdminPrizeTierInputRow(
    rankNumber: Int,
    placeLabel: String,
    badgeColor: Color,
    badgeTextColor: Color,
    value: String,
    onValueChange: (String) -> Unit,
    grossTotal: Double,
    totalCollected: Double,
    isPercentMode: Boolean,
    inputTestTag: String
) {
    val amount = value.toDoubleOrNull() ?: 0.0
    val shareSubtitle = when {
        isPercentMode && amount > 0.0 && totalCollected > 0.0 -> {
            val nakfaEq = totalCollected * amount / 100.0
            "${PrizeCalculator.formatNakfaCompact(nakfaEq)} • Users get ${PrizeCalculator.formatPercent(amount)}"
        }
        isPercentMode && amount > 0.0 -> "Users get ${PrizeCalculator.formatPercent(amount)} of total"
        !isPercentMode && amount > 0.0 && grossTotal > 0.0 -> {
            val pct = (amount * 100.0) / grossTotal
            "Users get ${PrizeCalculator.formatPercent(pct)} of total"
        }
        else -> "Optional"
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = badgeColor,
                shape = CircleShape,
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "$rankNumber",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        color = badgeTextColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = placeLabel,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = shareSubtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            AdminCompactNumberField(
                value = value,
                onValueChange = onValueChange,
                isPercentMode = isPercentMode,
                inputTestTag = inputTestTag
            )
        }
    }
}

fun calculate1224RanksForRows(list: List<LeaderboardRow>): List<Pair<Int, LeaderboardRow>> =
    PrizeCalculator.sortAndRankLeaderboard(list)

@Composable
fun AdminPodiumItem(
    rank: Int,
    row: LeaderboardRow,
    prize: String,
    badgeColor: Color,
    prizeColor: Color = MaterialTheme.colorScheme.primary
) {
    val badgeTextColor = when (rank) {
        1, 2 -> Color.Black
        3 -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.widthIn(min = 108.dp, max = 142.dp)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                color = badgeColor,
                shape = CircleShape,
                modifier = Modifier.size(32.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("$rank", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = badgeTextColor, maxLines = 1, softWrap = false)
                }
            }
            Text(
                text = "@${row.username}",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${row.points} Pts",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
            Surface(
                color = prizeColor.copy(alpha = 0.12f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, prizeColor.copy(alpha = 0.35f))
            ) {
                Text(
                    text = prize,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = prizeColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminFixturePublisherTab(
    viewModel: AdminViewModel,
    selectedMatchweek: Int,
    allPredictions: List<AdminPredictionEntity>,
    matchResults: List<AdminMatchResultEntity>
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val fixturesList by viewModel.publishedFixtures.collectAsState()
    val isMatchweekLocked by viewModel.isMatchweekLocked.collectAsState()
    val isFixturesPosted by viewModel.isFixturesPosted.collectAsState()
    val isStandingsCalculated by viewModel.isStandingsCalculated.collectAsState()
    val isStandingsPdfSaved by viewModel.isStandingsPdfSaved.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    var showClearConfirmDialog by remember { mutableStateOf(false) }
    var standingsPdfWarningText by remember { mutableStateOf<String?>(null) }
    var showRearrangeDeletePredsDialog by remember { mutableStateOf(false) }
    var showSuggestWarningDialog by remember { mutableStateOf(false) }
    var pendingReorderList by remember { mutableStateOf<List<Map<String, Any>>?>(null) }
    var animatedFixturesBitmaps by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var wifiFixturesPayload by remember { mutableStateOf<String?>(null) }
    var editingTimeFixtureId by remember { mutableStateOf<Int?>(null) }
    var editingTimeValue by remember { mutableStateOf("15:00") }
    var pendingFixturesFncExport by remember { mutableStateOf<com.example.footballpredict.admin.util.PendingAdminFncExport?>(null) }

    val predCountForWeek = remember(allPredictions, selectedMatchweek) {
        allPredictions.count { it.matchweek == selectedMatchweek }
    }
    val hasPredictions = predCountForWeek > 0
    val unfinishedCount = remember(fixturesList, matchResults, selectedMatchweek) {
        if (fixturesList.isEmpty()) 0
        else {
            val resultById = matchResults.associateBy { it.fixtureId }
            fixturesList.indices.count { idx ->
                val fId = (fixturesList[idx]["id"] as? Int) ?: (selectedMatchweek * 100 + idx + 1)
                val res = resultById[fId]
                res == null || res.isPending
            }
        }
    }
    // Fixtures remain editable until Admin posts them or All Picks permanently locks the week
    val isEditBlocked = isMatchweekLocked || isFixturesPosted

    // Drag-to-reorder state (immediate handle capture, scroll-anchored swaps, layout-settle guard against jitter)
    val haptic = LocalHapticFeedback.current
    val listState = rememberLazyListState()
    var containerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val handleCoordsByFixtureId = remember { mutableStateMapOf<Int, LayoutCoordinates>() }
    val localOrderState = remember { mutableStateOf(fixturesList) }
    var localOrder by localOrderState
    var draggedFixtureId by remember { mutableStateOf<Int?>(null) }
    var draggedPointerYInList by remember { mutableStateOf<Float?>(null) }
    var dragStartPointerYInList by remember { mutableStateOf(0f) }
    var dragAnchorInItem by remember { mutableStateOf(24f) }
    var lastSmoothTranslationY by remember { mutableStateOf(0f) }
    var lastOffscreenSwapMs by remember { mutableStateOf(0L) }
    var pendingCommittedIds by remember { mutableStateOf<List<Any?>?>(null) }
    val latestFixtures by rememberUpdatedState(fixturesList)
    val latestHasPredictions by rememberUpdatedState(hasPredictions)
    val latestEditBlocked by rememberUpdatedState(isEditBlocked)
    val latestMatchweekLocked by rememberUpdatedState(isMatchweekLocked)
    val latestFixturesPosted by rememberUpdatedState(isFixturesPosted)

    fun commitReorderedList(committed: List<Map<String, Any>>) {
        val orderChanged = committed.map { it["id"] } != latestFixtures.map { it["id"] }
        if (!orderChanged) return
        if (latestHasPredictions) {
            pendingReorderList = committed
            showRearrangeDeletePredsDialog = true
        } else {
            pendingCommittedIds = committed.map { it["id"] }
            localOrderState.value = committed
            viewModel.updatePublishedFixtures(committed)
        }
    }

    fun moveFixtureStep(fixtureId: Int, delta: Int) {
        if (latestEditBlocked || draggedFixtureId != null) return
        val order = localOrderState.value
        val currentIdx = order.indexOfFirst { (it["id"] as? Int) == fixtureId }
        val targetIdx = currentIdx + delta
        if (currentIdx < 0 || targetIdx !in order.indices) return
        val firstIdx = listState.firstVisibleItemIndex
        val firstOff = listState.firstVisibleItemScrollOffset
        val mutable = order.toMutableList()
        val moved = mutable.removeAt(currentIdx)
        mutable.add(targetIdx, moved)
        localOrderState.value = mutable
        if (currentIdx == 0 || targetIdx == 0 || firstIdx == 0) {
            listState.requestScrollToItem(firstIdx, firstOff)
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        commitReorderedList(mutable)
    }

    fun swapOrderIndices(fromIdx: Int, toIdx: Int) {
        val order = localOrderState.value
        if (fromIdx !in order.indices || toIdx !in order.indices || fromIdx == toIdx) return
        val firstIdx = listState.firstVisibleItemIndex
        val firstOff = listState.firstVisibleItemScrollOffset
        val mutable = order.toMutableList()
        val moved = mutable.removeAt(fromIdx)
        mutable.add(toIdx, moved)
        localOrderState.value = mutable
        // Pin viewport anchor so LazyColumn never teleports when swapping the top visible item
        if (fromIdx == 0 || toIdx == 0 || firstIdx == 0) {
            listState.requestScrollToItem(firstIdx, firstOff)
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun trySwapAtPointer(pointerY: Float, activeId: Int) {
        val order = localOrderState.value
        val currentIdx = order.indexOfFirst { (it["id"] as? Int) == activeId }
        if (currentIdx < 0) return
        val headerCount = if (latestMatchweekLocked || (latestFixturesPosted && order.isNotEmpty())) 1 else 0
        val expectedLazyIndex = headerCount + currentIdx
        val layoutItems = listState.layoutInfo.visibleItemsInfo
        val currentInfo = layoutItems.firstOrNull { it.key == activeId }

        if (currentInfo != null) {
            // Wait until Compose completes layout for the previous swap before evaluating the next swap (eliminates ping-pong jitter)
            if (currentInfo.index != expectedLazyIndex) return

            val desiredTopY = pointerY - dragAnchorInItem
            val desiredCenterY = desiredTopY + currentInfo.size * 0.5f
            val nextId = order.getOrNull(currentIdx + 1)?.get("id") as? Int
            val prevId = order.getOrNull(currentIdx - 1)?.get("id") as? Int
            val nextInfo = layoutItems.firstOrNull { it.key == nextId }
            val prevInfo = layoutItems.firstOrNull { it.key == prevId }

            if (nextInfo != null && nextInfo.index == expectedLazyIndex + 1 && desiredCenterY > nextInfo.offset + nextInfo.size * 0.52f) {
                swapOrderIndices(currentIdx, currentIdx + 1)
            } else if (prevInfo != null && prevInfo.index == expectedLazyIndex - 1 && desiredCenterY < prevInfo.offset + prevInfo.size * 0.48f) {
                swapOrderIndices(currentIdx, currentIdx - 1)
            }
        } else {
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastOffscreenSwapMs < 75L) return
            val visibleFixtureIndices = layoutItems.mapNotNull { info ->
                (info.key as? Int)?.let { id -> order.indexOfFirst { (it["id"] as? Int) == id } }
            }.filter { it >= 0 }
            val firstVisIdx = visibleFixtureIndices.minOrNull()
            val lastVisIdx = visibleFixtureIndices.maxOrNull()
            if (firstVisIdx != null && currentIdx < firstVisIdx && currentIdx + 1 < order.size) {
                lastOffscreenSwapMs = nowMs
                swapOrderIndices(currentIdx, currentIdx + 1)
            } else if (lastVisIdx != null && currentIdx > lastVisIdx && currentIdx - 1 >= 0) {
                lastOffscreenSwapMs = nowMs
                swapOrderIndices(currentIdx, currentIdx - 1)
            }
        }
    }

    LaunchedEffect(fixturesList, draggedFixtureId) {
        if (draggedFixtureId == null) {
            val pending = pendingCommittedIds
            val incomingIds = fixturesList.map { it["id"] }
            if (pending == null || incomingIds == pending) {
                pendingCommittedIds = null
                localOrderState.value = fixturesList
            } else {
                // Allow brief window for atomic DB write to reflect; then sync unconditionally
                delay(350L)
                if (draggedFixtureId == null) {
                    pendingCommittedIds = null
                    localOrderState.value = latestFixtures
                }
            }
        }
    }

    // Smooth auto-scroll when dragging near the top or bottom edge of the LazyColumn
    LaunchedEffect(draggedFixtureId) {
        val activeId = draggedFixtureId ?: return@LaunchedEffect
        while (draggedFixtureId == activeId) {
            val pointerY = draggedPointerYInList
            val info = listState.layoutInfo
            val viewportHeight = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
            if (pointerY != null && viewportHeight > 0f) {
                val edgeZone = (viewportHeight * 0.18f).coerceIn(68f, 150f)
                val scrollDelta = when {
                    pointerY < edgeZone -> -((edgeZone - pointerY) / edgeZone * 20f).coerceIn(5f, 20f)
                    pointerY > viewportHeight - edgeZone -> ((pointerY - (viewportHeight - edgeZone)) / edgeZone * 20f).coerceIn(5f, 20f)
                    else -> 0f
                }
                if (scrollDelta != 0f) {
                    val scrolled = listState.scrollBy(scrollDelta)
                    if (scrolled != 0f) {
                        trySwapAtPointer(pointerY, activeId)
                    }
                }
            }
            delay(16L)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    start = 12.dp,
                    end = 12.dp,
                    bottom = 2.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            var showGameNumberDialog by remember { mutableStateOf(false) }
            var isGeneratingFixturesQr by remember { mutableStateOf(false) }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .clickable {
                            showGameNumberDialog = true
                        }
                        .testTag("admin_active_gw_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Game #$selectedMatchweek",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Change Game Number",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                Button(
                    onClick = {
                        if (isMatchweekLocked) {
                            coroutineScope.launch {
                                snackbarHostState.showAutoDismissSnackbar("Game #$selectedMatchweek is locked after All Picks.")
                            }
                        } else if (isFixturesPosted) {
                            coroutineScope.launch {
                                snackbarHostState.showAutoDismissSnackbar("Tap 'Edit' in the list below before adding new fixtures.")
                            }
                        } else {
                            showAddDialog = true
                        }
                    },
                    enabled = !isEditBlocked,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .testTag("admin_add_match_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Match", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Add Match", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        if (hasPredictions || localOrder.isNotEmpty()) {
                            showSuggestWarningDialog = true
                        } else {
                            viewModel.suggestFixturesFromSchedule(clearExistingPredictions = false)
                        }
                    },
                    enabled = !isEditBlocked,
                    modifier = Modifier
                        .weight(0.85f)
                        .heightIn(min = 38.dp)
                        .testTag("admin_suggest_matches_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.SportsSoccer, contentDescription = "Suggest Fixtures", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Suggest", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }

                OutlinedButton(
                    onClick = {
                        val reasons = mutableListOf<String>()
                        if (hasPredictions) {
                            reasons.add("• $predCountForWeek received prediction(s) will be archived and cleared.")
                        }
                        if (unfinishedCount > 0) {
                            reasons.add("• $unfinishedCount of ${fixturesList.size} match(es) still have Pending results.")
                        }
                        if (fixturesList.isNotEmpty() && !isStandingsCalculated) {
                            reasons.add("• Official Standings have not been calculated yet.")
                        }
                        if (fixturesList.isNotEmpty() && !isStandingsPdfSaved) {
                            reasons.add("• The Standings PDF file has not been saved/exported yet.")
                        }
                        if (reasons.isNotEmpty()) {
                            standingsPdfWarningText = buildString {
                                append("Warning before clearing Game #$selectedMatchweek:\n\n")
                                append(reasons.joinToString("\n"))
                                append("\n\nGo back to calculate Standings & save the PDF first, or clear anyway?")
                            }
                        } else {
                            showClearConfirmDialog = true
                        }
                    },
                    modifier = Modifier
                        .weight(0.95f)
                        .heightIn(min = 38.dp)
                        .testTag("admin_clear_matchweek_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.ClearAll, contentDescription = "Clear & New", modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Clear & New", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { containerCoords = it }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            if (latestEditBlocked) return@awaitEachGesture
                            val cCoords = containerCoords ?: return@awaitEachGesture
                            if (!cCoords.isAttached) return@awaitEachGesture
                            val hitEntry = handleCoordsByFixtureId.entries.firstOrNull { (id, hCoords) ->
                                if (!hCoords.isAttached || localOrderState.value.none { (it["id"] as? Int) == id }) {
                                    false
                                } else {
                                    val box = cCoords.localBoundingBoxOf(hCoords, clipBounds = true)
                                    box.width > 0f && box.height > 0f &&
                                        down.position.x in (box.left - 16f)..(box.right + 2f) &&
                                        down.position.y in (box.top - 10f)..(box.bottom + 10f)
                                }
                            } ?: return@awaitEachGesture

                            // Immediately capture drag when user touches the MOVE grip so LazyColumn never steals or fights the gesture
                            val activeId = hitEntry.key
                            down.consume()
                            val startInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == activeId }
                            dragAnchorInItem = if (startInfo != null) {
                                (down.position.y - startInfo.offset.toFloat())
                                    .coerceIn(8f, (startInfo.size - 8f).coerceAtLeast(16f))
                            } else {
                                24f
                            }
                            dragStartPointerYInList = down.position.y
                            draggedPointerYInList = down.position.y
                            lastSmoothTranslationY = 0f
                            draggedFixtureId = activeId
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: event.changes.firstOrNull()
                                    if (change == null || !change.pressed) {
                                        break
                                    }
                                    change.consume()
                                    val pointerY = change.position.y
                                    draggedPointerYInList = pointerY
                                    trySwapAtPointer(pointerY, activeId)
                                }
                            } finally {
                                draggedFixtureId = null
                                draggedPointerYInList = null
                                lastSmoothTranslationY = 0f
                                commitReorderedList(localOrderState.value)
                            }
                        }
                    }
            ) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = draggedFixtureId == null,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("admin_fixtures_list"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 14.dp)
                ) {
                if (isMatchweekLocked) {
                    item(key = "header_locked_banner") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "Game #$selectedMatchweek permanently locked after All Picks. Enter results in Results tab or use 'Clear & New'.",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                } else if (isFixturesPosted && localOrder.isNotEmpty()) {
                    item(key = "header_posted_notice") {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_fixtures_posted_notice")
                        ) {
                            Text(
                                text = "Matches posted for Game #$selectedMatchweek. Tap 'Edit' at the bottom of the list to make changes.",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }

                if (localOrder.isEmpty()) {
                    item(key = "empty_fixtures_card") {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.SportsSoccer, contentDescription = null, modifier = Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "No Matches Added Yet",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Tap 'Suggest' to auto-populate Premier League fixtures or 'Add Match' to enter any Game Number.",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(
                                    onClick = {
                                        if (hasPredictions) {
                                            showSuggestWarningDialog = true
                                        } else {
                                            viewModel.suggestFixturesFromSchedule(clearExistingPredictions = false)
                                        }
                                    },
                                    enabled = !isEditBlocked,
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.heightIn(min = 38.dp).testTag("admin_suggest_empty_button")
                                ) {
                                    Icon(Icons.Default.SportsSoccer, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Suggest Based on System Date", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                } else {

                    itemsIndexed(localOrder, key = { idx, f -> (f["id"] as? Int) ?: idx }) { index, fixture ->
                        val fixtureId = (fixture["id"] as? Int) ?: (selectedMatchweek * 100 + index + 1)
                        var homeName by remember(fixtureId, fixture["homeTeamName"]) { mutableStateOf(fixture["homeTeamName"].toString()) }
                        var awayName by remember(fixtureId, fixture["awayTeamName"]) { mutableStateOf(fixture["awayTeamName"].toString()) }
                        var fixtureDate by remember(fixtureId, fixture["date"]) {
                            mutableStateOf((fixture["date"] as? String)?.ifBlank { buildSystemDateOptions().first().first } ?: buildSystemDateOptions().first().first)
                        }
                        var fixtureTime by remember(fixtureId, fixture["time"]) {
                            mutableStateOf((fixture["time"] as? String)?.ifBlank { "15:00" } ?: "15:00")
                        }
                        val itemLeague = (fixture["league"] as? String) ?: "Premier League"
                        val isDragging = draggedFixtureId == fixtureId
                        DisposableEffect(fixtureId) {
                            onDispose { handleCoordsByFixtureId.remove(fixtureId) }
                        }

                        val expectedLazyIndex = (if (isMatchweekLocked || (isFixturesPosted && localOrder.isNotEmpty())) 1 else 0) + index

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (!isDragging) Modifier.animateItem() else Modifier)
                                .zIndex(if (isDragging) 2f else 0f)
                                .graphicsLayer {
                                    val ptrY = draggedPointerYInList
                                    if (isDragging && ptrY != null) {
                                        val currentInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == fixtureId }
                                        val targetY = if (currentInfo != null && currentInfo.index == expectedLazyIndex) {
                                            (ptrY - dragAnchorInItem) - currentInfo.offset.toFloat()
                                        } else {
                                            lastSmoothTranslationY
                                        }
                                        lastSmoothTranslationY = targetY
                                        translationY = targetY
                                        scaleX = 1.02f
                                        scaleY = 1.02f
                                        alpha = 0.96f
                                    } else {
                                        translationY = 0f
                                        scaleX = 1f
                                        scaleY = 1f
                                        alpha = 1f
                                    }
                                }
                                .testTag("admin_fixture_card_$fixtureId"),
                            elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 10.dp else 1.dp),
                            border = if (isDragging) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // Compact Top Meta Row: Drag Handle, Up/Down Arrows, Status, League, Delete
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (!isEditBlocked) {
                                            Box(
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .widthIn(min = 66.dp)
                                                    .background(
                                                        if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                                                        RoundedCornerShape(10.dp)
                                                    )
                                                    .padding(horizontal = 7.dp)
                                                    .onGloballyPositioned { coords ->
                                                        if (!isDragging && coords.isAttached) {
                                                            handleCoordsByFixtureId[fixtureId] = coords
                                                        }
                                                    }
                                                    .testTag("fixture_drag_handle_$fixtureId"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                                ) {
                                                    Icon(
                                                        Icons.Default.DragIndicator,
                                                        contentDescription = "Drag to Reorder Match",
                                                        tint = if (isDragging) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Text(
                                                        text = "MOVE",
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (isDragging) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                }
                                            }

                                            if (localOrder.size > 1) {
                                                IconButton(
                                                    onClick = { moveFixtureStep(fixtureId, -1) },
                                                    enabled = index > 0 && draggedFixtureId == null,
                                                    modifier = Modifier
                                                        .testTag("fixture_move_up_$fixtureId")
                                                ) {
                                                    Icon(
                                                        Icons.Default.KeyboardArrowUp,
                                                        contentDescription = "Move Match Up",
                                                        tint = if (index > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { moveFixtureStep(fixtureId, 1) },
                                                    enabled = index < localOrder.lastIndex && draggedFixtureId == null,
                                                    modifier = Modifier
                                                        .testTag("fixture_move_down_$fixtureId")
                                                ) {
                                                    Icon(
                                                        Icons.Default.KeyboardArrowDown,
                                                        contentDescription = "Move Match Down",
                                                        tint = if (index < localOrder.lastIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        } else if (isFixturesPosted && !isMatchweekLocked) {
                                            Box(
                                                modifier = Modifier
                                                    .height(48.dp)
                                                    .clickable {
                                                        coroutineScope.launch {
                                                            snackbarHostState.showAutoDismissSnackbar("Tap 'Edit' at the bottom of the list first to drag & reorder matches.")
                                                        }
                                                    }
                                                    .background(
                                                        MaterialTheme.colorScheme.surfaceVariant,
                                                        RoundedCornerShape(10.dp)
                                                    )
                                                    .padding(horizontal = 8.dp)
                                                    .testTag("fixture_drag_locked_$fixtureId"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Default.DragIndicator,
                                                    contentDescription = "Tap Edit to Reorder",
                                                    tint = MaterialTheme.colorScheme.outline,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }

                                        val isDarkFix = MaterialTheme.colorScheme.background.luminance() < 0.5f
                                        val editableAccent = if (isDarkFix) Color(0xFF34D399) else Color(0xFF15803D)
                                        Surface(
                                            color = when {
                                                isMatchweekLocked -> MaterialTheme.colorScheme.errorContainer
                                                isFixturesPosted -> MaterialTheme.colorScheme.primaryContainer
                                                else -> editableAccent.copy(alpha = 0.16f)
                                            },
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = when {
                                                    isMatchweekLocked -> "LOCKED"
                                                    isFixturesPosted -> "POSTED"
                                                    else -> "EDITABLE"
                                                },
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                color = when {
                                                    isMatchweekLocked -> MaterialTheme.colorScheme.onErrorContainer
                                                    isFixturesPosted -> MaterialTheme.colorScheme.onPrimaryContainer
                                                    else -> editableAccent
                                                },
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }

                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.weight(1f, fill = false)
                                        ) {
                                            Text(
                                                text = itemLeague.uppercase(),
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = {
                                            if (isEditBlocked) {
                                                coroutineScope.launch {
                                                    val reason = if (isMatchweekLocked) {
                                                        "Cannot delete fixtures after All Picks lock!"
                                                    } else {
                                                        "Tap 'Edit' in the list below first to delete a match."
                                                    }
                                                    snackbarHostState.showAutoDismissSnackbar(reason)
                                                }
                                            } else {
                                                viewModel.deleteMatchFixture(fixtureId)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = "Delete",
                                            modifier = Modifier.size(18.dp),
                                            tint = if (isEditBlocked) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.error
                                        )
                                    }
                                }

                                // Compact Teams Row (logos + selectors side-by-side)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    TeamLogo(teamName = homeName, league = itemLeague, modifier = Modifier.size(26.dp))
                                    Box(modifier = Modifier.weight(1f)) {
                                        TeamDropdownSelector(
                                            label = "Home",
                                            selectedTeam = homeName,
                                            selectedLeague = itemLeague,
                                            enabled = !isEditBlocked,
                                            onTeamSelected = { team, _ ->
                                                if (!isEditBlocked) {
                                                    homeName = team
                                                    viewModel.updateMatchFixture(fixtureId, homeTeamName = team)
                                                }
                                            },
                                            onCustomTeamEntered = { team ->
                                                if (!isEditBlocked) {
                                                    homeName = team
                                                    viewModel.updateMatchFixture(fixtureId, homeTeamName = team)
                                                }
                                            }
                                        )
                                    }
                                    Text(
                                        text = "vs",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                    Box(modifier = Modifier.weight(1f)) {
                                        TeamDropdownSelector(
                                            label = "Away",
                                            selectedTeam = awayName,
                                            selectedLeague = itemLeague,
                                            enabled = !isEditBlocked,
                                            onTeamSelected = { team, _ ->
                                                if (!isEditBlocked) {
                                                    awayName = team
                                                    viewModel.updateMatchFixture(fixtureId, awayTeamName = team)
                                                }
                                            },
                                            onCustomTeamEntered = { team ->
                                                if (!isEditBlocked) {
                                                    awayName = team
                                                    viewModel.updateMatchFixture(fixtureId, awayTeamName = team)
                                                }
                                            }
                                        )
                                    }
                                    TeamLogo(teamName = awayName, league = itemLeague, modifier = Modifier.size(26.dp))
                                }

                                // Compact Date + Kickoff Time Button Row (Time stepper opens in clean modal)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(modifier = Modifier.weight(1.25f)) {
                                        SystemDateDropdownSelector(
                                            selectedDate = fixtureDate,
                                            enabled = !isEditBlocked,
                                            label = "Date",
                                            onDateSelected = { pickedDate ->
                                                fixtureDate = pickedDate
                                                viewModel.updateMatchFixture(fixtureId, date = pickedDate, time = fixtureTime)
                                            }
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            editingTimeFixtureId = fixtureId
                                            editingTimeValue = fixtureTime
                                        },
                                        enabled = !isEditBlocked,
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(0.95f)
                                            .heightIn(min = 48.dp)
                                            .testTag("fixture_time_button_$fixtureId")
                                    ) {
                                        Icon(
                                            Icons.Default.Schedule,
                                            contentDescription = "Edit Kickoff Time",
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "$fixtureTime GMT+3",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Post Matches / Edit & Share buttons docked inside the scrollable LazyColumn
                    item(key = "fixtures_footer_actions") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isDarkFooter = MaterialTheme.colorScheme.background.luminance() < 0.5f
                            val editAccent = if (isDarkFooter) Color(0xFFFBBF24) else Color(0xFFB45309)
                            Button(
                                onClick = {
                                    if (isFixturesPosted) {
                                        if (hasPredictions) {
                                            pendingReorderList = null
                                            showRearrangeDeletePredsDialog = true
                                        } else {
                                            viewModel.setFixturesPosted(false)
                                        }
                                    } else {
                                        if (localOrder.map { it["id"] } != fixturesList.map { it["id"] }) {
                                            if (hasPredictions) {
                                                pendingReorderList = localOrder
                                                showRearrangeDeletePredsDialog = true
                                            } else {
                                                viewModel.updatePublishedFixtures(localOrder)
                                                viewModel.setFixturesPosted(true)
                                            }
                                        } else {
                                            viewModel.setFixturesPosted(true)
                                        }
                                    }
                                },
                                enabled = !isMatchweekLocked && localOrder.isNotEmpty(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_post_edit_matches_button"),
                                shape = RoundedCornerShape(12.dp),
                                border = if (isFixturesPosted) BorderStroke(1.dp, editAccent.copy(alpha = 0.45f)) else null,
                                colors = if (isFixturesPosted) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = editAccent.copy(alpha = 0.16f),
                                        contentColor = editAccent
                                    )
                                } else {
                                    ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            ) {
                                Icon(
                                    imageVector = if (isFixturesPosted) Icons.Default.Edit else Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isFixturesPosted) "Edit" else "Post Matches",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        coroutineScope.launch {
                                            val mw = selectedMatchweek
                                            val snapshotOrder = localOrder.toList()
                                            val payloadJson = viewModel.generateGameweekFixturesJsonPayload(snapshotOrder)
                                            pendingFixturesFncExport = com.example.footballpredict.admin.util.PendingAdminFncExport(
                                                kind = com.example.footballpredict.admin.util.UsbTransferHelper.ExportKind.MATCHES,
                                                matchweek = mw,
                                                suggestedFileName = "FootballPredict_Game${mw}_Fixtures.fnc",
                                                payloadJson = payloadJson,
                                                onShareViaChooser = {
                                                    coroutineScope.launch {
                                                        val uri = viewModel.generateGameweekFixturesJsonFile(context, snapshotOrder)
                                                        uri?.let {
                                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                                type = "*/*"
                                                                putExtra(Intent.EXTRA_STREAM, it)
                                                                putExtra(Intent.EXTRA_SUBJECT, "FootballPredict_Game${mw}_Fixtures.fnc")
                                                                clipData = android.content.ClipData.newRawUri("Fixtures FNC", it)
                                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                            }
                                                            context.startActivity(Intent.createChooser(intent, "Share Matches FNC File via Quick Share"))
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    },
                                    enabled = localOrder.isNotEmpty(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_export_matches_fnc_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("FNC File", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }

                                com.example.footballpredict.admin.util.AdminExportDestinationDialog(
                                    pendingExport = pendingFixturesFncExport,
                                    onDismiss = { pendingFixturesFncExport = null },
                                    onResultMessage = { msg ->
                                        coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
                                    }
                                )

                                FilledTonalButton(
                                    onClick = {
                                        coroutineScope.launch {
                                            isGeneratingFixturesQr = true
                                            try {
                                                animatedFixturesBitmaps = viewModel.generateGameweekFixturesAnimatedQrBitmaps(localOrder)
                                            } finally {
                                                isGeneratingFixturesQr = false
                                            }
                                        }
                                    },
                                    enabled = localOrder.isNotEmpty() && !isGeneratingFixturesQr,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_share_fixtures_qr_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    )
                                ) {
                                    if (isGeneratingFixturesQr) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("...", fontSize = 11.sp, maxLines = 1)
                                    } else {
                                        Icon(Icons.Default.QrCode, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("QR Code", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }

                                FilledTonalButton(
                                    onClick = {
                                        wifiFixturesPayload = viewModel.generateGameweekFixturesJsonPayload(localOrder).toString()
                                    },
                                    enabled = localOrder.isNotEmpty(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_share_fixtures_wifi_button"),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = MaterialTheme.colorScheme.onSurface
                                    )
                                ) {
                                    Icon(Icons.Default.Wifi, contentDescription = "Share Matches via Wi-Fi Direct", modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("Wi-Fi Direct", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            }

            if (showGameNumberDialog) {
                var gameNumText by remember(selectedMatchweek) { mutableStateOf(selectedMatchweek.toString()) }
                val canMoveMatches = localOrder.isNotEmpty() && !isMatchweekLocked && !hasPredictions
                AlertDialog(
                    onDismissRequest = { showGameNumberDialog = false },
                    modifier = Modifier.testTag("admin_game_number_dialog"),
                    title = { Text("Set Game Number", fontWeight = FontWeight.Bold) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "Enter any Game Number (1–9999). Users will automatically switch to this exact Game Number when you share fixtures or All Picks.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val cur = (gameNumText.toIntOrNull() ?: selectedMatchweek).coerceIn(1, 9999)
                                        gameNumText = (cur - 1).coerceAtLeast(1).toString()
                                    },
                                    modifier = Modifier.size(48.dp),
                                    contentPadding = PaddingValues(0.dp)
                                ) { Text("-", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
                                OutlinedTextField(
                                    value = gameNumText,
                                    onValueChange = { raw -> gameNumText = raw.filter { it.isDigit() }.take(4) },
                                    label = { Text("Game #") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("admin_game_number_input")
                                )
                                OutlinedButton(
                                    onClick = {
                                        val cur = (gameNumText.toIntOrNull() ?: selectedMatchweek).coerceIn(1, 9999)
                                        gameNumText = (cur + 1).coerceAtMost(9999).toString()
                                    },
                                    modifier = Modifier.size(48.dp),
                                    contentPadding = PaddingValues(0.dp)
                                ) { Text("+", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
                            }
                        }
                    },
                    confirmButton = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (canMoveMatches) {
                                Button(
                                    onClick = {
                                        val target = (gameNumText.toIntOrNull() ?: selectedMatchweek).coerceIn(1, 9999)
                                        viewModel.changeActiveGameNumber(target, moveCurrentFixtures = true)
                                        showGameNumberDialog = false
                                    },
                                    modifier = Modifier.testTag("admin_game_number_move_button")
                                ) {
                                    Text("Apply to Matches", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Button(
                                onClick = {
                                    val target = (gameNumText.toIntOrNull() ?: selectedMatchweek).coerceIn(1, 9999)
                                    viewModel.changeActiveGameNumber(target, moveCurrentFixtures = false)
                                    showGameNumberDialog = false
                                },
                                modifier = Modifier.testTag("admin_game_number_apply_button")
                            ) {
                                Text("Switch", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showGameNumberDialog = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }
        }
    }

    editingTimeFixtureId?.let { targetFixtureId ->
        val currentDate = (localOrder.firstOrNull { (it["id"] as? Int) == targetFixtureId }?.get("date") as? String)
            ?: buildSystemDateOptions().first().first
        AlertDialog(
            onDismissRequest = { editingTimeFixtureId = null },
            modifier = Modifier.testTag("fixture_time_editor_dialog"),
            title = { Text("Set Kickoff Time (GMT+3)", fontWeight = FontWeight.Bold) },
            text = {
                FourDigitTimeStepper(
                    selectedTime = editingTimeValue,
                    enabled = !isEditBlocked,
                    label = "Kickoff Time (HH:MM)",
                    tagPrefix = "fixture_time_$targetFixtureId",
                    onTimeSelected = { pickedTime ->
                        editingTimeValue = pickedTime
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateMatchFixture(targetFixtureId, date = currentDate, time = editingTimeValue)
                        editingTimeFixtureId = null
                    },
                    modifier = Modifier.testTag("fixture_time_save_button")
                ) {
                    Text("Apply Time", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTimeFixtureId = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    standingsPdfWarningText?.let { warning ->
        AlertDialog(
            onDismissRequest = { standingsPdfWarningText = null },
            modifier = Modifier.testTag("admin_clear_standings_pdf_warning_dialog"),
            title = { Text("Clear Game #$selectedMatchweek Warning", fontWeight = FontWeight.Bold) },
            text = { Text(warning, fontSize = 13.sp) },
            confirmButton = {
                Button(
                    onClick = { standingsPdfWarningText = null },
                    modifier = Modifier.testTag("admin_clear_go_save_button")
                ) {
                    Text("Go Save First", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        standingsPdfWarningText = null
                        showClearConfirmDialog = true
                    },
                    modifier = Modifier.testTag("admin_clear_anyway_button")
                ) {
                    Text("Clear Anyway", color = MaterialTheme.colorScheme.error)
                }
            }
        )
    }

    if (showRearrangeDeletePredsDialog) {
        AlertDialog(
            onDismissRequest = {
                showRearrangeDeletePredsDialog = false
                pendingReorderList = null
                localOrder = fixturesList
            },
            modifier = Modifier.testTag("admin_rearrange_delete_preds_dialog"),
            title = { Text("Received Predictions Will Be Deleted", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "You have already received $predCountForWeek prediction(s) for Game #$selectedMatchweek. Rearranging or editing the fixtures now will DELETE all received predictions so scores stay aligned.\n\nProceed?",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toCommit = pendingReorderList
                        showRearrangeDeletePredsDialog = false
                        pendingReorderList = null
                        viewModel.rearrangeFixturesDeletingPredictions(toCommit)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("admin_rearrange_confirm_delete_button")
                ) {
                    Text("Delete Predictions & Edit", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showRearrangeDeletePredsDialog = false
                        pendingReorderList = null
                        localOrder = fixturesList
                    },
                    modifier = Modifier.testTag("admin_rearrange_cancel_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showSuggestWarningDialog) {
        AlertDialog(
            onDismissRequest = { showSuggestWarningDialog = false },
            modifier = Modifier.testTag("admin_suggest_warning_dialog"),
            title = {
                Text(
                    text = if (hasPredictions) {
                        "Replace Fixtures & Delete Predictions?"
                    } else {
                        "Replace Current Fixtures?"
                    },
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = if (hasPredictions) {
                        "Suggesting new matches will replace the current fixtures for Game #$selectedMatchweek and DELETE all $predCountForWeek existing prediction(s) so picks do not mismatch the new matches.\n\nA backup will be saved automatically first. Continue?"
                    } else {
                        "Suggesting new matches will replace your ${localOrder.size} current fixture(s) for Game #$selectedMatchweek with suggested Premier League fixtures.\n\nContinue?"
                    },
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSuggestWarningDialog = false
                        viewModel.suggestFixturesFromSchedule(clearExistingPredictions = true)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasPredictions) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        contentColor = if (hasPredictions) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("admin_suggest_confirm_button")
                ) {
                    Text(
                        text = if (hasPredictions) "Delete Predictions & Suggest" else "Replace Fixtures",
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSuggestWarningDialog = false },
                    modifier = Modifier.testTag("admin_suggest_cancel_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showClearConfirmDialog = false },
            modifier = Modifier.testTag("admin_clear_matchweek_confirm_dialog"),
            title = { Text("Clear Matches & Start Fresh?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This will archive Game #$selectedMatchweek and clear its current matches, predictions, and lock.\n\nAfter clearing, tap 'Add Match' to enter the new Game Number yourself and add your new fixtures.\n\nProceed?",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirmDialog = false
                        viewModel.clearMatchweekAndStartNew(forceClear = true) { _, msg ->
                            coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
                        }
                    },
                    modifier = Modifier.testTag("admin_clear_matchweek_confirm_yes")
                ) {
                    Text("Yes, Clear Matches", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    wifiFixturesPayload?.let { payload ->
        com.example.footballpredict.admin.util.AdminWifiDirectSendDialog(
            title = "Send Matches via Wi-Fi Direct",
            subtitle = "Push Game #$selectedMatchweek fixtures directly to a participant device.",
            payloadJson = payload,
            onDismiss = { wifiFixturesPayload = null },
            onSentSuccess = { msg ->
                coroutineScope.launch { snackbarHostState.showAutoDismissSnackbar(msg) }
            }
        )
    }

    if (animatedFixturesBitmaps.isNotEmpty()) {
        var currentFrameIndex by remember(animatedFixturesBitmaps) { mutableStateOf(0) }
        var isPlaying by remember(animatedFixturesBitmaps) { mutableStateOf(true) }
        var speedSteps by remember(animatedFixturesBitmaps) { mutableStateOf(4) } // 2..8 -> 0.5x..2.0x
        val qrSpeed = speedSteps * 0.25f
        val qrFrameDelayMs = (750.0 / qrSpeed).toLong().coerceIn(300L, 2000L)

        LaunchedEffect(isPlaying, animatedFixturesBitmaps, qrFrameDelayMs) {
            if (isPlaying && animatedFixturesBitmaps.size > 1) {
                while (true) {
                    delay(qrFrameDelayMs)
                    currentFrameIndex = (currentFrameIndex + 1) % animatedFixturesBitmaps.size
                }
            }
        }

        AlertDialog(
            onDismissRequest = { animatedFixturesBitmaps = emptyList() },
            title = { Text("Game #$selectedMatchweek Fixtures Animated QR", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("1 match per QR frame for maximum scan clarity! Scan in the User App to load fixtures.", fontSize = 11.sp, textAlign = TextAlign.Center)
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.size(264.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(10.dp)) {
                            Image(
                                bitmap = animatedFixturesBitmaps[currentFrameIndex % animatedFixturesBitmaps.size].asImageBitmap(),
                                contentDescription = "Fixtures QR Frame",
                                filterQuality = FilterQuality.None,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Text(
                        "Frame ${(currentFrameIndex % animatedFixturesBitmaps.size) + 1} of ${animatedFixturesBitmaps.size} • ⏱ ${String.format(java.util.Locale.US, "%.2f", qrFrameDelayMs / 1000.0)}s",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (animatedFixturesBitmaps.size > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    isPlaying = false
                                    currentFrameIndex = (currentFrameIndex - 1 + animatedFixturesBitmaps.size) % animatedFixturesBitmaps.size
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous Frame")
                            }
                            IconButton(onClick = { isPlaying = !isPlaying }) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play"
                                )
                            }
                            IconButton(
                                onClick = {
                                    isPlaying = false
                                    currentFrameIndex = (currentFrameIndex + 1) % animatedFixturesBitmaps.size
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next Frame")
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp),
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
                                    text = "Animation Speed",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 6.dp)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { if (speedSteps > 2) speedSteps-- },
                                        enabled = speedSteps > 2,
                                        modifier = Modifier.testTag("admin_fixtures_qr_speed_decrease")
                                    ) {
                                        Text("−", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                    Text(
                                        text = "${String.format(java.util.Locale.US, "%.2f", qrSpeed).trimEnd('0').trimEnd('.')}x",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(horizontal = 4.dp)
                                            .testTag("admin_fixtures_qr_speed_value")
                                    )
                                    IconButton(
                                        onClick = { if (speedSteps < 8) speedSteps++ },
                                        enabled = speedSteps < 8,
                                        modifier = Modifier.testTag("admin_fixtures_qr_speed_increase")
                                    ) {
                                        Text("+", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { animatedFixturesBitmaps = emptyList() }) {
                    Text("Done")
                }
            }
        )
    }

    if (showAddDialog) {
        var newLeague by remember { mutableStateOf("Premier League") }
        var leagueExpanded by remember { mutableStateOf(false) }
        val leagueOptions = listOf("Premier League", "Champions League", "UEFA Nations League", "La Liga", "Serie A", "Ligue 1", "Bundesliga", "Other")

        val systemTodayDate = remember { buildSystemDateOptions().first().first }
        var newGameweekText by remember { mutableStateOf(selectedMatchweek.toString()) }
        var newHome by remember { mutableStateOf("Arsenal") }
        var newAway by remember { mutableStateOf("Chelsea") }
        var newDate by remember { mutableStateOf(systemTodayDate) }
        var newTime by remember { mutableStateOf("15:00") }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add New Match", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Game Number input inside Add New Match dialog (supports numbers beyond 52 up to 9999)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newGameweekText,
                            onValueChange = { input ->
                                val digits = input.filter { it.isDigit() }.take(4)
                                newGameweekText = digits
                            },
                            label = { Text("Game Number") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_match_gameweek_input"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        FilledTonalIconButton(
                            onClick = {
                                val current = newGameweekText.toIntOrNull() ?: selectedMatchweek
                                if (current > 1) newGameweekText = (current - 1).toString()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("add_match_gameweek_minus")
                        ) {
                            Text("-", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                        FilledTonalIconButton(
                            onClick = {
                                val current = newGameweekText.toIntOrNull() ?: selectedMatchweek
                                if (current < 9999) newGameweekText = (current + 1).toString()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("add_match_gameweek_plus")
                        ) {
                            Text("+", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                    }

                    ExposedDropdownMenuBox(
                        expanded = leagueExpanded,
                        onExpandedChange = { leagueExpanded = !leagueExpanded },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedTextField(
                            value = newLeague,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Match Type / League") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = leagueExpanded) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable, true)
                                .testTag("add_match_league_dropdown"),
                            shape = RoundedCornerShape(12.dp)
                        )
                        ExposedDropdownMenu(
                            expanded = leagueExpanded,
                            onDismissRequest = { leagueExpanded = false }
                        ) {
                            leagueOptions.forEach { league ->
                                DropdownMenuItem(
                                    text = { Text(league, fontWeight = FontWeight.Bold) },
                                    onClick = {
                                        newLeague = league
                                        val leagueClubs = com.example.footballpredict.admin.api.PremierLeagueApiRepository.leagueTeams[league]
                                        if (!leagueClubs.isNullOrEmpty()) {
                                            if (newHome !in leagueClubs) newHome = leagueClubs[0]
                                            if (newAway !in leagueClubs || newAway == newHome) {
                                                newAway = leagueClubs.getOrElse(1) { leagueClubs[0] }
                                            }
                                        }
                                        leagueExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    TeamDropdownSelector(
                        label = "Home Team",
                        selectedTeam = newHome,
                        selectedLeague = newLeague,
                        onTeamSelected = { t, _ -> newHome = t },
                        onCustomTeamEntered = { newHome = it }
                    )
                    TeamDropdownSelector(
                        label = "Away Team",
                        selectedTeam = newAway,
                        selectedLeague = newLeague,
                        onTeamSelected = { t, _ -> newAway = t },
                        onCustomTeamEntered = { newAway = it }
                    )

                    SystemDateDropdownSelector(
                        selectedDate = newDate,
                        enabled = true,
                        label = "Match Date (System)",
                        dropdownTag = "add_match_date_dropdown",
                        onDateSelected = { newDate = it }
                    )

                    FourDigitTimeStepper(
                        selectedTime = newTime,
                        enabled = true,
                        label = "Kickoff Time (GMT+3)",
                        tagPrefix = "add_match_time",
                        onTimeSelected = { newTime = it }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val mwNum = (newGameweekText.toIntOrNull() ?: selectedMatchweek).coerceIn(1, 9999)
                        viewModel.addMatchFixture(
                            league = newLeague,
                            homeTeamName = newHome,
                            awayTeamName = newAway,
                            date = newDate,
                            time = newTime,
                            targetMatchweek = mwNum
                        )
                        showAddDialog = false
                    },
                    modifier = Modifier.testTag("add_match_confirm_button")
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

fun buildSystemDateOptions(daysAhead: Int = 30, nowMillis: Long = System.currentTimeMillis()): List<Pair<String, String>> {
    val valueFormatter = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH)
    val dayNameFormatter = SimpleDateFormat("EEE", Locale.ENGLISH)
    val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val options = mutableListOf<Pair<String, String>>()
    for (i in 0..daysAhead) {
        val dateVal = valueFormatter.format(cal.time)
        val label = when (i) {
            0 -> "Today ($dateVal)"
            1 -> "Tomorrow ($dateVal)"
            else -> "${dayNameFormatter.format(cal.time)} • $dateVal"
        }
        options.add(dateVal to label)
        cal.add(Calendar.DAY_OF_YEAR, 1)
    }
    return options
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SystemDateDropdownSelector(
    selectedDate: String,
    enabled: Boolean,
    label: String = "Match Date",
    dropdownTag: String? = null,
    onDateSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val baseOptions = remember { buildSystemDateOptions() }
    val dateOptions = remember(selectedDate, baseOptions) {
        if (selectedDate.isNotBlank() && baseOptions.none { it.first == selectedDate }) {
            listOf(selectedDate to selectedDate) + baseOptions
        } else {
            baseOptions
        }
    }

    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = !expanded },
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = selectedDate,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label, fontSize = 10.sp) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && enabled) },
            modifier = Modifier
                .fillMaxWidth()
                .then(if (dropdownTag != null) Modifier.testTag(dropdownTag) else Modifier)
                .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled),
            textStyle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            singleLine = true,
            shape = RoundedCornerShape(12.dp)
        )
        ExposedDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 260.dp)
        ) {
            dateOptions.forEach { (value, displayLabel) ->
                DropdownMenuItem(
                    text = { Text(displayLabel, fontSize = 12.sp, fontWeight = if (value == selectedDate) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        onDateSelected(value)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun FourDigitTimeStepper(
    selectedTime: String,
    enabled: Boolean,
    label: String = "Kickoff Time (HH:MM)",
    tagPrefix: String = "time_stepper",
    onTimeSelected: (String) -> Unit
) {
    val (h1, h2, m1, m2) = remember(selectedTime) {
        val parts = selectedTime.split(":")
        val hh = (parts.getOrNull(0)?.toIntOrNull() ?: 15).coerceIn(0, 23)
        val mm = (parts.getOrNull(1)?.toIntOrNull() ?: 0).coerceIn(0, 59)
        listOf(hh / 10, hh % 10, mm / 10, mm % 10)
    }

    fun emit(nh1: Int, nh2: Int, nm1: Int, nm2: Int) {
        val clampedH1 = nh1.coerceIn(0, 2)
        val maxH2 = if (clampedH1 == 2) 3 else 9
        val clampedH2 = nh2.coerceIn(0, maxH2)
        val clampedM1 = nm1.coerceIn(0, 5)
        val clampedM2 = nm2.coerceIn(0, 9)
        onTimeSelected("$clampedH1$clampedH2:$clampedM1$clampedM2")
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tagPrefix)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                DigitStepperColumn(
                    digit = h1,
                    min = 0,
                    max = 2,
                    enabled = enabled,
                    upTag = "${tagPrefix}_h1_up",
                    downTag = "${tagPrefix}_h1_down",
                    valueTag = "${tagPrefix}_h1_value",
                    onChange = { emit(it, h2, m1, m2) }
                )
                DigitStepperColumn(
                    digit = h2,
                    min = 0,
                    max = if (h1 == 2) 3 else 9,
                    enabled = enabled,
                    upTag = "${tagPrefix}_h2_up",
                    downTag = "${tagPrefix}_h2_down",
                    valueTag = "${tagPrefix}_h2_value",
                    onChange = { emit(h1, it, m1, m2) }
                )
                Text(
                    ":",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
                DigitStepperColumn(
                    digit = m1,
                    min = 0,
                    max = 5,
                    enabled = enabled,
                    upTag = "${tagPrefix}_m1_up",
                    downTag = "${tagPrefix}_m1_down",
                    valueTag = "${tagPrefix}_m1_value",
                    onChange = { emit(h1, h2, it, m2) }
                )
                DigitStepperColumn(
                    digit = m2,
                    min = 0,
                    max = 9,
                    enabled = enabled,
                    upTag = "${tagPrefix}_m2_up",
                    downTag = "${tagPrefix}_m2_down",
                    valueTag = "${tagPrefix}_m2_value",
                    onChange = { emit(h1, h2, m1, it) }
                )
            }
        }
    }
}

@Composable
private fun DigitStepperColumn(
    digit: Int,
    min: Int,
    max: Int,
    enabled: Boolean,
    upTag: String,
    downTag: String,
    valueTag: String,
    onChange: (Int) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            IconButton(
                onClick = { onChange(if (digit >= max) min else digit + 1) },
                enabled = enabled,
                modifier = Modifier
                    .size(30.dp)
                    .testTag(upTag)
            ) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Increase digit", modifier = Modifier.size(16.dp))
            }
            Text(
                text = digit.toString(),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag(valueTag)
            )
            IconButton(
                onClick = { onChange(if (digit <= min) max else digit - 1) },
                enabled = enabled,
                modifier = Modifier
                    .size(30.dp)
                    .testTag(downTag)
            ) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Decrease digit", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamDropdownSelector(
    label: String,
    selectedTeam: String,
    selectedLeague: String,
    enabled: Boolean = true,
    onTeamSelected: (String, String) -> Unit,
    onCustomTeamEntered: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val leagueMap = PremierLeagueApiRepository.leagueTeams
    val teams = leagueMap[selectedLeague] ?: leagueMap["Premier League"] ?: emptyList()

    if (selectedLeague == "Other") {
        OutlinedTextField(
            value = selectedTeam,
            onValueChange = { if (enabled) onCustomTeamEntered(it) },
            enabled = enabled,
            label = { Text(label, fontSize = 10.sp) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = TextStyle(fontSize = 11.sp)
        )
    } else {
        ExposedDropdownMenuBox(
            expanded = expanded && enabled,
            onExpandedChange = { if (enabled) expanded = !expanded },
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = selectedTeam,
                onValueChange = {},
                readOnly = true,
                enabled = enabled,
                label = { Text(label, fontSize = 10.sp) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && enabled) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled),
                textStyle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                singleLine = true
            )
            ExposedDropdownMenu(
                expanded = expanded && enabled,
                onDismissRequest = { expanded = false }
            ) {
                teams.forEach { team ->
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TeamLogo(teamName = team, league = selectedLeague, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(team, fontSize = 12.sp, maxLines = 1)
                            }
                        },
                        onClick = {
                            onTeamSelected(team, team)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun AdminMatchResultsTab(
    viewModel: AdminViewModel,
    selectedMatchweek: Int,
    currentMatchResults: List<AdminMatchResultEntity>,
    onDoneCalculated: () -> Unit
) {
    val publishedFixtures by viewModel.publishedFixtures.collectAsState()
    val resultMap = remember(currentMatchResults) {
        currentMatchResults.associateBy { it.fixtureId }
    }

    val fullTimeCount = publishedFixtures.indices.count { index ->
        val fixtureId = (publishedFixtures[index]["id"] as? Int) ?: (selectedMatchweek * 100 + index + 1)
        val res = resultMap[fixtureId]
        res != null && !res.isPending && !res.isCanceled
    }
    val canceledCount = publishedFixtures.indices.count { index ->
        val fixtureId = (publishedFixtures[index]["id"] as? Int) ?: (selectedMatchweek * 100 + index + 1)
        val res = resultMap[fixtureId]
        res != null && !res.isPending && res.isCanceled
    }
    val pendingCount = (publishedFixtures.size - fullTimeCount - canceledCount).coerceAtLeast(0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Game #$selectedMatchweek Official Results",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "$fullTimeCount Full-Time • $pendingCount Pending • $canceledCount Canceled (auto-saved)",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (publishedFixtures.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(Icons.Default.SportsSoccer, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("No Fixtures Published Yet", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text("Please add or import match fixtures in the Fixtures tab first before entering match results.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .testTag("admin_results_list"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                item(key = "results_bulk_actions") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { viewModel.setAllMatchResultsPending(false) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("admin_mark_all_ft_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Mark All Full-Time", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { viewModel.setAllMatchResultsPending(true) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("admin_set_all_pending_button"),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Set All Pending", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }

                itemsIndexed(publishedFixtures, key = { idx, m -> (m["id"] as? Int) ?: idx }) { index, match ->
                    val fixtureId = (match["id"] as? Int) ?: (selectedMatchweek * 100 + index + 1)
                    val homeTeamName = (match["homeTeamName"] as? String) ?: "Home"
                    val awayTeamName = (match["awayTeamName"] as? String) ?: "Away"
                    val itemLeague = (match["league"] as? String) ?: "Premier League"
                    val dateStr = (match["date"] as? String) ?: "21 Nov 2026"
                    val timeStr = (match["time"] as? String) ?: "15:00"

                    val saved = resultMap[fixtureId]
                    val hScore = saved?.homeScore ?: 0
                    val aScore = saved?.awayScore ?: 0
                    val isPending = saved == null || saved.isPending
                    val isCanceled = !isPending && saved.isCanceled
                    val isFullTime = !isPending && !isCanceled

                    val isDarkResults = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val fullTimeAccent = if (isDarkResults) Color(0xFF34D399) else Color(0xFF15803D)
                    val canceledAccent = if (isDarkResults) Color(0xFFFBBF24) else Color(0xFFB45309)

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_result_card_$fixtureId"),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        border = BorderStroke(
                            1.dp,
                            when {
                                isCanceled -> canceledAccent.copy(alpha = 0.45f)
                                isFullTime -> fullTimeAccent.copy(alpha = 0.4f)
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            }
                        ),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            // Row 1: Status Badge + Date/Time
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = when {
                                        isCanceled -> canceledAccent.copy(alpha = 0.16f)
                                        isFullTime -> fullTimeAccent.copy(alpha = 0.16f)
                                        else -> MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .clickable {
                                            viewModel.upsertMatchResult(
                                                AdminMatchResultEntity(
                                                    fixtureId = fixtureId,
                                                    matchweek = selectedMatchweek,
                                                    homeScore = hScore,
                                                    awayScore = aScore,
                                                    isCanceled = false,
                                                    isPending = !isPending
                                                )
                                            )
                                        }
                                        .testTag("admin_result_status_badge_$fixtureId")
                                ) {
                                    Text(
                                        text = when {
                                            isCanceled -> "MATCH CANCELED (0 PTS)"
                                            isFullTime -> "FULL-TIME ($hScore - $aScore)"
                                            else -> "PENDING"
                                        },
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            isCanceled -> canceledAccent
                                            isFullTime -> fullTimeAccent
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }

                                Text(
                                    text = "$dateStr • $timeStr".uppercase(),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // Row 2: Full readable Home vs Away team names & logos
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    TeamLogo(teamName = homeTeamName, league = itemLeague, modifier = Modifier.size(32.dp))
                                    Text(
                                        text = homeTeamName,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Text(
                                    text = "VS",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.padding(horizontal = 6.dp)
                                )

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.End,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = awayTeamName,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    TeamLogo(teamName = awayTeamName, league = itemLeague, modifier = Modifier.size(32.dp))
                                }
                            }

                            // Row 3: Centered Score Entry Steppers (always enabled unless Canceled so post-lock editing works directly)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                ScoreEntryStepper(
                                    value = hScore,
                                    enabled = !isCanceled,
                                    tagPrefix = "admin_result_home_$fixtureId",
                                    onValueChange = { newH ->
                                        viewModel.upsertMatchResult(
                                            AdminMatchResultEntity(
                                                fixtureId = fixtureId,
                                                matchweek = selectedMatchweek,
                                                homeScore = newH,
                                                awayScore = aScore,
                                                isCanceled = false,
                                                isPending = isPending
                                            )
                                        )
                                    }
                                )
                                Text(
                                    text = " : ",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp)
                                )
                                ScoreEntryStepper(
                                    value = aScore,
                                    enabled = !isCanceled,
                                    tagPrefix = "admin_result_away_$fixtureId",
                                    onValueChange = { newA ->
                                        viewModel.upsertMatchResult(
                                            AdminMatchResultEntity(
                                                fixtureId = fixtureId,
                                                matchweek = selectedMatchweek,
                                                homeScore = hScore,
                                                awayScore = newA,
                                                isCanceled = false,
                                                isPending = isPending
                                            )
                                        )
                                    }
                                )
                            }

                            // Row 4: Full-Time / Pending toggle + Canceled toggle
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isPending) {
                                    Button(
                                        onClick = {
                                            viewModel.upsertMatchResult(
                                                AdminMatchResultEntity(
                                                    fixtureId = fixtureId,
                                                    matchweek = selectedMatchweek,
                                                    homeScore = hScore,
                                                    awayScore = aScore,
                                                    isCanceled = false,
                                                    isPending = false
                                                )
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("admin_set_score_button_$fixtureId"),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    ) {
                                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Set Full-Time", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                                    }
                                } else {
                                    FilledTonalButton(
                                        onClick = {
                                            viewModel.upsertMatchResult(
                                                AdminMatchResultEntity(
                                                    fixtureId = fixtureId,
                                                    matchweek = selectedMatchweek,
                                                    homeScore = hScore,
                                                    awayScore = aScore,
                                                    isCanceled = false,
                                                    isPending = true
                                                )
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("admin_edit_score_button_$fixtureId"),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        )
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Set Pending", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1)
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        val nextCanceled = !isCanceled
                                        viewModel.upsertMatchResult(
                                            AdminMatchResultEntity(
                                                fixtureId = fixtureId,
                                                matchweek = selectedMatchweek,
                                                homeScore = if (nextCanceled) 0 else hScore,
                                                awayScore = if (nextCanceled) 0 else aScore,
                                                isCanceled = nextCanceled,
                                                isPending = !nextCanceled
                                            )
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_match_canceled_button_$fixtureId"),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isCanceled) canceledAccent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (isCanceled) canceledAccent.copy(alpha = 0.16f) else Color.Transparent,
                                        contentColor = if (isCanceled) canceledAccent else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                ) {
                                    Icon(Icons.Default.Block, contentDescription = "Match Canceled", modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (isCanceled) "Canceled ✓" else "Match Canceled",
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = {
                    val resultsToSave = publishedFixtures.mapIndexed { index, match ->
                        val fixtureId = (match["id"] as? Int) ?: (selectedMatchweek * 100 + index + 1)
                        val existing = resultMap[fixtureId]
                        existing ?: AdminMatchResultEntity(
                            fixtureId = fixtureId,
                            matchweek = selectedMatchweek,
                            homeScore = 0,
                            awayScore = 0,
                            isCanceled = false,
                            isPending = true
                        )
                    }
                    viewModel.saveResultsAndCalculateStandings(resultsToSave) {
                        onDoneCalculated()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("admin_calculate_standings_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Done & Calculate Standings", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}

@Composable
fun ScoreEntryStepper(
    value: Int,
    enabled: Boolean = true,
    tagPrefix: String? = null,
    onValueChange: (Int) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(
                MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        IconButton(
            onClick = { if (value > 0) onValueChange(value - 1) },
            enabled = enabled && value > 0,
            modifier = Modifier
                .size(48.dp)
                .then(if (tagPrefix != null) Modifier.testTag("${tagPrefix}_minus") else Modifier)
        ) {
            Text("-", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
        }
        Text(
            text = value.toString(),
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .padding(horizontal = 6.dp)
                .then(if (tagPrefix != null) Modifier.testTag("${tagPrefix}_value") else Modifier)
        )
        IconButton(
            onClick = { onValueChange(value + 1) },
            enabled = enabled,
            modifier = Modifier
                .size(48.dp)
                .then(if (tagPrefix != null) Modifier.testTag("${tagPrefix}_plus") else Modifier)
        ) {
            Text("+", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
fun AdminSelfPredictTab(
    viewModel: AdminViewModel,
    selectedMatchweek: Int,
    isMatchweekLocked: Boolean,
    lockedAtTimestamp: Long?
) {
    val publishedFixtures by viewModel.publishedFixtures.collectAsState()
    val allPredictions by viewModel.allPredictions.collectAsState()
    var username by rememberSaveable { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var successMsg by remember { mutableStateOf<String?>(null) }
    var resetCounter by remember { mutableStateOf(0) }
    val sanitizedUsername = remember(username) { UsernameUtils.sanitize(username) }
    val existingDuplicateName = remember(sanitizedUsername, allPredictions) {
        if (sanitizedUsername.isBlank()) {
            null
        } else {
            allPredictions.firstOrNull { existing ->
                existing.username.equals(sanitizedUsername, ignoreCase = true) ||
                    existing.baseUsername.equals(sanitizedUsername, ignoreCase = true) ||
                    existing.username.substringBefore("#").equals(sanitizedUsername, ignoreCase = true)
            }?.username
        }
    }
    val isDuplicateUsername = existingDuplicateName != null
    var scoreMap by remember(selectedMatchweek, publishedFixtures, resetCounter) {
        mutableStateOf(
            publishedFixtures.mapIndexed { idx, f ->
                val fId = (f["id"] as? Int) ?: (selectedMatchweek * 100 + idx + 1)
                fId to (0 to 0)
            }.toMap()
        )
    }

    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    val showScrollToTop by remember {
        derivedStateOf { scrollState.value > 350 }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp)
            .testTag("admin_predict_scroll_container"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column {
            Text(
                text = "Place Admin Prediction (Game #$selectedMatchweek)",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Submit predictions with a unique username directly from Admin Console.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isMatchweekLocked) {
            val formattedTime = remember(lockedAtTimestamp) {
                SimpleDateFormat("MMM dd, yyyy • HH:mm:ss", Locale.getDefault())
                    .format(Date(lockedAtTimestamp ?: System.currentTimeMillis()))
            }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_predict_locked_banner"),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                    Text(
                        text = "Predictions locked since $formattedTime. Neither Admin nor users can place or edit predictions until matches finish and a new game is posted.",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        OutlinedTextField(
            value = username,
            onValueChange = {
                username = UsernameUtils.limitInput(it)
                errorMsg = null
                successMsg = null
            },
            enabled = !isMatchweekLocked,
            isError = isDuplicateUsername,
            label = { Text("Unique Participant Username") },
            placeholder = { Text("Enter username (e.g. CoachSam)") },
            trailingIcon = {
                if (isDuplicateUsername) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = "Duplicate username",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            },
            supportingText = {
                if (isDuplicateUsername) {
                    Text(
                        text = "Username '@$existingDuplicateName' already exists for Game #$selectedMatchweek!",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("admin_predict_duplicate_warning")
                    )
                } else {
                    Text("${UsernameUtils.characterCount(username)} / ${UsernameUtils.MAX_USERNAME_CHARS} characters max", fontSize = 11.sp)
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("admin_predict_username_input"),
            shape = RoundedCornerShape(12.dp)
        )

        if (isDuplicateUsername) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_predict_duplicate_banner"),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Default.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Duplicate username detected! '@$existingDuplicateName' is already entered for Game #$selectedMatchweek. Please choose a different username.",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        errorMsg?.let { err ->
            Text(
                text = err,
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.testTag("admin_predict_error")
            )
        }
        successMsg?.let { msg ->
            val isDarkPredTab = MaterialTheme.colorScheme.background.luminance() < 0.5f
            Text(
                text = msg,
                color = if (isDarkPredTab) Color(0xFF34D399) else Color(0xFF15803D),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (publishedFixtures.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No fixtures posted for Game #$selectedMatchweek yet.\nAdd matches in the Fixtures tab first.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            publishedFixtures.forEachIndexed { idx, match ->
                val fId = (match["id"] as? Int) ?: (selectedMatchweek * 100 + idx + 1)
                val home = (match["homeTeamName"] as? String) ?: "Home"
                val away = (match["awayTeamName"] as? String) ?: "Away"
                val league = (match["league"] as? String) ?: "Premier League"
                val current = scoreMap[fId] ?: (0 to 0)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_predict_match_card_$fId"),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "Match #${idx + 1}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            Text(
                                text = league,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f)
                            ) {
                                TeamLogo(teamName = home, league = league, modifier = Modifier.size(48.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = home,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    lineHeight = 16.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "VS",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f)
                            ) {
                                TeamLogo(teamName = away, league = league, modifier = Modifier.size(48.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = away,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    lineHeight = 16.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            ScoreEntryStepper(
                                value = current.first,
                                enabled = !isMatchweekLocked,
                                tagPrefix = "admin_predict_home_$fId",
                                onValueChange = { newH ->
                                    scoreMap = scoreMap.toMutableMap().apply { put(fId, newH to current.second) }
                                }
                            )
                            Text(
                                text = ":",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 20.sp,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp)
                            )
                            ScoreEntryStepper(
                                value = current.second,
                                enabled = !isMatchweekLocked,
                                tagPrefix = "admin_predict_away_$fId",
                                onValueChange = { newA ->
                                    scoreMap = scoreMap.toMutableMap().apply { put(fId, current.first to newA) }
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    viewModel.placeAdminPrediction(username, scoreMap) { ok, msg ->
                        if (ok) {
                            username = ""
                            resetCounter++
                            errorMsg = null
                            successMsg = msg
                        } else {
                            successMsg = null
                            errorMsg = msg
                        }
                    }
                },
                enabled = !isMatchweekLocked && !isDuplicateUsername,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("admin_predict_submit_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Submit Admin Prediction", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            Spacer(modifier = Modifier.height(72.dp))
        }
    }
    AdminScrollToTopFab(
        visible = showScrollToTop,
        testTag = "admin_predict_scroll_to_top_fab",
        onClick = {
            coroutineScope.launch {
                scrollState.animateScrollTo(0)
            }
        },
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(16.dp)
    )
    }
}

@Composable
private fun AdminScrollToTopFab(
    visible: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(),
        exit = fadeOut() + scaleOut(),
        modifier = modifier
    ) {
        FloatingActionButton(
            onClick = onClick,
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
            modifier = Modifier
                .size(48.dp)
                .testTag(testTag)
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowUp,
                contentDescription = "Scroll to top",
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun AdminPredictionCard(
    pred: AdminPredictionEntity,
    fixtures: List<AdminFixtureEntity> = emptyList(),
    preParsedPicks: List<Pair<String, String>>? = null,
    isLocked: Boolean = false,
    entryFee: Int = 0,
    onTogglePaid: (() -> Unit)? = null,
    onDeleteClick: (() -> Unit)? = null
) {
    val initials = remember(pred.username) {
        UsernameUtils.initials(pred.username)
    }

    val parsedPredictions = preParsedPicks ?: remember(pred.predictionsJson, fixtures) {
        val rawPicks = AdminPredictionJsonCache.parse(pred.predictionsJson)
        val fixturesById = fixtures.associateBy { it.id }
        val list = ArrayList<Pair<String, String>>(rawPicks.size)
        for (i in rawPicks.indices) {
            val raw = rawPicks[i]
            val fixture = fixturesById[raw.fixtureId] ?: fixtures.getOrNull(i)
            val home = AdminPredictionJsonCache.resolveHomeName(raw.home, fixture?.homeTeamName)
            val away = AdminPredictionJsonCache.resolveAwayName(raw.away, fixture?.awayTeamName)
            list.add("$home vs $away" to "${raw.homeScore} - ${raw.awayScore}")
        }
        list
    }

    val isDarkCard = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val paidAccent = if (isDarkCard) Color(0xFF34D399) else Color(0xFF15803D)
    val unpaidAccent = if (isDarkCard) Color(0xFFFBBF24) else Color(0xFFB45309)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_prediction_card_${pred.id}"),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            1.dp,
            if (pred.isDuplicateUsername) unpaidAccent.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                        color = if (pred.isDuplicateUsername) unpaidAccent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.primaryContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                initials,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = if (pred.isDuplicateUsername) unpaidAccent else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "@${pred.username}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Device ID: ${pred.deviceId.takeLast(6).uppercase()}",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (pred.isDuplicateUsername) {
                        Surface(
                            color = unpaidAccent.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = "Duplicate Username", modifier = Modifier.size(11.dp), tint = unpaidAccent)
                                Text(
                                    text = "DUPLICATE",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    color = unpaidAccent
                                )
                            }
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "Game #${pred.matchweek}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (onDeleteClick != null) {
                        IconButton(
                            onClick = onDeleteClick,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("admin_delete_prediction_${pred.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete prediction for @${pred.username}",
                                tint = if (isLocked) {
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            if (onTogglePaid != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val paymentStatusLabel = when {
                        pred.isPaid && entryFee > 0 -> "Entry Paid ($entryFee Nfk)"
                        pred.isPaid -> "Entry Paid"
                        entryFee > 0 -> "Entry Unpaid ($entryFee Nfk due)"
                        else -> "Entry Unpaid"
                    }
                    Text(
                        text = paymentStatusLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (pred.isPaid) paidAccent else unpaidAccent
                    )
                    if (pred.isPaid) {
                        FilledTonalButton(
                            onClick = onTogglePaid,
                            border = BorderStroke(1.dp, paidAccent.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = paidAccent.copy(alpha = 0.16f),
                                contentColor = paidAccent
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("admin_payment_toggle_${pred.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Marked Paid",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("PAID", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    } else {
                        OutlinedButton(
                            onClick = onTogglePaid,
                            border = BorderStroke(1.dp, unpaidAccent.copy(alpha = 0.55f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = unpaidAccent
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("admin_payment_toggle_${pred.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Payments,
                                contentDescription = "Mark as Paid",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mark Paid", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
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

@Composable
fun AdminPaymentsTab(
    selectedMatchweek: Int,
    allPredictions: List<AdminPredictionEntity>,
    entryFee: String,
    onSaveEntryFee: (String) -> Unit,
    onTogglePaid: (AdminPredictionEntity) -> Unit
) {
    val paidList = remember(allPredictions) { allPredictions.filter { it.isPaid } }
    val unpaidList = remember(allPredictions) { allPredictions.filter { !it.isPaid } }
    val feePerPlayer = entryFee.toIntOrNull() ?: 0
    val collectedAmount = paidList.size * feePerPlayer
    val pendingAmount = unpaidList.size * feePerPlayer

    var selectedSubTab by remember(selectedMatchweek) { mutableStateOf(0) } // 0: All, 1: Paid, 2: Unpaid
    var entryFeeDraft by remember(selectedMatchweek, entryFee) { mutableStateOf(entryFee) }

    val displayedPredictions = when (selectedSubTab) {
        1 -> paidList
        2 -> unpaidList
        else -> allPredictions
    }
    val dateFmt = remember { SimpleDateFormat("MMM dd • HH:mm", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("admin_payments_tab_root")
    ) {
        // Sub-tabs: All / Paid / Unpaid
        TabRow(
            selectedTabIndex = selectedSubTab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag("admin_payments_subtabs")
        ) {
            Tab(
                selected = selectedSubTab == 0,
                onClick = { selectedSubTab = 0 },
                modifier = Modifier.testTag("admin_payments_subtab_all"),
                text = { Text("All (${allPredictions.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1) }
            )
            Tab(
                selected = selectedSubTab == 1,
                onClick = { selectedSubTab = 1 },
                modifier = Modifier.testTag("admin_payments_subtab_paid"),
                text = { Text("Paid (${paidList.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1) }
            )
            Tab(
                selected = selectedSubTab == 2,
                onClick = { selectedSubTab = 2 },
                modifier = Modifier.testTag("admin_payments_subtab_unpaid"),
                text = { Text("Unpaid (${unpaidList.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1) }
            )
        }

        val isDarkPayments = MaterialTheme.colorScheme.background.luminance() < 0.5f
        val paidAccent = if (isDarkPayments) Color(0xFF34D399) else Color(0xFF15803D)
        val unpaidAccent = if (isDarkPayments) Color(0xFFFBBF24) else Color(0xFFB45309)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("admin_payments_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "payments_summary_card") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_payments_tab_summary"),
                    shape = RoundedCornerShape(18.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Payments,
                                    contentDescription = "Payment Tracker",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Game #$selectedMatchweek Entry Payments",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            val allPaidTab = allPredictions.isNotEmpty() && unpaidList.isEmpty()
                            Surface(
                                color = if (allPaidTab) {
                                    paidAccent.copy(alpha = 0.16f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = "${paidList.size}/${allPredictions.size} Paid",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (allPaidTab) paidAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = entryFeeDraft,
                                onValueChange = { raw ->
                                    entryFeeDraft = raw.filter { it.isDigit() }.take(7)
                                },
                                label = { Text("Entry Fee (Nfk)", fontSize = 12.sp) },
                                placeholder = { Text("e.g. 100") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("admin_payments_tab_fee_input"),
                                shape = RoundedCornerShape(10.dp)
                            )
                            FilledTonalButton(
                                onClick = { onSaveEntryFee(entryFeeDraft) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_payments_tab_save_fee"),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            ) {
                                Text("Save Fee", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = paidAccent.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "Paid (${paidList.size})",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = paidAccent
                                    )
                                    Text(
                                        text = if (feePerPlayer > 0) "$collectedAmount Nfk" else "${paidList.size} players",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            Surface(
                                color = unpaidAccent.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = "Unpaid (${unpaidList.size})",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = unpaidAccent
                                    )
                                    Text(
                                        text = if (feePerPlayer > 0) "$pendingAmount Nfk" else "${unpaidList.size} players",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (displayedPredictions.isEmpty()) {
                item(key = "payments_empty_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val msg = when {
                            allPredictions.isEmpty() -> "No predictions received yet for Game #$selectedMatchweek."
                            selectedSubTab == 1 -> "No paid predictions yet. Tap 'Mark Paid' on any player to record payment."
                            selectedSubTab == 2 -> "Everyone has paid! No unpaid predictions remaining."
                            else -> "No predictions found."
                        }
                        Text(
                            text = msg,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                items(displayedPredictions, key = { it.id }) { pred ->
                    val initials = remember(pred.username) { UsernameUtils.initials(pred.username) }
                    val paidTimeStr = remember(pred.paidAtTimestamp) {
                        if (pred.paidAtTimestamp > 0L) dateFmt.format(Date(pred.paidAtTimestamp)) else null
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_payment_row_${pred.id}"),
                        shape = RoundedCornerShape(16.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    color = if (pred.isPaid) paidAccent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = CircleShape,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = initials,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = if (pred.isPaid) paidAccent else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "@${pred.username}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    val subLine = when {
                                        pred.isPaid && paidTimeStr != null -> "Paid • $paidTimeStr"
                                        pred.isPaid -> "Paid"
                                        feePerPlayer > 0 -> "Unpaid • $feePerPlayer Nfk due"
                                        else -> "Unpaid"
                                    }
                                    Text(
                                        text = subLine,
                                        fontSize = 11.sp,
                                        color = if (pred.isPaid) paidAccent else unpaidAccent,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                            if (pred.isPaid) {
                                FilledTonalButton(
                                    onClick = { onTogglePaid(pred) },
                                    border = BorderStroke(1.dp, paidAccent.copy(alpha = 0.45f)),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = paidAccent.copy(alpha = 0.16f),
                                        contentColor = paidAccent
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_payments_row_toggle_${pred.id}")
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = "Paid", modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("PAID", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { onTogglePaid(pred) },
                                    border = BorderStroke(1.dp, unpaidAccent.copy(alpha = 0.55f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = unpaidAccent),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_payments_row_toggle_${pred.id}")
                                ) {
                                    Icon(Icons.Default.Payments, contentDescription = "Mark Paid", modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Mark Paid", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminQrScanner(
    onQrCodeScanned: (String) -> Unit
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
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
                        val isAnalyzing = AtomicBoolean(false)
                        var lastScannedRaw = ""
                        var lastScannedAtMs = 0L

                        @SuppressLint("TrustAllX509TrustManager", "UnsafeOptInUsageError")
                        val imageAnalysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build().also { analysis ->
                                analysis.setAnalyzer(executor) { imageProxy ->
                                    val mediaImage = imageProxy.image
                                    if (mediaImage != null && isAnalyzing.compareAndSet(false, true)) {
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
                                                            onQrCodeScanned(raw)
                                                        }
                                                    }
                                                }
                                            }
                                            .addOnCompleteListener {
                                                isAnalyzing.set(false)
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
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text("Camera Permission Required", color = Color.White)
        }
    }
}

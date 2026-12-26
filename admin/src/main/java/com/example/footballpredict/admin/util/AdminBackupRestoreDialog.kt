package com.example.footballpredict.admin.util

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.footballpredict.admin.AdminViewModel
import com.example.footballpredict.admin.archive.PredictionBackupSummary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminBackupRestoreWindow(
    viewModel: AdminViewModel,
    selectedMatchweek: Int,
    currentPredictionCount: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val backups by viewModel.availableBackups.collectAsState()
    val isScanning by viewModel.isScanningBackups.collectAsState()
    val currentFixtures by viewModel.currentFixtures.collectAsState()

    var pendingRestoreTarget by remember { mutableStateOf<PredictionBackupSummary?>(null) }
    var pendingDeleteTarget by remember { mutableStateOf<PredictionBackupSummary?>(null) }
    var showOtherBackups by remember { mutableStateOf(false) }

    val matchingBackups = remember(backups) { backups.filter { it.matchesCurrentFixtures } }
    val otherBackups = remember(backups) { backups.filter { !it.matchesCurrentFixtures } }

    val importBackupPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            viewModel.importPredictionBackupFromUri(context, it) { restored ->
                if (restored) onDismiss()
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshAvailableBackups()
    }

    Dialog(
        onDismissRequest = {
            when {
                pendingRestoreTarget != null -> pendingRestoreTarget = null
                pendingDeleteTarget != null -> pendingDeleteTarget = null
                else -> onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler {
            when {
                pendingRestoreTarget != null -> pendingRestoreTarget = null
                pendingDeleteTarget != null -> pendingDeleteTarget = null
                else -> onDismiss()
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 20.dp)
                .testTag("admin_backup_restore_window"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Dedicated Window Header
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.Backup,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                            Column {
                                Text(
                                    text = "Game State Backup & Restore",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                val isLockedNow by viewModel.isMatchweekLocked.collectAsState()
                                Text(
                                    text = "Game #$selectedMatchweek • ${currentFixtures.size} fixtures • $currentPredictionCount picks • ${if (isLockedNow) "Locked" else "Unlocked"}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("admin_backup_window_close")
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Close Backup Window",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                if (isScanning) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator()
                            Text("Searching for matching fixture backups...", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("admin_backup_list"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { viewModel.createManualPredictionBackup() },
                                    enabled = currentPredictionCount > 0 || currentFixtures.isNotEmpty(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_create_backup_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853), contentColor = Color.White),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Backup Now", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                                }

                                Button(
                                    onClick = { importBackupPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_import_backup_file_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Import File", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                                }

                                FilledTonalIconButton(
                                    onClick = { viewModel.refreshAvailableBackups() },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("admin_refresh_backups_button")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Search Backups")
                                }
                            }
                        }

                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Backups save the complete game state — fixtures, predictions, match results, locked/unlocked status, prizes, entry fee, and workflow flags — and mirror to Documents/UnbeatenAdminBackups so they survive app updates or reinstalls.",
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF00C853),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "MATCHING CURRENT FIXTURES (${matchingBackups.size})",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    color = Color(0xFF00C853)
                                )
                            }
                        }

                        if (matchingBackups.isEmpty()) {
                            item {
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "No saved backups match the current fixture list yet. Tap 'Backup Now' after receiving predictions, or tap 'Import File' to load an exported .fnc backup.",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        } else {
                            items(matchingBackups, key = { it.id }) { item ->
                                BackupRecordCard(
                                    summary = item,
                                    onRestoreClick = { pendingRestoreTarget = item },
                                    onShareClick = {
                                        coroutineScope.launch {
                                            val uri = viewModel.getShareableBackupUri(context, item)
                                            if (uri != null) {
                                                val intent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "*/*"
                                                    putExtra(Intent.EXTRA_STREAM, uri)
                                                    putExtra(Intent.EXTRA_SUBJECT, item.fileName)
                                                    clipData = ClipData.newRawUri("Admin Backup FNC", uri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(intent, "Export Backup (.fnc)"))
                                            }
                                        }
                                    },
                                    onDeleteClick = { pendingDeleteTarget = item }
                                )
                            }
                        }

                        if (otherBackups.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = { showOtherBackups = !showOtherBackups },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("admin_toggle_other_backups_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (showOtherBackups) "Hide Other Fixture Backups (${otherBackups.size})"
                                        else "Show Other Fixture Backups (${otherBackups.size})",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            if (showOtherBackups) {
                                items(otherBackups, key = { it.id }) { item ->
                                    BackupRecordCard(
                                        summary = item,
                                        onRestoreClick = { pendingRestoreTarget = item },
                                        onShareClick = {
                                            coroutineScope.launch {
                                                val uri = viewModel.getShareableBackupUri(context, item)
                                                if (uri != null) {
                                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                                        type = "*/*"
                                                        putExtra(Intent.EXTRA_STREAM, uri)
                                                        putExtra(Intent.EXTRA_SUBJECT, item.fileName)
                                                        clipData = ClipData.newRawUri("Admin Backup FNC", uri)
                                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                    }
                                                    context.startActivity(Intent.createChooser(intent, "Export Backup (.fnc)"))
                                                }
                                            }
                                        },
                                        onDeleteClick = { pendingDeleteTarget = item }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Restore Confirmation In-Window Overlay
        pendingRestoreTarget?.let { target ->
            val formattedTime = remember(target.backupTimestamp) {
                SimpleDateFormat("MMM dd, yyyy • HH:mm:ss", Locale.getDefault()).format(Date(target.backupTimestamp))
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 460.dp)
                        .testTag("admin_restore_confirm_dialog"),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Restore Full Game State?",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Game #${target.matchweek} • ${target.fixtureCount} fixtures • ${target.predictionCount} picks • ${if (target.isLocked) "Locked" else "Unlocked"}",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text("Backup Time: $formattedTime", fontSize = 12.sp)
                        Text("Fixtures: ${target.fixturePreview}", fontSize = 12.sp)
                        Text("Participants: ${target.participantPreview}", fontSize = 12.sp)
                        val stateSummaryParts = buildList {
                            add("Status: ${if (target.isLocked) "Locked" else "Unlocked"}")
                            if (target.resultsCount > 0) add("${target.resultsCount} results")
                            if (target.isFixturesPosted) add("Fixtures Posted")
                            if (target.isAllPicksShared) add("All Picks Shared")
                            if (target.isStandingsCalculated) add("Standings Calculated")
                            if (target.hasPrizes) add("Prizes Saved")
                            if (target.entryFee.isNotBlank()) add("Fee: ${target.entryFee}")
                        }
                        Text(
                            text = stateSummaryParts.joinToString(" • "),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            text = "Restoring will return Game #${target.matchweek} back to this exact snapshot, including its fixtures, predictions, match results, ${if (target.isLocked) "locked" else "unlocked"} state, prizes, entry fee, and game flags.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { pendingRestoreTarget = null }) {
                                Text("Cancel")
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val chosen = target
                                    pendingRestoreTarget = null
                                    viewModel.restorePredictionBackup(chosen) { ok ->
                                        if (ok) onDismiss()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853), contentColor = Color.White),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("admin_restore_confirm_yes")
                            ) {
                                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Restore Now", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Delete Backup Confirmation In-Window Overlay
        pendingDeleteTarget?.let { target ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 420.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Delete Backup?", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("Delete backup '${target.fileName}' permanently?", fontSize = 13.sp)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { pendingDeleteTarget = null }) {
                                Text("Cancel")
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    val chosen = target
                                    pendingDeleteTarget = null
                                    viewModel.deletePredictionBackup(chosen)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text("Delete", fontWeight = FontWeight.Bold)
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
private fun BackupRecordCard(
    summary: PredictionBackupSummary,
    onRestoreClick: () -> Unit,
    onShareClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val formattedTime = remember(summary.backupTimestamp) {
        SimpleDateFormat("MMM dd, yyyy • HH:mm:ss", Locale.getDefault()).format(Date(summary.backupTimestamp))
    }

    Card(
        onClick = onRestoreClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_backup_item_${summary.fileName}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (summary.matchesCurrentFixtures) 1.5.dp else 1.dp,
            color = if (summary.matchesCurrentFixtures) Color(0xFF00C853).copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = if (summary.matchesCurrentFixtures) Color(0xFF00C853) else MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "Game #${summary.matchweek}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = if (summary.matchesCurrentFixtures) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "${summary.predictionCount} Picks",
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = summary.sourceLabel,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 9.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (summary.resultsCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "${summary.resultsCount} Res",
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Surface(
                        color = if (summary.isLocked) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            if (summary.isLocked) {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = "Locked Snapshot",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                            Text(
                                text = if (summary.isLocked) "Locked" else "Open",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 9.sp,
                                color = if (summary.isLocked) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Text(
                text = "Saved: $formattedTime",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = "Fixtures (${summary.fixtureCount}): ${summary.fixturePreview}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = "Users: ${summary.participantPreview}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onRestoreClick,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("admin_backup_restore_btn_${summary.fileName}"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Load Backup", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }

                IconButton(
                    onClick = onShareClick,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Share Backup File", tint = MaterialTheme.colorScheme.primary)
                }

                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete Backup", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

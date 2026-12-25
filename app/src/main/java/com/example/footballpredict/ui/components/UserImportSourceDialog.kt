package com.example.footballpredict.ui.components

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.footballpredict.data.settings.AppStrings
import com.example.footballpredict.util.MatchCompatibilityValidator
import com.example.footballpredict.util.UsbTransferHelper
import com.example.footballpredict.util.rememberUsbVolumesState
import kotlinx.coroutines.launch

/**
 * Clean Material 3 dialog giving the User a choice between:
 * 1. **Import from USB Flash**: automatically searches `<USB>/UnbeatenTransfer/` (and USB root)
 *    for the matching `.fnc` file type (`MATCHES`, `ALL_PICKS`, or `STANDINGS`) and imports it;
 *    if not found (or no USB inserted), clearly informs the user and falls back to manual file selection.
 * 2. **Import from Files**: opens the standard manual `.fnc` document picker.
 */
@Composable
fun UserImportSourceDialog(
    visible: Boolean,
    category: UsbTransferHelper.ImportCategory,
    activeMatchweek: Int,
    localFixtures: List<MatchCompatibilityValidator.FixtureRef>,
    onDismiss: () -> Unit,
    onAutoImportPayload: (fileName: String, rawContent: String) -> Unit,
    onSelectManualFile: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val liveUsbVolumes = rememberUsbVolumesState()
    var refreshedVolumes by remember { mutableStateOf(liveUsbVolumes) }
    var isSearching by remember { mutableStateOf(false) }

    val titleText = AppStrings.get("import_source_title")
    val subtitleText = AppStrings.get("import_source_subtitle")
    val importUsbLabel = AppStrings.get("import_from_usb")
    val importFilesLabel = AppStrings.get("import_from_files")
    val importFilesDesc = AppStrings.get("import_from_files_desc")
    val usbNotDetectedDesc = AppStrings.get("usb_not_detected_desc")
    val usbSearchingText = AppStrings.get("usb_searching")
    val usbNotFoundManualText = AppStrings.get("usb_not_found_manual")
    val usbNotInsertedManualText = AppStrings.get("usb_not_inserted_manual")
    val cancelLabel = AppStrings.get("cancel")

    LaunchedEffect(visible, liveUsbVolumes) {
        if (visible) {
            refreshedVolumes = UsbTransferHelper.detectMountedUsbVolumes(context)
        }
    }

    val usbFolderPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val treeUri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && treeUri != null) {
            val primaryVol = refreshedVolumes.firstOrNull()
            UsbTransferHelper.persistUsbTreeUri(context, treeUri, primaryVol?.uuid)
            coroutineScope.launch {
                isSearching = true
                val found = UsbTransferHelper.scanTreeUriForCategory(
                    context = context,
                    treeUri = treeUri,
                    category = category,
                    activeMatchweek = activeMatchweek,
                    localFixtures = localFixtures
                )
                isSearching = false
                if (found != null) {
                    onDismiss()
                    onAutoImportPayload(found.fileName, found.rawContent)
                } else {
                    onDismiss()
                    onStatusMessage(usbNotFoundManualText)
                    onSelectManualFile()
                }
            }
        }
    }

    if (!visible) return

    val usbConnected = refreshedVolumes.isNotEmpty() || UsbTransferHelper.hasAttachedUsbMassStorageHardware(context)
    val primaryVolume = refreshedVolumes.firstOrNull()
    val usbConnectedDesc = AppStrings.format("usb_connected_desc", primaryVolume?.displayName ?: "USB Drive")

    AlertDialog(
        onDismissRequest = { if (!isSearching) onDismiss() },
        title = {
            Text(
                text = titleText,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isSearching) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(usbSearchingText, fontWeight = FontWeight.Medium)
                    }
                } else {
                    // Option 1: Import from USB Flash
                    Surface(
                        onClick = {
                            val currentVolumes = UsbTransferHelper.detectMountedUsbVolumes(context)
                            refreshedVolumes = currentVolumes
                            val isInsertedNow = currentVolumes.isNotEmpty() ||
                                UsbTransferHelper.hasAttachedUsbMassStorageHardware(context)
                            if (!isInsertedNow) {
                                onDismiss()
                                onStatusMessage(usbNotInsertedManualText)
                                onSelectManualFile()
                            } else {
                                coroutineScope.launch {
                                    isSearching = true
                                    val searchResult = UsbTransferHelper.searchUsbForCategory(
                                        context = context,
                                        category = category,
                                        activeMatchweek = activeMatchweek,
                                        localFixtures = localFixtures
                                    )
                                    isSearching = false
                                    when (searchResult) {
                                        is UsbTransferHelper.UsbAutoImportSearchResult.Found -> {
                                            onDismiss()
                                            onAutoImportPayload(
                                                searchResult.file.fileName,
                                                searchResult.file.rawContent
                                            )
                                        }
                                        is UsbTransferHelper.UsbAutoImportSearchResult.NeedsFolderPermission -> {
                                            usbFolderPermissionLauncher.launch(
                                                UsbTransferHelper.createUsbFolderPickerIntent(searchResult.volume)
                                            )
                                        }
                                        is UsbTransferHelper.UsbAutoImportSearchResult.NotFound -> {
                                            onDismiss()
                                            onStatusMessage(usbNotFoundManualText)
                                            onSelectManualFile()
                                        }
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (usbConnected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        },
                        border = BorderStroke(
                            width = if (usbConnected) 1.5.dp else 1.dp,
                            color = if (usbConnected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("user_import_from_usb_btn")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Usb,
                                contentDescription = importUsbLabel,
                                tint = if (usbConnected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = importUsbLabel,
                                    fontWeight = FontWeight.Bold,
                                    color = if (usbConnected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    fontSize = 14.sp
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (usbConnected) usbConnectedDesc else usbNotDetectedDesc,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (usbConnected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }

                    // Option 2: Import from Files (manual picker)
                    Surface(
                        onClick = {
                            onDismiss()
                            onSelectManualFile()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("user_import_from_files_btn")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = importFilesLabel,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = importFilesLabel,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = importFilesDesc,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSearching
            ) {
                Text(cancelLabel)
            }
        }
    )
}

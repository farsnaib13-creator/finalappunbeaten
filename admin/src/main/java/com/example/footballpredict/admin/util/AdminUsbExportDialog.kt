package com.example.footballpredict.admin.util

import android.app.Activity
import android.content.Intent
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
import androidx.compose.material.icons.filled.Share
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
import kotlinx.coroutines.launch
import org.json.JSONObject

data class PendingAdminFncExport(
    val kind: UsbTransferHelper.ExportKind,
    val matchweek: Int,
    val suggestedFileName: String,
    val payloadJson: JSONObject,
    val onShareViaChooser: () -> Unit
)

/**
 * Clean Material 3 export dialog that lets the Admin:
 * 1. Save the `.fnc` file directly to Device Files (`CreateDocument`),
 * 2. Share via Quick Share / messaging apps (`ACTION_SEND`), and
 * 3. When a USB flash drive is inserted, save directly into `<USB>/UnbeatenTransfer/`
 *    so the User app can auto-import it when the flash drive is plugged in.
 */
@Composable
fun AdminExportDestinationDialog(
    pendingExport: PendingAdminFncExport?,
    onDismiss: () -> Unit,
    onResultMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val liveUsbVolumes = rememberUsbVolumesState()
    var refreshedVolumes by remember { mutableStateOf(liveUsbVolumes) }
    var isBusy by remember { mutableStateOf(false) }

    LaunchedEffect(pendingExport, liveUsbVolumes) {
        refreshedVolumes = UsbTransferHelper.detectMountedUsbVolumes(context)
    }

    val saveToFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val current = pendingExport ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            coroutineScope.launch {
                isBusy = true
                val ok = UsbTransferHelper.writePayloadToDocumentUri(context, uri, current.payloadJson)
                isBusy = false
                if (ok) {
                    onResultMessage("Saved ${current.suggestedFileName} to Files!")
                    onDismiss()
                } else {
                    onResultMessage("Failed to save ${current.suggestedFileName} to Files.")
                }
            }
        }
    }

    val usbFolderPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val current = pendingExport ?: return@rememberLauncherForActivityResult
        val treeUri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && treeUri != null) {
            val primaryVol = refreshedVolumes.firstOrNull()
            UsbTransferHelper.persistUsbTreeUri(context, treeUri, primaryVol?.uuid)
            coroutineScope.launch {
                isBusy = true
                val usbFileName = UsbTransferHelper.buildTransferFileName(current.kind, current.matchweek)
                val writeResult = UsbTransferHelper.writePayloadToUsbTree(
                    context = context,
                    treeUri = treeUri,
                    fileName = usbFileName,
                    payloadJson = current.payloadJson
                )
                isBusy = false
                if (writeResult.success) {
                    onResultMessage("Saved to USB Flash: ${writeResult.displayPath}")
                    onDismiss()
                } else {
                    onResultMessage(writeResult.errorMessage ?: "Could not save file to USB Flash.")
                }
            }
        }
    }

    if (pendingExport == null) return

    val usbConnected = refreshedVolumes.isNotEmpty() || UsbTransferHelper.hasAttachedUsbMassStorageHardware(context)
    val primaryVolume = refreshedVolumes.firstOrNull()
    val usbFileName = UsbTransferHelper.buildTransferFileName(pendingExport.kind, pendingExport.matchweek)

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = {
            Text(
                text = "Export ${pendingExport.kind.label} (Game #${pendingExport.matchweek})",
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
                    text = "Choose where to save or share this .FNC file:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (isBusy) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("Saving file...", fontWeight = FontWeight.Medium)
                    }
                } else {
                    // Option 1: Save directly to USB Flash (shown when USB flash is inserted)
                    if (usbConnected) {
                        Surface(
                            onClick = {
                                val existingTree = UsbTransferHelper.getPersistedUsbTreeUri(context, primaryVolume?.uuid)
                                if (existingTree != null) {
                                    coroutineScope.launch {
                                        isBusy = true
                                        val writeResult = UsbTransferHelper.writePayloadToUsbTree(
                                            context = context,
                                            treeUri = existingTree,
                                            fileName = usbFileName,
                                            payloadJson = pendingExport.payloadJson
                                        )
                                        isBusy = false
                                        if (writeResult.success) {
                                            onResultMessage("Saved to USB Flash: ${writeResult.displayPath}")
                                            onDismiss()
                                        } else {
                                            // Re-request USB folder permission if previous grant became stale
                                            UsbTransferHelper.clearPersistedUsbTreeUri(context, primaryVolume?.uuid)
                                            usbFolderPermissionLauncher.launch(
                                                UsbTransferHelper.createUsbFolderPickerIntent(primaryVolume)
                                            )
                                        }
                                    }
                                } else {
                                    usbFolderPermissionLauncher.launch(
                                        UsbTransferHelper.createUsbFolderPickerIntent(primaryVolume)
                                    )
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("admin_export_usb_btn")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Usb,
                                    contentDescription = "Save to USB Flash",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Save to USB Flash (${primaryVolume?.displayName ?: "USB Drive"})",
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontSize = 14.sp
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = "Saves to ${UsbTransferHelper.TRANSFER_FOLDER_NAME}/$usbFileName for automatic User app import",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }

                    // Option 2: Save to Device Files
                    Surface(
                        onClick = {
                            saveToFilesLauncher.launch(pendingExport.suggestedFileName)
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_export_save_files_btn")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = "Save to Files",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Save to Files",
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "Choose any folder in device storage (${pendingExport.suggestedFileName})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Option 3: Share via Quick Share / Messaging Apps
                    Surface(
                        onClick = {
                            val shareAction = pendingExport.onShareViaChooser
                            onDismiss()
                            shareAction()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_export_share_btn")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share via Apps",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Share via Quick Share / Apps",
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "Send .FNC file using Android Share Sheet",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (!usbConnected) {
                        Text(
                            text = "Tip: Insert a USB flash drive to unlock direct Save to USB Flash for automatic User app import.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .testTag("admin_export_no_usb_hint")
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy
            ) {
                Text("Cancel")
            }
        }
    )
}

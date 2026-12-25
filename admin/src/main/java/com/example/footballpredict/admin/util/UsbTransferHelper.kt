package com.example.footballpredict.admin.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Handles USB OTG flash drive detection and SAF-based reading/writing inside the standardized
 * `UnbeatenTransfer/` folder so files saved by the Admin app can be auto-discovered by the User app.
 */
object UsbTransferHelper {

    const val TRANSFER_FOLDER_NAME = "UnbeatenTransfer"
    private const val PREFS_NAME = "unbeaten_admin_usb_prefs"
    private const val KEY_LAST_TREE_URI = "last_usb_tree_uri"
    private const val KEY_VOLUME_PREFIX = "usb_tree_uri_"

    enum class ExportKind(val label: String) {
        MATCHES("Matches"),
        ALL_PICKS("All Picks"),
        STANDINGS("Standings & Results")
    }

    data class UsbVolumeInfo(
        val uuid: String,
        val displayName: String,
        val storageVolume: StorageVolume?,
        val directDirectory: File? = null
    )

    data class UsbWriteResult(
        val success: Boolean,
        val displayPath: String = "",
        val errorMessage: String? = null,
        val needsFolderPermission: Boolean = false
    )

    fun buildTransferFileName(kind: ExportKind, matchweek: Int): String = when (kind) {
        ExportKind.MATCHES -> "Unbeaten_Game${matchweek}_Matches.fnc"
        ExportKind.ALL_PICKS -> "Unbeaten_Game${matchweek}_AllPicks.fnc"
        ExportKind.STANDINGS -> "Unbeaten_Game${matchweek}_Standings.fnc"
    }

    /**
     * Detects mounted removable storage volumes (USB flash drives / OTG drives).
     */
    fun detectMountedUsbVolumes(context: Context): List<UsbVolumeInfo> {
        val result = mutableListOf<UsbVolumeInfo>()
        try {
            val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            if (storageManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val volumes = storageManager.storageVolumes
                for (vol in volumes) {
                    val isRemovableExternal = vol.isRemovable && !vol.isPrimary
                    val isMounted = vol.state == Environment.MEDIA_MOUNTED
                    if (isRemovableExternal && isMounted) {
                        val uuid = vol.uuid?.takeIf { it.isNotBlank() }
                            ?: vol.getDescription(context)?.takeIf { it.isNotBlank() }
                            ?: "USB_EXTERNAL"
                        val desc = vol.getDescription(context)?.takeIf { it.isNotBlank() } ?: "USB Flash Drive"
                        val directDir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching { vol.directory }.getOrNull()
                        } else {
                            null
                        }
                        result.add(
                            UsbVolumeInfo(
                                uuid = uuid,
                                displayName = desc,
                                storageVolume = vol,
                                directDirectory = directDir
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    /**
     * Checks if a USB Mass Storage hardware device is physically attached (even if still mounting).
     */
    fun hasAttachedUsbMassStorageHardware(context: Context): Boolean {
        return try {
            val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager ?: return false
            usbManager.deviceList.values.any { device ->
                (0 until device.interfaceCount).any { idx ->
                    device.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isUsbFlashInserted(context: Context): Boolean =
        detectMountedUsbVolumes(context).isNotEmpty() || hasAttachedUsbMassStorageHardware(context)

    /**
     * Builds an `ACTION_OPEN_DOCUMENT_TREE` intent pre-targeted to the inserted USB flash drive
     * when running on Android 10+ (API 29+).
     */
    fun createUsbFolderPickerIntent(volume: UsbVolumeInfo?): Intent {
        if (volume?.storageVolume != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val intent = volume.storageVolume.createOpenDocumentTreeIntent()
                intent.addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                )
                return intent
            }
        }
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
    }

    fun persistUsbTreeUri(context: Context, treeUri: Uri, volumeUuid: String?) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit().putString(KEY_LAST_TREE_URI, treeUri.toString())
        if (!volumeUuid.isNullOrBlank()) {
            editor.putString(KEY_VOLUME_PREFIX + volumeUuid, treeUri.toString())
        }
        editor.apply()
    }

    fun getPersistedUsbTreeUri(context: Context, volumeUuid: String?): Uri? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val candidates = buildList {
            if (!volumeUuid.isNullOrBlank()) {
                prefs.getString(KEY_VOLUME_PREFIX + volumeUuid, null)?.let { add(it) }
            }
            prefs.getString(KEY_LAST_TREE_URI, null)?.let { add(it) }
        }.distinct()

        val persistedUris = runCatching {
            context.contentResolver.persistedUriPermissions
                .filter { it.isReadPermission && it.isWritePermission }
                .map { it.uri }
                .toSet()
        }.getOrDefault(emptySet())

        for (raw in candidates) {
            val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: continue
            if (persistedUris.isNotEmpty() && uri !in persistedUris) continue
            if (isTreeUriAccessible(context, uri)) {
                return uri
            }
        }
        return null
    }

    fun clearPersistedUsbTreeUri(context: Context, volumeUuid: String? = null) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit().remove(KEY_LAST_TREE_URI)
        if (!volumeUuid.isNullOrBlank()) {
            editor.remove(KEY_VOLUME_PREFIX + volumeUuid)
        }
        editor.apply()
    }

    private fun isTreeUriAccessible(context: Context, treeUri: Uri): Boolean {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null
            )?.use { it.moveToFirst() } == true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Writes an `.fnc` payload into `<USB>/UnbeatenTransfer/<fileName>` using SAF [DocumentsContract].
     * Replaces any existing file with the same name inside `UnbeatenTransfer/` so there are no duplicates.
     */
    suspend fun writePayloadToUsbTree(
        context: Context,
        treeUri: Uri,
        fileName: String,
        payloadJson: JSONObject
    ): UsbWriteResult = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val rootName = queryDisplayName(context, rootDocUri)

            val targetFolderDocId: String = if (rootName.equals(TRANSFER_FOLDER_NAME, ignoreCase = true)) {
                rootDocId
            } else {
                findChildDocumentId(context, treeUri, rootDocId, TRANSFER_FOLDER_NAME, isDirectory = true)
                    ?: run {
                        val created = DocumentsContract.createDocument(
                            resolver,
                            rootDocUri,
                            DocumentsContract.Document.MIME_TYPE_DIR,
                            TRANSFER_FOLDER_NAME
                        ) ?: return@withContext UsbWriteResult(
                            success = false,
                            errorMessage = "Could not create '$TRANSFER_FOLDER_NAME' folder on USB drive."
                        )
                        DocumentsContract.getDocumentId(created)
                    }
            }

            // Delete existing file with the exact same name so User app always finds one clean copy
            val existingFileDocId = findChildDocumentId(context, treeUri, targetFolderDocId, fileName, isDirectory = false)
            if (existingFileDocId != null) {
                runCatching {
                    val existingUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, existingFileDocId)
                    DocumentsContract.deleteDocument(resolver, existingUri)
                }
            }

            val folderDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetFolderDocId)
            val newFileUri = DocumentsContract.createDocument(
                resolver,
                folderDocUri,
                "application/octet-stream",
                fileName
            ) ?: return@withContext UsbWriteResult(
                success = false,
                errorMessage = "Could not create '$fileName' on USB drive."
            )

            val encoded = encodePayloadToFncBytes(payloadJson)
            resolver.openOutputStream(newFileUri, "wt")?.use { out ->
                out.write(encoded)
                out.flush()
            } ?: return@withContext UsbWriteResult(
                success = false,
                errorMessage = "Could not open USB file for writing."
            )

            UsbWriteResult(
                success = true,
                displayPath = "$TRANSFER_FOLDER_NAME/$fileName"
            )
        } catch (e: Exception) {
            e.printStackTrace()
            UsbWriteResult(
                success = false,
                errorMessage = "USB write failed: ${e.localizedMessage ?: "Check USB connection"}"
            )
        }
    }

    /**
     * Writes an `.fnc` payload directly to a local/test directory inside `UnbeatenTransfer/`
     * (used when direct write access is available or in JVM/Robolectric tests).
     */
    fun writePayloadToDirectDirectory(
        rootDir: File,
        fileName: String,
        payloadJson: JSONObject
    ): UsbWriteResult {
        return try {
            val transferDir = if (rootDir.name.equals(TRANSFER_FOLDER_NAME, ignoreCase = true)) {
                rootDir
            } else {
                File(rootDir, TRANSFER_FOLDER_NAME)
            }
            if (!transferDir.exists()) transferDir.mkdirs()
            val outFile = File(transferDir, fileName)
            FncFileCodec.writeFncFile(outFile, payloadJson)
            UsbWriteResult(
                success = true,
                displayPath = "$TRANSFER_FOLDER_NAME/$fileName"
            )
        } catch (e: Exception) {
            UsbWriteResult(
                success = false,
                errorMessage = "Could not save file: ${e.localizedMessage}"
            )
        }
    }

    /**
     * Writes an `.fnc` payload to a user-chosen document URI (from `CreateDocument` "Save to Files").
     */
    suspend fun writePayloadToDocumentUri(
        context: Context,
        documentUri: Uri,
        payloadJson: JSONObject
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val encoded = encodePayloadToFncBytes(payloadJson)
            context.contentResolver.openOutputStream(documentUri, "wt")?.use { out ->
                out.write(encoded)
                out.flush()
            } != null
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun encodePayloadToFncBytes(payloadJson: JSONObject): ByteArray {
        val rawJson = payloadJson.toString()
        val encoded = android.util.Base64.encodeToString(
            rawJson.toByteArray(Charsets.UTF_8),
            android.util.Base64.NO_WRAP
        )
        return encoded.toByteArray(Charsets.UTF_8)
    }

    private fun queryDisplayName(context: Context, documentUri: Uri): String {
        return try {
            context.contentResolver.query(
                documentUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) ?: "" else ""
            } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun findChildDocumentId(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        targetName: String,
        isDirectory: Boolean
    ): String? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        return try {
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                ),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2) ?: ""
                    val entryIsDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    if (entryIsDir == isDirectory && name.equals(targetName, ignoreCase = true)) {
                        return docId
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
fun rememberUsbVolumesState(): List<UsbTransferHelper.UsbVolumeInfo> {
    val context = LocalContext.current
    var volumes by remember { mutableStateOf(UsbTransferHelper.detectMountedUsbVolumes(context)) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                volumes = UsbTransferHelper.detectMountedUsbVolumes(context)
            }
        }
        val mediaFilter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addDataScheme("file")
        }
        val usbFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, mediaFilter, Context.RECEIVER_NOT_EXPORTED)
            context.registerReceiver(receiver, usbFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, mediaFilter)
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, usbFilter)
        }
        volumes = UsbTransferHelper.detectMountedUsbVolumes(context)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    return volumes
}

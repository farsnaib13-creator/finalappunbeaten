package com.example.footballpredict.util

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
 * Handles USB OTG flash drive detection and automatic `.fnc` file discovery inside the
 * standardized `UnbeatenTransfer/` folder created by the Admin app.
 */
object UsbTransferHelper {

    const val TRANSFER_FOLDER_NAME = "UnbeatenTransfer"
    private const val PREFS_NAME = "unbeaten_user_usb_prefs"
    private const val KEY_LAST_TREE_URI = "last_usb_tree_uri"
    private const val KEY_VOLUME_PREFIX = "usb_tree_uri_"

    enum class ImportCategory {
        MATCHES,
        ALL_PICKS,
        STANDINGS
    }

    data class UsbVolumeInfo(
        val uuid: String,
        val displayName: String,
        val storageVolume: StorageVolume?,
        val directDirectory: File? = null
    )

    data class DiscoveredUsbFile(
        val fileName: String,
        val rawContent: String,
        val decodedJson: JSONObject,
        val matchweek: Int,
        val sortTimestamp: Long,
        val isFixtureCompatible: Boolean
    )

    sealed class UsbAutoImportSearchResult {
        data class Found(val file: DiscoveredUsbFile) : UsbAutoImportSearchResult()
        data class NeedsFolderPermission(val volume: UsbVolumeInfo?) : UsbAutoImportSearchResult()
        data class NotFound(val reason: String) : UsbAutoImportSearchResult()
    }

    fun detectMountedUsbVolumes(context: Context): List<UsbVolumeInfo> {
        val result = mutableListOf<UsbVolumeInfo>()
        try {
            val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            if (storageManager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                for (vol in storageManager.storageVolumes) {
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

    fun createUsbFolderPickerIntent(volume: UsbVolumeInfo?): Intent {
        if (volume?.storageVolume != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val intent = volume.storageVolume.createOpenDocumentTreeIntent()
                intent.addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                )
                return intent
            }
        }
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
    }

    fun persistUsbTreeUri(context: Context, treeUri: Uri, volumeUuid: String?) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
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
                .filter { it.isReadPermission }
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
     * Classifies whether a decoded `.fnc` JSON payload matches the requested [category].
     */
    fun matchesCategory(json: JSONObject, category: ImportCategory): Boolean {
        val type = json.optString("type", json.optString("t", ""))
        val hasFixtures = json.has("fixtures")
        val hasAllPreds = json.has("allPredictions")
        val hasPreds = json.has("predictions") || json.has("p")
        val hasResultsOrLb = json.has("results") || json.has("leaderboard")

        return when (category) {
            ImportCategory.MATCHES -> {
                type == "FP_GAMEWEEK_FIXTURES_EXPORT" ||
                    (hasFixtures && !hasAllPreds && !hasResultsOrLb)
            }
            ImportCategory.ALL_PICKS -> {
                type == "FP_ALL_PICKS_EXPORT" ||
                    type == "FP_PEER_PICKS_SHARE" ||
                    type == "FP_PARTICIPANT_PREDICTION_EXPORT" ||
                    type == "FP_SUB" ||
                    hasAllPreds ||
                    hasPreds
            }
            ImportCategory.STANDINGS -> {
                type == "FP_STANDINGS_RESULTS_EXPORT" ||
                    type == "FP_PEER_STANDINGS_SHARE" ||
                    type == "FP_GAMEWEEK_RESULTS" ||
                    type == "FP_GAMEWEEK_SYNC" ||
                    hasResultsOrLb
            }
        }
    }

    /**
     * Automatically searches for the best matching `.fnc` file on the inserted USB flash drive:
     * 1. Checks persisted SAF tree URI (`UnbeatenTransfer/` first, then USB root).
     * 2. Falls back to readable direct mount directory (if OS allows direct read on API 30+).
     * 3. If USB is connected but folder permission hasn't been granted yet, returns [UsbAutoImportSearchResult.NeedsFolderPermission].
     */
    suspend fun searchUsbForCategory(
        context: Context,
        category: ImportCategory,
        activeMatchweek: Int,
        localFixtures: List<MatchCompatibilityValidator.FixtureRef>
    ): UsbAutoImportSearchResult = withContext(Dispatchers.IO) {
        val volumes = detectMountedUsbVolumes(context)
        val primaryVolume = volumes.firstOrNull()

        // 1. Try persisted SAF tree URI first
        val persistedTree = getPersistedUsbTreeUri(context, primaryVolume?.uuid)
        if (persistedTree != null) {
            val found = scanTreeUriForCategory(
                context = context,
                treeUri = persistedTree,
                category = category,
                activeMatchweek = activeMatchweek,
                localFixtures = localFixtures
            )
            if (found != null) {
                return@withContext UsbAutoImportSearchResult.Found(found)
            }
            return@withContext UsbAutoImportSearchResult.NotFound(
                "No matching ${categoryLabel(category)} file found in USB '$TRANSFER_FOLDER_NAME' folder."
            )
        }

        // 2. Try direct readable mount folder if available (e.g., some devices or test mounts)
        val directDir = primaryVolume?.directDirectory
        if (directDir != null && directDir.exists() && directDir.canRead()) {
            val found = scanDirectDirectoryForCategory(
                rootDir = directDir,
                category = category,
                activeMatchweek = activeMatchweek,
                localFixtures = localFixtures
            )
            if (found != null) {
                return@withContext UsbAutoImportSearchResult.Found(found)
            }
        }

        // 3. Request one-time SAF folder access to the USB drive so future imports are 1-tap automatic
        if (primaryVolume != null || hasAttachedUsbMassStorageHardware(context)) {
            return@withContext UsbAutoImportSearchResult.NeedsFolderPermission(primaryVolume)
        }

        UsbAutoImportSearchResult.NotFound("No USB flash drive detected.")
    }

    /**
     * Scans a granted SAF [treeUri] (`UnbeatenTransfer/` first, then root) for the best matching file.
     */
    suspend fun scanTreeUriForCategory(
        context: Context,
        treeUri: Uri,
        category: ImportCategory,
        activeMatchweek: Int,
        localFixtures: List<MatchCompatibilityValidator.FixtureRef>
    ): DiscoveredUsbFile? = withContext(Dispatchers.IO) {
        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
            val rootName = queryDisplayName(context, rootDocUri)

            val foldersToScan = mutableListOf<String>()
            if (rootName.equals(TRANSFER_FOLDER_NAME, ignoreCase = true)) {
                foldersToScan.add(rootDocId)
            } else {
                val transferDocId = findChildDirectoryId(context, treeUri, rootDocId, TRANSFER_FOLDER_NAME)
                if (transferDocId != null) {
                    foldersToScan.add(transferDocId)
                }
                foldersToScan.add(rootDocId)
            }

            val candidates = mutableListOf<DiscoveredUsbFile>()
            for (folderDocId in foldersToScan) {
                val childEntries = listCandidateFilesInTree(context, treeUri, folderDocId)
                for ((docId, fileName, lastModified) in childEntries) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val raw = runCatching {
                        context.contentResolver.openInputStream(docUri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull() ?: continue
                    evaluateCandidate(
                        fileName = fileName,
                        rawContent = raw,
                        lastModified = lastModified,
                        category = category,
                        activeMatchweek = activeMatchweek,
                        localFixtures = localFixtures
                    )?.let { candidates.add(it) }
                }
                if (candidates.isNotEmpty()) break // Prefer files inside UnbeatenTransfer/ when present
            }

            selectBestCandidate(candidates, category, activeMatchweek)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Scans a direct filesystem directory (`<rootDir>/UnbeatenTransfer/` first, then `<rootDir>`)
     * for the best matching `.fnc` file. Also used directly in unit/Robolectric tests.
     */
    fun scanDirectDirectoryForCategory(
        rootDir: File,
        category: ImportCategory,
        activeMatchweek: Int,
        localFixtures: List<MatchCompatibilityValidator.FixtureRef>
    ): DiscoveredUsbFile? {
        val dirsToScan = buildList {
            if (rootDir.name.equals(TRANSFER_FOLDER_NAME, ignoreCase = true)) {
                add(rootDir)
            } else {
                val sub = File(rootDir, TRANSFER_FOLDER_NAME)
                if (sub.exists() && sub.isDirectory) add(sub)
                add(rootDir)
            }
        }

        val candidates = mutableListOf<DiscoveredUsbFile>()
        for (dir in dirsToScan) {
            val files = dir.listFiles()?.filter {
                it.isFile && (it.name.endsWith(".fnc", ignoreCase = true) || it.name.endsWith(".json", ignoreCase = true))
            }.orEmpty()
            for (f in files) {
                val raw = runCatching { f.readText() }.getOrNull() ?: continue
                evaluateCandidate(
                    fileName = f.name,
                    rawContent = raw,
                    lastModified = f.lastModified(),
                    category = category,
                    activeMatchweek = activeMatchweek,
                    localFixtures = localFixtures
                )?.let { candidates.add(it) }
            }
            if (candidates.isNotEmpty()) break
        }
        return selectBestCandidate(candidates, category, activeMatchweek)
    }

    private fun evaluateCandidate(
        fileName: String,
        rawContent: String,
        lastModified: Long,
        category: ImportCategory,
        activeMatchweek: Int,
        localFixtures: List<MatchCompatibilityValidator.FixtureRef>
    ): DiscoveredUsbFile? {
        if (rawContent.isBlank()) return null
        val json = runCatching { FncFileCodec.decodeFncString(rawContent) }.getOrNull() ?: return null
        if (!matchesCategory(json, category)) return null

        val mw = json.optInt("matchweek", json.optInt("mw", activeMatchweek))
        val exportedAt = json.optLong("exportedAt", 0L)
        val sortTs = maxOf(exportedAt, lastModified)

        val isCompatible = if (category == ImportCategory.MATCHES) {
            true
        } else if (mw == activeMatchweek && localFixtures.isNotEmpty()) {
            MatchCompatibilityValidator.validatePayloadAgainstLocalFixtures(
                matchweek = mw,
                localFixtures = localFixtures,
                json = json,
                isFreshFixturesImport = false
            ) == null
        } else {
            // Different gameweek or no local fixtures loaded yet
            true
        }

        return DiscoveredUsbFile(
            fileName = fileName,
            rawContent = rawContent,
            decodedJson = json,
            matchweek = mw,
            sortTimestamp = sortTs,
            isFixtureCompatible = isCompatible
        )
    }

    private fun selectBestCandidate(
        candidates: List<DiscoveredUsbFile>,
        category: ImportCategory,
        activeMatchweek: Int
    ): DiscoveredUsbFile? {
        if (candidates.isEmpty()) return null
        return when (category) {
            ImportCategory.MATCHES -> {
                // Newest exported Matches file wins
                candidates.maxByOrNull { it.sortTimestamp }
            }
            ImportCategory.ALL_PICKS, ImportCategory.STANDINGS -> {
                // 1. Prefer files matching activeMatchweek AND matching the loaded fixtures!
                candidates
                    .filter { it.matchweek == activeMatchweek && it.isFixtureCompatible }
                    .maxByOrNull { it.sortTimestamp }
                    // 2. Otherwise if a file for activeMatchweek exists (even if mismatched, let ViewModel report mismatch clearly)
                    ?: candidates
                        .filter { it.matchweek == activeMatchweek }
                        .maxByOrNull { it.sortTimestamp }
                    // 3. Otherwise newest file of this category on USB
                    ?: candidates.maxByOrNull { it.sortTimestamp }
            }
        }
    }

    private fun categoryLabel(category: ImportCategory): String = when (category) {
        ImportCategory.MATCHES -> "Matches"
        ImportCategory.ALL_PICKS -> "All Picks"
        ImportCategory.STANDINGS -> "Standings"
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

    private fun findChildDirectoryId(
        context: Context,
        treeUri: Uri,
        parentDocId: String,
        targetName: String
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
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR &&
                        name.equals(targetName, ignoreCase = true)
                    ) {
                        return docId
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun listCandidateFilesInTree(
        context: Context,
        treeUri: Uri,
        folderDocId: String
    ): List<Triple<String, String, Long>> {
        val result = mutableListOf<Triple<String, String, Long>>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderDocId)
        try {
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                ),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val docId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2) ?: ""
                    val lastMod = if (!cursor.isNull(3)) cursor.getLong(3) else 0L
                    if (mime != DocumentsContract.Document.MIME_TYPE_DIR &&
                        (name.endsWith(".fnc", ignoreCase = true) || name.endsWith(".json", ignoreCase = true))
                    ) {
                        result.add(Triple(docId, name, lastMod))
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result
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

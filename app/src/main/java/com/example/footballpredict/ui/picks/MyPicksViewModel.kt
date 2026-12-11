package com.example.footballpredict.ui.picks

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.footballpredict.data.activation.ActivationManager
import com.example.footballpredict.data.db.FootballDatabase
import com.example.footballpredict.data.db.ParticipantPredictionEntity
import com.example.footballpredict.data.settings.AppSettings
import com.example.footballpredict.util.FncFileCodec
import com.example.footballpredict.util.PayloadSigner
import com.example.footballpredict.util.QrBitmapHelper
import com.example.footballpredict.util.UsernameUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MyPicksViewModel(application: Application) : AndroidViewModel(application) {
    private val db = FootballDatabase.getDatabase(application)
    private val dao = db.footballDao()
    private val activationManager = ActivationManager(application)

    companion object {
        const val ADMIN_PHONE_NUMBER = "+2917394890"
    }

    val activeMatchweek: StateFlow<Int> = AppSettings.activeMatchweek
    val isAdminLocked: StateFlow<Boolean> = AppSettings.isAdminLocked
    val adminLockedAt: StateFlow<Long?> = AppSettings.adminLockedAt

    val currentUsername: StateFlow<String> = activationManager.userProfileFlow
        .map { it.username }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val localDeviceId: String = activationManager.getDeviceId()

    val participantPredictions: StateFlow<List<ParticipantPredictionEntity>> = activeMatchweek
        .flatMapLatest { mw -> dao.getParticipantPredictions(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _scanMessage = MutableStateFlow<String?>(null)
    val scanMessage: StateFlow<String?> = _scanMessage.asStateFlow()

    private val _scanComplete = MutableStateFlow(false)
    val scanComplete: StateFlow<Boolean> = _scanComplete.asStateFlow()

    private val _scanProgressText = MutableStateFlow<String?>(null)
    val scanProgressText: StateFlow<String?> = _scanProgressText.asStateFlow()

    fun resetScanCompletion() {
        _scanComplete.value = false
        _scanProgressText.value = null
        accumulatedPicksFrames.clear()
    }

    private val _isSharingAllUsers = MutableStateFlow(false)
    val isSharingAllUsers: StateFlow<Boolean> = _isSharingAllUsers.asStateFlow()

    private val _animatedQrBitmaps = MutableStateFlow<List<Bitmap>>(emptyList())
    val animatedQrBitmaps: StateFlow<List<Bitmap>> = _animatedQrBitmaps.asStateFlow()

    private val _singleQrBitmap = MutableStateFlow<Bitmap?>(null)
    val singleQrBitmap: StateFlow<Bitmap?> = _singleQrBitmap.asStateFlow()

    private val _allPicksPayloadJson = MutableStateFlow<String?>(null)
    val allPicksPayloadJson: StateFlow<String?> = _allPicksPayloadJson.asStateFlow()

    private val scanMutex = Mutex()
    private val accumulatedPicksFrames = mutableMapOf<String, MutableMap<Int, List<ParticipantPredictionEntity>>>()

    init {
        AppSettings.init(application)
    }

    private fun resolveSmsTargetPrediction(targetUsername: String? = null): ParticipantPredictionEntity? {
        val picks = participantPredictions.value
        val devicePicks = picks.filter { it.deviceId == localDeviceId }.ifEmpty { picks }
        if (!targetUsername.isNullOrBlank()) {
            val matched = devicePicks.firstOrNull { it.username.equals(targetUsername.trim(), ignoreCase = true) }
            if (matched != null) return matched
        }
        return devicePicks.firstOrNull { !it.isSharedToAdmin } ?: devicePicks.firstOrNull()
    }

    fun buildSmsPredictionText(targetUsername: String? = null): String {
        val mw = activeMatchweek.value
        val chosen = resolveSmsTargetPrediction(targetUsername) ?: return ""
        val safeUsername = chosen.username.trim().ifBlank {
            currentUsername.value.trim().ifBlank { "User" }
        }.replace("\\s+".toRegex(), "_")

        val scoresList = try {
            val pArray = JSONArray(chosen.predictionsJson)
            val ordered = mutableListOf<String>()
            for (i in 0 until pArray.length()) {
                val pObj = pArray.getJSONObject(i)
                val h = pObj.optInt("homeScore", pObj.optInt("hs", 0))
                val a = pObj.optInt("awayScore", pObj.optInt("as", 0))
                ordered.add("$h-$a")
            }
            ordered
        } catch (e: Exception) {
            emptyList()
        }

        if (scoresList.isEmpty()) return ""
        return "UNB GN$mw $safeUsername ${scoresList.joinToString(" ")}"
    }

    fun sendSmsPrediction(
        context: Context,
        phoneNumber: String = ADMIN_PHONE_NUMBER,
        targetUsername: String? = null
    ) {
        val chosen = resolveSmsTargetPrediction(targetUsername)
        val smsBody = buildSmsPredictionText(targetUsername)
        if (smsBody.isBlank()) {
            _scanMessage.value = "No scored predictions found on this device to send via SMS."
            return
        }
        try {
            val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO).apply {
                data = android.net.Uri.parse("smsto:$phoneNumber")
                putExtra("sms_body", smsBody)
            }
            context.startActivity(android.content.Intent.createChooser(intent, "Send Prediction via SMS / Text"))
            if (chosen != null) {
                viewModelScope.launch {
                    dao.markParticipantPredictionsShared(listOf(chosen.id))
                }
            }
        } catch (e: Exception) {
            _scanMessage.value = "Failed to launch SMS app: ${e.message}"
        }
    }

    fun copySmsPredictionToClipboard(context: Context, targetUsername: String? = null) {
        val chosen = resolveSmsTargetPrediction(targetUsername)
        val smsBody = buildSmsPredictionText(targetUsername)
        if (smsBody.isBlank()) {
            _scanMessage.value = "No scored predictions found to copy as SMS text."
            return
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("UNB Prediction SMS", smsBody)
        clipboard.setPrimaryClip(clip)
        if (chosen != null) {
            viewModelScope.launch {
                dao.markParticipantPredictionsShared(listOf(chosen.id))
            }
        }
        _scanMessage.value = "Copied SMS prediction text for '@${chosen?.username ?: "User"}' to clipboard!"
    }

    fun buildAllPicksJsonString(
        picks: List<ParticipantPredictionEntity> = participantPredictions.value,
        lockAllUsers: Boolean = _isSharingAllUsers.value || AppSettings.isAdminLocked.value
    ): String {
        val mw = activeMatchweek.value
        val arr = JSONArray()
        picks.forEach { p ->
            arr.put(JSONObject().apply {
                put("username", p.username)
                put("deviceId", p.deviceId)
                put("matchweek", p.matchweek)
                put("predictionsJson", p.predictionsJson)
            })
        }
        val lockedAtTs = AppSettings.adminLockedAt.value ?: System.currentTimeMillis()
        val batch = AppSettings.currentBatchId.value ?: "mw_${mw}_all"
        return PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", if (lockAllUsers) "FP_ALL_PICKS_EXPORT" else "FP_PEER_PICKS_SHARE")
            put("fromAdmin", false)
            put("isAllPicksShare", lockAllUsers)
            put("isLocked", lockAllUsers)
            if (lockAllUsers) {
                put("lockedAt", lockedAtTs)
                put("batchId", batch)
            }
            put("matchweek", picks.firstOrNull()?.matchweek ?: mw)
            put("allPredictions", arr)
            put("predictions", arr)
            put("exportedAt", System.currentTimeMillis())
        }).toString()
    }

    fun generateAllPicksQrData(shareAllUsers: Boolean = AppSettings.isAdminLocked.value) {
        val lockAll = shareAllUsers || AppSettings.isAdminLocked.value
        _isSharingAllUsers.value = lockAll
        viewModelScope.launch {
            val mw = activeMatchweek.value
            val prepared = withContext(Dispatchers.Default) {
                val allPicks = dao.getParticipantPredictions(mw).first()
                val picksToShare = if (lockAll) {
                    allPicks
                } else {
                    val devicePicks = allPicks.filter { it.deviceId == localDeviceId }
                    if (devicePicks.isNotEmpty()) devicePicks else allPicks
                }
                val payloadJson = buildAllPicksJsonString(picksToShare, lockAllUsers = lockAll)
                if (picksToShare.isEmpty()) {
                    return@withContext Triple(payloadJson, emptyList<Bitmap>(), true)
                }

                val exportedAt = System.currentTimeMillis()
                val lockedAtTs = AppSettings.adminLockedAt.value ?: exportedAt
                val batchTag = AppSettings.currentBatchId.value ?: "${localDeviceId.take(6)}_$exportedAt"
                data class PickSlice(val pick: ParticipantPredictionEntity, val scores: List<JSONObject>)
                val slices = mutableListOf<PickSlice>()
                picksToShare.forEach { p ->
                    val arr = runCatching { JSONArray(p.predictionsJson) }.getOrNull() ?: JSONArray()
                    val objs = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    if (objs.isEmpty()) {
                        slices.add(PickSlice(p, emptyList()))
                    } else {
                        objs.chunked(2).forEach { sub ->
                            slices.add(PickSlice(p, sub))
                        }
                    }
                }

                val frames = mutableListOf<Bitmap>()
                slices.forEachIndexed { idx, slice ->
                    val scoresArr = JSONArray().apply { slice.scores.forEach { put(it) } }
                    val entryArr = JSONArray().apply {
                        put(JSONObject().apply {
                            put("username", slice.pick.username)
                            put("deviceId", slice.pick.deviceId)
                            put("matchweek", slice.pick.matchweek)
                            put("predictions", scoresArr)
                        })
                    }
                    val framePayload = PayloadSigner.signUserPayload(JSONObject().apply {
                        put("type", if (lockAll) "FP_ALL_PICKS_EXPORT" else "FP_PEER_PICKS_SHARE")
                        put("fromAdmin", false)
                        put("isAllPicksShare", lockAll)
                        put("isLocked", lockAll)
                        if (lockAll) {
                            put("lockedAt", lockedAtTs)
                        }
                        put("matchweek", slice.pick.matchweek)
                        put("batchId", batchTag)
                        put("f", idx + 1)
                        put("total", slices.size)
                        put("allPredictions", entryArr)
                        put("exportedAt", exportedAt)
                    }).toString()
                    val bmp = QrBitmapHelper.createQrBitmap(framePayload, 512)
                    if (bmp != null) {
                        frames.add(bmp)
                    }
                }
                Triple(payloadJson, frames, false)
            }

            _allPicksPayloadJson.value = prepared.first
            if (prepared.third) {
                _animatedQrBitmaps.value = emptyList()
                _singleQrBitmap.value = null
                _scanMessage.value = "No predictions to share yet."
                return@launch
            }

            val frameBitmaps = prepared.second
            if (frameBitmaps.isNotEmpty()) {
                _singleQrBitmap.value = frameBitmaps.first()
                _animatedQrBitmaps.value = frameBitmaps
            }
        }
    }

    fun markDevicePredictionsSharedToAdmin() {
        viewModelScope.launch {
            val mw = activeMatchweek.value
            dao.markAllDevicePredictionsShared(mw, localDeviceId)
            _scanMessage.value = "Shared predictions to Admin! Shared entries are now locked; you can still add new usernames until All Picks is locked."
        }
    }

    fun markAllPicksSharedAndLock() {
        viewModelScope.launch {
            val mw = activeMatchweek.value
            val lockedAtTs = AppSettings.adminLockedAt.value ?: System.currentTimeMillis()
            val batch = AppSettings.currentBatchId.value ?: "mw_${mw}_peer_all"
            dao.markAllMatchweekPredictionsShared(mw)
            dao.clearAllDraftPredictions()
            AppSettings.setActiveMatchweek(mw, batch)
            AppSettings.setAdminLocked(true, lockedAtTs, batch)
            _scanMessage.value = "All Picks of all users locked & shared for Game #$mw! No further editing allowed."
        }
    }

    fun exportAllPicksFileUri(
        context: Context,
        shareAllUsers: Boolean = _isSharingAllUsers.value || AppSettings.isAdminLocked.value
    ): Uri? {
        return try {
            val mw = activeMatchweek.value
            val lockAll = shareAllUsers || AppSettings.isAdminLocked.value
            val allPicks = participantPredictions.value
            val picks = if (lockAll) {
                allPicks
            } else {
                val devicePicks = allPicks.filter { it.deviceId == localDeviceId }
                if (devicePicks.isNotEmpty()) devicePicks else allPicks
            }
            val payload = JSONObject(buildAllPicksJsonString(picks, lockAllUsers = lockAll))

            val fileName = if (lockAll) "All_Predictions_Game${mw}.fnc" else "Device_Predictions_Game${mw}.fnc"
            val file = File(context.cacheDir, fileName)
            FncFileCodec.writeFncFile(file, payload)
            if (lockAll) {
                markAllPicksSharedAndLock()
            } else {
                markDevicePredictionsSharedToAdmin()
            }

            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun deletePrediction(id: Int) {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _scanMessage.value = "Cannot delete: Game #${activeMatchweek.value} is locked by Admin."
                return@launch
            }
            val item = dao.getParticipantPredictionById(id)
            if (item == null) return@launch
            if (item.isSharedToAdmin) {
                _scanMessage.value = "Cannot delete '@${item.username}': already shared to Admin and locked."
                return@launch
            }
            dao.deleteParticipantPrediction(id)
            _scanMessage.value = "Deleted prediction for '@${item.username}'."
        }
    }

    fun processAdminSyncQr(qrContent: String) {
        viewModelScope.launch {
            try {
                val json = FncFileCodec.decodeFncString(qrContent)
                applyImportedPicksPayload(json)
            } catch (e: Exception) {
                e.printStackTrace()
                _scanMessage.value = "Error reading payload: ${e.localizedMessage}"
            }
        }
    }

    fun importPicksFromJsonUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                val fileContent = inputStream?.bufferedReader().use { it?.readText() } ?: return@launch
                val json = FncFileCodec.decodeFncString(fileContent)
                applyImportedPicksPayload(json)
            } catch (e: Exception) {
                e.printStackTrace()
                _scanMessage.value = "Error importing prediction file: ${e.localizedMessage}"
            }
        }
    }

    private suspend fun applyImportedPicksPayload(json: JSONObject) = scanMutex.withLock {
        val payloadType = json.optString("type", "")
        val mw = json.optInt("mw", json.optInt("matchweek", activeMatchweek.value))
        val frameIdx = json.optInt("f", 1)
        val totalFrames = json.optInt("total", 1)
        val lockedAt = json.optLong("lockedAt", System.currentTimeMillis())
        val batchId = json.optString("batchId", AppSettings.currentBatchId.value ?: "")
        val fromAdmin = json.optBoolean("fromAdmin", false)
        val shouldLockAll = fromAdmin ||
            payloadType == "FP_ALL_PICKS_EXPORT" ||
            json.optBoolean("isLocked", false) ||
            json.optBoolean("isAllPicksShare", false)

        val sigValid = if (fromAdmin) {
            PayloadSigner.verifyAdminPayload(json)
        } else {
            PayloadSigner.verifyUserPayload(json)
        }
        if (!sigValid) {
            _scanMessage.value = "Invalid or tampered picks signature. Import rejected."
            return@withLock
        }

        val frameKey = "${mw}_${batchId.ifBlank { "default" }}"

        when {
            json.has("allPredictions") -> {
                val arr = json.getJSONArray("allPredictions")
                val list = mutableListOf<ParticipantPredictionEntity>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val rawName = obj.getString("username")
                    val safeName = if (fromAdmin && rawName.contains("#")) {
                        val base = UsernameUtils.sanitize(rawName.substringBefore("#"))
                        val suffix = rawName.substringAfter("#", "")
                        if (suffix.isNotEmpty()) "$base#$suffix" else base
                    } else {
                        UsernameUtils.sanitize(rawName)
                    }.ifEmpty { "Predictor" }
                    list.add(
                        ParticipantPredictionEntity(
                            matchweek = mw,
                            username = safeName,
                            deviceId = obj.getString("deviceId"),
                            predictionsJson = obj.optString("predictionsJson", obj.optJSONArray("predictions")?.toString() ?: "[]"),
                            isSharedToAdmin = true
                        )
                    )
                }
                val frameMap = accumulatedPicksFrames.getOrPut(frameKey) { mutableMapOf() }
                frameMap[frameIdx] = list

                if (frameMap.size >= totalFrames || totalFrames <= 1) {
                    val rawCombined = frameMap.toSortedMap().values.flatten()
                    accumulatedPicksFrames.remove(frameKey)
                    val grouped = linkedMapOf<Pair<String, String>, MutableList<JSONObject>>()
                    val displayNames = mutableMapOf<Pair<String, String>, String>()
                    rawCombined.forEach { e ->
                        val k = e.deviceId to e.username.lowercase()
                        displayNames.putIfAbsent(k, e.username)
                        val acc = grouped.getOrPut(k) { mutableListOf() }
                        val arrParsed = runCatching { JSONArray(e.predictionsJson) }.getOrNull() ?: JSONArray()
                        for (idx in 0 until arrParsed.length()) {
                            val item = arrParsed.optJSONObject(idx) ?: continue
                            val fid = item.optInt("fixtureId", item.optInt("id", -1))
                            if (fid == -1 || acc.none { it.optInt("fixtureId", it.optInt("id", -1)) == fid }) {
                                acc.add(item)
                            }
                        }
                    }
                    val allCombined = grouped.map { (k, predsList) ->
                        ParticipantPredictionEntity(
                            matchweek = mw,
                            username = displayNames[k] ?: "Predictor",
                            deviceId = k.first,
                            predictionsJson = JSONArray().apply { predsList.forEach { put(it) } }.toString(),
                            isSharedToAdmin = true
                        )
                    }
                    if (shouldLockAll) {
                        dao.deleteParticipantPredictionsForMatchweek(mw)
                        dao.insertParticipantPredictions(allCombined)
                        dao.markAllMatchweekPredictionsShared(mw)
                        dao.clearAllDraftPredictions()
                        AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                        AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
                        _scanMessage.value = if (fromAdmin) {
                            "All participant picks successfully imported (${allCombined.size} picks) & locked by Admin!"
                        } else {
                            "All participant picks imported (${allCombined.size} picks) & locked for Game #$mw!"
                        }
                    } else {
                        allCombined.forEach { dao.deleteParticipantPredictionForUser(it.matchweek, it.username) }
                        dao.insertParticipantPredictions(allCombined)
                        _scanMessage.value = "Peer picks imported (${allCombined.size} entries) for Game #$mw."
                    }
                    _scanProgressText.value = _scanMessage.value
                    _scanComplete.value = true
                } else {
                    val progressMsg = "Scanned frame ${frameMap.size} of $totalFrames. Keep camera pointed to scan next frame..."
                    _scanMessage.value = progressMsg
                    _scanProgressText.value = progressMsg
                    _scanComplete.value = false
                }
            }
            json.has("predictions") || json.has("p") -> {
                val arr = json.optJSONArray("predictions") ?: json.optJSONArray("p")
                val firstObj = arr?.optJSONObject(0)
                if (firstObj != null && (firstObj.has("predictionsJson") || firstObj.has("username"))) {
                    val list = mutableListOf<ParticipantPredictionEntity>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val rawName = obj.optString("username", "Predictor")
                        val uname = if (fromAdmin && rawName.contains("#")) {
                            val base = UsernameUtils.sanitize(rawName.substringBefore("#"))
                            val suffix = rawName.substringAfter("#", "")
                            if (suffix.isNotEmpty()) "$base#$suffix" else base
                        } else {
                            UsernameUtils.sanitize(rawName)
                        }.ifEmpty { "Predictor" }
                        val devId = obj.optString("deviceId", "DEV")
                        val pJson = obj.optString("predictionsJson", obj.optJSONArray("predictions")?.toString() ?: "[]")
                        dao.deleteParticipantPredictionForUser(mw, uname)
                        list.add(
                            ParticipantPredictionEntity(
                                matchweek = mw,
                                username = uname,
                                deviceId = devId,
                                predictionsJson = pJson,
                                isSharedToAdmin = true
                            )
                        )
                    }
                    dao.insertParticipantPredictions(list)
                    if (shouldLockAll) {
                        dao.markAllMatchweekPredictionsShared(mw)
                        dao.clearAllDraftPredictions()
                        AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                        AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
                        _scanMessage.value = "Successfully imported All Picks for ${list.size} participants (Game #$mw) & locked!"
                    } else {
                        _scanMessage.value = "Imported peer picks for ${list.size} participants (Game #$mw)."
                    }
                    _scanComplete.value = true
                } else if (arr != null) {
                    val username = UsernameUtils.sanitize(
                        json.optString("u", json.optString("username", "Predictor"))
                    ).ifEmpty { "Predictor" }
                    val deviceId = json.optString("d", json.optString("deviceId", "DEV"))
                    dao.deleteParticipantPredictionForUser(mw, username)
                    dao.insertParticipantPredictions(
                        listOf(
                            ParticipantPredictionEntity(
                                matchweek = mw,
                                username = username,
                                deviceId = deviceId,
                                predictionsJson = arr.toString(),
                                isSharedToAdmin = true
                            )
                        )
                    )
                    if (shouldLockAll) {
                        dao.markAllMatchweekPredictionsShared(mw)
                        dao.clearAllDraftPredictions()
                        AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                        AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
                        _scanMessage.value = "Successfully imported picks for '$username' & locked!"
                    } else {
                        _scanMessage.value = "Imported peer picks for '$username'."
                    }
                    _scanComplete.value = true
                } else {
                    _scanMessage.value = "Invalid prediction payload structure."
                }
            }
            else -> {
                _scanMessage.value = "Unrecognized prediction payload."
            }
        }
    }

    fun resetScanComplete() {
        _scanComplete.value = false
    }

    fun clearScanMessage() {
        _scanMessage.value = null
    }
}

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
        accumulatedSingleSubFrames.clear()
    }

    private val _isSharingAllUsers = MutableStateFlow(false)
    val isSharingAllUsers: StateFlow<Boolean> = _isSharingAllUsers.asStateFlow()

    private val _sharingSingleUsername = MutableStateFlow<String?>(null)
    val sharingSingleUsername: StateFlow<String?> = _sharingSingleUsername.asStateFlow()

    private val _isGeneratingQr = MutableStateFlow(false)
    val isGeneratingQr: StateFlow<Boolean> = _isGeneratingQr.asStateFlow()

    private val _animatedQrBitmaps = MutableStateFlow<List<Bitmap>>(emptyList())
    val animatedQrBitmaps: StateFlow<List<Bitmap>> = _animatedQrBitmaps.asStateFlow()

    private val _singleQrBitmap = MutableStateFlow<Bitmap?>(null)
    val singleQrBitmap: StateFlow<Bitmap?> = _singleQrBitmap.asStateFlow()

    private val _allPicksPayloadJson = MutableStateFlow<String?>(null)
    val allPicksPayloadJson: StateFlow<String?> = _allPicksPayloadJson.asStateFlow()

    private val scanMutex = Mutex()
    private val accumulatedPicksFrames = mutableMapOf<String, MutableMap<Int, List<ParticipantPredictionEntity>>>()
    private val accumulatedSingleSubFrames = mutableMapOf<String, MutableMap<Int, List<JSONObject>>>()

    private var lastMarkedSharedIds: List<Int> = emptyList()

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

    private fun compactScoreObjects(predictionsJson: String): List<JSONObject> {
        val arr = runCatching { JSONArray(predictionsJson) }.getOrNull() ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            JSONObject().apply {
                put("fixtureId", obj.optInt("fixtureId", obj.optInt("id", 0)))
                val h = obj.optString("home", obj.optString("h", ""))
                val a = obj.optString("away", obj.optString("a", ""))
                if (h.isNotEmpty()) put("home", h)
                if (a.isNotEmpty()) put("away", a)
                put("homeScore", obj.optInt("homeScore", obj.optInt("hs", 0)))
                put("awayScore", obj.optInt("awayScore", obj.optInt("as", 0)))
            }
        }
    }

    fun generateSinglePickQrData(pick: ParticipantPredictionEntity) {
        _isSharingAllUsers.value = false
        _sharingSingleUsername.value = pick.username
        _isGeneratingQr.value = true
        _animatedQrBitmaps.value = emptyList()
        _singleQrBitmap.value = null
        _allPicksPayloadJson.value = null

        viewModelScope.launch {
            try {
                val mw = pick.matchweek
                val prepared = withContext(Dispatchers.Default) {
                    val compactObjs = compactScoreObjects(pick.predictionsJson)
                    val predsArr = JSONArray().apply { compactObjs.forEach { put(it) } }
                    val payloadJson = PayloadSigner.signUserPayload(JSONObject().apply {
                        put("type", "FP_PARTICIPANT_PREDICTION_EXPORT")
                        put("username", pick.username)
                        put("deviceId", pick.deviceId)
                        put("matchweek", mw)
                        put("predictions", predsArr)
                        put("exportedAt", System.currentTimeMillis())
                    }).toString()

                    val singleBmp = if (payloadJson.length <= 1600) {
                        QrBitmapHelper.createQrBitmap(payloadJson, 512)
                    } else null

                    val subBatchId = "sub_${pick.deviceId.take(6)}_${System.currentTimeMillis()}"
                    val ts = System.currentTimeMillis()
                    val chunks = if (compactObjs.isEmpty()) listOf(emptyList()) else compactObjs.chunked(1)
                    val frames = mutableListOf<Bitmap>()
                    for ((idx, chunk) in chunks.withIndex()) {
                        val chunkArr = JSONArray().apply { chunk.forEach { put(it) } }
                        val framePayload = PayloadSigner.signUserPayload(JSONObject().apply {
                            put("t", "FP_SUB")
                            put("d", pick.deviceId)
                            put("u", pick.username)
                            put("mw", mw)
                            put("batchId", subBatchId)
                            put("f", idx + 1)
                            put("total", chunks.size)
                            put("ts", ts)
                            put("p", chunkArr)
                        }).toString()
                        val bmp = QrBitmapHelper.createQrBitmap(framePayload, 512)
                        if (bmp == null) {
                            frames.clear()
                            break
                        }
                        frames.add(bmp)
                    }
                    Triple(payloadJson, singleBmp, frames)
                }

                _allPicksPayloadJson.value = prepared.first
                _singleQrBitmap.value = prepared.second
                _animatedQrBitmaps.value = if (prepared.third.isNotEmpty()) {
                    prepared.third
                } else {
                    listOfNotNull(prepared.second)
                }
            } finally {
                _isGeneratingQr.value = false
            }
        }
    }

    fun generateAllPicksQrData(shareAllUsers: Boolean = AppSettings.isAdminLocked.value) {
        val lockAll = shareAllUsers || AppSettings.isAdminLocked.value
        _isSharingAllUsers.value = lockAll
        _sharingSingleUsername.value = null
        _isGeneratingQr.value = true
        _animatedQrBitmaps.value = emptyList()
        _singleQrBitmap.value = null
        _allPicksPayloadJson.value = null

        viewModelScope.launch {
            try {
                val mw = activeMatchweek.value
                val prepared = withContext(Dispatchers.Default) {
                    val allPicks = withContext(Dispatchers.IO) { dao.getParticipantPredictions(mw).first() }
                    val picksToShare = if (lockAll) {
                        allPicks
                    } else {
                        val devicePicks = allPicks.filter { it.deviceId == localDeviceId }
                        if (devicePicks.isNotEmpty()) devicePicks else allPicks
                    }
                    val payloadJson = buildAllPicksJsonString(picksToShare, lockAllUsers = lockAll)
                    if (picksToShare.isEmpty()) {
                        return@withContext Triple(payloadJson, null as Bitmap?, emptyList<Bitmap>())
                    }

                    val exportedAt = System.currentTimeMillis()
                    val lockedAtTs = AppSettings.adminLockedAt.value ?: exportedAt
                    val batchTag = AppSettings.currentBatchId.value ?: "${localDeviceId.take(6)}_$exportedAt"
                    data class PickSlice(val pick: ParticipantPredictionEntity, val scores: List<JSONObject>)
                    val slices = mutableListOf<PickSlice>()
                    picksToShare.forEach { p ->
                        val compactObjs = compactScoreObjects(p.predictionsJson)
                        if (compactObjs.isEmpty()) {
                            slices.add(PickSlice(p, emptyList()))
                        } else {
                            compactObjs.chunked(2).forEach { sub ->
                                val estimatedLen = sub.sumOf { it.toString().length } + p.username.length + p.deviceId.length
                                if (sub.size > 1 && estimatedLen > 380) {
                                    sub.forEach { single -> slices.add(PickSlice(p, listOf(single))) }
                                } else {
                                    slices.add(PickSlice(p, sub))
                                }
                            }
                        }
                    }

                    // Honest Single QR: encode FULL payload ONLY if it fits cleanly; NEVER put Frame 1 of an N-frame batch!
                    val singleBmp = if (payloadJson.length <= 1600) {
                        QrBitmapHelper.createQrBitmap(payloadJson, 512)
                    } else null

                    val frames = mutableListOf<Bitmap>()
                    for ((idx, slice) in slices.withIndex()) {
                        val scoresArr = JSONArray().apply { slice.scores.forEach { put(it) } }
                        val entryArr = JSONArray().apply {
                            put(JSONObject().apply {
                                put("username", slice.pick.username)
                                put("deviceId", slice.pick.deviceId)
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
                            put("matchweek", mw)
                            put("batchId", batchTag)
                            put("f", idx + 1)
                            put("total", slices.size)
                            put("allPredictions", entryArr)
                            put("exportedAt", exportedAt)
                        }).toString()
                        val bmp = QrBitmapHelper.createQrBitmap(framePayload, 512)
                        if (bmp == null) {
                            frames.clear()
                            break
                        }
                        frames.add(bmp)
                    }
                    Triple(payloadJson, singleBmp, frames)
                }

                _allPicksPayloadJson.value = prepared.first
                val singleBmp = prepared.second
                val frameBitmaps = prepared.third
                if (frameBitmaps.isEmpty() && singleBmp == null) {
                    _animatedQrBitmaps.value = emptyList()
                    _singleQrBitmap.value = null
                    _scanMessage.value = "Could not encode QR for these picks. Share via File (.fnc) or Wi-Fi Direct instead."
                    return@launch
                }

                _singleQrBitmap.value = singleBmp
                _animatedQrBitmaps.value = if (frameBitmaps.isNotEmpty()) frameBitmaps else listOfNotNull(singleBmp)
            } finally {
                _isGeneratingQr.value = false
            }
        }
    }

    fun markDevicePredictionsSharedToAdmin(singleUsername: String? = _sharingSingleUsername.value) {
        viewModelScope.launch {
            val mw = activeMatchweek.value
            val currentPicks = dao.getParticipantPredictions(mw).first()
            val targetIds = if (!singleUsername.isNullOrBlank()) {
                currentPicks.filter { it.username.equals(singleUsername, ignoreCase = true) && !it.isSharedToAdmin }.map { it.id }
            } else {
                currentPicks.filter { it.deviceId == localDeviceId && !it.isSharedToAdmin }.map { it.id }
            }
            lastMarkedSharedIds = targetIds
            if (targetIds.isNotEmpty()) {
                dao.markParticipantPredictionsShared(targetIds)
            } else if (singleUsername.isNullOrBlank()) {
                dao.markAllDevicePredictionsShared(mw, localDeviceId)
            }
            _scanMessage.value = if (!singleUsername.isNullOrBlank()) {
                "Marked '@$singleUsername' as shared. Tap Undo or the Unlock icon anytime before Admin locks."
            } else {
                "Marked device predictions as shared. Tap Undo or the Unlock icon anytime before Admin locks."
            }
        }
    }

    fun undoLastMarkShared() {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _scanMessage.value = "Cannot undo: Game #${activeMatchweek.value} is already locked."
                return@launch
            }
            val ids = lastMarkedSharedIds
            if (ids.isNotEmpty()) {
                ids.forEach { dao.unmarkParticipantPredictionShared(it) }
                lastMarkedSharedIds = emptyList()
                _scanMessage.value = "Undid 'Shared' status — your predictions are editable again."
            }
        }
    }

    fun unmarkPredictionShared(id: Int) {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _scanMessage.value = "Cannot unlock: Game #${activeMatchweek.value} is permanently locked by Admin."
                return@launch
            }
            val item = dao.getParticipantPredictionById(id) ?: return@launch
            dao.unmarkParticipantPredictionShared(id)
            _scanMessage.value = "Unlocked '@${item.username}' — you can now edit, delete, or re-share it."
        }
    }

    fun preparePickForEditing(id: Int, onReady: () -> Unit) {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _scanMessage.value = "Cannot edit: Game #${activeMatchweek.value} is locked by Admin."
                return@launch
            }
            val item = dao.getParticipantPredictionById(id) ?: return@launch
            if (item.isSharedToAdmin) {
                _scanMessage.value = "Tap the Unlock icon on '@${item.username}' first before editing."
                return@launch
            }
            dao.clearAllDraftPredictions()
            val arr = runCatching { JSONArray(item.predictionsJson) }.getOrNull() ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val fid = obj.optInt("fixtureId", obj.optInt("id", -1))
                if (fid > 0) {
                    runCatching {
                        dao.insertPrediction(
                            com.example.footballpredict.data.db.PredictionEntity(
                                fixtureId = fid,
                                predictedHomeScore = obj.optInt("homeScore", obj.optInt("hs", 0)),
                                predictedAwayScore = obj.optInt("awayScore", obj.optInt("as", 0)),
                                isSubmitted = true
                            )
                        )
                    }
                }
            }
            dao.deleteParticipantPrediction(item.id)
            AppSettings.setPendingEditUsername(item.username)
            _scanMessage.value = "Loaded '@${item.username}' into Matches for editing!"
            onReady()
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
        shareAllUsers: Boolean = _isSharingAllUsers.value || AppSettings.isAdminLocked.value,
        singleUsername: String? = _sharingSingleUsername.value
    ): Uri? {
        return try {
            val mw = activeMatchweek.value
            val lockAll = shareAllUsers || AppSettings.isAdminLocked.value
            val allPicks = participantPredictions.value.ifEmpty {
                kotlinx.coroutines.runBlocking(Dispatchers.IO) { dao.getParticipantPredictions(mw).first() }
            }
            if (!singleUsername.isNullOrBlank() && !lockAll) {
                val singlePick = allPicks.firstOrNull { it.username.equals(singleUsername, ignoreCase = true) }
                if (singlePick != null) {
                    val payload = PayloadSigner.signUserPayload(JSONObject().apply {
                        put("type", "FP_PARTICIPANT_PREDICTION_EXPORT")
                        put("username", singlePick.username)
                        put("deviceId", singlePick.deviceId)
                        put("matchweek", singlePick.matchweek)
                        put("predictions", JSONArray(singlePick.predictionsJson))
                        put("exportedAt", System.currentTimeMillis())
                    })
                    val file = File(context.cacheDir, "Prediction_${singlePick.username}_Game${mw}.fnc")
                    FncFileCodec.writeFncFile(file, payload)
                    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }
            }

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
            // Do NOT silently lock the entire device on Share File in lockAllMode — let user confirm via Shared & Done!
            if (!lockAll) {
                markDevicePredictionsSharedToAdmin(singleUsername = null)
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
                _scanMessage.value = "Cannot delete '@${item.username}': already shared to Admin. Tap Unlock first if needed."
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
                val fileContent = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }
                if (fileContent.isNullOrBlank()) {
                    _scanMessage.value = "Could not read selected .fnc file or file is empty."
                    return@launch
                }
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
                    val rawName = obj.optString("username", "Predictor")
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
                            deviceId = obj.optString("deviceId", "DEV"),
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
                    val fixtureLookup = dao.getFixturesForMatchweek(mw).first().associateBy { it.fixtureId }
                    val grouped = linkedMapOf<Pair<String, String>, MutableList<JSONObject>>()
                    val displayNames = mutableMapOf<Pair<String, String>, String>()
                    rawCombined.forEach { e ->
                        val k = e.deviceId to e.username.lowercase()
                        displayNames.putIfAbsent(k, e.username)
                        val acc = grouped.getOrPut(k) { mutableListOf() }
                        val arrParsed = runCatching { JSONArray(e.predictionsJson) }.getOrNull() ?: JSONArray()
                        for (idx in 0 until arrParsed.length()) {
                            val rawItem = arrParsed.optJSONObject(idx) ?: continue
                            val fid = rawItem.optInt("fixtureId", rawItem.optInt("id", -1))
                            if (fid == -1 || acc.none { it.optInt("fixtureId", it.optInt("id", -1)) == fid }) {
                                val fix = fixtureLookup[fid]
                                acc.add(JSONObject().apply {
                                    put("fixtureId", fid)
                                    put("home", rawItem.optString("home", rawItem.optString("h", fix?.homeTeamName ?: "Home")).ifBlank { fix?.homeTeamName ?: "Home" })
                                    put("away", rawItem.optString("away", rawItem.optString("a", fix?.awayTeamName ?: "Away")).ifBlank { fix?.awayTeamName ?: "Away" })
                                    put("homeScore", rawItem.optInt("homeScore", rawItem.optInt("hs", 0)))
                                    put("awayScore", rawItem.optInt("awayScore", rawItem.optInt("as", 0)))
                                })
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
                        if (!AppSettings.isAdminLocked.value && mw != AppSettings.activeMatchweek.value) {
                            AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                        }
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
                        if (!AppSettings.isAdminLocked.value && mw != AppSettings.activeMatchweek.value) {
                            AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                        }
                        _scanMessage.value = "Imported peer picks for ${list.size} participants (Game #$mw)."
                    }
                    _scanProgressText.value = _scanMessage.value
                    _scanComplete.value = true
                } else if (arr != null) {
                    val username = UsernameUtils.sanitize(
                        json.optString("u", json.optString("username", "Predictor"))
                    ).ifEmpty { "Predictor" }
                    val deviceId = json.optString("d", json.optString("deviceId", "DEV"))
                    val subKey = "${mw}_${batchId.ifBlank { "${deviceId}_${username}" }}"
                    val items = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                    val subFrames = accumulatedSingleSubFrames.getOrPut(subKey) { mutableMapOf() }
                    subFrames[frameIdx] = items

                    if (subFrames.size >= totalFrames || totalFrames <= 1) {
                        val merged = subFrames.toSortedMap().values.flatten()
                        accumulatedSingleSubFrames.remove(subKey)
                        val fixtureLookup = dao.getFixturesForMatchweek(mw).first().associateBy { it.fixtureId }
                        val deduped = JSONArray()
                        val seenIds = mutableSetOf<Int>()
                        merged.forEach { rawItem ->
                            val fid = rawItem.optInt("fixtureId", rawItem.optInt("id", -1))
                            if (fid == -1 || seenIds.add(fid)) {
                                val fix = fixtureLookup[fid]
                                deduped.put(JSONObject().apply {
                                    put("fixtureId", fid)
                                    put("home", rawItem.optString("home", rawItem.optString("h", fix?.homeTeamName ?: "Home")).ifBlank { fix?.homeTeamName ?: "Home" })
                                    put("away", rawItem.optString("away", rawItem.optString("a", fix?.awayTeamName ?: "Away")).ifBlank { fix?.awayTeamName ?: "Away" })
                                    put("homeScore", rawItem.optInt("homeScore", rawItem.optInt("hs", 0)))
                                    put("awayScore", rawItem.optInt("awayScore", rawItem.optInt("as", 0)))
                                })
                            }
                        }
                        dao.deleteParticipantPredictionForUser(mw, username)
                        dao.insertParticipantPredictions(
                            listOf(
                                ParticipantPredictionEntity(
                                    matchweek = mw,
                                    username = username,
                                    deviceId = deviceId,
                                    predictionsJson = deduped.toString(),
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
                            if (!AppSettings.isAdminLocked.value && mw != AppSettings.activeMatchweek.value) {
                                AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                            }
                            _scanMessage.value = "Imported peer picks for '$username' (Game #$mw)."
                        }
                        _scanProgressText.value = _scanMessage.value
                        _scanComplete.value = true
                    } else {
                        val progressMsg = "Scanned frame ${subFrames.size} of $totalFrames. Keep camera pointed to scan next frame..."
                        _scanMessage.value = progressMsg
                        _scanProgressText.value = progressMsg
                        _scanComplete.value = false
                    }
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

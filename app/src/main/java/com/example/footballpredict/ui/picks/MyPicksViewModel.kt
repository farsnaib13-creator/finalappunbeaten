package com.example.footballpredict.ui.picks

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.footballpredict.data.activation.ActivationManager
import com.example.footballpredict.data.db.FixtureWithTeams
import com.example.footballpredict.data.db.FootballDatabase
import com.example.footballpredict.data.db.LeaderboardEntity
import com.example.footballpredict.data.db.ParticipantPredictionEntity
import com.example.footballpredict.data.scoring.PredictionJsonCache
import com.example.footballpredict.data.scoring.PrizePools
import com.example.footballpredict.data.scoring.ScoringCalculator
import com.example.footballpredict.data.settings.AppSettings
import com.example.footballpredict.util.FncFileCodec
import com.example.footballpredict.util.PayloadSigner
import com.example.footballpredict.util.QrBitmapHelper
import com.example.footballpredict.util.QrCompressedCodec
import com.example.footballpredict.util.UsernameUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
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

    data class ParsedMatchPick(
        val fixtureId: Int,
        val homeName: String,
        val awayName: String,
        val homeScore: Int,
        val awayScore: Int,
        val league: String
    )

    data class ParsedParticipantPick(
        val entity: ParticipantPredictionEntity,
        val isOwnDevice: Boolean,
        val matchPicks: List<ParsedMatchPick>,
        val searchableText: String
    )

    val participantPredictions: StateFlow<List<ParticipantPredictionEntity>> = activeMatchweek
        .flatMapLatest { mw -> dao.getParticipantPredictions(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val fixturesForPicks: StateFlow<List<FixtureWithTeams>> = activeMatchweek
        .flatMapLatest { mw -> dao.getFixturesForMatchweek(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val parsedParticipantPicks: StateFlow<List<ParsedParticipantPick>> = combine(
        participantPredictions,
        fixturesForPicks
    ) { preds, fixtures ->
        val fixturesById = fixtures.associateBy { it.fixtureId }
        preds.map { item ->
            val rawPicks = PredictionJsonCache.parse(item.predictionsJson)
            val matchPicks = ArrayList<ParsedMatchPick>(rawPicks.size)
            for (i in rawPicks.indices) {
                val raw = rawPicks[i]
                val fix = fixturesById[raw.fixtureId] ?: fixtures.getOrNull(i)
                matchPicks.add(
                    ParsedMatchPick(
                        fixtureId = raw.fixtureId,
                        homeName = PredictionJsonCache.resolveHomeName(raw.home, fix?.homeTeamName),
                        awayName = PredictionJsonCache.resolveAwayName(raw.away, fix?.awayTeamName),
                        homeScore = raw.homeScore,
                        awayScore = raw.awayScore,
                        league = fix?.league ?: "Premier League"
                    )
                )
            }
            val searchBlob = buildString {
                append(item.username.lowercase())
                matchPicks.forEach { mp ->
                    append(' ')
                    append(mp.homeName.lowercase())
                    append(' ')
                    append(mp.awayName.lowercase())
                }
            }
            ParsedParticipantPick(
                entity = item,
                isOwnDevice = item.deviceId.isNotBlank() && item.deviceId.equals(localDeviceId, ignoreCase = true),
                matchPicks = matchPicks,
                searchableText = searchBlob
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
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
        compressedQrAssembler.clear()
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

    private var qrGenerationJob: Job? = null

    private val scanMutex = Mutex()
    private val accumulatedPicksFrames = mutableMapOf<String, MutableMap<Int, List<ParticipantPredictionEntity>>>()
    private val accumulatedSingleSubFrames = mutableMapOf<String, MutableMap<Int, List<JSONObject>>>()
    private val compressedQrAssembler = QrCompressedCodec.FrameAssembler()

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
        return devicePicks.firstOrNull()
    }

    fun buildSmsPredictionText(targetUsername: String? = null): String {
        if (AppSettings.isAdminLocked.value) return ""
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
        if (AppSettings.isAdminLocked.value) {
            _scanMessage.value = "Game #${activeMatchweek.value} is locked. SMS, QR, and Wi-Fi Direct sharing are disabled."
            return
        }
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
        } catch (e: Exception) {
            _scanMessage.value = "Failed to launch SMS app: ${e.message}"
        }
    }

    fun copySmsPredictionToClipboard(context: Context, targetUsername: String? = null) {
        if (AppSettings.isAdminLocked.value) {
            _scanMessage.value = "Game #${activeMatchweek.value} is locked. SMS sharing is disabled."
            return
        }
        val chosen = resolveSmsTargetPrediction(targetUsername)
        val smsBody = buildSmsPredictionText(targetUsername)
        if (smsBody.isBlank()) {
            _scanMessage.value = "No scored predictions found to copy as SMS text."
            return
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("UNB Prediction SMS", smsBody)
        val ok = runCatching { clipboard.setPrimaryClip(clip) }.isSuccess
        _scanMessage.value = if (ok) "Copied SMS prediction text for '@${chosen?.username ?: "User"}' to clipboard!" else "Could not copy SMS text to clipboard."
    }

    fun buildAllPicksJsonString(
        picks: List<ParticipantPredictionEntity> = participantPredictions.value,
        lockAllUsers: Boolean = AppSettings.isAdminLocked.value
    ): String {
        val mw = activeMatchweek.value
        val effectiveLockAll = lockAllUsers && AppSettings.isAdminLocked.value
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
        val targetMw = picks.firstOrNull()?.matchweek ?: mw
        val prizePools = AppSettings.getPrizePoolForMatchweek(targetMw)
        val localFixtures = fixturesForPicks.value
        val fixtureRefs = localFixtures.map {
            com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                id = it.fixtureId,
                homeTeam = it.homeTeamName,
                awayTeam = it.awayTeamName
            )
        }
        val fixturesSig = com.example.footballpredict.util.MatchCompatibilityValidator.computeSignature(fixtureRefs)
        return PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", if (effectiveLockAll) "FP_ALL_PICKS_EXPORT" else "FP_PEER_PICKS_SHARE")
            put("fromAdmin", false)
            put("isAllPicksShare", effectiveLockAll)
            put("isLocked", effectiveLockAll)
            if (effectiveLockAll) {
                put("peerAdminLockRelay", true)
                put("lockedAt", lockedAtTs)
                put("batchId", batch)
            }
            if (prizePools.hasAnyPositivePrize()) {
                put("prizePercent", prizePools.toPercentageJsonObject())
            }
            if (fixturesSig.isNotEmpty()) {
                put("fixturesSignature", fixturesSig)
                put("fixturesCount", fixtureRefs.size)
            }
            put("matchweek", targetMw)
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

    /**
     * Ultra-compact per-match score object for low-density QR frames.
     * Receivers reconstruct full team names from local fixtures via fixtureId (`id`).
     */
    private fun ultraCompactQrScoreObjects(predictionsJson: String): List<JSONObject> {
        val arr = runCatching { JSONArray(predictionsJson) }.getOrNull() ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val fid = obj.optInt("fixtureId", obj.optInt("id", 0))
            JSONObject().apply {
                put("id", fid)
                if (fid <= 0) {
                    val h = obj.optString("home", obj.optString("h", ""))
                    val a = obj.optString("away", obj.optString("a", ""))
                    if (h.isNotEmpty()) put("h", h)
                    if (a.isNotEmpty()) put("a", a)
                }
                put("hs", obj.optInt("homeScore", obj.optInt("hs", 0)))
                put("as", obj.optInt("awayScore", obj.optInt("as", 0)))
            }
        }
    }

    private data class PackedUserSlice(
        val username: String,
        val deviceId: String,
        val scores: List<JSONObject>
    )

    private fun packSingleUserScoreChunks(
        qrObjs: List<JSONObject>,
        maxScoresChars: Int = 250
    ): List<List<JSONObject>> {
        if (qrObjs.isEmpty()) return listOf(emptyList())
        val result = mutableListOf<List<JSONObject>>()
        var current = mutableListOf<JSONObject>()
        var currentLen = 2 // "[]"
        for (item in qrObjs) {
            val itemLen = item.toString().length + 1
            if (current.isNotEmpty() && currentLen + itemLen > maxScoresChars) {
                result.add(current)
                current = mutableListOf()
                currentLen = 2
            }
            current.add(item)
            currentLen += itemLen
        }
        if (current.isNotEmpty()) result.add(current)
        return result
    }

    private fun packAllPicksQrFrames(
        picksToShare: List<ParticipantPredictionEntity>,
        firstFrameBudget: Int = 225,
        otherFrameBudget: Int = 255
    ): List<List<PackedUserSlice>> {
        val frames = mutableListOf<List<PackedUserSlice>>()
        var currentFrame = mutableListOf<PackedUserSlice>()
        var currentFrameLen = 2 // "[]"

        fun frameBudget(): Int = if (frames.isEmpty()) firstFrameBudget else otherFrameBudget

        fun flushFrame() {
            if (currentFrame.isNotEmpty()) {
                frames.add(currentFrame)
                currentFrame = mutableListOf()
                currentFrameLen = 2
            }
        }

        for (p in picksToShare) {
            val qrObjs = ultraCompactQrScoreObjects(p.predictionsJson)
            val userHeaderLen = 46 + p.username.length + p.deviceId.length
            if (qrObjs.isEmpty()) {
                if (currentFrame.isNotEmpty() && currentFrameLen + userHeaderLen + 1 > frameBudget()) {
                    flushFrame()
                }
                currentFrame.add(PackedUserSlice(p.username, p.deviceId, emptyList()))
                currentFrameLen += userHeaderLen + 1
                continue
            }

            var idx = 0
            while (idx < qrObjs.size) {
                val firstScoreLen = qrObjs[idx].toString().length
                if (currentFrame.isNotEmpty() && currentFrameLen + userHeaderLen + firstScoreLen + 2 > frameBudget()) {
                    flushFrame()
                }
                val budget = frameBudget()
                val sliceScores = mutableListOf<JSONObject>()
                var addedLen = userHeaderLen + (if (currentFrame.isEmpty()) 0 else 1)
                while (idx < qrObjs.size) {
                    val s = qrObjs[idx]
                    val sLen = s.toString().length + (if (sliceScores.isEmpty()) 0 else 1)
                    if (sliceScores.isNotEmpty() && currentFrameLen + addedLen + sLen > budget) {
                        break
                    }
                    sliceScores.add(s)
                    addedLen += sLen
                    idx++
                }
                currentFrame.add(PackedUserSlice(p.username, p.deviceId, sliceScores))
                currentFrameLen += addedLen
                if (idx < qrObjs.size) {
                    flushFrame()
                }
            }
        }
        flushFrame()
        return frames
    }

    fun generateSinglePickQrData(pick: ParticipantPredictionEntity) {
        qrGenerationJob?.cancel()
        if (AppSettings.isAdminLocked.value) {
            _isSharingAllUsers.value = false
            _sharingSingleUsername.value = null
            _isGeneratingQr.value = false
            _animatedQrBitmaps.value = emptyList()
            _singleQrBitmap.value = null
            _allPicksPayloadJson.value = null
            _scanMessage.value = "Game #${activeMatchweek.value} is locked. SMS, QR, and Wi-Fi Direct sharing are disabled."
            return
        }
        _isSharingAllUsers.value = false
        _sharingSingleUsername.value = pick.username
        _isGeneratingQr.value = true
        _animatedQrBitmaps.value = emptyList()
        _singleQrBitmap.value = null
        _allPicksPayloadJson.value = null

        qrGenerationJob = viewModelScope.launch {
            try {
                val mw = pick.matchweek
                val (payloadJson, qrObjs) = withContext(Dispatchers.Default) {
                    val compactObjs = compactScoreObjects(pick.predictionsJson)
                    val qrList = ultraCompactQrScoreObjects(pick.predictionsJson)
                    val predsArr = JSONArray().apply { compactObjs.forEach { put(it) } }
                    val payload = PayloadSigner.signUserPayload(JSONObject().apply {
                        put("type", "FP_PARTICIPANT_PREDICTION_EXPORT")
                        put("username", pick.username)
                        put("deviceId", pick.deviceId)
                        put("matchweek", mw)
                        put("predictions", predsArr)
                        put("exportedAt", System.currentTimeMillis())
                    }).toString()
                    payload to qrList
                }

                // Publish payload immediately so Wi-Fi Hotspot & File sharing start without waiting on QR rendering
                _allPicksPayloadJson.value = payloadJson

                val singleBmp = withContext(Dispatchers.Default) {
                    val singleQrPayload = PayloadSigner.signUserPayload(JSONObject().apply {
                        put("t", "FP_SUB")
                        put("d", pick.deviceId)
                        put("u", pick.username)
                        put("mw", mw)
                        put("p", JSONArray().apply { qrObjs.forEach { put(it) } })
                    }).toString()
                    if (singleQrPayload.length <= 450) {
                        QrBitmapHelper.createQrBitmap(singleQrPayload, 512)
                    } else null
                }
                _singleQrBitmap.value = singleBmp

                val ts = System.currentTimeMillis()
                val subBatchId = "s_${pick.deviceId.take(4)}_${ts % 100000}"
                val chunks = packSingleUserScoreChunks(qrObjs, maxScoresChars = 250)
                val frames = mutableListOf<Bitmap>()
                withContext(Dispatchers.Default) {
                    for ((idx, chunk) in chunks.withIndex()) {
                        ensureActive()
                        val chunkArr = JSONArray().apply { chunk.forEach { put(it) } }
                        val framePayload = PayloadSigner.signUserPayload(JSONObject().apply {
                            put("t", "FP_SUB")
                            put("d", pick.deviceId)
                            put("u", pick.username)
                            put("mw", mw)
                            put("batchId", subBatchId)
                            put("f", idx + 1)
                            put("total", chunks.size)
                            put("p", chunkArr)
                        }).toString()
                        val bmp = QrBitmapHelper.createQrBitmap(framePayload, 512)
                        if (bmp == null) {
                            frames.clear()
                            break
                        }
                        frames.add(bmp)
                        if (idx == 0 || (idx + 1) % 4 == 0) {
                            _animatedQrBitmaps.value = frames.toList()
                        }
                    }
                }
                _animatedQrBitmaps.value = if (frames.isNotEmpty()) {
                    frames.toList()
                } else {
                    listOfNotNull(singleBmp)
                }
            } finally {
                _isGeneratingQr.value = false
            }
        }
    }

    fun generateAllPicksQrData(shareAllUsers: Boolean = AppSettings.isAdminLocked.value) {
        qrGenerationJob?.cancel()
        val lockAll = shareAllUsers && AppSettings.isAdminLocked.value
        _isSharingAllUsers.value = lockAll
        _sharingSingleUsername.value = null
        _isGeneratingQr.value = true
        _animatedQrBitmaps.value = emptyList()
        _singleQrBitmap.value = null
        _allPicksPayloadJson.value = null

        qrGenerationJob = viewModelScope.launch {
            try {
                val mw = activeMatchweek.value
                val allPicks = withContext(Dispatchers.IO) { dao.getParticipantPredictions(mw).first() }
                val picksToShare = if (lockAll) {
                    allPicks
                } else {
                    val devicePicks = allPicks.filter { it.deviceId == localDeviceId }
                    if (devicePicks.isNotEmpty()) devicePicks else allPicks
                }
                val payloadJson = withContext(Dispatchers.Default) {
                    buildAllPicksJsonString(picksToShare, lockAllUsers = lockAll)
                }

                // Publish payload immediately so Wi-Fi Hotspot opens & renders its QR right away
                _allPicksPayloadJson.value = payloadJson

                if (picksToShare.isEmpty()) {
                    _animatedQrBitmaps.value = emptyList()
                    _singleQrBitmap.value = null
                    return@launch
                }

                val exportedAt = System.currentTimeMillis()
                val lockedAtTs = AppSettings.adminLockedAt.value ?: exportedAt
                val rawBatch = AppSettings.currentBatchId.value ?: "${localDeviceId.take(4)}_${exportedAt % 100000}"
                val batchTag = rawBatch.take(14)
                val prizePools = AppSettings.getPrizePoolForMatchweek(mw)
                val hasPositivePrize = prizePools.hasAnyPositivePrize()

                val framePayloads = withContext(Dispatchers.Default) {
                    val allEntriesArr = JSONArray().apply {
                        picksToShare.forEach { p ->
                            val qrObjs = ultraCompactQrScoreObjects(p.predictionsJson)
                            put(JSONObject().apply {
                                put("username", p.username)
                                put("deviceId", p.deviceId)
                                put("predictions", JSONArray().apply { qrObjs.forEach { put(it) } })
                            })
                        }
                    }
                    val compactSignedPayload = PayloadSigner.signUserPayload(JSONObject().apply {
                        put("type", if (lockAll) "FP_ALL_PICKS_EXPORT" else "FP_PEER_PICKS_SHARE")
                        put("fromAdmin", false)
                        put("isAllPicksShare", lockAll)
                        put("isLocked", lockAll)
                        if (lockAll) {
                            put("lockedAt", lockedAtTs)
                        }
                        if (hasPositivePrize) {
                            put("ppPct", prizePools.toCompactPercentageArray())
                        }
                        put("mw", mw)
                        put("batchId", batchTag)
                        put("allPredictions", allEntriesArr)
                    }).toString()

                    if (compactSignedPayload.length <= 420) {
                        listOf(compactSignedPayload)
                    } else {
                        QrCompressedCodec.encodeToFrames(
                            signedJson = compactSignedPayload,
                            batchTag = batchTag,
                            maxChunkChars = 340
                        )
                    }
                }

                val frames = mutableListOf<Bitmap>()
                withContext(Dispatchers.Default) {
                    for ((idx, framePayload) in framePayloads.withIndex()) {
                        ensureActive()
                        val bmp = QrBitmapHelper.createQrBitmap(framePayload, 512)
                        if (bmp == null) {
                            frames.clear()
                            break
                        }
                        frames.add(bmp)
                        if (idx == 0 || (idx + 1) % 3 == 0) {
                            _animatedQrBitmaps.value = frames.toList()
                        }
                    }
                }

                // Honest Single QR: ONLY when the entire All Picks payload fits in 1 single crisp QR frame
                val singleBmp = if (frames.size == 1) frames.first() else null
                _singleQrBitmap.value = singleBmp

                if (frames.isEmpty() && singleBmp == null) {
                    _animatedQrBitmaps.value = emptyList()
                    _singleQrBitmap.value = null
                    _scanMessage.value = "Could not encode QR for these picks. Share via File (.fnc) or Wi-Fi Direct instead."
                    return@launch
                }

                _animatedQrBitmaps.value = frames.toList()
            } finally {
                _isGeneratingQr.value = false
            }
        }
    }

    fun preparePickForEditing(id: Int, onReady: () -> Unit) {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _scanMessage.value = "Cannot edit: Game #${activeMatchweek.value} is locked by Admin."
                return@launch
            }
            val item = dao.getParticipantPredictionById(id) ?: return@launch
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

    fun exportAllPicksFileUri(
        context: Context,
        shareAllUsers: Boolean = AppSettings.isAdminLocked.value,
        singleUsername: String? = _sharingSingleUsername.value
    ): Uri? {
        return try {
            val mw = activeMatchweek.value
            val lockAll = shareAllUsers && AppSettings.isAdminLocked.value
            val allPicks = participantPredictions.value.ifEmpty {
                kotlinx.coroutines.runBlocking(Dispatchers.IO) { dao.getParticipantPredictions(mw).first() }
            }
            if (!singleUsername.isNullOrBlank() && !lockAll) {
                val singlePick = allPicks.firstOrNull { it.username.equals(singleUsername, ignoreCase = true) }
                if (singlePick != null) {
                    val localFixtureRefs = fixturesForPicks.value.map {
                        com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                            id = it.fixtureId,
                            homeTeam = it.homeTeamName,
                            awayTeam = it.awayTeamName
                        )
                    }
                    val fixturesSig = com.example.footballpredict.util.MatchCompatibilityValidator.computeSignature(localFixtureRefs)
                    val payload = PayloadSigner.signUserPayload(JSONObject().apply {
                        put("type", "FP_PARTICIPANT_PREDICTION_EXPORT")
                        put("username", singlePick.username)
                        put("deviceId", singlePick.deviceId)
                        put("matchweek", singlePick.matchweek)
                        if (fixturesSig.isNotEmpty()) {
                            put("fixturesSignature", fixturesSig)
                            put("fixturesCount", localFixtureRefs.size)
                        }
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
            dao.deleteParticipantPrediction(id)
            _scanMessage.value = "Deleted prediction for '@${item.username}'."
        }
    }

    fun processAdminSyncQr(qrContent: String) {
        viewModelScope.launch {
            try {
                val json = FncFileCodec.decodeFncString(qrContent)
                if (QrCompressedCodec.isCompressedFrame(json)) {
                    val result = scanMutex.withLock { compressedQrAssembler.addFrame(json) }
                    when (result) {
                        is QrCompressedCodec.AssemblyResult.Progress -> {
                            val msg = "Scanned frame ${result.received} of ${result.total}. Keep camera pointed to scan next frame..."
                            _scanMessage.value = msg
                            _scanProgressText.value = msg
                            _scanComplete.value = false
                        }
                        is QrCompressedCodec.AssemblyResult.Complete -> {
                            applyImportedPicksPayload(result.payloadJson)
                        }
                        is QrCompressedCodec.AssemblyResult.Error -> {
                            _scanMessage.value = result.message
                            _scanProgressText.value = result.message
                            _scanComplete.value = false
                        }
                    }
                } else {
                    applyImportedPicksPayload(json)
                }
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
        val hasMultiUserPredictionsArray = json.optJSONArray("predictions")
            ?.optJSONObject(0)
            ?.let { it.has("predictionsJson") || it.has("username") } == true
        val isAdminAllPicks = fromAdmin && (
            payloadType == "FP_ALL_PICKS_EXPORT" ||
                payloadType == "FP_STANDINGS_RESULTS_EXPORT" ||
                payloadType == "FP_GAMEWEEK_RESULTS" ||
                payloadType == "FP_GAMEWEEK_SYNC" ||
                json.optBoolean("isLocked", false) ||
                json.has("allPredictions") ||
                json.has("leaderboard") ||
                json.has("results") ||
                hasMultiUserPredictionsArray
            )
        val isPeerAdminLockRelay = !fromAdmin &&
            json.optBoolean("isLocked", false) && (
            (payloadType == "FP_ALL_PICKS_EXPORT" && json.optBoolean("isAllPicksShare", false)) ||
                (payloadType == "FP_PEER_STANDINGS_SHARE" && json.optBoolean("isStandingsShare", false))
            )
        val shouldLockAll = isAdminAllPicks || isPeerAdminLockRelay

        val sigValid = if (fromAdmin) {
            PayloadSigner.verifyAdminPayload(json)
        } else {
            PayloadSigner.verifyUserPayload(json)
        }
        if (!sigValid) {
            _scanMessage.value = "Invalid or tampered picks signature. Import rejected."
            return@withLock
        }

        val localFixturesForMw = dao.getFixturesForMatchweek(mw).first()
        val localFixtureRefs = localFixturesForMw.map {
            com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                id = it.fixtureId,
                homeTeam = it.homeTeamName,
                awayTeam = it.awayTeamName
            )
        }
        val mismatchError = com.example.footballpredict.util.MatchCompatibilityValidator
            .validatePayloadAgainstLocalFixtures(
                matchweek = mw,
                localFixtures = localFixtureRefs,
                json = json,
                isFreshFixturesImport = false
            )
        if (mismatchError != null) {
            _scanMessage.value = mismatchError
            _scanProgressText.value = mismatchError
            _scanComplete.value = false
            return@withLock
        }

        val incomingPrizePools = PrizePools.fromPayloadJson(json)
        if (incomingPrizePools != null && incomingPrizePools.hasAnyPositivePrize()) {
            AppSettings.setPrizePoolForMatchweek(mw, incomingPrizePools)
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
                    val orderedFixtures = dao.getFixturesForMatchweek(mw).first()
                    val fixtureLookup = orderedFixtures.associateBy { it.fixtureId }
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
                                val fix = fixtureLookup[fid] ?: orderedFixtures.getOrNull(acc.size)
                                val rawHome = rawItem.optString("home", rawItem.optString("h", "")).trim()
                                val rawAway = rawItem.optString("away", rawItem.optString("a", "")).trim()
                                val resolvedHome = if (rawHome.isBlank() || rawHome.equals("Home", ignoreCase = true)) {
                                    fix?.homeTeamName?.takeIf { it.isNotBlank() } ?: "Home"
                                } else rawHome
                                val resolvedAway = if (rawAway.isBlank() || rawAway.equals("Away", ignoreCase = true)) {
                                    fix?.awayTeamName?.takeIf { it.isNotBlank() } ?: "Away"
                                } else rawAway
                                acc.add(JSONObject().apply {
                                    put("fixtureId", fid)
                                    put("home", resolvedHome)
                                    put("away", resolvedAway)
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
                            isSharedToAdmin = shouldLockAll
                        )
                    }
                    if (shouldLockAll) {
                        val previousActiveMw = AppSettings.activeMatchweek.value
                        if (previousActiveMw != mw) {
                            dao.clearAllParticipantPredictions()
                            dao.clearAllLeaderboard()
                            AppSettings.clearPrizePoolForMatchweek(previousActiveMw)
                        } else {
                            dao.deleteParticipantPredictionsForMatchweek(mw)
                            dao.deleteLeaderboardForMatchweek(mw)
                        }
                        dao.insertParticipantPredictions(allCombined)
                        applyStandingsResultsAndLeaderboardIfPresent(json, mw)
                        dao.markAllMatchweekPredictionsShared(mw)
                        dao.clearAllDraftPredictions()
                        AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                        AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
                        _scanMessage.value = if (fromAdmin) {
                            "Game #$mw Standings & All-Picks imported (${allCombined.size} picks) & locked by Admin!"
                        } else {
                            "Game #$mw Standings & All-Picks imported (${allCombined.size} picks) & locked!"
                        }
                    } else {
                        allCombined.forEach { dao.deleteParticipantPredictionForUser(it.matchweek, it.username) }
                        dao.insertParticipantPredictions(allCombined)
                        applyStandingsResultsAndLeaderboardIfPresent(json, mw)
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
                                isSharedToAdmin = shouldLockAll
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
                        val orderedFixtures = dao.getFixturesForMatchweek(mw).first()
                        val fixtureLookup = orderedFixtures.associateBy { it.fixtureId }
                        val deduped = JSONArray()
                        val seenIds = mutableSetOf<Int>()
                        merged.forEach { rawItem ->
                            val fid = rawItem.optInt("fixtureId", rawItem.optInt("id", -1))
                            if (fid == -1 || seenIds.add(fid)) {
                                val fix = fixtureLookup[fid] ?: orderedFixtures.getOrNull(deduped.length())
                                val rawHome = rawItem.optString("home", rawItem.optString("h", "")).trim()
                                val rawAway = rawItem.optString("away", rawItem.optString("a", "")).trim()
                                val resolvedHome = if (rawHome.isBlank() || rawHome.equals("Home", ignoreCase = true)) {
                                    fix?.homeTeamName?.takeIf { it.isNotBlank() } ?: "Home"
                                } else rawHome
                                val resolvedAway = if (rawAway.isBlank() || rawAway.equals("Away", ignoreCase = true)) {
                                    fix?.awayTeamName?.takeIf { it.isNotBlank() } ?: "Away"
                                } else rawAway
                                deduped.put(JSONObject().apply {
                                    put("fixtureId", fid)
                                    put("home", resolvedHome)
                                    put("away", resolvedAway)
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
                                    isSharedToAdmin = false
                                )
                            )
                        )
                        if (!AppSettings.isAdminLocked.value && mw != AppSettings.activeMatchweek.value) {
                            AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                        }
                        _scanMessage.value = "Imported peer picks for '$username' (Game #$mw)."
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
            json.has("results") ||
                json.has("leaderboard") ||
                payloadType == "FP_STANDINGS_RESULTS_EXPORT" ||
                payloadType == "FP_PEER_STANDINGS_SHARE" ||
                payloadType == "FP_GAMEWEEK_RESULTS" ||
                payloadType == "FP_GAMEWEEK_SYNC" -> {
                applyStandingsResultsAndLeaderboardIfPresent(json, mw)
                if (shouldLockAll) {
                    dao.markAllMatchweekPredictionsShared(mw)
                    dao.clearAllDraftPredictions()
                    AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                    AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
                    _scanMessage.value = if (fromAdmin) {
                        "Game #$mw Standings & Results imported! Predictions locked by Admin."
                    } else {
                        "Game #$mw Standings & Results imported! Predictions are now locked."
                    }
                } else {
                    if (!AppSettings.isAdminLocked.value && mw != AppSettings.activeMatchweek.value) {
                        AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                    }
                    _scanMessage.value = "Peer Standings & Results imported for Game #$mw."
                }
                _scanProgressText.value = _scanMessage.value
                _scanComplete.value = true
            }
            else -> {
                _scanMessage.value = "Unrecognized prediction payload."
            }
        }
    }

    private suspend fun applyStandingsResultsAndLeaderboardIfPresent(json: JSONObject, matchweek: Int) {
        if (json.has("results")) {
            val resultsArray = json.getJSONArray("results")
            val resultMap = mutableMapOf<Int, Triple<Int, Int, Boolean>>()
            for (i in 0 until resultsArray.length()) {
                val resObj = resultsArray.getJSONObject(i)
                val fixtureId = resObj.getInt("fixtureId")
                val homeScore = resObj.optInt("homeScore", 0)
                val awayScore = resObj.optInt("awayScore", 0)
                val isCanceled = resObj.optBoolean("isCanceled", false)
                resultMap[fixtureId] = Triple(homeScore, awayScore, isCanceled)
                if (isCanceled) {
                    dao.updateFixtureResult(fixtureId, null, null, isFinished = true, isCanceled = true)
                    dao.updatePredictionPoints(fixtureId, 0)
                } else {
                    dao.updateFixtureResult(fixtureId, homeScore, awayScore, isFinished = true, isCanceled = false)
                }
            }
            val userFixtures = dao.getFixturesForMatchweek(matchweek).first()
            userFixtures.forEach { f ->
                if (f.predictedHomeScore != null && f.predictedAwayScore != null) {
                    val actual = resultMap[f.fixtureId]
                    if (actual != null) {
                        val pts = ScoringCalculator.calculatePoints(
                            predHome = f.predictedHomeScore,
                            predAway = f.predictedAwayScore,
                            actualHome = actual.first,
                            actualAway = actual.second,
                            isCanceled = actual.third
                        )
                        dao.updatePredictionPoints(f.fixtureId, pts)
                    }
                }
            }
        }

        if (json.has("leaderboard")) {
            val leaderboardArray = json.getJSONArray("leaderboard")
            val leaderboardEntries = mutableListOf<LeaderboardEntity>()
            for (i in 0 until leaderboardArray.length()) {
                val lObj = leaderboardArray.getJSONObject(i)
                leaderboardEntries.add(
                    LeaderboardEntity(
                        matchweek = matchweek,
                        username = lObj.getString("username"),
                        deviceId = lObj.getString("deviceId"),
                        points = lObj.getInt("points"),
                        exactScores = lObj.optInt("exact", 0),
                        marginScores = lObj.optInt("margin", 0),
                        outcomeScores = lObj.optInt("outcome", 0),
                        prizeText = lObj.optString("prize", ""),
                        prizeAmount = lObj.optInt("prizeAmount", 0)
                    )
                )
            }
            dao.deleteLeaderboardForMatchweek(matchweek)
            dao.insertLeaderboardEntries(leaderboardEntries)
        }
    }

    fun resetScanComplete() {
        _scanComplete.value = false
    }

    fun clearScanMessage() {
        _scanMessage.value = null
    }
}

package com.example.footballpredict.ui.predictions

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.footballpredict.data.activation.ActivationManager
import com.example.footballpredict.data.api.PremierLeagueApiRepository
import com.example.footballpredict.data.db.FixtureEntity
import com.example.footballpredict.data.db.FixtureWithTeams
import com.example.footballpredict.data.db.FootballDatabase
import com.example.footballpredict.data.db.LeaderboardEntity
import com.example.footballpredict.data.db.ParticipantPredictionEntity
import com.example.footballpredict.data.db.PredictionEntity
import com.example.footballpredict.data.db.TeamEntity
import com.example.footballpredict.data.scoring.PrizePools
import com.example.footballpredict.data.scoring.ScoringCalculator
import com.example.footballpredict.data.settings.AppSettings
import com.example.footballpredict.data.time.TimeIntegrityManager
import com.example.footballpredict.util.FncFileCodec
import com.example.footballpredict.util.PayloadSigner
import com.example.footballpredict.util.QrBitmapHelper
import com.example.footballpredict.util.UsernameUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class PredictionsViewModel(application: Application) : AndroidViewModel(application) {

    private val db = FootballDatabase.getDatabase(application)
    private val dao = db.footballDao()
    private val timeManager = TimeIntegrityManager(application)
    private val activationManager = ActivationManager(application)

    val selectedMatchweek: StateFlow<Int> = AppSettings.activeMatchweek

    val fixtures: StateFlow<List<FixtureWithTeams>> = selectedMatchweek
        .flatMapLatest { mw -> dao.getFixturesForMatchweek(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalPoints: StateFlow<Int> = dao.getTotalUserPoints()
        .flatMapLatest { points -> MutableStateFlow(points ?: 0) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val isAdminLocked: StateFlow<Boolean> = AppSettings.isAdminLocked
    val adminLockedAt: StateFlow<Long?> = AppSettings.adminLockedAt

    val predictorIdentity = MutableStateFlow("")

    private val _predictionError = MutableStateFlow<String?>(null)
    val predictionError: StateFlow<String?> = _predictionError.asStateFlow()

    private val _scanComplete = MutableStateFlow(false)
    val scanComplete: StateFlow<Boolean> = _scanComplete.asStateFlow()

    private val _scanProgressText = MutableStateFlow<String?>(null)
    val scanProgressText: StateFlow<String?> = _scanProgressText.asStateFlow()

    private val scanMutex = Mutex()
    private val accumulatedPicksFramesForPredictions =
        mutableMapOf<String, MutableMap<Int, List<ParticipantPredictionEntity>>>()

    fun resetScanCompletion() {
        _scanComplete.value = false
        _scanProgressText.value = null
        accumulatedFixturesFrames.clear()
        accumulatedPicksFramesForPredictions.clear()
        compressedQrAssembler.clear()
    }

    private val _submissionQrBitmap = MutableStateFlow<Bitmap?>(null)
    val submissionQrBitmap: StateFlow<Bitmap?> = _submissionQrBitmap.asStateFlow()

    private val _animatedQrBitmaps = MutableStateFlow<List<Bitmap>>(emptyList())
    val animatedQrBitmaps: StateFlow<List<Bitmap>> = _animatedQrBitmaps.asStateFlow()

    private val _singleQrBitmap = MutableStateFlow<Bitmap?>(null)
    val singleQrBitmap: StateFlow<Bitmap?> = _singleQrBitmap.asStateFlow()

    private val _isGeneratingQr = MutableStateFlow(false)
    val isGeneratingQr: StateFlow<Boolean> = _isGeneratingQr.asStateFlow()

    private val _showSubmissionModal = MutableStateFlow(false)
    val showSubmissionModal: StateFlow<Boolean> = _showSubmissionModal.asStateFlow()

    private val _lastSubmissionPayloadJson = MutableStateFlow<String?>(null)
    val lastSubmissionPayloadJson: StateFlow<String?> = _lastSubmissionPayloadJson.asStateFlow()

    private val _lastSubmissionSmsText = MutableStateFlow("")
    val lastSubmissionSmsText: StateFlow<String> = _lastSubmissionSmsText.asStateFlow()

    private val _lastLockedUsername = MutableStateFlow<String?>(null)
    val lastLockedUsername: StateFlow<String?> = _lastLockedUsername.asStateFlow()

    private var lastLockedExportJson: String? = null
    private var lastLockedParticipantId: Int? = null

    init {
        AppSettings.init(application)
        viewModelScope.launch {
            val pendingEdit = AppSettings.consumePendingEditUsername()
            if (!pendingEdit.isNullOrBlank()) {
                predictorIdentity.value = UsernameUtils.limitInput(pendingEdit)
            } else {
                val profile = activationManager.userProfileFlow.first()
                if (profile.username.isNotBlank() && predictorIdentity.value.isBlank()) {
                    predictorIdentity.value = profile.username
                }
            }
        }
    }

    fun consumePendingEditUsername() {
        val pending = AppSettings.pendingEditUsername.value
        if (!pending.isNullOrBlank()) {
            predictorIdentity.value = UsernameUtils.limitInput(pending)
            AppSettings.setPendingEditUsername(null)
        }
    }

    fun selectMatchweek(matchweek: Int) {
        AppSettings.setActiveMatchweek(matchweek)
    }

    fun updatePredictorIdentity(name: String) {
        predictorIdentity.value = UsernameUtils.limitInput(name)
    }

    fun getFirstMatchKickoff(): Long {
        val currentFixtures = fixtures.value
        return currentFixtures.minOfOrNull { it.kickoffTimestamp } ?: System.currentTimeMillis()
    }

    fun isGameweekLocked(): Boolean = false

    fun getRemainingTimeUntilLock(): Long = Long.MAX_VALUE

    fun submitPrediction(fixture: FixtureWithTeams, homeScore: Int, awayScore: Int) {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _predictionError.value = "Predictions are locked by Admin for Game #${selectedMatchweek.value}."
                return@launch
            }
            dao.insertPrediction(
                PredictionEntity(
                    fixtureId = fixture.fixtureId,
                    predictedHomeScore = homeScore,
                    predictedAwayScore = awayScore,
                    isSubmitted = true
                )
            )
            _predictionError.value = null
        }
    }

    fun lockAndSavePredictions() {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _predictionError.value = "Cannot add predictions: Game #${selectedMatchweek.value} is locked by Admin."
                return@launch
            }

            val matchweek = selectedMatchweek.value
            val currentFixtures = dao.getFixturesForMatchweek(matchweek).first()
            val username = UsernameUtils.sanitize(predictorIdentity.value)
            if (username.isEmpty()) {
                _predictionError.value = "Please enter a unique username before locking predictions!"
                return@launch
            }
            val deviceId = activationManager.getDeviceId()

            val existingPicks = dao.getParticipantPredictions(matchweek).first()
            val isTaken = existingPicks.any { it.username.equals(username, ignoreCase = true) }

            if (isTaken) {
                _predictionError.value = "Username '@$username' is already used for Game #$matchweek! Please choose a different unique username."
                return@launch
            }

            val scoredFixtures = currentFixtures
                .filter { it.predictedHomeScore != null && it.predictedAwayScore != null }
            val predictionsArray = JSONArray()
            val smsScores = mutableListOf<String>()
            scoredFixtures.forEach { f ->
                val pJson = JSONObject().apply {
                    put("fixtureId", f.fixtureId)
                    put("home", f.homeTeamName)
                    put("away", f.awayTeamName)
                    put("homeScore", f.predictedHomeScore)
                    put("awayScore", f.predictedAwayScore)
                }
                predictionsArray.put(pJson)
                smsScores.add("${f.predictedHomeScore}-${f.predictedAwayScore}")
            }

            if (predictionsArray.length() == 0) {
                _predictionError.value = "Please set your score predictions first before locking!"
                return@launch
            }

            activationManager.saveAssignedUsername(username)

            val fixtureRefs = currentFixtures.map {
                com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                    id = it.fixtureId,
                    homeTeam = it.homeTeamName,
                    awayTeam = it.awayTeamName
                )
            }
            val fixturesSig = com.example.footballpredict.util.MatchCompatibilityValidator.computeSignature(fixtureRefs)

            val safeSmsUsername = username.replace("\\s+".toRegex(), "_")
            val fullPayload = PayloadSigner.signUserPayload(JSONObject().apply {
                put("t", "FP_SUB")
                put("d", deviceId)
                put("u", username)
                put("mw", matchweek)
                if (fixturesSig.isNotEmpty()) {
                    put("fSig", fixturesSig)
                    put("fixturesCount", fixtureRefs.size)
                }
                put("ts", timeManager.getCurrentMonotonicTime())
                put("p", predictionsArray)
            }).toString()

            lastLockedExportJson = PayloadSigner.signUserPayload(JSONObject().apply {
                put("type", "FP_PARTICIPANT_PREDICTION_EXPORT")
                put("username", username)
                put("deviceId", deviceId)
                put("matchweek", matchweek)
                if (fixturesSig.isNotEmpty()) {
                    put("fixturesSignature", fixturesSig)
                    put("fixturesCount", fixtureRefs.size)
                }
                put("predictions", predictionsArray)
                put("exportedAt", System.currentTimeMillis())
            }).toString()

            // Clear draft scores and username input BEFORE inserting the saved pick so subsequent user edits never race
            dao.clearAllDraftPredictions()
            predictorIdentity.value = ""

            val entry = ParticipantPredictionEntity(
                matchweek = matchweek,
                username = username,
                deviceId = deviceId,
                predictionsJson = predictionsArray.toString(),
                isSharedToAdmin = false,
                submittedAtTimestamp = System.currentTimeMillis()
            )
            dao.insertParticipantPredictions(listOf(entry))
            val savedRow = dao.getParticipantPredictions(matchweek).first()
                .firstOrNull { it.username.equals(username, ignoreCase = true) && it.deviceId == deviceId }
            lastLockedParticipantId = savedRow?.id

            _lastLockedUsername.value = username
            _lastSubmissionSmsText.value = "UNB GN$matchweek $safeSmsUsername ${smsScores.joinToString(" ")}"
            _lastSubmissionPayloadJson.value = fullPayload
            _singleQrBitmap.value = null
            _submissionQrBitmap.value = null
            _animatedQrBitmaps.value = emptyList()
            _isGeneratingQr.value = true
            _showSubmissionModal.value = true

            val subBatchId = "s_${deviceId.take(4)}_${System.currentTimeMillis() % 100000}"
            val predItems = (0 until predictionsArray.length()).map { i ->
                val obj = predictionsArray.getJSONObject(i)
                val fid = obj.optInt("id", obj.optInt("fixtureId", 0))
                JSONObject().apply {
                    put("id", fid)
                    if (fid <= 0) {
                        val h = obj.optString("h", obj.optString("home", ""))
                        val a = obj.optString("a", obj.optString("away", ""))
                        if (h.isNotEmpty()) put("h", h)
                        if (a.isNotEmpty()) put("a", a)
                    }
                    put("hs", obj.optInt("hs", obj.optInt("homeScore", 0)))
                    put("as", obj.optInt("as", obj.optInt("awayScore", 0)))
                }
            }
            try {
                val (singleBmp, frameBitmaps) = withContext(Dispatchers.Default) {
                    val single = if (fullPayload.length <= 450) {
                        QrBitmapHelper.createQrBitmap(fullPayload, 512)
                    } else {
                        null
                    }
                    val frames = mutableListOf<Bitmap>()
                    val chunks = predItems.chunked(1)
                    for ((idx, chunk) in chunks.withIndex()) {
                        val chunkArr = JSONArray().apply { chunk.forEach { put(it) } }
                        val framePayload = PayloadSigner.signUserPayload(JSONObject().apply {
                            put("t", "FP_SUB")
                            put("d", deviceId)
                            put("u", username)
                            put("mw", matchweek)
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
                    }
                    single to frames
                }

                _singleQrBitmap.value = singleBmp
                _submissionQrBitmap.value = singleBmp ?: frameBitmaps.firstOrNull()
                if (frameBitmaps.isNotEmpty()) {
                    _animatedQrBitmaps.value = frameBitmaps
                } else if (singleBmp != null) {
                    _animatedQrBitmaps.value = listOf(singleBmp)
                }
            } finally {
                _isGeneratingQr.value = false
            }

            _predictionError.value = "Predictions saved to All Picks for '@$username'!"
        }
    }

    fun markLastSubmissionSharedToAdmin() {
        viewModelScope.launch {
            val id = lastLockedParticipantId
            if (id != null) {
                dao.markParticipantPredictionsShared(listOf(id))
            } else {
                val uname = _lastLockedUsername.value ?: return@launch
                val mw = selectedMatchweek.value
                val row = dao.getParticipantPredictions(mw).first()
                    .firstOrNull { it.username.equals(uname, ignoreCase = true) }
                if (row != null) {
                    lastLockedParticipantId = row.id
                    dao.markParticipantPredictionsShared(listOf(row.id))
                }
            }
            _predictionError.value = "Prediction for '@${_lastLockedUsername.value ?: ""}' marked as shared."
        }
    }

    fun unmarkLastSubmissionShared() {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _predictionError.value = "Cannot undo: Game #${selectedMatchweek.value} is locked by Admin."
                return@launch
            }
            val id = lastLockedParticipantId
            if (id != null) {
                dao.unmarkParticipantPredictionShared(id)
                _predictionError.value = "Restored '@${_lastLockedUsername.value ?: ""}' to editable in All Picks."
            }
        }
    }

    fun reopenLastSubmissionForEditing() {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _predictionError.value = "Cannot edit: Game #${selectedMatchweek.value} is locked by Admin."
                return@launch
            }
            val id = lastLockedParticipantId
            val row = if (id != null) {
                dao.getParticipantPredictionById(id)
            } else {
                val uname = _lastLockedUsername.value
                if (uname != null) {
                    dao.getParticipantPredictions(selectedMatchweek.value).first()
                        .firstOrNull { it.username.equals(uname, ignoreCase = true) }
                } else null
            }
            if (row != null) {
                dao.clearAllDraftPredictions()
                val arr = runCatching { JSONArray(row.predictionsJson) }.getOrNull() ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val fid = obj.optInt("fixtureId", obj.optInt("id", -1))
                    if (fid > 0) {
                        dao.insertPrediction(
                            PredictionEntity(
                                fixtureId = fid,
                                predictedHomeScore = obj.optInt("homeScore", obj.optInt("hs", 0)),
                                predictedAwayScore = obj.optInt("awayScore", obj.optInt("as", 0)),
                                isSubmitted = true
                            )
                        )
                    }
                }
                dao.deleteParticipantPrediction(row.id)
                predictorIdentity.value = UsernameUtils.limitInput(row.username)
                lastLockedParticipantId = null
                _showSubmissionModal.value = false
                dismissQrDialog()
                _predictionError.value = "Loaded '@${row.username}' back into Matches so you can fix your scores!"
            } else {
                _showSubmissionModal.value = false
                dismissQrDialog()
            }
        }
    }

    fun sendLastSubmissionViaSms(context: Context, phoneNumber: String = "+2917394890") {
        if (AppSettings.isAdminLocked.value) {
            _predictionError.value = "Game #${selectedMatchweek.value} is locked. SMS, QR, and Wi-Fi Direct sharing are disabled."
            return
        }
        val smsBody = _lastSubmissionSmsText.value
        if (smsBody.isBlank()) {
            _predictionError.value = "Save your prediction first to generate SMS text."
            return
        }
        try {
            val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO).apply {
                data = android.net.Uri.parse("smsto:$phoneNumber")
                putExtra("sms_body", smsBody)
            }
            context.startActivity(android.content.Intent.createChooser(intent, "Send Prediction via SMS / Text"))
        } catch (e: Exception) {
            _predictionError.value = "Failed to launch SMS app: ${e.message}"
        }
    }

    fun copyLastSubmissionSmsText(context: Context) {
        if (AppSettings.isAdminLocked.value) {
            _predictionError.value = "Game #${selectedMatchweek.value} is locked. SMS sharing is disabled."
            return
        }
        val smsBody = _lastSubmissionSmsText.value
        if (smsBody.isBlank()) {
            _predictionError.value = "Save your prediction first to generate SMS text."
            return
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("UNB Prediction SMS", smsBody)
        val ok = runCatching { clipboard.setPrimaryClip(clip) }.isSuccess
        _predictionError.value = if (ok) "Copied SMS prediction text to clipboard!" else "Could not copy SMS text to clipboard."
    }

    fun exportPredictionFileUri(context: Context): Uri? {
        return try {
            val exportStr = lastLockedExportJson
            if (exportStr != null) {
                val payload = JSONObject(exportStr)
                val uname = payload.optString("username", "User")
                val mw = payload.optInt("matchweek", selectedMatchweek.value)
                val file = File(context.cacheDir, "Prediction_${uname}_Game${mw}.fnc")
                FncFileCodec.writeFncFile(file, payload)
                return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }

            val username = UsernameUtils.sanitize(predictorIdentity.value).ifEmpty { _lastLockedUsername.value ?: "User" }
            val matchweek = selectedMatchweek.value
            val deviceId = activationManager.getDeviceId()
            val currentFixtures = fixtures.value

            val predictionsArray = JSONArray()
            currentFixtures.forEach { f ->
                if (f.predictedHomeScore != null && f.predictedAwayScore != null) {
                    predictionsArray.put(JSONObject().apply {
                        put("fixtureId", f.fixtureId)
                        put("home", f.homeTeamName)
                        put("away", f.awayTeamName)
                        put("homeScore", f.predictedHomeScore)
                        put("awayScore", f.predictedAwayScore)
                    })
                }
            }

            val fallbackRefs = currentFixtures.map {
                com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                    id = it.fixtureId,
                    homeTeam = it.homeTeamName,
                    awayTeam = it.awayTeamName
                )
            }
            val fallbackSig = com.example.footballpredict.util.MatchCompatibilityValidator.computeSignature(fallbackRefs)
            val payload = PayloadSigner.signUserPayload(JSONObject().apply {
                put("type", "FP_PARTICIPANT_PREDICTION_EXPORT")
                put("username", username)
                put("deviceId", deviceId)
                put("matchweek", matchweek)
                if (fallbackSig.isNotEmpty()) {
                    put("fixturesSignature", fallbackSig)
                    put("fixturesCount", fallbackRefs.size)
                }
                put("predictions", predictionsArray)
                put("exportedAt", System.currentTimeMillis())
            })

            val file = File(context.cacheDir, "Prediction_${username}_Game${matchweek}.fnc")
            FncFileCodec.writeFncFile(file, payload)

            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private val accumulatedFixturesFrames =
        mutableMapOf<String, MutableMap<Int, Pair<List<TeamEntity>, List<FixtureEntity>>>>()
    private val compressedQrAssembler = com.example.footballpredict.util.QrCompressedCodec.FrameAssembler()

    fun updateFixturesFromQr(qrContent: String) {
        viewModelScope.launch {
            try {
                val json = FncFileCodec.decodeFncString(qrContent)
                if (com.example.footballpredict.util.QrCompressedCodec.isCompressedFrame(json)) {
                    val result = scanMutex.withLock { compressedQrAssembler.addFrame(json) }
                    when (result) {
                        is com.example.footballpredict.util.QrCompressedCodec.AssemblyResult.Progress -> {
                            val msg = "Scanned frame ${result.received} of ${result.total}. Keep camera pointed to scan next frame..."
                            _predictionError.value = msg
                            _scanProgressText.value = msg
                            _scanComplete.value = false
                        }
                        is com.example.footballpredict.util.QrCompressedCodec.AssemblyResult.Complete -> {
                            applyImportedFixturesOrLockPayload(result.payloadJson)
                        }
                        is com.example.footballpredict.util.QrCompressedCodec.AssemblyResult.Error -> {
                            _predictionError.value = result.message
                            _scanProgressText.value = result.message
                            _scanComplete.value = false
                        }
                    }
                } else {
                    applyImportedFixturesOrLockPayload(json)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _predictionError.value = "Error loading fixtures: ${e.localizedMessage}"
            }
        }
    }

    fun importFixturesFromJsonUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val fileContent = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }
                if (fileContent.isNullOrBlank()) {
                    _predictionError.value = "Could not read selected .fnc file or file is empty."
                    return@launch
                }
                val json = FncFileCodec.decodeFncString(fileContent)
                applyImportedFixturesOrLockPayload(json)
            } catch (e: Exception) {
                e.printStackTrace()
                _predictionError.value = "Error importing matches .fnc file: ${e.localizedMessage}"
            }
        }
    }

    private suspend fun applyImportedFixturesOrLockPayload(json: JSONObject) = scanMutex.withLock {
        val payloadType = json.optString("type", "")
        when {
            json.has("fixtures") -> {
                if (!PayloadSigner.verifyAdminPayload(json)) {
                    _predictionError.value = "Invalid or tampered Admin fixtures signature. Import rejected."
                    return@withLock
                }
                val matchweek = json.optInt("matchweek", json.optInt("mw", AppSettings.activeMatchweek.value))
                val frameIdx = json.optInt("f", 1)
                val totalFrames = json.optInt("total", 1)
                val incomingBatchId = json.optString(
                    "batchId",
                    "mw_${matchweek}_${json.optLong("exportedAt", 0L)}"
                )

                // Block ONLY re-importing the exact same locked game/batch; allow ANY new Game Number (higher OR lower) chosen by Admin
                if (AppSettings.isAdminLocked.value) {
                    val lockedBatch = AppSettings.lockedBatchId.value
                    val activeMw = AppSettings.activeMatchweek.value
                    val isSameLockedBatch = (lockedBatch != null && incomingBatchId == lockedBatch) ||
                        (matchweek == activeMw && incomingBatchId.endsWith("_0"))
                    if (isSameLockedBatch) {
                        accumulatedFixturesFrames.clear()
                        _predictionError.value = "Game #$activeMw is locked by Admin. Wait for the next game to be posted!"
                        return@withLock
                    }
                }

                val (teamsToInsert, publishedFixtures) = parseFixturesArray(json.getJSONArray("fixtures"), matchweek)
                val frameKey = "${matchweek}_${incomingBatchId}"
                val frameMap = accumulatedFixturesFrames.getOrPut(frameKey) { mutableMapOf() }
                frameMap[frameIdx] = teamsToInsert to publishedFixtures

                if (frameMap.size >= totalFrames || totalFrames <= 1) {
                    val sortedFrames = frameMap.toSortedMap()
                    val allTeams = sortedFrames.values.flatMap { it.first }
                    val allCombined = sortedFrames.values.flatMap { it.second }
                    val previousActiveMw = AppSettings.activeMatchweek.value
                    val existingFixtures = dao.getFixturesForMatchweek(matchweek).first()
                    val fixturesChanged = existingFixtures.size != allCombined.size ||
                        existingFixtures.zip(allCombined).any { (old, neu) ->
                            old.fixtureId != neu.id ||
                                old.homeTeamId != neu.homeTeamId ||
                                old.awayTeamId != neu.awayTeamId
                        }
                    val isNewBatchOrWeek = matchweek != previousActiveMw ||
                        (incomingBatchId.isNotBlank() && incomingBatchId != AppSettings.currentBatchId.value)

                    db.withTransaction {
                        if (isNewBatchOrWeek || fixturesChanged) {
                            dao.clearAllDraftPredictions()
                            dao.clearAllParticipantPredictions()
                            dao.clearAllLeaderboard()
                            AppSettings.clearPrizePoolForMatchweek(previousActiveMw)
                            AppSettings.clearPrizePoolForMatchweek(matchweek)
                            AppSettings.setActiveMatchweek(matchweek, incomingBatchId)
                            AppSettings.setAdminLocked(false)
                        } else {
                            AppSettings.setActiveMatchweek(matchweek, incomingBatchId)
                        }
                        dao.insertTeams(allTeams)
                        dao.deleteFixturesForMatchweek(matchweek)
                        dao.insertFixtures(allCombined)
                    }
                    accumulatedFixturesFrames.remove(frameKey)
                    val firstKickoff = allCombined.map { it.kickoffTimestamp }.filter { it > 0L }.minOrNull()
                    if (firstKickoff != null) {
                        com.example.footballpredict.util.AllPicksReminderScheduler.scheduleOrTrigger(
                            context = getApplication(),
                            matchweek = matchweek,
                            firstKickoffMillis = firstKickoff,
                            isAllPicksLocked = AppSettings.isAdminLocked.value
                        )
                    }
                    val loadedMsg = "Loaded all ${allCombined.size} matches for Game #$matchweek!"
                    _predictionError.value = loadedMsg
                    _scanProgressText.value = loadedMsg
                    _scanComplete.value = true
                } else {
                    val progressMsg = "Scanned frame ${frameMap.size} of $totalFrames. Keep scanner pointed to capture remaining frames."
                    _predictionError.value = progressMsg
                    _scanProgressText.value = progressMsg
                    _scanComplete.value = false
                }
            }
            json.has("allPredictions") ||
                json.has("results") ||
                json.has("leaderboard") ||
                payloadType == "FP_ALL_PICKS_EXPORT" ||
                payloadType == "FP_PEER_PICKS_SHARE" ||
                payloadType == "FP_STANDINGS_RESULTS_EXPORT" ||
                payloadType == "FP_PEER_STANDINGS_SHARE" ||
                payloadType == "FP_GAMEWEEK_RESULTS" ||
                payloadType == "FP_GAMEWEEK_SYNC" -> {
                val fromAdmin = json.optBoolean("fromAdmin", false)
                val isAdminAllPicksOrStandings = fromAdmin && (
                    payloadType == "FP_ALL_PICKS_EXPORT" ||
                        payloadType == "FP_STANDINGS_RESULTS_EXPORT" ||
                        payloadType == "FP_GAMEWEEK_RESULTS" ||
                        payloadType == "FP_GAMEWEEK_SYNC" ||
                        json.optBoolean("isLocked", false) ||
                        json.has("allPredictions") ||
                        json.has("leaderboard") ||
                        json.has("results")
                    )
                val isPeerAdminLockRelay = !fromAdmin &&
                    json.optBoolean("isLocked", false) && (
                    (payloadType == "FP_ALL_PICKS_EXPORT" && json.optBoolean("isAllPicksShare", false)) ||
                        (payloadType == "FP_PEER_STANDINGS_SHARE" && json.optBoolean("isStandingsShare", false))
                    )
                val shouldLockAll = isAdminAllPicksOrStandings || isPeerAdminLockRelay
                val sigValid = if (fromAdmin) {
                    PayloadSigner.verifyAdminPayload(json)
                } else {
                    PayloadSigner.verifyUserPayload(json)
                }
                if (!sigValid) {
                    _predictionError.value = "Invalid or tampered picks/standings signature. Import rejected."
                    return@withLock
                }

                val mw = json.optInt("matchweek", json.optInt("mw", selectedMatchweek.value))
                val frameIdx = json.optInt("f", 1)
                val totalFrames = json.optInt("total", 1)
                val lockedAt = json.optLong("lockedAt", System.currentTimeMillis())
                val batchId = json.optString("batchId", AppSettings.currentBatchId.value ?: "")
                val frameKey = "${mw}_${batchId.ifBlank { "default" }}"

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
                    _predictionError.value = mismatchError
                    _scanProgressText.value = mismatchError
                    _scanComplete.value = false
                    return@withLock
                }

                val incomingPrizePools = PrizePools.fromPayloadJson(json)
                if (incomingPrizePools != null && incomingPrizePools.hasAnyPositivePrize()) {
                    AppSettings.setPrizePoolForMatchweek(mw, incomingPrizePools)
                }

                if (json.has("allPredictions")) {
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
                    val frameMap = accumulatedPicksFramesForPredictions.getOrPut(frameKey) { mutableMapOf() }
                    frameMap[frameIdx] = list

                    if (frameMap.size >= totalFrames || totalFrames <= 1) {
                        val rawCombined = frameMap.toSortedMap().values.flatten()
                        accumulatedPicksFramesForPredictions.remove(frameKey)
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
                            dao.deleteParticipantPredictionsForMatchweek(mw)
                            dao.insertParticipantPredictions(allCombined)
                            applyStandingsResultsAndLeaderboardIfPresent(json, mw)
                            dao.markAllMatchweekPredictionsShared(mw)
                            dao.clearAllDraftPredictions()
                            AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                            AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
                            _predictionError.value = if (fromAdmin) {
                                "Game #$mw Standings & All-Picks received — predictions are now locked by Admin!"
                            } else {
                                "Game #$mw Standings & All-Picks received — predictions are now locked!"
                            }
                        } else {
                            allCombined.forEach { dao.deleteParticipantPredictionForUser(it.matchweek, it.username) }
                            dao.insertParticipantPredictions(allCombined)
                            applyStandingsResultsAndLeaderboardIfPresent(json, mw)
                            if (!AppSettings.isAdminLocked.value && mw != AppSettings.activeMatchweek.value) {
                                AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                            }
                            _predictionError.value = "Received peer predictions for Game #$mw (${allCombined.size} entries)."
                        }
                        _scanProgressText.value = _predictionError.value
                        _scanComplete.value = true
                    } else {
                        val progressMsg = "Scanned frame ${frameMap.size} of $totalFrames. Keep scanner pointed to capture remaining frames."
                        _predictionError.value = progressMsg
                        _scanProgressText.value = progressMsg
                        _scanComplete.value = false
                    }
                } else if (json.has("results") || json.has("leaderboard") || payloadType == "FP_STANDINGS_RESULTS_EXPORT" || payloadType == "FP_PEER_STANDINGS_SHARE") {
                    applyStandingsResultsAndLeaderboardIfPresent(json, mw)
                    if (shouldLockAll) {
                        dao.markAllMatchweekPredictionsShared(mw)
                        dao.clearAllDraftPredictions()
                        AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                        AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
                        _predictionError.value = if (fromAdmin) {
                            "Game #$mw Standings & Results received — predictions are now locked by Admin!"
                        } else {
                            "Game #$mw Standings & Results received — predictions are now locked!"
                        }
                    } else {
                        if (!AppSettings.isAdminLocked.value && mw != AppSettings.activeMatchweek.value) {
                            AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                        }
                        _predictionError.value = "Peer Standings & Results imported for Game #$mw."
                    }
                    _scanProgressText.value = _predictionError.value
                    _scanComplete.value = true
                } else {
                    _predictionError.value = "Unrecognized picks payload."
                }
            }
            else -> {
                _predictionError.value = "Unrecognized Game fixtures payload."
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

    private fun deterministicTeamId(league: String, teamName: String): Int {
        val normalized = "${league.trim().lowercase()}:${teamName.trim().lowercase()}"
        var hash = 0
        for (ch in normalized) {
            hash = hash * 31 + ch.code
        }
        return 10_000 + ((hash and 0x7FFFFFFF) % 900_000)
    }

    private fun parseGmtPlus3KickoffMillis(date: String, time: String): Long {
        val cleanTime = time.replace("(TBC)", "", ignoreCase = true)
            .replace("GMT+3", "", ignoreCase = true)
            .replace("TBC", "", ignoreCase = true)
            .trim()
            .ifEmpty { "18:00" }
        val normalizedTime = if (Regex("^\\d{1,2}:\\d{2}$").matches(cleanTime)) cleanTime else "18:00"
        val cleanDate = date.trim()
        val tz = TimeZone.getTimeZone("GMT+3")
        for (pattern in listOf("dd MMM yyyy HH:mm", "d MMM yyyy HH:mm", "dd MMMM yyyy HH:mm", "yyyy-MM-dd HH:mm")) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.ENGLISH).apply {
                    timeZone = tz
                    isLenient = false
                }
                val parsed = sdf.parse("$cleanDate $normalizedTime")
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return System.currentTimeMillis() + 86_400_000L
    }

    private fun parseFixturesArray(fixturesArray: JSONArray, matchweek: Int): Pair<List<TeamEntity>, List<FixtureEntity>> {
        val teamsToInsert = mutableListOf<TeamEntity>()
        val publishedFixtures = mutableListOf<FixtureEntity>()

        for (i in 0 until fixturesArray.length()) {
            val fObj = fixturesArray.getJSONObject(i)
            val explicitId = fObj.optInt("id", 0)
            val fId = if (explicitId > 0) explicitId else (matchweek * 100 + publishedFixtures.size + 1)
            val hName = fObj.optString("homeTeamName", "Arsenal")
            val aName = fObj.optString("awayTeamName", "Chelsea")
            val hShort = fObj.optString("homeTeamShort", hName.take(3).uppercase())
            val aShort = fObj.optString("awayTeamShort", aName.take(3).uppercase())
            val league = fObj.optString("league", "Premier League")

            val rawHId = fObj.optInt("homeTeamId", 0)
            val rawAId = fObj.optInt("awayTeamId", 0)
            val hId = if (rawHId > 0) rawHId else deterministicTeamId(league, hName)
            val aId = if (rawAId > 0) rawAId else deterministicTeamId(league, aName)

            teamsToInsert.add(
                TeamEntity(
                    id = hId,
                    name = hName,
                    shortName = hShort,
                    logoUrl = PremierLeagueApiRepository.getAssetLogoPath(getApplication(), hName, league) ?: ""
                )
            )
            teamsToInsert.add(
                TeamEntity(
                    id = aId,
                    name = aName,
                    shortName = aShort,
                    logoUrl = PremierLeagueApiRepository.getAssetLogoPath(getApplication(), aName, league) ?: ""
                )
            )

            val explicitKickoff = fObj.optLong("kickoffTimestamp", 0L)
            val kickoff = if (explicitKickoff > 0L) {
                explicitKickoff
            } else {
                val dateStr = fObj.optString("date", "")
                val timeStr = fObj.optString("time", "18:00")
                if (dateStr.isNotBlank()) parseGmtPlus3KickoffMillis(dateStr, timeStr)
                else System.currentTimeMillis() + 86_400_000L
            }

            publishedFixtures.add(
                FixtureEntity(
                    id = fId,
                    matchweek = matchweek,
                    homeTeamId = hId,
                    awayTeamId = aId,
                    kickoffTimestamp = kickoff,
                    homeScore = null,
                    awayScore = null,
                    isFinished = false,
                    isCanceled = false,
                    league = league,
                    sortOrder = fObj.optInt("sortOrder", i)
                )
            )
        }
        return teamsToInsert to publishedFixtures
    }

    fun generateSubmissionQrCode() {
        lockAndSavePredictions()
    }

    fun dismissQrDialog() {
        _showSubmissionModal.value = false
        _submissionQrBitmap.value = null
        _animatedQrBitmaps.value = emptyList()
        _singleQrBitmap.value = null
        _isGeneratingQr.value = false
    }

    fun clearError() {
        _predictionError.value = null
    }
}

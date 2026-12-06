package com.example.footballpredict.ui.predictions

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.footballpredict.data.activation.ActivationManager
import com.example.footballpredict.data.api.PremierLeagueApiRepository
import com.example.footballpredict.data.db.FixtureEntity
import com.example.footballpredict.data.db.FixtureWithTeams
import com.example.footballpredict.data.db.FootballDatabase
import com.example.footballpredict.data.db.ParticipantPredictionEntity
import com.example.footballpredict.data.db.PredictionEntity
import com.example.footballpredict.data.db.TeamEntity
import com.example.footballpredict.data.settings.AppSettings
import com.example.footballpredict.data.time.TimeIntegrityManager
import com.example.footballpredict.util.FncFileCodec
import com.example.footballpredict.util.PayloadSigner
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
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

    private val scanMutex = Mutex()
    private val accumulatedPicksFramesForPredictions =
        mutableMapOf<String, MutableMap<Int, List<ParticipantPredictionEntity>>>()

    fun resetScanCompletion() {
        _scanComplete.value = false
        accumulatedFixturesFrames.clear()
        accumulatedPicksFramesForPredictions.clear()
    }

    private val _submissionQrBitmap = MutableStateFlow<Bitmap?>(null)
    val submissionQrBitmap: StateFlow<Bitmap?> = _submissionQrBitmap.asStateFlow()

    private val _animatedQrBitmaps = MutableStateFlow<List<Bitmap>>(emptyList())
    val animatedQrBitmaps: StateFlow<List<Bitmap>> = _animatedQrBitmaps.asStateFlow()

    private val _singleQrBitmap = MutableStateFlow<Bitmap?>(null)
    val singleQrBitmap: StateFlow<Bitmap?> = _singleQrBitmap.asStateFlow()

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
            val profile = activationManager.userProfileFlow.first()
            if (profile.username.isNotBlank() && predictorIdentity.value.isBlank()) {
                predictorIdentity.value = profile.username
            }
        }
    }

    fun selectMatchweek(matchweek: Int) {
        AppSettings.setActiveMatchweek(matchweek)
    }

    fun updatePredictorIdentity(name: String) {
        predictorIdentity.value = name
    }

    fun getFirstMatchKickoff(): Long {
        val currentFixtures = fixtures.value
        return currentFixtures.minOfOrNull { it.kickoffTimestamp } ?: System.currentTimeMillis()
    }

    fun isGameweekLocked(): Boolean {
        val firstKickoff = getFirstMatchKickoff()
        return timeManager.isGameweekLocked(firstKickoff)
    }

    fun getRemainingTimeUntilLock(): Long {
        val firstKickoff = getFirstMatchKickoff()
        return timeManager.getRemainingTimeUntilGameweekLock(firstKickoff)
    }

    fun submitPrediction(fixture: FixtureWithTeams, homeScore: Int, awayScore: Int) {
        viewModelScope.launch {
            if (AppSettings.isAdminLocked.value) {
                _predictionError.value = "Predictions are locked by Admin for Matchweek ${selectedMatchweek.value}."
                return@launch
            }
            if (fixtures.value.isNotEmpty() && isGameweekLocked()) {
                _predictionError.value = "Predictions closed 3 hours before the first kickoff for Matchweek ${selectedMatchweek.value}."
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
                _predictionError.value = "Cannot add predictions: Matchweek ${selectedMatchweek.value} is locked by Admin."
                return@launch
            }

            val matchweek = selectedMatchweek.value
            val currentFixtures = dao.getFixturesForMatchweek(matchweek).first()
            if (currentFixtures.isNotEmpty()) {
                val firstKickoff = currentFixtures.minOf { it.kickoffTimestamp }
                if (timeManager.isGameweekLocked(firstKickoff)) {
                    _predictionError.value = "Prediction deadline passed (3 hours before first kickoff) for Matchweek $matchweek."
                    return@launch
                }
            }
            val username = predictorIdentity.value.trim()
            if (username.isEmpty()) {
                _predictionError.value = "Please enter a unique username before locking predictions!"
                return@launch
            }
            val deviceId = activationManager.getDeviceId()

            val existingPicks = dao.getParticipantPredictions(matchweek).first()
            val leaderboardEntries = dao.getOverallLeaderboard().first()
            val isTaken = existingPicks.any { it.username.equals(username, ignoreCase = true) } ||
                leaderboardEntries.any { it.username.equals(username, ignoreCase = true) }

            if (isTaken) {
                _predictionError.value = "Username '@$username' is already used for Matchweek $matchweek! Please choose a different unique username."
                return@launch
            }

            val scoredFixtures = currentFixtures
                .filter { it.predictedHomeScore != null && it.predictedAwayScore != null }
                .sortedBy { it.fixtureId }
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

            val safeSmsUsername = username.replace("\\s+".toRegex(), "_")
            _lastSubmissionSmsText.value = "UNB GW$matchweek $safeSmsUsername ${smsScores.joinToString(" ")}"

            val fullPayload = PayloadSigner.signUserPayload(JSONObject().apply {
                put("t", "FP_SUB")
                put("d", deviceId)
                put("u", username)
                put("mw", matchweek)
                put("ts", timeManager.getCurrentMonotonicTime())
                put("p", predictionsArray)
            }).toString()
            _lastSubmissionPayloadJson.value = fullPayload

            lastLockedExportJson = PayloadSigner.signUserPayload(JSONObject().apply {
                put("type", "FP_PARTICIPANT_PREDICTION_EXPORT")
                put("username", username)
                put("deviceId", deviceId)
                put("matchweek", matchweek)
                put("predictions", predictionsArray)
                put("exportedAt", System.currentTimeMillis())
            }).toString()

            // Clear draft scores and username input so a different username can place fresh picks cleanly
            dao.clearAllDraftPredictions()
            predictorIdentity.value = ""

            val singleBmp = createQrBitmap(fullPayload, 640, 640)
            _singleQrBitmap.value = singleBmp
            _submissionQrBitmap.value = singleBmp

            val halfLen = fullPayload.length / 2
            val part1 = fullPayload.substring(0, halfLen)
            val part2 = fullPayload.substring(halfLen)

            val frame1Json = JSONObject().apply {
                put("f", 1)
                put("total", 2)
                put("data", part1)
                put("u", username)
            }.toString()

            val frame2Json = JSONObject().apply {
                put("f", 2)
                put("total", 2)
                put("data", part2)
                put("u", username)
            }.toString()

            val bmp1 = createQrBitmap(frame1Json, 640, 640)
            val bmp2 = createQrBitmap(frame2Json, 640, 640)
            if (bmp1 != null && bmp2 != null) {
                _animatedQrBitmaps.value = listOf(bmp1, bmp2)
            } else if (singleBmp != null) {
                _animatedQrBitmaps.value = listOf(singleBmp)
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
                    dao.markParticipantPredictionsShared(listOf(row.id))
                }
            }
            _predictionError.value = "Prediction for '@${_lastLockedUsername.value ?: ""}' marked shared & locked!"
        }
    }

    fun sendLastSubmissionViaSms(context: Context, phoneNumber: String = "+2917394890") {
        val smsBody = _lastSubmissionSmsText.value
        if (smsBody.isBlank()) {
            _predictionError.value = "Lock your prediction first to generate SMS text."
            return
        }
        try {
            val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO).apply {
                data = android.net.Uri.parse("smsto:$phoneNumber")
                putExtra("sms_body", smsBody)
            }
            context.startActivity(android.content.Intent.createChooser(intent, "Send Prediction via SMS / Text"))
            markLastSubmissionSharedToAdmin()
        } catch (e: Exception) {
            _predictionError.value = "Failed to launch SMS app: ${e.message}"
        }
    }

    fun copyLastSubmissionSmsText(context: Context) {
        val smsBody = _lastSubmissionSmsText.value
        if (smsBody.isBlank()) {
            _predictionError.value = "Lock your prediction first to generate SMS text."
            return
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = android.content.ClipData.newPlainText("UNB Prediction SMS", smsBody)
        clipboard.setPrimaryClip(clip)
        markLastSubmissionSharedToAdmin()
        _predictionError.value = "Copied SMS prediction text & marked shared!"
    }

    fun exportPredictionFileUri(context: Context): Uri? {
        return try {
            val exportStr = lastLockedExportJson
            if (exportStr != null) {
                val payload = JSONObject(exportStr)
                val uname = payload.optString("username", "User")
                val mw = payload.optInt("matchweek", selectedMatchweek.value)
                val file = File(context.cacheDir, "Prediction_${uname}_MW${mw}.fnc")
                FncFileCodec.writeFncFile(file, payload)
                markLastSubmissionSharedToAdmin()
                return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }

            val username = (predictorIdentity.value.trim().ifEmpty { _lastLockedUsername.value ?: "User" })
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

            val payload = PayloadSigner.signUserPayload(JSONObject().apply {
                put("type", "FP_PARTICIPANT_PREDICTION_EXPORT")
                put("username", username)
                put("deviceId", deviceId)
                put("matchweek", matchweek)
                put("predictions", predictionsArray)
                put("exportedAt", System.currentTimeMillis())
            })

            val file = File(context.cacheDir, "Prediction_${username}_MW${matchweek}.fnc")
            FncFileCodec.writeFncFile(file, payload)
            markLastSubmissionSharedToAdmin()

            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private val accumulatedFixturesFrames =
        mutableMapOf<String, MutableMap<Int, Pair<List<TeamEntity>, List<FixtureEntity>>>>()

    fun updateFixturesFromQr(qrContent: String) {
        viewModelScope.launch {
            try {
                val json = FncFileCodec.decodeFncString(qrContent)
                applyImportedFixturesOrLockPayload(json)
            } catch (e: Exception) {
                e.printStackTrace()
                _predictionError.value = "Error loading fixtures: ${e.localizedMessage}"
            }
        }
    }

    fun importFixturesFromJsonUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                val fileContent = inputStream?.bufferedReader().use { it?.readText() } ?: return@launch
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
                val matchweek = json.optInt("matchweek", json.optInt("mw", 11))
                val frameIdx = json.optInt("f", 1)
                val totalFrames = json.optInt("total", 1)
                val incomingBatchId = json.optString(
                    "batchId",
                    "mw_${matchweek}_${json.optLong("exportedAt", 0L)}"
                )

                // Block re-importing the same locked matchweek/batch to prevent bypassing Admin lock
                if (AppSettings.isAdminLocked.value) {
                    val lockedBatch = AppSettings.lockedBatchId.value
                    val activeMw = AppSettings.activeMatchweek.value
                    val isSameLockedBatch = (lockedBatch != null && incomingBatchId == lockedBatch) ||
                        (matchweek <= activeMw && incomingBatchId.endsWith("_0"))
                    if (isSameLockedBatch || matchweek < activeMw) {
                        accumulatedFixturesFrames.clear()
                        _predictionError.value = "Matchweek $activeMw is locked by Admin. Wait for the next matchweek to be posted!"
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
                    val isNewBatchOrWeek = matchweek != AppSettings.activeMatchweek.value ||
                        (incomingBatchId.isNotBlank() && incomingBatchId != AppSettings.currentBatchId.value)

                    dao.insertTeams(allTeams)
                    dao.deleteFixturesForMatchweek(matchweek)
                    dao.insertFixtures(allCombined)
                    accumulatedFixturesFrames.remove(frameKey)

                    if (isNewBatchOrWeek) {
                        dao.clearAllDraftPredictions()
                        AppSettings.setActiveMatchweek(matchweek, incomingBatchId)
                        AppSettings.setAdminLocked(false)
                    } else {
                        AppSettings.setActiveMatchweek(matchweek, incomingBatchId)
                    }
                    _predictionError.value = "Loaded all ${allCombined.size} matches for Gameweek $matchweek!"
                    _scanComplete.value = true
                } else {
                    _predictionError.value = "Scanned frame ${frameMap.size} of $totalFrames. Keep scanner pointed to capture remaining frames."
                }
            }
            json.has("allPredictions") || payloadType == "FP_ALL_PICKS_EXPORT" || payloadType == "FP_PEER_PICKS_SHARE" -> {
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
                    _predictionError.value = "Invalid or tampered picks signature. Import rejected."
                    return@withLock
                }

                val mw = json.optInt("matchweek", json.optInt("mw", selectedMatchweek.value))
                val frameIdx = json.optInt("f", 1)
                val totalFrames = json.optInt("total", 1)
                val lockedAt = json.optLong("lockedAt", System.currentTimeMillis())
                val batchId = json.optString("batchId", AppSettings.currentBatchId.value ?: "")
                val frameKey = "${mw}_${batchId.ifBlank { "default" }}"

                if (json.has("allPredictions")) {
                    val arr = json.getJSONArray("allPredictions")
                    val list = mutableListOf<ParticipantPredictionEntity>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        list.add(
                            ParticipantPredictionEntity(
                                matchweek = mw,
                                username = obj.getString("username"),
                                deviceId = obj.getString("deviceId"),
                                predictionsJson = obj.optString("predictionsJson", obj.optJSONArray("predictions")?.toString() ?: "[]"),
                                isSharedToAdmin = true
                            )
                        )
                    }
                    val frameMap = accumulatedPicksFramesForPredictions.getOrPut(frameKey) { mutableMapOf() }
                    frameMap[frameIdx] = list

                    if (frameMap.size >= totalFrames || totalFrames <= 1) {
                        val allCombined = frameMap.toSortedMap().values.flatten()
                        accumulatedPicksFramesForPredictions.remove(frameKey)
                        if (shouldLockAll) {
                            dao.deleteParticipantPredictionsForMatchweek(mw)
                            dao.insertParticipantPredictions(allCombined)
                            dao.markAllMatchweekPredictionsShared(mw)
                            dao.clearAllDraftPredictions()
                            AppSettings.setActiveMatchweek(mw, batchId.ifBlank { AppSettings.currentBatchId.value })
                            AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
                            _predictionError.value = if (fromAdmin) {
                                "Admin All-Picks data received for GW $mw — predictions are now locked!"
                            } else {
                                "All-Picks data received for GW $mw — predictions are now locked!"
                            }
                        } else {
                            allCombined.forEach { dao.deleteParticipantPredictionForUser(it.matchweek, it.username) }
                            dao.insertParticipantPredictions(allCombined)
                            _predictionError.value = "Received peer predictions for GW $mw (${allCombined.size} entries)."
                        }
                        _scanComplete.value = true
                    } else {
                        _predictionError.value = "Scanned frame ${frameMap.size} of $totalFrames. Keep scanner pointed to capture remaining frames."
                    }
                } else {
                    _predictionError.value = "Unrecognized picks payload."
                }
            }
            json.has("results") || json.has("leaderboard") || payloadType == "FP_STANDINGS_RESULTS_EXPORT" -> {
                _predictionError.value = "This is a Standings/Results payload. Open the Live Table tab to import it."
            }
            else -> {
                _predictionError.value = "Unrecognized Gameweek fixtures payload."
            }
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
                    league = league
                )
            )
        }
        return teamsToInsert to publishedFixtures
    }

    fun generateSubmissionQrCode() {
        lockAndSavePredictions()
    }

    fun dismissQrDialog() {
        _submissionQrBitmap.value = null
        _animatedQrBitmaps.value = emptyList()
        _singleQrBitmap.value = null
    }

    fun clearError() {
        _predictionError.value = null
    }

    private fun createQrBitmap(content: String, width: Int, height: Int): Bitmap? {
        return try {
            val writer = QRCodeWriter()
            val bitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, width, height)
            val bmp = createBitmap(width, height, Bitmap.Config.RGB_565)
            for (x in 0 until width) {
                for (y in 0 until height) {
                    bmp[x, y] = if (bitMatrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            bmp
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}

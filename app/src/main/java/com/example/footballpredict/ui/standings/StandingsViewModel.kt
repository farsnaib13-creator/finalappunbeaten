package com.example.footballpredict.ui.standings

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.footballpredict.data.activation.ActivationManager
import com.example.footballpredict.data.api.PremierLeagueApiRepository
import com.example.footballpredict.data.db.FixtureEntity
import com.example.footballpredict.data.db.FixtureWithTeams
import com.example.footballpredict.data.db.FootballDatabase
import com.example.footballpredict.data.db.LeaderboardEntity
import com.example.footballpredict.data.db.ParticipantPredictionEntity
import com.example.footballpredict.data.db.TeamEntity
import com.example.footballpredict.data.scoring.ScoringCalculator
import com.example.footballpredict.data.settings.AppSettings
import com.example.footballpredict.util.FncFileCodec
import com.example.footballpredict.util.PayloadSigner
import com.example.footballpredict.util.StandingsPdfGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class StandingsViewModel(application: Application) : AndroidViewModel(application) {

    private val db = FootballDatabase.getDatabase(application)
    private val dao = db.footballDao()
    private val activationManager = ActivationManager(application)

    val activeMatchweek: StateFlow<Int> = AppSettings.activeMatchweek
    val localDeviceId: String = activationManager.getDeviceId()

    val currentUsername: StateFlow<String> = activationManager.userProfileFlow
        .map { it.username }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val standings: StateFlow<List<TeamEntity>> = dao.getStandings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val participantLeaderboard: StateFlow<List<LeaderboardEntity>> = activeMatchweek
        .flatMapLatest { mw -> dao.getLeaderboardForMatchweek(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val participantPredictions: StateFlow<List<ParticipantPredictionEntity>> = activeMatchweek
        .flatMapLatest { mw -> dao.getParticipantPredictions(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val fixturesForStandings: StateFlow<List<FixtureWithTeams>> = activeMatchweek
        .flatMapLatest { mw -> dao.getFixturesForMatchweek(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val scanMutex = Mutex()
    private val _scanMessage = MutableStateFlow<String?>(null)
    val scanMessage: StateFlow<String?> = _scanMessage.asStateFlow()

    private val _scanComplete = MutableStateFlow(false)
    val scanComplete: StateFlow<Boolean> = _scanComplete.asStateFlow()

    private val _scanProgressText = MutableStateFlow<String?>(null)
    val scanProgressText: StateFlow<String?> = _scanProgressText.asStateFlow()

    private val accumulatedStandingsFrames = mutableMapOf<String, MutableMap<Int, JSONObject>>()

    fun resetScanCompletion() {
        _scanComplete.value = false
        _scanProgressText.value = null
        accumulatedStandingsFrames.clear()
    }

    init {
        AppSettings.init(application)
    }

    fun saveMatchScoresAndCalculateStandingsLocally(
        resultMap: Map<Int, Pair<Int, Int>>,
        statusMap: Map<Int, Boolean>,
        canceledMap: Map<Int, Boolean> = emptyMap()
    ) {
        viewModelScope.launch {
            try {
                val matchweek = activeMatchweek.value
                val fixturesList = dao.getFixturesForMatchweek(matchweek).first()
                val allPreds = dao.getParticipantPredictions(matchweek).first()
                val leaderboardEntries = withContext(Dispatchers.Default) {
                    val entries = mutableListOf<LeaderboardEntity>()
                    fixturesList.forEach { f ->
                        val fId = f.fixtureId
                        val isCanceled = canceledMap[fId] == true
                        val isFinished = statusMap[fId] == true
                        val score = resultMap[fId]
                        when {
                            isCanceled -> {
                                dao.updateFixtureResult(fId, null, null, isFinished = true, isCanceled = true)
                                dao.updatePredictionPoints(fId, 0)
                            }
                            isFinished && score != null -> {
                                dao.updateFixtureResult(fId, score.first, score.second, isFinished = true, isCanceled = false)
                                if (f.predictedHomeScore != null && f.predictedAwayScore != null) {
                                    val pts = ScoringCalculator.calculatePoints(
                                        f.predictedHomeScore,
                                        f.predictedAwayScore,
                                        score.first,
                                        score.second,
                                        isCanceled = false
                                    )
                                    dao.updatePredictionPoints(fId, pts)
                                }
                            }
                            else -> {
                                dao.updateFixtureResult(fId, null, null, isFinished = false, isCanceled = false)
                                dao.updatePredictionPoints(fId, 0)
                            }
                        }
                    }

                    allPreds.forEach { pred ->
                        var userPts = 0
                        var exacts = 0
                        var margins = 0
                        var outcomes = 0

                        try {
                            val arr = JSONArray(pred.predictionsJson)
                            for (i in 0 until arr.length()) {
                                val obj = arr.getJSONObject(i)
                                val fId = obj.optInt("fixtureId", obj.optInt("id"))
                                val pHome = obj.optInt("homeScore", obj.optInt("hs", 0))
                                val pAway = obj.optInt("awayScore", obj.optInt("as", 0))

                                val isCanceled = canceledMap[fId] == true
                                if (isCanceled) {
                                    continue
                                }

                                val isFinished = statusMap[fId] == true
                                if (isFinished) {
                                    val actual = resultMap[fId]
                                    if (actual != null) {
                                        val pts = ScoringCalculator.calculatePoints(
                                            predHome = pHome,
                                            predAway = pAway,
                                            actualHome = actual.first,
                                            actualAway = actual.second,
                                            isCanceled = false
                                        )
                                        userPts += pts
                                        when (pts) {
                                            3 -> exacts++
                                            2 -> margins++
                                            1 -> outcomes++
                                        }
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        }

                        entries.add(
                            LeaderboardEntity(
                                matchweek = matchweek,
                                username = pred.username,
                                deviceId = pred.deviceId,
                                points = userPts,
                                exactScores = exacts,
                                marginScores = margins,
                                outcomeScores = outcomes
                            )
                        )
                    }
                    dao.deleteLeaderboardForMatchweek(matchweek)
                    dao.insertLeaderboardEntries(entries)
                    entries
                }
                leaderboardEntries.size
                val canceledCount = canceledMap.values.count { it }
                _scanMessage.value = if (canceledCount > 0) {
                    "Match scores saved! ($canceledCount canceled match(es) awarded 0 pts)"
                } else {
                    "Match scores saved and standings calculated successfully!"
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _scanMessage.value = "Error calculating standings: ${e.localizedMessage}"
            }
        }
    }

    suspend fun buildStandingsShareJson(): String = withContext(Dispatchers.Default) {
        val matchweek = activeMatchweek.value
        val fixtures = dao.getFixturesForMatchweek(matchweek).first()
        val leaderboard = dao.getOverallLeaderboard().first()
        val preds = dao.getParticipantPredictions(matchweek).first()

        val resultsArr = JSONArray()
        fixtures.forEach { f ->
            if (f.isFinished || f.isCanceled) {
                resultsArr.put(JSONObject().apply {
                    put("fixtureId", f.fixtureId)
                    put("homeScore", f.homeScore ?: 0)
                    put("awayScore", f.awayScore ?: 0)
                    put("isCanceled", f.isCanceled)
                })
            }
        }

        val lbArr = JSONArray()
        lbArr.apply {
            leaderboard.forEach { row ->
                put(JSONObject().apply {
                    put("username", row.username)
                    put("deviceId", row.deviceId)
                    put("points", row.points)
                    put("exact", row.exactScores)
                    put("margin", row.marginScores)
                    put("outcome", row.outcomeScores)
                    put("prize", row.prizeText)
                    put("prizeAmount", row.prizeAmount)
                })
            }
        }

        val allPredsArr = JSONArray()
        preds.forEach { p ->
            allPredsArr.put(JSONObject().apply {
                put("username", p.username)
                put("deviceId", p.deviceId)
                put("matchweek", p.matchweek)
                put("predictionsJson", p.predictionsJson)
            })
        }

        PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_PEER_STANDINGS_SHARE")
            put("fromAdmin", false)
            put("matchweek", matchweek)
            put("results", resultsArr)
            put("leaderboard", lbArr)
            put("allPredictions", allPredsArr)
            put("exportedAt", System.currentTimeMillis())
        }).toString()
    }

    suspend fun exportStandingsFncFileUri(context: Context): Uri? {
        return try {
            val mw = activeMatchweek.value
            val payload = JSONObject(buildStandingsShareJson())
            val file = File(context.cacheDir, "User_Standings_Game${mw}.fnc")
            FncFileCodec.writeFncFile(file, payload)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun exportStandingsPdfUri(context: Context, rankedLeaderboard: List<Pair<Int, LeaderboardEntity>>): Uri? {
        return StandingsPdfGenerator.generateStandingsPdf(context, activeMatchweek.value, rankedLeaderboard)
    }

    fun processScannedAdminResultsQr(qrContent: String) {
        viewModelScope.launch {
            try {
                val json = FncFileCodec.decodeFncString(qrContent)
                val payloadType = json.optString("type", "")
                val isSupported = payloadType == "FP_STANDINGS_RESULTS_EXPORT" ||
                    payloadType == "FP_PEER_STANDINGS_SHARE" ||
                    payloadType == "FP_GAMEWEEK_RESULTS" ||
                    payloadType == "FP_GAMEWEEK_SYNC" ||
                    payloadType == "FP_ALL_PICKS_EXPORT" ||
                    json.has("results") ||
                    json.has("leaderboard") ||
                    json.has("allPredictions")

                if (isSupported) {
                    applyAdminResultsPayload(json)
                } else {
                    _scanMessage.value = "Unrecognized Results / Standings payload."
                }
            } catch (e: Exception) {
                e.printStackTrace()
                _scanMessage.value = "Error reading Admin Sync payload: ${e.localizedMessage}"
            }
        }
    }

    fun importStandingsAndResultsFromJson(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                val fileContent = inputStream?.bufferedReader().use { it?.readText() } ?: return@launch
                val json = FncFileCodec.decodeFncString(fileContent)
                applyAdminResultsPayload(json)
            } catch (e: Exception) {
                e.printStackTrace()
                _scanMessage.value = "Error importing standings .fnc file: ${e.localizedMessage}"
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

    private suspend fun applyAdminResultsPayload(json: JSONObject) = scanMutex.withLock {
        val fromAdmin = json.optBoolean("fromAdmin", false)
        val sigValid = if (fromAdmin) {
            PayloadSigner.verifyAdminPayload(json)
        } else {
            PayloadSigner.verifyUserPayload(json)
        }
        if (!sigValid) {
            _scanMessage.value = if (fromAdmin) {
                "Invalid or tampered Admin Standings/Results signature. Import rejected."
            } else {
                "Invalid or tampered Standings share signature. Import rejected."
            }
            return@withLock
        }

        val matchweek = json.optInt("matchweek", activeMatchweek.value)
        val lockedAt = json.optLong("lockedAt", System.currentTimeMillis())
        val batchId = json.optString("batchId", AppSettings.currentBatchId.value ?: "")
        val frameIdx = json.optInt("f", 1)
        val totalFrames = json.optInt("total", 1)
        val payloadType = json.optString("type", "")
        val frameKey = "${matchweek}_${payloadType}_${batchId.ifBlank { "default" }}"

        val effectiveJson: JSONObject = if (totalFrames > 1) {
            val frameMap = accumulatedStandingsFrames.getOrPut(frameKey) { mutableMapOf() }
            frameMap[frameIdx] = json
            if (frameMap.size < totalFrames) {
                val progressMsg = "Scanned frame ${frameMap.size} of $totalFrames. Keep camera pointed to capture remaining frames."
                _scanMessage.value = progressMsg
                _scanProgressText.value = progressMsg
                _scanComplete.value = false
                return@withLock
            }
            val orderedFrames = frameMap.toSortedMap().values.toList()
            accumulatedStandingsFrames.remove(frameKey)
            val merged = JSONObject(orderedFrames.last().toString())
            if (orderedFrames.any { it.has("fixtures") }) {
                val combinedFixtures = JSONArray()
                orderedFrames.forEach { fObj ->
                    val arr = fObj.optJSONArray("fixtures")
                    if (arr != null) for (i in 0 until arr.length()) combinedFixtures.put(arr.get(i))
                }
                merged.put("fixtures", combinedFixtures)
            }
            if (orderedFrames.any { it.has("allPredictions") }) {
                val combinedAll = JSONArray()
                orderedFrames.forEach { fObj ->
                    val arr = fObj.optJSONArray("allPredictions")
                    if (arr != null) for (i in 0 until arr.length()) combinedAll.put(arr.get(i))
                }
                merged.put("allPredictions", combinedAll)
            }
            merged
        } else {
            json
        }

        if (effectiveJson.has("fixtures")) {
            val fixturesArray = effectiveJson.getJSONArray("fixtures")
            val teamsToInsert = mutableListOf<TeamEntity>()
            val publishedFixtures = mutableListOf<FixtureEntity>()
            for (i in 0 until fixturesArray.length()) {
                val fObj = fixturesArray.getJSONObject(i)
                val explicitId = fObj.optInt("id", 0)
                val fId = if (explicitId > 0) explicitId else (matchweek * 100 + publishedFixtures.size + 1)
                val hName = fObj.optString("homeTeamName", "Home")
                val aName = fObj.optString("awayTeamName", "Away")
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
                publishedFixtures.add(
                    FixtureEntity(
                        id = fId,
                        matchweek = fObj.optInt("matchweek", matchweek),
                        homeTeamId = hId,
                        awayTeamId = aId,
                        kickoffTimestamp = fObj.optLong("kickoffTimestamp", System.currentTimeMillis()),
                        homeScore = null,
                        awayScore = null,
                        isFinished = false,
                        isCanceled = false,
                        league = league,
                        sortOrder = fObj.optInt("sortOrder", i)
                    )
                )
            }
            dao.insertTeams(teamsToInsert)
            dao.deleteFixturesForMatchweek(matchweek)
            dao.insertFixtures(publishedFixtures)
        }

        if (effectiveJson.has("results")) {
            val resultsArray = effectiveJson.getJSONArray("results")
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

        if (effectiveJson.has("leaderboard")) {
            val leaderboardArray = effectiveJson.getJSONArray("leaderboard")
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

        if (effectiveJson.has("allPredictions")) {
            val allPredsArray = effectiveJson.getJSONArray("allPredictions")
            val grouped = linkedMapOf<Pair<String, String>, MutableList<JSONObject>>()
            val displayNames = mutableMapOf<Pair<String, String>, String>()
            for (i in 0 until allPredsArray.length()) {
                val obj = allPredsArray.getJSONObject(i)
                val uname = obj.getString("username")
                val devId = obj.getString("deviceId")
                val k = devId to uname.lowercase()
                displayNames.putIfAbsent(k, uname)
                val acc = grouped.getOrPut(k) { mutableListOf() }
                val rawJson = obj.optString("predictionsJson", obj.optJSONArray("predictions")?.toString() ?: "[]")
                val arrParsed = runCatching { JSONArray(rawJson) }.getOrNull() ?: JSONArray()
                for (idx in 0 until arrParsed.length()) {
                    val item = arrParsed.optJSONObject(idx) ?: continue
                    val fid = item.optInt("fixtureId", item.optInt("id", -1))
                    if (fid == -1 || acc.none { it.optInt("fixtureId", it.optInt("id", -1)) == fid }) {
                        acc.add(item)
                    }
                }
            }
            val participantPredictionsList = grouped.map { (k, predsList) ->
                ParticipantPredictionEntity(
                    matchweek = matchweek,
                    username = displayNames[k] ?: "Predictor",
                    deviceId = k.first,
                    predictionsJson = JSONArray().apply { predsList.forEach { put(it) } }.toString(),
                    isSharedToAdmin = true
                )
            }
            dao.deleteParticipantPredictionsForMatchweek(matchweek)
            dao.insertParticipantPredictions(participantPredictionsList)
        }

        val isPeerAdminLockRelay = !fromAdmin &&
            payloadType == "FP_ALL_PICKS_EXPORT" &&
            effectiveJson.optBoolean("isLocked", false) &&
            effectiveJson.optBoolean("isAllPicksShare", false)
        val shouldLockAll = fromAdmin || isPeerAdminLockRelay

        if (shouldLockAll) {
            dao.markAllMatchweekPredictionsShared(matchweek)
            dao.clearAllDraftPredictions()
            AppSettings.setActiveMatchweek(matchweek, batchId.ifBlank { AppSettings.currentBatchId.value })
            AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
            _scanMessage.value = if (fromAdmin) {
                "Game #$matchweek Sync & Standings imported successfully! Predictions locked by Admin."
            } else {
                "Game #$matchweek All-Picks data imported! Predictions are now locked."
            }
        } else {
            if (!AppSettings.isAdminLocked.value) {
                AppSettings.setActiveMatchweek(matchweek, batchId.ifBlank { AppSettings.currentBatchId.value })
            }
            _scanMessage.value = "Peer Standings & Results imported for Game #$matchweek."
        }
        _scanProgressText.value = _scanMessage.value
        _scanComplete.value = true
    }

    fun clearScanMessage() {
        _scanMessage.value = null
    }
}

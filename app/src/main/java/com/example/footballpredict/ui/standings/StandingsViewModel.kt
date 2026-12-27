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
import com.example.footballpredict.data.scoring.PredictionJsonCache
import com.example.footballpredict.data.scoring.PrizeCalculator
import com.example.footballpredict.data.scoring.PrizePools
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class TopThreeCelebration(
    val rank: Int,
    val username: String,
    val points: Int,
    val prizeText: String,
    val triggerId: Long = System.nanoTime()
)

data class StandingsSnapshot(
    val leaderboard: List<LeaderboardEntity> = emptyList(),
    val rankedLeaderboard: List<Pair<Int, LeaderboardEntity>> = emptyList(),
    val sharesByRank: Map<Int, Double> = emptyMap(),
    val predictions: List<ParticipantPredictionEntity> = emptyList(),
    val predictionsByDeviceAndName: Map<String, ParticipantPredictionEntity> = emptyMap(),
    val predictionsByName: Map<String, ParticipantPredictionEntity> = emptyMap()
)

@OptIn(ExperimentalCoroutinesApi::class)
class StandingsViewModel(application: Application) : AndroidViewModel(application) {

    private val db = FootballDatabase.getDatabase(application)
    private val dao = db.footballDao()
    private val activationManager = ActivationManager(application)

    val activeMatchweek: StateFlow<Int> = AppSettings.activeMatchweek
    val activePrizePools: StateFlow<PrizePools> = AppSettings.activePrizePools
    val localDeviceId: String = activationManager.getDeviceId()

    val currentUsername: StateFlow<String> = activationManager.userProfileFlow
        .map { it.username }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val standings: StateFlow<List<TeamEntity>> = dao.getStandings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val standingsSnapshot: StateFlow<StandingsSnapshot> = activeMatchweek
        .flatMapLatest { mw ->
            combine(
                dao.getLeaderboardForMatchweek(mw),
                dao.getParticipantPredictions(mw),
                dao.getFixturesForMatchweek(mw),
                AppSettings.activePrizePools
            ) { savedLb, preds, fixtures, pools ->
                computeStandingsSnapshot(mw, savedLb, preds, fixtures, pools)
            }.flowOn(Dispatchers.Default)
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, StandingsSnapshot())

    val participantLeaderboard: StateFlow<List<LeaderboardEntity>> = standingsSnapshot
        .map { it.leaderboard }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val participantPredictions: StateFlow<List<ParticipantPredictionEntity>> = activeMatchweek
        .flatMapLatest { mw -> dao.getParticipantPredictions(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val fixturesForStandings: StateFlow<List<FixtureWithTeams>> = activeMatchweek
        .flatMapLatest { mw -> dao.getFixturesForMatchweek(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun computeStandingsSnapshot(
        matchweek: Int,
        savedLb: List<LeaderboardEntity>,
        preds: List<ParticipantPredictionEntity>,
        fixtures: List<FixtureWithTeams>,
        pools: PrizePools
    ): StandingsSnapshot {
        val predsByDevAndName = HashMap<String, ParticipantPredictionEntity>(preds.size * 2)
        val predsByName = HashMap<String, ParticipantPredictionEntity>(preds.size * 2)
        for (p in preds) {
            val lowerName = p.username.lowercase()
            predsByDevAndName["${p.deviceId.lowercase()}|$lowerName"] = p
            predsByName[lowerName] = p
            // Pre-warm cache on Dispatchers.Default so expanding rows or opening Head-to-Head is instant
            PredictionJsonCache.parse(p.predictionsJson)
        }

        val baseEntries: List<LeaderboardEntity> = if (preds.isEmpty()) {
            savedLb
        } else {
            val finishedFixturesById = HashMap<Int, FixtureWithTeams>(fixtures.size * 2)
            val finishedFixturesByIndex = HashMap<Int, FixtureWithTeams>(fixtures.size * 2)
            fixtures.forEachIndexed { idx, fix ->
                if (fix.isFinished && !fix.isCanceled && fix.homeScore != null && fix.awayScore != null) {
                    finishedFixturesById[fix.fixtureId] = fix
                    finishedFixturesByIndex[idx] = fix
                }
            }
            val anyScoredFixture = finishedFixturesById.isNotEmpty()
            val savedByKey = HashMap<Pair<String, String>, LeaderboardEntity>(savedLb.size * 2)
            val savedByName = HashMap<String, LeaderboardEntity>(savedLb.size * 2)
            for (s in savedLb) {
                val lowerName = s.username.lowercase()
                savedByKey[s.deviceId to lowerName] = s
                savedByName[lowerName] = s
            }
            val consumedKeys = HashSet<Pair<String, String>>(preds.size * 2)
            val consumedNames = HashSet<String>(preds.size * 2)
            val result = ArrayList<LeaderboardEntity>(preds.size + savedLb.size)

            for (pred in preds) {
                val lowerName = pred.username.lowercase()
                val key = pred.deviceId to lowerName
                consumedKeys.add(key)
                consumedNames.add(lowerName)
                val saved = savedByKey[key] ?: savedByName[lowerName]

                if (!anyScoredFixture) {
                    if (saved != null) {
                        result.add(saved)
                    } else {
                        result.add(
                            LeaderboardEntity(
                                matchweek = matchweek,
                                username = pred.username,
                                deviceId = pred.deviceId,
                                points = 0,
                                exactScores = 0,
                                marginScores = 0,
                                outcomeScores = 0,
                                prizeText = "",
                                prizeAmount = 0
                            )
                        )
                    }
                    continue
                }

                var userPts = 0
                var exacts = 0
                var margins = 0
                var outcomes = 0
                val rawPicks = PredictionJsonCache.parse(pred.predictionsJson)
                for (i in rawPicks.indices) {
                    val raw = rawPicks[i]
                    val fix = finishedFixturesById[raw.fixtureId] ?: finishedFixturesByIndex[i]
                    if (fix != null) {
                        val actualHome = fix.homeScore ?: continue
                        val actualAway = fix.awayScore ?: continue
                        val pts = ScoringCalculator.calculatePoints(
                            predHome = raw.homeScore,
                            predAway = raw.awayScore,
                            actualHome = actualHome,
                            actualAway = actualAway,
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
                if (saved != null &&
                    saved.points == userPts &&
                    saved.exactScores == exacts &&
                    saved.marginScores == margins &&
                    saved.outcomeScores == outcomes
                ) {
                    result.add(saved)
                } else {
                    result.add(
                        LeaderboardEntity(
                            matchweek = matchweek,
                            username = pred.username,
                            deviceId = pred.deviceId,
                            points = userPts,
                            exactScores = exacts,
                            marginScores = margins,
                            outcomeScores = outcomes,
                            prizeText = saved?.prizeText ?: "",
                            prizeAmount = saved?.prizeAmount ?: 0
                        )
                    )
                }
            }

            for (saved in savedLb) {
                val lowerName = saved.username.lowercase()
                val k = saved.deviceId to lowerName
                if (k !in consumedKeys && lowerName !in consumedNames) {
                    result.add(saved)
                }
            }
            result
        }

        if (baseEntries.isEmpty()) {
            return StandingsSnapshot(
                predictions = preds,
                predictionsByDeviceAndName = predsByDevAndName,
                predictionsByName = predsByName
            )
        }
        val ranked = PrizeCalculator.sortAndRankLeaderboard(baseEntries)
        val hasScoredMatches = baseEntries.any { it.points > 0 } ||
            fixtures.any { it.isFinished && !it.isCanceled }
        if (!pools.hasAnyPositivePrize() || !hasScoredMatches) {
            val cleanedRanked = if (!hasScoredMatches) {
                ranked.map { (rank, entry) ->
                    rank to entry.copy(prizeText = "", prizeAmount = 0)
                }
            } else {
                ranked
            }
            return StandingsSnapshot(
                leaderboard = cleanedRanked.map { it.second },
                rankedLeaderboard = cleanedRanked,
                sharesByRank = emptyMap(),
                predictions = preds,
                predictionsByDeviceAndName = predsByDevAndName,
                predictionsByName = predsByName
            )
        }
        val sharesByRank = PrizeCalculator.computePercentageShares(ranked, pools)
        val rankedWithPrizes = ranked.map { (rank, entry) ->
            val pctShare = sharesByRank[rank] ?: 0.0
            val updated = if (pctShare > 0.0) {
                entry.copy(
                    prizeText = PrizeCalculator.formatPercent(pctShare),
                    prizeAmount = 0
                )
            } else {
                entry.copy(prizeText = "", prizeAmount = 0)
            }
            rank to updated
        }
        return StandingsSnapshot(
            leaderboard = rankedWithPrizes.map { it.second },
            rankedLeaderboard = rankedWithPrizes,
            sharesByRank = sharesByRank,
            predictions = preds,
            predictionsByDeviceAndName = predsByDevAndName,
            predictionsByName = predsByName
        )
    }

    private fun computeLiveLeaderboard(
        matchweek: Int,
        savedLb: List<LeaderboardEntity>,
        preds: List<ParticipantPredictionEntity>,
        fixtures: List<FixtureWithTeams>,
        pools: PrizePools
    ): List<LeaderboardEntity> = computeStandingsSnapshot(matchweek, savedLb, preds, fixtures, pools).leaderboard

    private val scanMutex = Mutex()
    private val compressedQrAssembler = com.example.footballpredict.util.QrCompressedCodec.FrameAssembler()
    private val _scanMessage = MutableStateFlow<String?>(null)
    val scanMessage: StateFlow<String?> = _scanMessage.asStateFlow()

    private val _scanComplete = MutableStateFlow(false)
    val scanComplete: StateFlow<Boolean> = _scanComplete.asStateFlow()

    private val _scanProgressText = MutableStateFlow<String?>(null)
    val scanProgressText: StateFlow<String?> = _scanProgressText.asStateFlow()

    // Live rank deltas (oldRank - newRank): positive = moved up (▲), negative = moved down (▼)
    private val _rankDeltas = MutableStateFlow<Map<String, Int>>(emptyMap())
    val rankDeltas: StateFlow<Map<String, Int>> = _rankDeltas.asStateFlow()
    private var lastTrackedMatchweek: Int? = null

    private val _topThreeCelebration = MutableStateFlow<TopThreeCelebration?>(null)
    val topThreeCelebration: StateFlow<TopThreeCelebration?> = _topThreeCelebration.asStateFlow()

    private val accumulatedStandingsFrames = mutableMapOf<String, MutableMap<Int, JSONObject>>()

    fun dismissTopThreeCelebration() {
        _topThreeCelebration.value = null
    }

    fun resetScanCompletion() {
        _scanComplete.value = false
        _scanProgressText.value = null
        accumulatedStandingsFrames.clear()
        compressedQrAssembler.clear()
    }

    private suspend fun captureCurrentRankMap(matchweek: Int): Map<String, Int> {
        val savedLb = dao.getLeaderboardForMatchweek(matchweek).first()
        val preds = dao.getParticipantPredictions(matchweek).first()
        val fixtures = dao.getFixturesForMatchweek(matchweek).first()
        val pools = AppSettings.getPrizePoolForMatchweek(matchweek)
        val live = computeLiveLeaderboard(matchweek, savedLb, preds, fixtures, pools)
        if (live.isEmpty()) return emptyMap()
        return PrizeCalculator.sortAndRankLeaderboard(live)
            .associate { (rank, entry) -> entry.username.lowercase() to rank }
    }

    private fun updateRankDeltasFromPrevious(
        matchweek: Int,
        previousRanks: Map<String, Int>,
        newEntries: List<LeaderboardEntity>
    ) {
        lastTrackedMatchweek = matchweek
        if (previousRanks.isEmpty() || newEntries.isEmpty()) {
            _rankDeltas.value = emptyMap()
            return
        }
        val newRanked = PrizeCalculator.sortAndRankLeaderboard(newEntries)
        val deltas = mutableMapOf<String, Int>()
        newRanked.forEach { (newRank, entry) ->
            val key = entry.username.lowercase()
            val oldRank = previousRanks[key]
            if (oldRank != null && oldRank != newRank) {
                deltas[key] = oldRank - newRank
            }
        }
        _rankDeltas.value = deltas
    }

    init {
        AppSettings.init(application)
        viewModelScope.launch {
            activeMatchweek.collect { mw ->
                if (lastTrackedMatchweek != null && lastTrackedMatchweek != mw) {
                    _rankDeltas.value = emptyMap()
                    _topThreeCelebration.value = null
                    lastTrackedMatchweek = mw
                }
            }
        }
    }

    fun saveMatchScoresAndCalculateStandingsLocally(
        resultMap: Map<Int, Pair<Int, Int>>,
        statusMap: Map<Int, Boolean>,
        canceledMap: Map<Int, Boolean> = emptyMap()
    ) {
        viewModelScope.launch {
            try {
                val matchweek = activeMatchweek.value
                val previousRanks = captureCurrentRankMap(matchweek)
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

                        val rawPicks = PredictionJsonCache.parse(pred.predictionsJson)
                        for (i in rawPicks.indices) {
                            val raw = rawPicks[i]
                            val fId = raw.fixtureId

                            val isCanceled = canceledMap[fId] == true
                            if (isCanceled) {
                                continue
                            }

                            val isFinished = statusMap[fId] == true
                            if (isFinished) {
                                val actual = resultMap[fId]
                                if (actual != null) {
                                    val pts = ScoringCalculator.calculatePoints(
                                        predHome = raw.homeScore,
                                        predAway = raw.awayScore,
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
                    val pools = AppSettings.getPrizePoolForMatchweek(matchweek)
                    val hasAnyScoredFixture = statusMap.any { (fId, finished) ->
                        finished && canceledMap[fId] != true && resultMap[fId] != null
                    }
                    val finalizedEntries = if (pools.hasAnyPositivePrize() && entries.isNotEmpty() && hasAnyScoredFixture) {
                        val ranked = PrizeCalculator.sortAndRankLeaderboard(entries)
                        val sharesByRank = PrizeCalculator.computePercentageShares(ranked, pools)
                        ranked.map { (rank, row) ->
                            val pctShare = sharesByRank[rank] ?: 0.0
                            if (pctShare > 0.0) {
                                row.copy(
                                    prizeText = PrizeCalculator.formatPercent(pctShare),
                                    prizeAmount = 0
                                )
                            } else {
                                row.copy(prizeText = "", prizeAmount = 0)
                            }
                        }
                    } else {
                        entries
                    }
                    dao.deleteLeaderboardForMatchweek(matchweek)
                    dao.insertLeaderboardEntries(finalizedEntries)
                    finalizedEntries
                }
                updateRankDeltasFromPrevious(matchweek, previousRanks, leaderboardEntries)
                val hasScoredMatch = statusMap.any { (fId, finished) ->
                    finished && canceledMap[fId] != true && resultMap[fId] != null
                }
                if (hasScoredMatch && leaderboardEntries.isNotEmpty()) {
                    val activeProfileName = currentUsername.value.ifBlank {
                        runCatching { activationManager.userProfileFlow.first().username }.getOrDefault("")
                    }
                    val rankedAfterScores = PrizeCalculator.sortAndRankLeaderboard(leaderboardEntries)
                    val bestOwnedTopThree = rankedAfterScores.firstOrNull { (rank, entry) ->
                        rank in 1..3 && (
                            (localDeviceId.isNotBlank() && entry.deviceId.equals(localDeviceId, ignoreCase = true)) ||
                                (activeProfileName.isNotBlank() && entry.username.equals(activeProfileName, ignoreCase = true))
                            )
                    }
                    _topThreeCelebration.value = bestOwnedTopThree?.let { (rank, entry) ->
                        TopThreeCelebration(
                            rank = rank,
                            username = entry.username,
                            points = entry.points,
                            prizeText = entry.prizeText
                        )
                    }
                } else {
                    _topThreeCelebration.value = null
                }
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
        val savedLeaderboard = dao.getLeaderboardForMatchweek(matchweek).first()
        val preds = dao.getParticipantPredictions(matchweek).first()
        val pools = AppSettings.getPrizePoolForMatchweek(matchweek)
        val leaderboard = computeLiveLeaderboard(matchweek, savedLeaderboard, preds, fixtures, pools)

        val fixtureRefs = fixtures.map {
            com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                id = it.fixtureId,
                homeTeam = it.homeTeamName,
                awayTeam = it.awayTeamName
            )
        }
        val fixturesSig = com.example.footballpredict.util.MatchCompatibilityValidator.computeSignature(fixtureRefs)

        val resultsArr = JSONArray()
        fixtures.forEach { f ->
            if (f.isFinished || f.isCanceled) {
                resultsArr.put(JSONObject().apply {
                    put("fixtureId", f.fixtureId)
                    put("home", f.homeTeamName)
                    put("away", f.awayTeamName)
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

        val isLockedByAdmin = AppSettings.isAdminLocked.value
        PayloadSigner.signUserPayload(JSONObject().apply {
            put("type", "FP_PEER_STANDINGS_SHARE")
            put("fromAdmin", false)
            put("isLocked", isLockedByAdmin)
            put("isStandingsShare", true)
            if (isLockedByAdmin) {
                put("lockedAt", AppSettings.adminLockedAt.value ?: System.currentTimeMillis())
                put("batchId", AppSettings.currentBatchId.value ?: "")
            }
            put("matchweek", matchweek)
            if (fixturesSig.isNotEmpty()) {
                put("fixturesSignature", fixturesSig)
                put("fixturesCount", fixtureRefs.size)
            }
            if (pools.hasAnyPositivePrize()) {
                put("prizePercent", pools.toPercentageJsonObject())
            }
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
                val decoded = FncFileCodec.decodeFncString(qrContent)
                val json = if (com.example.footballpredict.util.QrCompressedCodec.isCompressedFrame(decoded)) {
                    when (val res = scanMutex.withLock { compressedQrAssembler.addFrame(decoded) }) {
                        is com.example.footballpredict.util.QrCompressedCodec.AssemblyResult.Progress -> {
                            val msg = "Scanned frame ${res.received} of ${res.total}. Keep camera pointed to scan next frame..."
                            _scanMessage.value = msg
                            _scanProgressText.value = msg
                            _scanComplete.value = false
                            return@launch
                        }
                        is com.example.footballpredict.util.QrCompressedCodec.AssemblyResult.Complete -> res.payloadJson
                        is com.example.footballpredict.util.QrCompressedCodec.AssemblyResult.Error -> {
                            _scanMessage.value = res.message
                            _scanProgressText.value = res.message
                            _scanComplete.value = false
                            return@launch
                        }
                    }
                } else {
                    decoded
                }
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

        val matchweek = json.optInt("matchweek", json.optInt("mw", activeMatchweek.value))
        val lockedAt = json.optLong("lockedAt", System.currentTimeMillis())
        val batchId = json.optString("batchId", AppSettings.currentBatchId.value ?: "")
        val frameIdx = json.optInt("f", 1)
        val totalFrames = json.optInt("total", 1)
        val payloadType = json.optString("type", "")
        val frameKey = "${matchweek}_${payloadType}_${batchId.ifBlank { "default" }}"

        val framePrizePools = PrizePools.fromPayloadJson(json)
        if (framePrizePools != null && framePrizePools.hasAnyPositivePrize()) {
            AppSettings.setPrizePoolForMatchweek(matchweek, framePrizePools)
        }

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

        val isFreshFixturesOnlyEarly = effectiveJson.has("fixtures") &&
            !effectiveJson.has("allPredictions") &&
            !effectiveJson.has("leaderboard") &&
            !effectiveJson.has("results")
        val existingLocalFixtures = dao.getFixturesForMatchweek(matchweek).first()
        val localFixtureRefs = existingLocalFixtures.map {
            com.example.footballpredict.util.MatchCompatibilityValidator.FixtureRef(
                id = it.fixtureId,
                homeTeam = it.homeTeamName,
                awayTeam = it.awayTeamName
            )
        }
        val mismatchError = com.example.footballpredict.util.MatchCompatibilityValidator
            .validatePayloadAgainstLocalFixtures(
                matchweek = matchweek,
                localFixtures = localFixtureRefs,
                json = effectiveJson,
                isFreshFixturesImport = isFreshFixturesOnlyEarly
            )
        if (mismatchError != null) {
            _scanMessage.value = mismatchError
            _scanProgressText.value = mismatchError
            _scanComplete.value = false
            return@withLock
        }

        val hadScoreUpdate = effectiveJson.has("results") || effectiveJson.has("leaderboard")
        val previousRanks = if (hadScoreUpdate) captureCurrentRankMap(matchweek) else emptyMap()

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
            val previousActiveMw = AppSettings.activeMatchweek.value
            val incomingBatchId = effectiveJson.optString(
                "batchId",
                "mw_${matchweek}_${effectiveJson.optLong("exportedAt", 0L)}"
            )
            val isFreshFixturesOnly = !effectiveJson.has("allPredictions") &&
                !effectiveJson.has("leaderboard") &&
                !effectiveJson.has("results")
            val isNewWeekOrBatch = matchweek != previousActiveMw ||
                (incomingBatchId.isNotBlank() && incomingBatchId != AppSettings.currentBatchId.value)
            if (isFreshFixturesOnly && isNewWeekOrBatch) {
                dao.clearAllDraftPredictions()
                dao.clearAllParticipantPredictions()
                dao.clearAllLeaderboard()
                AppSettings.clearPrizePoolForMatchweek(previousActiveMw)
                AppSettings.clearPrizePoolForMatchweek(matchweek)
                AppSettings.setActiveMatchweek(matchweek, incomingBatchId)
                AppSettings.setAdminLocked(false)
            } else if (matchweek != previousActiveMw) {
                dao.deleteParticipantPredictionsForMatchweek(previousActiveMw)
                dao.deleteLeaderboardForMatchweek(previousActiveMw)
                AppSettings.setActiveMatchweek(matchweek, incomingBatchId.ifBlank { AppSettings.currentBatchId.value })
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

        val effectivePrizePools = PrizePools.fromPayloadJson(effectiveJson)
        if (effectivePrizePools != null && effectivePrizePools.hasAnyPositivePrize()) {
            AppSettings.setPrizePoolForMatchweek(matchweek, effectivePrizePools)
        }

        if (effectiveJson.has("allPredictions")) {
            val orderedFixtures = dao.getFixturesForMatchweek(matchweek).first()
            val fixtureLookup = orderedFixtures.associateBy { it.fixtureId }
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

        if (hadScoreUpdate) {
            val savedLbAfter = dao.getLeaderboardForMatchweek(matchweek).first()
            val predsAfter = dao.getParticipantPredictions(matchweek).first()
            val fixturesAfter = dao.getFixturesForMatchweek(matchweek).first()
            val poolsAfter = AppSettings.getPrizePoolForMatchweek(matchweek)
            val updatedLive = computeLiveLeaderboard(matchweek, savedLbAfter, predsAfter, fixturesAfter, poolsAfter)
            updateRankDeltasFromPrevious(matchweek, previousRanks, updatedLive)
        }

        val isFreshFixturesOnly = effectiveJson.has("fixtures") &&
            !effectiveJson.has("allPredictions") &&
            !effectiveJson.has("leaderboard") &&
            !effectiveJson.has("results")
        val isAdminAllPicksOrStandings = fromAdmin && !isFreshFixturesOnly && (
            payloadType == "FP_ALL_PICKS_EXPORT" ||
                payloadType == "FP_STANDINGS_RESULTS_EXPORT" ||
                payloadType == "FP_GAMEWEEK_RESULTS" ||
                payloadType == "FP_GAMEWEEK_SYNC" ||
                effectiveJson.optBoolean("isLocked", false) ||
                effectiveJson.has("allPredictions") ||
                effectiveJson.has("leaderboard") ||
                effectiveJson.has("results")
            )
        val isPeerAdminLockRelay = !fromAdmin &&
            effectiveJson.optBoolean("isLocked", false) && (
            (payloadType == "FP_ALL_PICKS_EXPORT" && effectiveJson.optBoolean("isAllPicksShare", false)) ||
                (payloadType == "FP_PEER_STANDINGS_SHARE" && effectiveJson.optBoolean("isStandingsShare", false))
            )
        val shouldLockAll = isAdminAllPicksOrStandings || isPeerAdminLockRelay

        if (shouldLockAll) {
            dao.markAllMatchweekPredictionsShared(matchweek)
            dao.clearAllDraftPredictions()
            AppSettings.setActiveMatchweek(matchweek, batchId.ifBlank { AppSettings.currentBatchId.value })
            AppSettings.setAdminLocked(true, lockedAt, batchId.ifBlank { AppSettings.currentBatchId.value })
            _scanMessage.value = if (fromAdmin) {
                "Game #$matchweek Standings & Picks imported! Predictions locked by Admin."
            } else {
                "Game #$matchweek Standings & Picks imported! Predictions are now locked."
            }
        } else {
            if (!AppSettings.isAdminLocked.value) {
                AppSettings.setActiveMatchweek(matchweek, batchId.ifBlank { AppSettings.currentBatchId.value })
            }
            _scanMessage.value = if (fromAdmin) {
                "Game #$matchweek fixtures imported."
            } else {
                "Peer Standings & Results imported for Game #$matchweek."
            }
        }
        _scanProgressText.value = _scanMessage.value
        _scanComplete.value = true
    }

    fun clearScanMessage() {
        _scanMessage.value = null
    }
}

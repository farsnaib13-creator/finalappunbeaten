package com.example.footballpredict.admin

import android.app.Application
import android.graphics.Bitmap
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.footballpredict.admin.archive.DatabaseArchiver
import com.example.footballpredict.admin.archive.PredictionBackupManager
import com.example.footballpredict.admin.archive.PredictionBackupSummary
import com.example.footballpredict.admin.db.*
import com.example.footballpredict.admin.scoring.AdminPredictionJsonCache
import com.example.footballpredict.admin.scoring.PrizeCalculator
import com.example.footballpredict.admin.scoring.PrizePools
import com.example.footballpredict.admin.scoring.ScoringCalculator
import com.example.footballpredict.admin.util.FncFileCodec
import com.example.footballpredict.admin.util.PayloadSigner
import com.example.footballpredict.admin.util.QrBitmapHelper
import com.example.footballpredict.admin.util.UsernameUtils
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

data class AdminStandingsSnapshot(
    val sourcePredictions: List<AdminPredictionEntity> = emptyList(),
    val sourceResults: List<AdminMatchResultEntity> = emptyList(),
    val rankedLeaderboard: List<Pair<Int, LeaderboardRow>> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class AdminViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AdminDatabase.getDatabase(application)
    private val dao = db.adminDao()

    init {
        AdminSettings.init(application)
    }

    val selectedMatchweek: StateFlow<Int> = AdminSettings.selectedMatchweek
    val currentBatchId: StateFlow<String> = AdminSettings.currentBatchId
    val isMatchweekLocked: StateFlow<Boolean> = AdminSettings.isMatchweekLocked
    val lockedAtTimestamp: StateFlow<Long?> = AdminSettings.lockedAtTimestamp
    val isAllPicksShared: StateFlow<Boolean> = AdminSettings.isAllPicksShared
    val isFixturesPosted: StateFlow<Boolean> = AdminSettings.isFixturesPosted
    val isStandingsCalculated: StateFlow<Boolean> = AdminSettings.isStandingsCalculated
    val isStandingsPdfSaved: StateFlow<Boolean> = AdminSettings.isStandingsPdfSaved
    val hasFallbackPasscode: StateFlow<Boolean> = AdminSettings.hasFallbackPasscode

    fun markStandingsPdfSaved() {
        AdminSettings.setStandingsPdfSaved(true, selectedMatchweek.value)
    }

    val allPredictions: StateFlow<List<AdminPredictionEntity>> = selectedMatchweek
        .flatMapLatest { mw -> dao.getPredictionsForMatchweek(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val currentMatchResults: StateFlow<List<AdminMatchResultEntity>> = selectedMatchweek
        .flatMapLatest { mw -> dao.getMatchResultsForMatchweek(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val precomputedStandings: StateFlow<AdminStandingsSnapshot> = combine(
        allPredictions,
        currentMatchResults
    ) { preds, results ->
        AdminStandingsSnapshot(
            sourcePredictions = preds,
            sourceResults = results,
            rankedLeaderboard = computeRankedStandings(preds, results)
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, AdminStandingsSnapshot())

    val firstPrize: StateFlow<String> = AdminSettings.firstPrize
    val secondPrize: StateFlow<String> = AdminSettings.secondPrize
    val thirdPrize: StateFlow<String> = AdminSettings.thirdPrize
    val fourthPrize: StateFlow<String> = AdminSettings.fourthPrize
    val fifthPrize: StateFlow<String> = AdminSettings.fifthPrize
    val prizeMode: StateFlow<String> = AdminSettings.prizeMode
    val entryFee: StateFlow<String> = AdminSettings.entryFee

    fun setEntryFee(fee: String) {
        val clean = fee.filter { it.isDigit() }
        AdminSettings.setEntryFee(clean, selectedMatchweek.value)
        _statusMessage.value = if (clean.isBlank() || clean == "0") {
            "Entry fee cleared for Game #${selectedMatchweek.value}."
        } else {
            "Entry fee set to $clean Nfk for Game #${selectedMatchweek.value}."
        }
    }

    fun setPrizeMode(mode: String) {
        AdminSettings.setPrizeMode(mode, selectedMatchweek.value)
    }

    fun setPrizes(
        first: String,
        second: String,
        third: String,
        fourth: String = "",
        fifth: String = "",
        mode: String? = null
    ) {
        AdminSettings.setPrizes(first, second, third, fourth, fifth, selectedMatchweek.value, mode)
        _statusMessage.value = "Prizes saved for Game #${selectedMatchweek.value}!"
    }

    fun hasSavedPrizes(): Boolean =
        PrizePools.fromStrings(
            firstPrize.value,
            secondPrize.value,
            thirdPrize.value,
            fourthPrize.value,
            fifthPrize.value,
            prizeMode.value
        ).hasAnyPositivePrize()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _duplicateWarningMessage = MutableStateFlow<String?>(null)
    val duplicateWarningMessage: StateFlow<String?> = _duplicateWarningMessage.asStateFlow()

    fun clearDuplicateWarning() {
        _duplicateWarningMessage.value = null
    }

    private val _resultsQrBitmap = MutableStateFlow<Bitmap?>(null)
    val resultsQrBitmap: StateFlow<Bitmap?> = _resultsQrBitmap.asStateFlow()

    private val _publishedFixtures = MutableStateFlow<List<Map<String, Any>>>(emptyList())
    val publishedFixtures: StateFlow<List<Map<String, Any>>> = _publishedFixtures.asStateFlow()

    val currentFixtures: StateFlow<List<AdminFixtureEntity>> = selectedMatchweek
        .flatMapLatest { mw -> dao.getFixturesForMatchweek(mw) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preParsedPredictionDisplayById: StateFlow<Map<Int, List<Pair<String, String>>>> = combine(
        allPredictions,
        currentFixtures
    ) { preds, fixtures ->
        if (preds.isEmpty()) {
            emptyMap()
        } else {
            val fixturesById = fixtures.associateBy { it.id }
            val result = HashMap<Int, List<Pair<String, String>>>(preds.size * 2)
            for (pred in preds) {
                val rawPicks = AdminPredictionJsonCache.parse(pred.predictionsJson)
                val rows = ArrayList<Pair<String, String>>(rawPicks.size)
                for (i in rawPicks.indices) {
                    val raw = rawPicks[i]
                    val fixture = fixturesById[raw.fixtureId] ?: fixtures.getOrNull(i)
                    val home = AdminPredictionJsonCache.resolveHomeName(raw.home, fixture?.homeTeamName)
                    val away = AdminPredictionJsonCache.resolveAwayName(raw.away, fixture?.awayTeamName)
                    rows.add("$home vs $away" to "${raw.homeScore} - ${raw.awayScore}")
                }
                result[pred.id] = rows
            }
            result
        }
    }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _availableBackups = MutableStateFlow<List<PredictionBackupSummary>>(emptyList())
    val availableBackups: StateFlow<List<PredictionBackupSummary>> = _availableBackups.asStateFlow()

    private val _isScanningBackups = MutableStateFlow(false)
    val isScanningBackups: StateFlow<Boolean> = _isScanningBackups.asStateFlow()

    @Volatile
    private var localWriteGeneration = 0L

    private val fixtureMutex = Mutex()
    private val predictionsMutex = Mutex()

    private val accumulatedAdminPicksFrames = mutableMapOf<String, MutableMap<Int, List<AdminPredictionEntity>>>()
    private val accumulatedSubFrames = mutableMapOf<String, MutableMap<Int, JSONArray>>()

    private val _scanComplete = MutableStateFlow(false)
    val scanComplete: StateFlow<Boolean> = _scanComplete.asStateFlow()

    private val _scanProgressText = MutableStateFlow<String?>(null)
    val scanProgressText: StateFlow<String?> = _scanProgressText.asStateFlow()

    fun resetScanCompletion() {
        _scanComplete.value = false
        _scanProgressText.value = null
        accumulatedAdminPicksFrames.clear()
        accumulatedSubFrames.clear()
    }

    init {
        viewModelScope.launch {
            selectedMatchweek.flatMapLatest { mw ->
                dao.getFixturesForMatchweek(mw)
            }.collect { entities ->
                // Only sync empty DB emissions if a local synchronous write isn't actively in flight
                if (entities.isNotEmpty() || localWriteGeneration == 0L) {
                    _publishedFixtures.value = entities.map { it.toFixtureMap() }
                }
            }
        }
        restoreLicenseVaultFromRootDirectory()
        exportDataToRootDirectory()
    }

    fun getAdminDeviceShortId(): String {
        val raw = runCatching {
            Settings.Secure.getString(getApplication<Application>().contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()
        return raw.filter { it.isLetterOrDigit() }.takeLast(6).uppercase().ifEmpty { "ADMIN1" }
    }

    private fun getAppStorageDir(): File {
        val ctx = getApplication<Application>()
        val baseDir = ctx.getExternalFilesDir(null) ?: ctx.filesDir
        return File(baseDir, "FootballPredict").also { if (!it.exists()) it.mkdirs() }
    }

    fun changeActiveGameNumber(newMatchweek: Int, moveCurrentFixtures: Boolean = false) {
        viewModelScope.launch {
            fixtureMutex.withLock {
                val targetMw = newMatchweek.coerceIn(1, 9999)
                val currentMw = selectedMatchweek.value
                if (targetMw == currentMw) return@withLock

                if (moveCurrentFixtures) {
                    if (AdminSettings.isMatchweekLockedFor(currentMw) || AdminSettings.isMatchweekLockedFor(targetMw)) {
                        _statusMessage.value = "Cannot move matches into or out of a locked game."
                        return@withLock
                    }
                    val existingPreds = dao.getPredictionsForMatchweek(currentMw).first()
                    if (existingPreds.isNotEmpty()) {
                        _statusMessage.value = "Predictions already exist for Game #$currentMw. Clear or switch without moving."
                        return@withLock
                    }
                    val currentFixtures = dao.getFixturesForMatchweekOnce(currentMw)
                    val targetExisting = dao.getFixturesForMatchweekOnce(targetMw)
                    val startId = ((targetExisting.maxOfOrNull { it.id } ?: (targetMw * 100))).coerceAtLeast(targetMw * 100)
                    val movedEntities = currentFixtures.mapIndexed { idx, entity ->
                        entity.copy(
                            id = startId + idx + 1,
                            matchweek = targetMw,
                            sortOrder = idx
                        )
                    }
                    val gen = System.nanoTime()
                    localWriteGeneration = gen
                    AdminSettings.setMatchweek(targetMw)
                    AdminSettings.setFixturesPosted(false, targetMw)
                    AdminSettings.bumpBatchId(targetMw)
                    dao.deleteFixturesForMatchweek(currentMw)
                    dao.deleteFixturesForMatchweek(targetMw)
                    if (movedEntities.isNotEmpty()) {
                        dao.insertFixtures(movedEntities)
                    }
                    _publishedFixtures.value = movedEntities.map { it.toFixtureMap() }
                    if (localWriteGeneration == gen) {
                        localWriteGeneration = 0L
                    }
                    _statusMessage.value = "Updated Game Number to Game #$targetMw (${movedEntities.size} matches)."
                } else {
                    AdminSettings.setMatchweek(targetMw)
                    val loaded = dao.getFixturesForMatchweekOnce(targetMw)
                    _publishedFixtures.value = loaded.map { it.toFixtureMap() }
                    _statusMessage.value = "Switched active Game Number to Game #$targetMw."
                }
            }
        }
    }

    fun suggestFixturesFromSchedule(clearExistingPredictions: Boolean = false) {
        viewModelScope.launch {
            fixtureMutex.withLock {
                // Strictly preserve the Game Number chosen by Admin instead of resetting to a hardcoded week
                val targetGameNumber = selectedMatchweek.value.coerceIn(1, 9999)
                if (isMatchweekLocked.value) {
                    _statusMessage.value = "Game #$targetGameNumber is locked. Cannot suggest fixtures."
                    return@withLock
                }

                val scheduleByWeek = com.example.footballpredict.admin.api.PremierLeagueSchedule2026_27.allFixturesByMatchweek
                // Always suggest upcoming Premier League fixtures based on the current system date/time,
                // never on the custom Game Number entered by the Admin.
                val scheduleWeek = com.example.footballpredict.admin.api.PremierLeagueSchedule2026_27
                    .getRecommendedNextMatchweek(System.currentTimeMillis())
                val scheduled = scheduleByWeek[scheduleWeek] ?: emptyList()
                if (scheduled.isEmpty()) {
                    _statusMessage.value = "No upcoming Premier League fixtures found for system date (MW$scheduleWeek)."
                    return@withLock
                }

                val existingPredsCount = dao.getPredictionsForMatchweek(targetGameNumber).first().size
                if (clearExistingPredictions && existingPredsCount > 0) {
                    runCatching {
                        PredictionBackupManager.createBackup(
                            getApplication(),
                            dao,
                            targetGameNumber,
                            isAutoBackup = true,
                            reasonTag = "pre_suggest"
                        )
                    }
                    dao.deletePredictionsForMatchweek(targetGameNumber)
                    dao.deleteMatchResultsForMatchweek(targetGameNumber)
                    AdminSettings.setStandingsCalculated(false, targetGameNumber)
                    AdminSettings.setStandingsPdfSaved(false, targetGameNumber)
                }

                val gen = System.nanoTime()
                localWriteGeneration = gen

                val entities = scheduled.mapIndexed { idx, m ->
                    AdminFixtureEntity(
                        id = targetGameNumber * 100 + idx + 1,
                        matchweek = targetGameNumber,
                        homeTeamId = AdminFixtureEntity.deterministicTeamId("Premier League", m.homeTeam),
                        homeTeamName = m.homeTeam,
                        homeTeamShort = m.homeTeam.take(3).uppercase(),
                        awayTeamId = AdminFixtureEntity.deterministicTeamId("Premier League", m.awayTeam),
                        awayTeamName = m.awayTeam,
                        awayTeamShort = m.awayTeam.take(3).uppercase(),
                        kickoffTimestamp = m.kickoffTimestamp,
                        date = m.date,
                        time = m.timeGmtPlus3,
                        league = "Premier League",
                        sortOrder = idx
                    )
                }

                AdminSettings.setFixturesPosted(false, targetGameNumber)
                AdminSettings.bumpBatchId(targetGameNumber)
                _publishedFixtures.value = entities.map { it.toFixtureMap() }
                dao.replaceFixturesForMatchweek(targetGameNumber, entities)
                if (localWriteGeneration == gen) {
                    localWriteGeneration = 0L
                }
                _statusMessage.value = if (clearExistingPredictions && existingPredsCount > 0) {
                    "Backed up & cleared $existingPredsCount prediction(s), and loaded ${entities.size} upcoming PL MW$scheduleWeek fixtures for Game #$targetGameNumber."
                } else {
                    "Suggested & loaded ${entities.size} upcoming PL MW$scheduleWeek GMT+3 fixtures for Game #$targetGameNumber."
                }
            }
        }
    }

    suspend fun generatePredictionsMatrixPdf(context: android.content.Context): android.net.Uri? {
        val mw = selectedMatchweek.value
        val fixtures = _publishedFixtures.value
        val preds = dao.getPredictionsForMatchweek(mw).first()
        if (preds.isEmpty()) {
            _statusMessage.value = "No predictions to export for Game #$mw."
            return null
        }
        val results = dao.getMatchResultsForMatchweek(mw).first()
        val locked = isMatchweekLocked.value
        val uri = kotlinx.coroutines.withContext(Dispatchers.IO) {
            com.example.footballpredict.admin.util.PdfGenerator.generatePredictionsMatrixPdf(
                context = context,
                matchweek = mw,
                fixtures = fixtures,
                predictions = preds,
                results = results,
                isLocked = locked
            )
        }
        if (uri != null) {
            _statusMessage.value = "Exported Game #$mw predictions table PDF (${preds.size} users)."
        } else {
            _statusMessage.value = "Failed to generate Predictions PDF for Game #$mw."
        }
        return uri
    }

    fun setFixturesPosted(posted: Boolean) {
        val mw = selectedMatchweek.value
        if (isMatchweekLocked.value && !posted) {
            _statusMessage.value = "Game #$mw is permanently locked after All Picks. Finish results and clear game to edit."
            return
        }
        AdminSettings.setFixturesPosted(posted, mw)
        if (posted) {
            AdminSettings.bumpBatchId(mw)
            viewModelScope.launch {
                PredictionBackupManager.createBackup(getApplication(), dao, mw, isAutoBackup = true, reasonTag = "posted")
            }
            _statusMessage.value = "Matches posted for Game #$mw! Ready to share with users."
        } else {
            _statusMessage.value = "Edit mode active for Game #$mw. Drag handles to reorder or edit fixtures."
        }
    }

    fun updatePublishedFixtures(fixtures: List<Map<String, Any>>) {
        val mw = selectedMatchweek.value
        if (isMatchweekLocked.value) return
        val normalized = fixtures.mapIndexed { idx, f -> f + ("sortOrder" to idx) }
        val gen = System.nanoTime()
        localWriteGeneration = gen
        _publishedFixtures.value = normalized
        AdminSettings.bumpBatchId(mw)
        viewModelScope.launch {
            fixtureMutex.withLock {
                if (localWriteGeneration != gen) return@withLock
                val entities = normalized.mapIndexed { idx, f ->
                    AdminFixtureEntity.fromFixtureMap(mw, idx, f)
                }
                dao.replaceFixturesForMatchweek(mw, entities)
            }
            kotlinx.coroutines.delay(150)
            if (localWriteGeneration == gen) {
                localWriteGeneration = 0L
            }
        }
    }

    fun rearrangeFixturesDeletingPredictions(reorderedFixtures: List<Map<String, Any>>?) {
        val mw = selectedMatchweek.value
        if (isMatchweekLocked.value) {
            _statusMessage.value = "Game #$mw is permanently locked after All Picks. Finish results and clear game to edit."
            return
        }
        viewModelScope.launch {
            fixtureMutex.withLock {
                val deletedPredsCount = dao.getPredictionsForMatchweek(mw).first().size
                dao.deletePredictionsForMatchweek(mw)
                AdminSettings.setFixturesPosted(false, mw)
                AdminSettings.setStandingsCalculated(false, mw)
                AdminSettings.setStandingsPdfSaved(false, mw)
                AdminSettings.bumpBatchId(mw)

                if (reorderedFixtures != null) {
                    val normalized = reorderedFixtures.mapIndexed { idx, f -> f + ("sortOrder" to idx) }
                    val gen = System.nanoTime()
                    localWriteGeneration = gen
                    _publishedFixtures.value = normalized
                    val entities = normalized.mapIndexed { idx, f ->
                        AdminFixtureEntity.fromFixtureMap(mw, idx, f)
                    }
                    dao.replaceFixturesForMatchweek(mw, entities)
                    kotlinx.coroutines.delay(150)
                    if (localWriteGeneration == gen) {
                        localWriteGeneration = 0L
                    }
                }
                _statusMessage.value = if (deletedPredsCount > 0) {
                    "Fixtures unlocked/rearranged and $deletedPredsCount received prediction(s) deleted for Game #$mw."
                } else {
                    "Edit mode enabled for Game #$mw."
                }
            }
        }
    }

    fun addMatchFixture(
        league: String,
        homeTeamName: String,
        awayTeamName: String,
        date: String,
        time: String,
        targetMatchweek: Int = selectedMatchweek.value
    ) {
        viewModelScope.launch {
            fixtureMutex.withLock {
                val mw = targetMatchweek.coerceIn(1, 9999)
                if (AdminSettings.isMatchweekLockedFor(mw)) {
                    _statusMessage.value = "Game #$mw is permanently locked after All Picks. Finish matches and clear game to post new ones."
                    return@withLock
                }
                val switchedMw = mw != selectedMatchweek.value
                if (switchedMw) {
                    AdminSettings.setMatchweek(mw)
                }

                val existing = dao.getFixturesForMatchweekOnce(mw)
                val maxIdFromDb = existing.maxOfOrNull { it.id } ?: (mw * 100)
                val maxIdFromMem = if (switchedMw) (mw * 100) else (_publishedFixtures.value.mapNotNull { it["id"] as? Int }.maxOrNull() ?: (mw * 100))
                val nextId = (maxOf(maxIdFromDb, maxIdFromMem) + 1).coerceAtLeast(mw * 100 + 1)
                val nextSortOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
                val parsedKickoff = com.example.footballpredict.admin.api.PremierLeagueSchedule2026_27.parseGmtPlus3KickoffMillis(date, time)
                val entity = AdminFixtureEntity(
                    id = nextId,
                    matchweek = mw,
                    homeTeamId = AdminFixtureEntity.deterministicTeamId(league, homeTeamName),
                    homeTeamName = homeTeamName,
                    homeTeamShort = homeTeamName.take(3).uppercase(),
                    awayTeamId = AdminFixtureEntity.deterministicTeamId(league, awayTeamName),
                    awayTeamName = awayTeamName,
                    awayTeamShort = awayTeamName.take(3).uppercase(),
                    kickoffTimestamp = parsedKickoff,
                    date = date,
                    time = time,
                    league = league,
                    sortOrder = nextSortOrder
                )
                AdminSettings.setFixturesPosted(false, mw)
                AdminSettings.bumpBatchId(mw)
                dao.insertFixture(entity)
                _publishedFixtures.value = if (switchedMw) {
                    dao.getFixturesForMatchweekOnce(mw).map { it.toFixtureMap() }
                } else {
                    _publishedFixtures.value + entity.toFixtureMap()
                }
            }
        }
    }

    fun updateMatchFixture(
        fixtureId: Int,
        homeTeamName: String? = null,
        awayTeamName: String? = null,
        date: String? = null,
        time: String? = null
    ) {
        viewModelScope.launch {
            fixtureMutex.withLock {
                if (isMatchweekLocked.value) return@withLock
                val mw = selectedMatchweek.value
                val current = dao.getFixturesForMatchweekOnce(mw)
                val target = current.firstOrNull { it.id == fixtureId } ?: return@withLock
                val finalHome = homeTeamName ?: target.homeTeamName
                val finalAway = awayTeamName ?: target.awayTeamName
                val finalDate = date ?: target.date
                val finalTime = time ?: target.time
                val updatedKickoff = if (date != null || time != null) {
                    com.example.footballpredict.admin.api.PremierLeagueSchedule2026_27.parseGmtPlus3KickoffMillis(finalDate, finalTime)
                } else {
                    target.kickoffTimestamp
                }
                val updated = target.copy(
                    homeTeamId = AdminFixtureEntity.deterministicTeamId(target.league, finalHome),
                    homeTeamName = finalHome,
                    homeTeamShort = finalHome.take(3).uppercase(),
                    awayTeamId = AdminFixtureEntity.deterministicTeamId(target.league, finalAway),
                    awayTeamName = finalAway,
                    awayTeamShort = finalAway.take(3).uppercase(),
                    kickoffTimestamp = updatedKickoff,
                    date = finalDate,
                    time = finalTime
                )
                AdminSettings.bumpBatchId(mw)
                dao.insertFixture(updated)
                _publishedFixtures.value = _publishedFixtures.value.map { m ->
                    if ((m["id"] as? Int) == fixtureId) updated.toFixtureMap() else m
                }
            }
        }
    }

    fun deleteMatchFixture(fixtureId: Int) {
        viewModelScope.launch {
            fixtureMutex.withLock {
                if (isMatchweekLocked.value) {
                    _statusMessage.value = "Game #${selectedMatchweek.value} is locked after All Picks. Cannot delete matches."
                    return@withLock
                }
                val mw = selectedMatchweek.value
                AdminSettings.bumpBatchId(mw)
                _publishedFixtures.value = _publishedFixtures.value.filterNot { (it["id"] as? Int) == fixtureId }
                dao.deleteFixtureById(fixtureId)
            }
        }
    }

    fun areAllCurrentMatchesFinished(): Boolean {
        val fixtures = _publishedFixtures.value
        if (fixtures.isEmpty()) return true
        val resultsById = currentMatchResults.value.associateBy { it.fixtureId }
        return fixtures.indices.all { idx ->
            val fId = (fixtures[idx]["id"] as? Int) ?: (selectedMatchweek.value * 100 + idx + 1)
            val res = resultsById[fId]
            res != null && !res.isPending
        }
    }

    fun clearMatchweekAndStartNew(
        forceClear: Boolean = false,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            fixtureMutex.withLock {
                val mw = selectedMatchweek.value
                val fixtures = dao.getFixturesForMatchweek(mw).first()
                val preds = dao.getPredictionsForMatchweek(mw).first()
                val results = dao.getMatchResultsForMatchweek(mw).first().associateBy { it.fixtureId }

                if (!forceClear && fixtures.isNotEmpty() && (preds.isNotEmpty() || isMatchweekLocked.value)) {
                    val unresolved = fixtures.count {
                        val r = results[it.id]
                        r == null || r.isPending
                    }
                    if (unresolved > 0) {
                        val msg = "Finish all matches in Results first ($unresolved of ${fixtures.size} still pending) before clearing Game #$mw."
                        _statusMessage.value = msg
                        onResult(false, msg)
                        return@withLock
                    }
                }

                // Archive & snapshot predictions before clearing active matches; Admin selects next Game Number in Add Match.
                PredictionBackupManager.createBackup(getApplication(), dao, mw, isAutoBackup = true, reasonTag = "pre_clear")
                DatabaseArchiver.archiveGameweekData(getApplication(), mw, dao)
                dao.deleteFixturesForMatchweek(mw)
                dao.deleteMatchResultsForMatchweek(mw)
                dao.deletePredictionsForMatchweek(mw)
                _publishedFixtures.value = emptyList()

                AdminSettings.clearCurrentMatchweekState(mw)

                val msg = "Game #$mw matches cleared & archived! Tap 'Add Match' to enter a Game Number and add new fixtures."
                _statusMessage.value = msg
                onResult(true, msg)
            }
        }
    }

    fun selectMatchweek(mw: Int) {
        AdminSettings.setMatchweek(mw)
    }

    fun lockMatchweekPermanently() {
        if (isMatchweekLocked.value) return
        val mw = selectedMatchweek.value
        val now = System.currentTimeMillis()
        AdminSettings.lockPermanently(now)
        viewModelScope.launch {
            PredictionBackupManager.createBackup(getApplication(), dao, mw, isAutoBackup = true, reasonTag = "locked")
        }
        _statusMessage.value = "Game #$mw is now permanently locked!"
    }

    fun setFallbackPasscodeAndLock(passcode: String): String? {
        val clean = passcode.trim()
        if (clean.length < 4) {
            return "Password must be at least 4 characters."
        }
        AdminSettings.setFallbackPasscode(clean)
        lockMatchweekPermanently()
        return null
    }

    fun verifyFallbackPasscodeAndLock(passcode: String): Boolean {
        val ok = AdminSettings.verifyFallbackPasscode(passcode)
        if (ok) {
            lockMatchweekPermanently()
        }
        return ok
    }

    fun placeAdminPrediction(
        rawUsername: String,
        scoresMap: Map<Int, Pair<Int, Int>>,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            predictionsMutex.withLock {
                val mw = selectedMatchweek.value
                if (isMatchweekLocked.value) {
                    val msg = "Game #$mw is locked. Admin cannot add or change predictions until matches finish and a new game is posted."
                    _statusMessage.value = msg
                    onComplete(false, msg)
                    return@withLock
                }

                val username = UsernameUtils.sanitize(rawUsername)
                if (username.isEmpty()) {
                    val msg = "Please enter a unique username before submitting Admin prediction."
                    _statusMessage.value = msg
                    onComplete(false, msg)
                    return@withLock
                }

                val fixtures = _publishedFixtures.value
                if (fixtures.isEmpty()) {
                    val msg = "Post matches in the Fixtures tab first before placing predictions."
                    _statusMessage.value = msg
                    onComplete(false, msg)
                    return@withLock
                }

                val existing = dao.getPredictionsForMatchweek(mw).first()
                val duplicate = existing.any {
                    it.username.equals(username, ignoreCase = true) ||
                        it.baseUsername.equals(username, ignoreCase = true)
                }
                if (duplicate) {
                    val msg = "Duplicate prediction blocked! '@$username' already exists for Game #$mw and was NOT added."
                    _statusMessage.value = msg
                    _duplicateWarningMessage.value = msg
                    onComplete(false, msg)
                    return@withLock
                }

                val predictionsArray = JSONArray()
                fixtures.forEachIndexed { idx, f ->
                    val fId = (f["id"] as? Int) ?: (mw * 100 + idx + 1)
                    val home = (f["homeTeamName"] as? String) ?: "Home"
                    val away = (f["awayTeamName"] as? String) ?: "Away"
                    val score = scoresMap[fId] ?: (0 to 0)
                    predictionsArray.put(JSONObject().apply {
                        put("fixtureId", fId)
                        put("home", home)
                        put("away", away)
                        put("homeScore", score.first)
                        put("awayScore", score.second)
                    })
                }

                val adminEntity = AdminPredictionEntity(
                    deviceId = "ADMIN_${getAdminDeviceShortId()}",
                    username = username,
                    matchweek = mw,
                    predictionsJson = predictionsArray.toString(),
                    submittedAtTimestamp = System.currentTimeMillis(),
                    baseUsername = username,
                    isDuplicateUsername = false
                )
                dao.insertPrediction(adminEntity)
                exportDataToRootDirectory()
                PredictionBackupManager.createBackup(getApplication(), dao, mw, isAutoBackup = true, reasonTag = "self_pick")

                val msg = "Admin prediction placed for '@$username' (Game #$mw)!"
                _statusMessage.value = msg
                onComplete(true, msg)
            }
        }
    }

    fun deletePrediction(prediction: AdminPredictionEntity) {
        viewModelScope.launch {
            predictionsMutex.withLock {
                val mw = prediction.matchweek
                if (AdminSettings.isMatchweekLockedFor(mw)) {
                    _statusMessage.value = "Game #$mw is locked. Predictions cannot be deleted after locking."
                    return@withLock
                }
                dao.deletePredictionById(prediction.id)
                val remainingSameBase = dao.getPredictionsForMatchweek(mw).first()
                    .filter { it.baseUsername.equals(prediction.baseUsername, ignoreCase = true) }
                if (remainingSameBase.size <= 1 && prediction.baseUsername.isNotBlank()) {
                    dao.clearDuplicateBaseUsername(mw, prediction.baseUsername)
                }
                exportDataToRootDirectory()
                val appCtx = getApplication<Application>()
                viewModelScope.launch(Dispatchers.IO) {
                    PredictionBackupManager.createBackup(
                        appCtx,
                        dao,
                        mw,
                        isAutoBackup = true,
                        reasonTag = "deleted_pick"
                    )
                }
                _statusMessage.value = "Deleted prediction for '@${prediction.username}' (Game #$mw)."
            }
        }
    }

    fun togglePredictionPaid(prediction: AdminPredictionEntity) {
        viewModelScope.launch {
            predictionsMutex.withLock {
                val newPaid = !prediction.isPaid
                val paidAt = if (newPaid) System.currentTimeMillis() else 0L
                dao.updatePredictionPaymentStatus(prediction.id, newPaid, paidAt)
                val appCtx = getApplication<Application>()
                val mw = prediction.matchweek
                viewModelScope.launch(Dispatchers.IO) {
                    PredictionBackupManager.createBackup(
                        appCtx,
                        dao,
                        mw,
                        isAutoBackup = true,
                        reasonTag = "payment_update"
                    )
                }
                _statusMessage.value = if (newPaid) {
                    "Marked @${prediction.username} as PAID."
                } else {
                    "Marked @${prediction.username} as UNPAID."
                }
            }
        }
    }

    fun parseAndSaveSmsPrediction(
        rawText: String,
        onComplete: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            predictionsMutex.withLock {
                try {
                    if (isMatchweekLocked.value) {
                        val msg = "Game #${selectedMatchweek.value} is locked. New SMS predictions are blocked."
                        _statusMessage.value = msg
                        onComplete(false, msg)
                        return@withLock
                    }

                    val trimmed = rawText.trim()
                    if (trimmed.isBlank()) {
                        onComplete(false, "Text input is empty.")
                        return@withLock
                    }

                    // Also accept pasted JSON / Base64 .fnc text from User app's "Copy Data" button
                    if (trimmed.startsWith("{") || (!trimmed.contains(" ") && trimmed.length >= 24)) {
                        val decodedJson = runCatching { FncFileCodec.decodeFncString(trimmed) }.getOrNull()
                        if (decodedJson != null) {
                            val importStatus = processIncomingPredictionPayloadLocked(trimmed, isLocked = false)
                            val ok = !importStatus.startsWith("Invalid", ignoreCase = true) &&
                                !importStatus.startsWith("Error", ignoreCase = true) &&
                                !importStatus.startsWith("Game #", ignoreCase = true) &&
                                !importStatus.startsWith("Matchweek", ignoreCase = true) &&
                                !importStatus.startsWith("Prediction is for", ignoreCase = true) &&
                                !importStatus.startsWith("Unrecognized", ignoreCase = true) &&
                                !importStatus.startsWith("Duplicate submission ignored", ignoreCase = true)
                            onComplete(ok, importStatus)
                            return@withLock
                        }
                    }

                    val tokens = trimmed.split("\\s+".toRegex()).filter { it.isNotBlank() }
                    if (tokens.size < 4) {
                        onComplete(false, "Invalid text format. Format must be: UNB GN<game_number> <Username> <H-A> <H-A> ...")
                        return@withLock
                    }

                    val tag = tokens[0]
                    if (!tag.startsWith("UNB", ignoreCase = true)) {
                        onComplete(false, "Invalid SMS prefix. Text must start with 'UNB' (e.g. UNB GN26 CoachSam ...)")
                        return@withLock
                    }

                    val (mwToken, usernameStartIdx) = if (
                        (tokens[1].equals("GN", ignoreCase = true) ||
                            tokens[1].equals("GW", ignoreCase = true) ||
                            tokens[1].equals("MW", ignoreCase = true)) &&
                        tokens.size >= 5
                    ) {
                        tokens[2] to 3
                    } else {
                        tokens[1] to 2
                    }

                    val mw = mwToken.replace("[^0-9]".toRegex(), "").toIntOrNull()
                    if (mw == null || mw <= 0) {
                        onComplete(false, "Invalid Game Number in SMS.")
                        return@withLock
                    }

                    val activeMw = selectedMatchweek.value
                    if (mw != activeMw) {
                        onComplete(false, "SMS is for Game #$mw, but active Game Number is Game #$activeMw. Switch game number or resend for Game #$activeMw.")
                        return@withLock
                    }

                    val fixturesList = publishedFixtures.value
                    val mwFixtures = (if (fixturesList.isNotEmpty() && (fixturesList.first()["matchweek"] as? Int) == mw) {
                        fixturesList
                    } else {
                        dao.getFixturesForMatchweekOnce(mw).map { f ->
                            mapOf(
                                "id" to f.id,
                                "matchweek" to f.matchweek,
                                "homeTeamName" to f.homeTeamName,
                                "awayTeamName" to f.awayTeamName,
                                "league" to f.league,
                                "sortOrder" to f.sortOrder
                            )
                        }
                    }).sortedWith(
                        compareBy<Map<String, Any>>(
                            { (it["sortOrder"] as? Int) ?: Int.MAX_VALUE },
                            { (it["id"] as? Int) ?: Int.MAX_VALUE }
                        )
                    )

                    if (mwFixtures.isEmpty()) {
                        onComplete(false, "No published fixtures found for Game #$mw in database.")
                        return@withLock
                    }

                    // Expand comma-separated score chunks (e.g. "2-1,0-0") after the prefix & matchweek
                    val bodyTokens = tokens.drop(usernameStartIdx)
                        .flatMap { tok ->
                            if (tok.contains(",")) tok.split(",").filter { it.isNotBlank() } else listOf(tok)
                        }

                    val scoreTokenRegex = Regex("^\\d+-\\d+$")
                    var firstScoreIdx = bodyTokens.size
                    while (firstScoreIdx > 0 && scoreTokenRegex.matches(bodyTokens[firstScoreIdx - 1])) {
                        firstScoreIdx--
                    }

                    if (firstScoreIdx == 0) {
                        onComplete(false, "Missing username in SMS text. Format: UNB GN$mw <Username> <H-A> ...")
                        return@withLock
                    }

                    val username = UsernameUtils.sanitize(
                        bodyTokens.subList(0, firstScoreIdx)
                            .joinToString(" ")
                            .trim()
                            .removePrefix("@")
                            .trim()
                    )
                    if (username.isBlank()) {
                        onComplete(false, "Username cannot be empty in SMS text.")
                        return@withLock
                    }

                    val scoreTokens = bodyTokens.subList(firstScoreIdx, bodyTokens.size)
                    val scorePairs = mutableListOf<Pair<Int, Int>>()
                    for (scorePart in scoreTokens) {
                        val parts = scorePart.split("-")
                        val h = parts.getOrNull(0)?.toIntOrNull()
                        val a = parts.getOrNull(1)?.toIntOrNull()
                        if (parts.size == 2 && h != null && a != null && h >= 0 && a >= 0) {
                            scorePairs.add(h to a)
                        } else {
                            onComplete(false, "Malformed score token '$scorePart'. Expected H-A.")
                            return@withLock
                        }
                    }

                    if (scorePairs.size != mwFixtures.size) {
                        onComplete(
                            false,
                            "Expected ${mwFixtures.size} scores for Game #$mw, found ${scorePairs.size}."
                        )
                        return@withLock
                    }

                    val predictionsArray = JSONArray()
                    for (i in mwFixtures.indices) {
                        val match = mwFixtures[i]
                        val fId = (match["id"] as? Int) ?: (mw * 100 + i + 1)
                        val home = (match["homeTeamName"] as? String) ?: "Home"
                        val away = (match["awayTeamName"] as? String) ?: "Away"
                        val (h, a) = scorePairs[i]

                        predictionsArray.put(JSONObject().apply {
                            put("fixtureId", fId)
                            put("home", home)
                            put("away", away)
                            put("homeScore", h)
                            put("awayScore", a)
                        })
                    }

                    val status = insertValidatedEntries(
                        mw,
                        listOf(Triple(username, "SMS_${username.uppercase()}", predictionsArray.toString()))
                    )
                    _statusMessage.value = status
                    onComplete(!status.startsWith("Duplicate"), status)
                } catch (e: Exception) {
                    e.printStackTrace()
                    onComplete(false, "Failed to parse SMS prediction text: ${e.message}")
                }
            }
        }
    }

    fun upsertMatchResult(result: AdminMatchResultEntity) {
        viewModelScope.launch {
            dao.upsertMatchResult(result)
            AdminSettings.setStandingsCalculated(false, result.matchweek)
            AdminSettings.setStandingsPdfSaved(false, result.matchweek)
        }
    }

    fun setAllMatchResultsPending(pending: Boolean) {
        viewModelScope.launch {
            val mw = selectedMatchweek.value
            val fixtures = _publishedFixtures.value
            val existingById = currentMatchResults.value.associateBy { it.fixtureId }
            val updated = fixtures.mapIndexed { idx, f ->
                val fId = (f["id"] as? Int) ?: (mw * 100 + idx + 1)
                val existing = existingById[fId]
                AdminMatchResultEntity(
                    fixtureId = fId,
                    matchweek = mw,
                    homeScore = existing?.homeScore ?: 0,
                    awayScore = existing?.awayScore ?: 0,
                    isCanceled = if (pending) false else (existing?.isCanceled ?: false),
                    isPending = pending
                )
            }
            if (updated.isNotEmpty()) {
                dao.insertMatchResults(updated)
            }
            AdminSettings.setStandingsCalculated(false, mw)
            AdminSettings.setStandingsPdfSaved(false, mw)
            _statusMessage.value = if (pending) {
                "All matches set to PENDING for Game #$mw."
            } else {
                "All matches marked FULL-TIME for Game #$mw."
            }
        }
    }

    fun saveMatchResults(results: List<AdminMatchResultEntity>) {
        viewModelScope.launch {
            dao.insertMatchResults(results)
            val mw = selectedMatchweek.value
            AdminSettings.setStandingsCalculated(false, mw)
            AdminSettings.setStandingsPdfSaved(false, mw)
            exportDataToRootDirectory()
            PredictionBackupManager.createBackup(getApplication(), dao, mw, isAutoBackup = true, reasonTag = "results")
            val archiveFile = DatabaseArchiver.archiveGameweekData(getApplication(), mw, dao)
            _statusMessage.value = if (archiveFile != null) {
                "Saved official scores & auto-archived Game #$mw data!"
            } else {
                "Saved official scores for Game #$mw!"
            }
        }
    }

    fun saveResultsAndCalculateStandings(results: List<AdminMatchResultEntity>, onCalculated: () -> Unit) {
        viewModelScope.launch {
            dao.insertMatchResults(results)
            val matchweek = selectedMatchweek.value
            AdminSettings.setStandingsCalculated(true, matchweek)

            PredictionBackupManager.createBackup(getApplication(), dao, matchweek, isAutoBackup = true, reasonTag = "standings")
            DatabaseArchiver.archiveGameweekData(getApplication(), matchweek, dao)
            exportDataToRootDirectory()

            val canceledCount = results.count { !it.isPending && it.isCanceled }
            val pendingCount = results.count { it.isPending }
            _statusMessage.value = when {
                pendingCount > 0 ->
                    "Standings updated for Game #$matchweek ($pendingCount match(es) still pending)!"
                canceledCount > 0 ->
                    "Standings calculated for Game #$matchweek ($canceledCount canceled match(es) awarded 0 pts)!"
                else ->
                    "Standings calculated and archived for Game #$matchweek!"
            }
            onCalculated()
        }
    }

    fun dismissResultsDialog() {
        _resultsQrBitmap.value = null
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private data class ResolvedIdentity(
        val finalUsername: String,
        val baseUsername: String,
        val isDuplicate: Boolean,
        val skipExactDuplicate: Boolean = false
    )

    private fun shortDeviceTag(deviceId: String): String {
        return deviceId.filter { it.isLetterOrDigit() }.takeLast(4).uppercase().ifEmpty { "DEV" }
    }

    private fun resolveIncomingUsername(
        rawUsername: String,
        deviceId: String,
        normalizedPredsJson: String,
        existingPredictions: List<AdminPredictionEntity>
    ): ResolvedIdentity {
        val base = UsernameUtils.sanitize(rawUsername).ifEmpty { "Predictor" }
        val sameDeviceExact = existingPredictions.firstOrNull {
            it.deviceId == deviceId &&
                (it.username.equals(base, ignoreCase = true) || it.baseUsername.equals(base, ignoreCase = true))
        }
        if (sameDeviceExact != null) {
            if (sameDeviceExact.predictionsJson == normalizedPredsJson) {
                return ResolvedIdentity(
                    finalUsername = sameDeviceExact.username,
                    baseUsername = sameDeviceExact.baseUsername.ifBlank { base },
                    isDuplicate = sameDeviceExact.isDuplicateUsername,
                    skipExactDuplicate = true
                )
            }
            // Same device submitted conflicting picks with the same username -> identify deterministically
            var idx = 2
            var candidate = "$base#DUP$idx"
            while (existingPredictions.any { it.username.equals(candidate, ignoreCase = true) }) {
                idx++
                candidate = "$base#DUP$idx"
            }
            return ResolvedIdentity(
                finalUsername = candidate,
                baseUsername = base,
                isDuplicate = true,
                skipExactDuplicate = false
            )
        }

        val otherDeviceConflict = existingPredictions.any {
            it.username.equals(base, ignoreCase = true) || it.baseUsername.equals(base, ignoreCase = true)
        }
        if (!otherDeviceConflict) {
            return ResolvedIdentity(
                finalUsername = base,
                baseUsername = base,
                isDuplicate = false,
                skipExactDuplicate = false
            )
        }

        val devTag = shortDeviceTag(deviceId)
        var candidate = "$base#$devTag"
        var suffix = 2
        while (existingPredictions.any { it.username.equals(candidate, ignoreCase = true) }) {
            candidate = "$base#$devTag-$suffix"
            suffix++
        }
        return ResolvedIdentity(
            finalUsername = candidate,
            baseUsername = base,
            isDuplicate = true,
            skipExactDuplicate = false
        )
    }

    fun importPredictionsFromJsonUri(context: android.content.Context, uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                val rawText = withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@withContext null
                    if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                        java.util.zip.GZIPInputStream(bytes.inputStream())
                            .bufferedReader(Charsets.UTF_8)
                            .use { it.readText() }
                    } else {
                        String(bytes, Charsets.UTF_8)
                    }
                }
                if (rawText.isNullOrBlank()) {
                    _statusMessage.value = "Could not read selected file or file is empty."
                    return@launch
                }

                val decoded = runCatching { FncFileCodec.decodeFncString(rawText) }.getOrNull()
                if (decoded != null) {
                    val payloadType = decoded.optString("type", decoded.optString("t", ""))
                    val hasSignature = decoded.has(PayloadSigner.SIGNATURE_FIELD)
                    val isAdminLocalExport = payloadType == "FP_ADMIN_PREDICTION_BACKUP" ||
                        payloadType == "FP_STANDINGS_RESULTS_EXPORT" ||
                        payloadType == "FP_GAMEWEEK_ARCHIVE" ||
                        payloadType == "FP_MASTER_ACCESS_REPORT" ||
                        payloadType == "FP_GAMEWEEK_SYNC" ||
                        payloadType == "FP_GAMEWEEK_RESULTS" ||
                        payloadType == "FP_ALL_PICKS_EXPORT" ||
                        payloadType == "FP_PEER_STANDINGS_SHARE" ||
                        (!hasSignature && (decoded.has("predictions") || decoded.has("allPredictions") || decoded.has("p")))

                    if (isAdminLocalExport) {
                        if (hasSignature) {
                            val fromAdmin = decoded.optBoolean(
                                "fromAdmin",
                                payloadType != "FP_PEER_STANDINGS_SHARE" && payloadType != "FP_PEER_PICKS_SHARE"
                            )
                            val sigOk = if (fromAdmin) {
                                PayloadSigner.verifyAdminPayload(decoded)
                            } else {
                                PayloadSigner.verifyUserPayload(decoded)
                            }
                            if (!sigOk) {
                                _statusMessage.value = "Invalid or tampered file signature."
                                return@launch
                            }
                        }
                        if (isMatchweekLocked.value) {
                            _statusMessage.value = "Game #${selectedMatchweek.value} is locked. New incoming predictions are blocked."
                            return@launch
                        }
                        val predsArr = decoded.optJSONArray("predictions")
                            ?: decoded.optJSONArray("allPredictions")
                            ?: decoded.optJSONArray("p")
                        val firstObj = predsArr?.optJSONObject(0)
                        val isMultiUserList = predsArr != null && predsArr.length() > 0 && firstObj != null &&
                            (firstObj.has("username") || firstObj.has("u"))
                        val isLegacySingleUserFile = !hasSignature && predsArr != null && predsArr.length() > 0 &&
                            !isMultiUserList && (decoded.has("username") || decoded.has("u"))

                        if (isMultiUserList || isLegacySingleUserFile) {
                            val activeMw = selectedMatchweek.value
                            val fileTopMw = decoded.optInt("matchweek", decoded.optInt("mw", -1))
                            val matchingItems = mutableListOf<JSONObject>()
                            val foundWeeks = linkedSetOf<Int>()

                            if (isMultiUserList) {
                                for (i in 0 until predsArr.length()) {
                                    val obj = predsArr.optJSONObject(i) ?: continue
                                    val itemMw = obj.optInt(
                                        "matchweek",
                                        obj.optInt("mw", if (fileTopMw > 0) fileTopMw else activeMw)
                                    )
                                    if (itemMw > 0) foundWeeks.add(itemMw)
                                    if (itemMw == activeMw) {
                                        matchingItems.add(obj)
                                    }
                                }
                            } else {
                                val singleMw = if (fileTopMw > 0) fileTopMw else activeMw
                                foundWeeks.add(singleMw)
                                if (singleMw == activeMw) {
                                    matchingItems.add(decoded)
                                }
                            }

                            if (matchingItems.isEmpty()) {
                                val weeksLabel = foundWeeks.sorted().joinToString(", #")
                                _statusMessage.value = if (weeksLabel.isNotBlank()) {
                                    "This file contains predictions for Game #$weeksLabel. Switch to that Game Number first, then import again."
                                } else {
                                    "No predictions found for Game #$activeMw in the selected file."
                                }
                                return@launch
                            }

                            val liveFixtures = dao.getFixturesForMatchweekOnce(activeMw)
                            val liveById = liveFixtures.associateBy { it.id }
                            val liveByPair = liveFixtures.associateBy {
                                "${it.homeTeamName.trim().lowercase()}|${it.awayTeamName.trim().lowercase()}"
                            }

                            val candidates = matchingItems.mapIndexed { idx, obj ->
                                val uname = obj.optString("username", obj.optString("u", "Predictor"))
                                val devId = obj.optString("deviceId", obj.optString("d", "imported_dev_$idx"))
                                    .ifBlank { "imported_dev_$idx" }
                                val rawPicksArr = parsePredictionsArrayField(obj)
                                val remapped = JSONArray()
                                for (j in 0 until rawPicksArr.length()) {
                                    val m = rawPicksArr.optJSONObject(j) ?: continue
                                    val oldFid = m.optInt("fixtureId", m.optInt("id", -1))
                                    val rawHome = m.optString("home", m.optString("h", "")).trim()
                                    val rawAway = m.optString("away", m.optString("a", "")).trim()
                                    val liveMatch = liveByPair["${rawHome.lowercase()}|${rawAway.lowercase()}"]
                                        ?: liveById[oldFid]
                                        ?: liveFixtures.getOrNull(j)
                                    val resolvedHome = resolveTeamName(rawHome, liveMatch?.homeTeamName, "Home")
                                    val resolvedAway = resolveTeamName(rawAway, liveMatch?.awayTeamName, "Away")
                                    remapped.put(JSONObject().apply {
                                        put("fixtureId", liveMatch?.id ?: oldFid)
                                        put("home", resolvedHome)
                                        put("away", resolvedAway)
                                        put("homeScore", m.optInt("homeScore", m.optInt("hs", 0)))
                                        put("awayScore", m.optInt("awayScore", m.optInt("as", 0)))
                                    })
                                }
                                Triple(uname, devId, remapped.toString())
                            }

                            val msg = predictionsMutex.withLock {
                                insertValidatedEntries(activeMw, candidates)
                            }
                            _statusMessage.value = msg
                            return@launch
                        }
                    }
                }

                processIncomingPredictionPayload(rawText, isLocked = isMatchweekLocked.value)
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.value = "Error importing prediction file: ${e.localizedMessage}"
            }
        }
    }

    private fun restoreLicenseVaultFromRootDirectory() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val rootDir = getAppStorageDir()
                val vaultFile = File(rootDir, "admin_license_vault.fnc")
                if (vaultFile.exists()) {
                    val json = FncFileCodec.readFncFile(vaultFile)
                    if (json.has("topups")) {
                        val topupsArray = json.getJSONArray("topups")
                        for (i in 0 until topupsArray.length()) {
                            val tObj = topupsArray.getJSONObject(i)
                            dao.insertUsedTopup(
                                UsedTopupEntity(
                                    topupId = tObj.getString("topup_id"),
                                    addCount = tObj.getInt("add_count")
                                )
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun exportDataToRootDirectory() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val rootDir = getAppStorageDir()
                val users = dao.getAllUsers().first()
                val preds = dao.getAllPredictions().first()

                val usersObj = JSONObject().apply {
                    val usersArray = JSONArray()
                    users.forEach { u ->
                        usersArray.put(JSONObject().apply {
                            put("username", u.username)
                            put("deviceId", u.deviceId)
                            put("age", u.age)
                            put("password", u.password)
                            put("activationKey", u.activationKey)
                            put("registeredAtTimestamp", u.registeredAtTimestamp)
                        })
                    }
                    put("users", usersArray)
                }
                val usersFile = File(rootDir, "admin_users.fnc")
                FncFileCodec.writeFncFile(usersFile, usersObj)

                val predsObj = JSONObject().apply {
                    val predsArray = JSONArray()
                    preds.forEach { p ->
                        predsArray.put(JSONObject().apply {
                            put("username", p.username)
                            put("baseUsername", p.baseUsername)
                            put("isDuplicateUsername", p.isDuplicateUsername)
                            put("deviceId", p.deviceId)
                            put("matchweek", p.matchweek)
                            put("predictionsJson", p.predictionsJson)
                            put("submittedAtTimestamp", p.submittedAtTimestamp)
                        })
                    }
                    put("predictions", predsArray)
                }
                val predsFile = File(rootDir, "admin_predictions.fnc")
                FncFileCodec.writeFncFile(predsFile, predsObj)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    suspend fun generateAllPredictionsExportPayloadJson(): String? {
        return withContext(Dispatchers.IO) {
            try {
                val mw = selectedMatchweek.value
                val preds = dao.getPredictionsForMatchweek(mw).first()
                if (preds.isEmpty()) return@withContext null

                if (!isMatchweekLocked.value) {
                    AdminSettings.lockPermanently(System.currentTimeMillis())
                }
                AdminSettings.markAllPicksShared()
                PredictionBackupManager.createBackup(getApplication(), dao, mw, isAutoBackup = true, reasonTag = "all_picks_shared")

                val arr = JSONArray()
                preds.forEach { p ->
                    arr.put(JSONObject().apply {
                        put("username", p.username)
                        put("baseUsername", p.baseUsername)
                        put("isDuplicateUsername", p.isDuplicateUsername)
                        put("deviceId", p.deviceId)
                        put("matchweek", p.matchweek)
                        put("predictionsJson", p.predictionsJson)
                    })
                }
                val pools = PrizePools.fromStrings(
                    firstPrize.value,
                    secondPrize.value,
                    thirdPrize.value,
                    fourthPrize.value,
                    fifthPrize.value,
                    prizeMode.value
                )
                val mwFixtures = dao.getFixturesForMatchweekOnce(mw)
                val fixtureRefs = mwFixtures.map {
                    com.example.footballpredict.admin.util.MatchCompatibilityValidator.FixtureRef(
                        id = it.id,
                        homeTeam = it.homeTeamName,
                        awayTeam = it.awayTeamName
                    )
                }
                val fixturesSig = com.example.footballpredict.admin.util.MatchCompatibilityValidator.computeSignature(fixtureRefs)
                PayloadSigner.signAdminPayload(JSONObject().apply {
                    put("type", "FP_ALL_PICKS_EXPORT")
                    put("fromAdmin", true)
                    put("isLocked", true)
                    put("isAllPicksShare", true)
                    put("lockedAt", AdminSettings.lockedAtTimestamp.value ?: System.currentTimeMillis())
                    put("batchId", AdminSettings.currentBatchId.value)
                    put("matchweek", mw)
                    put("mw", mw)
                    if (fixturesSig.isNotEmpty()) {
                        put("fixturesSignature", fixturesSig)
                        put("fixturesCount", fixtureRefs.size)
                    }
                    if (pools.hasAnyPositivePrize()) {
                        put("prizeMode", PrizePools.MODE_PERCENT)
                        put("prizePercent", pools.toPercentageJsonObject())
                    }
                    put("allPredictions", arr)
                    put("predictions", arr)
                    put("exportedAt", System.currentTimeMillis())
                }).toString()
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    suspend fun generateAllPredictionsExportFile(context: android.content.Context): android.net.Uri? {
        return withContext(Dispatchers.IO) {
            try {
                val payloadStr = generateAllPredictionsExportPayloadJson() ?: return@withContext null
                val mw = selectedMatchweek.value
                val cacheFile = File(context.cacheDir, "FootballPredict_Game${mw}_All_Predictions.fnc")
                FncFileCodec.writeFncFile(cacheFile, JSONObject(payloadStr))
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheFile)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    suspend fun generateAllPredictionsAnimatedQrBitmaps(): List<Bitmap> {
        return withContext(Dispatchers.Default) {
            try {
                val mw = selectedMatchweek.value
                val preds = withContext(Dispatchers.IO) { dao.getPredictionsForMatchweek(mw).first() }
                if (preds.isEmpty()) {
                    _statusMessage.value = "No predictions found for Game #$mw to share."
                    return@withContext emptyList()
                }

                if (!isMatchweekLocked.value) {
                    AdminSettings.lockPermanently(System.currentTimeMillis())
                }
                AdminSettings.markAllPicksShared()

                val lockedAt = AdminSettings.lockedAtTimestamp.value ?: System.currentTimeMillis()
                val batchId = AdminSettings.currentBatchId.value.take(14)

                // Pack multiple compact picks & users per crisp low-density QR frame (~465 chars max signed)
                data class PackedAdminSlice(
                    val username: String,
                    val deviceId: String,
                    val scores: List<JSONObject>
                )
                val pools = PrizePools.fromStrings(
                    firstPrize.value,
                    secondPrize.value,
                    thirdPrize.value,
                    fourthPrize.value,
                    fifthPrize.value,
                    prizeMode.value
                )
                val hasPositivePrize = pools.hasAnyPositivePrize()
                val firstFrameBudget = if (hasPositivePrize) 235 else 265
                val otherFrameBudget = 265

                val packedFrames = mutableListOf<List<PackedAdminSlice>>()
                var currentFrame = mutableListOf<PackedAdminSlice>()
                var currentFrameLen = 2

                fun frameBudget(): Int = if (packedFrames.isEmpty()) firstFrameBudget else otherFrameBudget
                fun flushFrame() {
                    if (currentFrame.isNotEmpty()) {
                        packedFrames.add(currentFrame)
                        currentFrame = mutableListOf()
                        currentFrameLen = 2
                    }
                }

                preds.forEach { p ->
                    val arr = runCatching { JSONArray(p.predictionsJson) }.getOrNull() ?: JSONArray()
                    val compactObjs = (0 until arr.length()).mapNotNull { i ->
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
                    val userHeaderLen = 46 + p.username.length + p.deviceId.length
                    if (compactObjs.isEmpty()) {
                        if (currentFrame.isNotEmpty() && currentFrameLen + userHeaderLen + 1 > frameBudget()) {
                            flushFrame()
                        }
                        currentFrame.add(PackedAdminSlice(p.username, p.deviceId, emptyList()))
                        currentFrameLen += userHeaderLen + 1
                    } else {
                        var idx = 0
                        while (idx < compactObjs.size) {
                            val firstScoreLen = compactObjs[idx].toString().length
                            if (currentFrame.isNotEmpty() && currentFrameLen + userHeaderLen + firstScoreLen + 2 > frameBudget()) {
                                flushFrame()
                            }
                            val budget = frameBudget()
                            val sliceScores = mutableListOf<JSONObject>()
                            var addedLen = userHeaderLen + (if (currentFrame.isEmpty()) 0 else 1)
                            while (idx < compactObjs.size) {
                                val s = compactObjs[idx]
                                val sLen = s.toString().length + (if (sliceScores.isEmpty()) 0 else 1)
                                if (sliceScores.isNotEmpty() && currentFrameLen + addedLen + sLen > budget) {
                                    break
                                }
                                sliceScores.add(s)
                                addedLen += sLen
                                idx++
                            }
                            currentFrame.add(PackedAdminSlice(p.username, p.deviceId, sliceScores))
                            currentFrameLen += addedLen
                            if (idx < compactObjs.size) {
                                flushFrame()
                            }
                        }
                    }
                }
                flushFrame()

                val bitmaps = mutableListOf<Bitmap>()
                packedFrames.forEachIndexed { idx, frameEntries ->
                    val entryArr = JSONArray().apply {
                        frameEntries.forEach { slice ->
                            val scoresArr = JSONArray().apply { slice.scores.forEach { put(it) } }
                            put(JSONObject().apply {
                                put("username", slice.username)
                                put("deviceId", slice.deviceId)
                                put("predictions", scoresArr)
                            })
                        }
                    }
                    val framePayload = PayloadSigner.signAdminPayload(JSONObject().apply {
                        put("type", "FP_ALL_PICKS_EXPORT")
                        put("fromAdmin", true)
                        put("isLocked", true)
                        put("lockedAt", lockedAt)
                        put("batchId", batchId)
                        put("mw", mw)
                        put("f", idx + 1)
                        put("total", packedFrames.size)
                        if (idx == 0 && hasPositivePrize) {
                            put("ppPct", pools.toCompactPercentageArray())
                        }
                        put("allPredictions", entryArr)
                    }).toString()
                    val bmp = QrBitmapHelper.createQrBitmap(framePayload, 512)
                    if (bmp == null) {
                        _statusMessage.value = "QR frame ${idx + 1} failed to encode. Please share via .FNC File or Wi-Fi Direct."
                        return@withContext emptyList()
                    }
                    bitmaps.add(bmp)
                }
                bitmaps
            } catch (e: Exception) {
                e.printStackTrace()
                _statusMessage.value = "Failed to generate All Picks QR: ${e.localizedMessage}"
                emptyList()
            }
        }
    }

    suspend fun generateMasterAccessReportFile(context: android.content.Context): android.net.Uri? {
        return withContext(Dispatchers.IO) {
            try {
                val users = dao.getAllUsers().first()
                val predictions = dao.getAllPredictions().first()
                val results = dao.getAllMatchResults()

                val usersArray = JSONArray()
                users.forEach { u ->
                    usersArray.put(JSONObject().apply {
                        put("username", u.username)
                        put("deviceId", u.deviceId)
                        put("age", u.age)
                        put("registeredAt", u.registeredAtTimestamp)
                    })
                }

                val predictionsArray = JSONArray()
                predictions.forEach { p ->
                    predictionsArray.put(JSONObject().apply {
                        put("username", p.username)
                        put("baseUsername", p.baseUsername)
                        put("isDuplicateUsername", p.isDuplicateUsername)
                        put("deviceId", p.deviceId)
                        put("matchweek", p.matchweek)
                        put("predictionsJson", JSONArray(p.predictionsJson))
                        put("submittedAt", p.submittedAtTimestamp)
                    })
                }

                val resultsArray = JSONArray()
                results.forEach { r ->
                    resultsArray.put(JSONObject().apply {
                        put("fixtureId", r.fixtureId)
                        put("matchweek", r.matchweek)
                        put("homeScore", r.homeScore)
                        put("awayScore", r.awayScore)
                        put("isCanceled", r.isCanceled)
                    })
                }

                val masterReport = JSONObject().apply {
                    put("type", "FP_MASTER_ACCESS_REPORT")
                    put("generatedAt", System.currentTimeMillis())
                    put("totalUsers", users.size)
                    put("totalPredictions", predictions.size)
                    put("users", usersArray)
                    put("predictions", predictionsArray)
                    put("results", resultsArray)
                }

                val cacheFile = File(context.cacheDir, "FootballPredict_Master_Access_Report.fnc")
                FncFileCodec.writeFncFile(cacheFile, masterReport)

                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheFile)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    fun generateGameweekFixturesJsonPayload(fixturesList: List<Map<String, Any>>): JSONObject {
        val matchweek = selectedMatchweek.value
        val batchId = AdminSettings.currentBatchId.value
        val fixturesJsonArray = JSONArray()

        fixturesList.forEachIndexed { index, f ->
            val hName = (f["homeTeamName"] as? String) ?: "Arsenal"
            val aName = (f["awayTeamName"] as? String) ?: "Chelsea"
            val leagueName = (f["league"] as? String) ?: "Premier League"
            val hId = (f["homeTeamId"] as? Int) ?: AdminFixtureEntity.deterministicTeamId(leagueName, hName)
            val aId = (f["awayTeamId"] as? Int) ?: AdminFixtureEntity.deterministicTeamId(leagueName, aName)
            fixturesJsonArray.put(JSONObject().apply {
                put("id", f["id"] ?: (matchweek * 100 + index + 1))
                put("matchweek", matchweek)
                put("homeTeamId", hId)
                put("homeTeamName", hName)
                put("homeTeamShort", f["homeTeamShort"] ?: hName.take(3).uppercase())
                put("awayTeamId", aId)
                put("awayTeamName", aName)
                put("awayTeamShort", f["awayTeamShort"] ?: aName.take(3).uppercase())
                put("kickoffTimestamp", f["kickoffTimestamp"] ?: System.currentTimeMillis())
                put("date", f["date"] ?: "21 Nov 2026")
                put("time", f["time"] ?: "15:00")
                put("league", leagueName)
                put("sortOrder", f["sortOrder"] ?: index)
            })
        }

        val fixtureRefs = fixturesList.mapIndexed { index, f ->
            val hName = (f["homeTeamName"] as? String) ?: "Arsenal"
            val aName = (f["awayTeamName"] as? String) ?: "Chelsea"
            val fId = (f["id"] as? Int) ?: (matchweek * 100 + index + 1)
            com.example.footballpredict.admin.util.MatchCompatibilityValidator.FixtureRef(fId, hName, aName)
        }
        val fixturesSig = com.example.footballpredict.admin.util.MatchCompatibilityValidator.computeSignature(fixtureRefs)

        return PayloadSigner.signAdminPayload(JSONObject().apply {
            put("type", "FP_GAMEWEEK_FIXTURES_EXPORT")
            put("fromAdmin", true)
            put("matchweek", matchweek)
            put("batchId", batchId)
            if (fixturesSig.isNotEmpty()) {
                put("fixturesSignature", fixturesSig)
                put("fixturesCount", fixtureRefs.size)
            }
            put("exportedAt", System.currentTimeMillis())
            put("fixtures", fixturesJsonArray)
        })
    }

    suspend fun generateGameweekFixturesJsonFile(context: android.content.Context, fixturesList: List<Map<String, Any>>): android.net.Uri? {
        return withContext(Dispatchers.IO) {
            try {
                val matchweek = selectedMatchweek.value
                val payloadJson = generateGameweekFixturesJsonPayload(fixturesList)

                val exportFile = File(context.cacheDir, "FootballPredict_Game${matchweek}_Fixtures.fnc")
                FncFileCodec.writeFncFile(exportFile, payloadJson)

                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", exportFile)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            }
        }
    }

    suspend fun generateGameweekFixturesAnimatedQrBitmaps(fixturesList: List<Map<String, Any>>): List<Bitmap> {
        if (fixturesList.isEmpty()) return emptyList()
        return withContext(Dispatchers.Default) {
            try {
                val matchweek = selectedMatchweek.value
                val batchId = AdminSettings.currentBatchId.value
                val bitmaps = mutableListOf<Bitmap>()
                // Strictly 1 match per QR frame for low-density, crisp camera scanning
                fixturesList.forEachIndexed { idx, f ->
                    val hName = (f["homeTeamName"] as? String) ?: "Arsenal"
                    val aName = (f["awayTeamName"] as? String) ?: "Chelsea"
                    val leagueName = (f["league"] as? String) ?: "Premier League"
                    val fixturesJsonArray = JSONArray().apply {
                        put(JSONObject().apply {
                            put("id", f["id"] ?: (matchweek * 100 + idx + 1))
                            put("matchweek", matchweek)
                            put("homeTeamId", f["homeTeamId"] ?: AdminFixtureEntity.deterministicTeamId(leagueName, hName))
                            put("homeTeamName", hName)
                            put("homeTeamShort", f["homeTeamShort"] ?: hName.take(3).uppercase())
                            put("awayTeamId", f["awayTeamId"] ?: AdminFixtureEntity.deterministicTeamId(leagueName, aName))
                            put("awayTeamName", aName)
                            put("awayTeamShort", f["awayTeamShort"] ?: aName.take(3).uppercase())
                            put("kickoffTimestamp", f["kickoffTimestamp"] ?: System.currentTimeMillis())
                            put("date", f["date"] ?: "21 Nov 2026")
                            put("time", f["time"] ?: "15:00")
                            put("league", leagueName)
                            put("sortOrder", f["sortOrder"] ?: idx)
                        })
                    }

                    val framePayload = PayloadSigner.signAdminPayload(JSONObject().apply {
                        put("type", "FP_GAMEWEEK_FIXTURES_EXPORT")
                        put("fromAdmin", true)
                        put("matchweek", matchweek)
                        put("batchId", batchId)
                        put("f", idx + 1)
                        put("total", fixturesList.size)
                        put("fixtures", fixturesJsonArray)
                    }).toString()

                    val bmp = QrBitmapHelper.createQrBitmap(framePayload, 512) ?: return@withContext emptyList()
                    bitmaps.add(bmp)
                }
                bitmaps
            } catch (e: Exception) {
                e.printStackTrace()
                emptyList()
            }
        }
    }

    fun processScannedQrCode(qrContent: String, isLocked: Boolean = isMatchweekLocked.value) {
        viewModelScope.launch {
            processIncomingPredictionPayload(qrContent, isLocked)
        }
    }

    private suspend fun insertValidatedEntries(
        matchweek: Int,
        candidates: List<Triple<String, String, String>> // username, deviceId, normalizedPredsJson
    ): String {
        val currentList = dao.getPredictionsForMatchweek(matchweek).first().toMutableList()
        var insertedCount = 0
        val rejectedDuplicateNames = mutableListOf<String>()
        var lastUsername = ""

        candidates.forEach { (rawUsername, deviceId, pJson) ->
            val base = UsernameUtils.sanitize(rawUsername).ifEmpty { "Predictor" }
            val isDuplicate = currentList.any { existing ->
                existing.username.equals(base, ignoreCase = true) ||
                    existing.baseUsername.equals(base, ignoreCase = true) ||
                    existing.username.substringBefore("#").equals(base, ignoreCase = true)
            }
            if (isDuplicate) {
                if (rejectedDuplicateNames.none { it.equals(base, ignoreCase = true) }) {
                    rejectedDuplicateNames.add(base)
                }
                return@forEach
            }
            val entity = AdminPredictionEntity(
                deviceId = deviceId,
                username = base,
                matchweek = matchweek,
                predictionsJson = pJson,
                submittedAtTimestamp = System.currentTimeMillis(),
                baseUsername = base,
                isDuplicateUsername = false
            )
            dao.insertPrediction(entity)
            currentList.add(entity)
            insertedCount++
            lastUsername = base
        }

        if (insertedCount > 0) {
            exportDataToRootDirectory()
            val appCtx = getApplication<Application>()
            viewModelScope.launch(Dispatchers.IO) {
                PredictionBackupManager.createBackup(appCtx, dao, matchweek, isAutoBackup = true, reasonTag = "received")
            }
        }

        if (rejectedDuplicateNames.isNotEmpty()) {
            val dupListText = rejectedDuplicateNames.joinToString(", ") { "'@$it'" }
            val extraSaved = if (insertedCount > 0) " ($insertedCount other new prediction(s) saved.)" else ""
            val warningMsg = if (rejectedDuplicateNames.size == 1) {
                "Duplicate prediction blocked! $dupListText already exists for Game #$matchweek and was NOT added.$extraSaved"
            } else {
                "Duplicate predictions blocked! $dupListText already exist for Game #$matchweek and were NOT added.$extraSaved"
            }
            _duplicateWarningMessage.value = warningMsg
            return warningMsg
        }

        return when {
            insertedCount == 1 ->
                "Successfully received participant prediction for '@$lastUsername'!"
            insertedCount > 1 ->
                "Successfully received $insertedCount participant predictions!"
            else -> "No new predictions to import."
        }
    }

    private suspend fun processIncomingPredictionPayload(rawContent: String, isLocked: Boolean) = predictionsMutex.withLock {
        processIncomingPredictionPayloadLocked(rawContent, isLocked)
    }

    private suspend fun processIncomingPredictionPayloadLocked(rawContent: String, isLocked: Boolean): String {
        if (isLocked || isMatchweekLocked.value) {
            val msg = "Game #${selectedMatchweek.value} is locked. New incoming predictions are blocked."
            _statusMessage.value = msg
            return msg
        }
        return try {
            val json = FncFileCodec.decodeFncString(rawContent)
            val payloadType = json.optString("type", json.optString("t", ""))
            val activeMw = selectedMatchweek.value
            val matchweek = json.optInt("matchweek", json.optInt("mw", activeMw))
            if (matchweek != activeMw) {
                val msg = "Prediction is for Game #$matchweek, but Admin active Game Number is Game #$activeMw."
                _statusMessage.value = msg
                return msg
            }

            val isOfficialAdminExport = json.optBoolean("fromAdmin", false)
            val signatureValid = if (isOfficialAdminExport) {
                PayloadSigner.verifyAdminPayload(json)
            } else {
                PayloadSigner.verifyUserPayload(json)
            }
            if (!signatureValid) {
                val msg = "Invalid or tampered prediction payload signature. Import rejected."
                _statusMessage.value = msg
                return msg
            }

            val frameIdx = json.optInt("f", 1)
            val totalFrames = json.optInt("total", 1)
            val batchKey = "${matchweek}_${json.optString("batchId", "default")}"
            val orderedFixtures = dao.getFixturesForMatchweekOnce(matchweek)
            val fixtureLookup = orderedFixtures.associateBy { it.id }
            val localFixtureRefs = orderedFixtures.map {
                com.example.footballpredict.admin.util.MatchCompatibilityValidator.FixtureRef(
                    id = it.id,
                    homeTeam = it.homeTeamName,
                    awayTeam = it.awayTeamName
                )
            }
            val mismatchError = com.example.footballpredict.admin.util.MatchCompatibilityValidator
                .validatePayloadAgainstLocalFixtures(
                    matchweek = matchweek,
                    localFixtures = localFixtureRefs,
                    json = json,
                    isFreshFixturesImport = false
                )
            if (mismatchError != null) {
                _statusMessage.value = mismatchError
                _scanProgressText.value = mismatchError
                _scanComplete.value = false
                return mismatchError
            }

            when {
                json.has("allPredictions") -> {
                    val arr = json.getJSONArray("allPredictions")
                    val list = mutableListOf<AdminPredictionEntity>()
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val uname = obj.optString("username", obj.optString("u", "Predictor"))
                        val devId = obj.optString("deviceId", obj.optString("d", "DEV"))
                        val pJson = parsePredictionsArrayField(obj).toString()
                        list.add(
                            AdminPredictionEntity(
                                deviceId = devId,
                                username = uname,
                                matchweek = matchweek,
                                predictionsJson = pJson,
                                baseUsername = uname
                            )
                        )
                    }
                    val frameMap = accumulatedAdminPicksFrames.getOrPut(batchKey) { mutableMapOf() }
                    frameMap[frameIdx] = list

                    if (frameMap.size >= totalFrames || totalFrames <= 1) {
                        val allCombined = frameMap.toSortedMap().values.flatten()
                        accumulatedAdminPicksFrames.remove(batchKey)
                        val grouped = linkedMapOf<Pair<String, String>, MutableList<JSONObject>>()
                        val displayNames = mutableMapOf<Pair<String, String>, String>()
                        allCombined.forEach { entity ->
                            val k = entity.deviceId to entity.username.lowercase()
                            displayNames.putIfAbsent(k, entity.username)
                            val listForUser = grouped.getOrPut(k) { mutableListOf() }
                            val arrParsed = runCatching { JSONArray(entity.predictionsJson) }.getOrNull() ?: JSONArray()
                            for (idx in 0 until arrParsed.length()) {
                                val rawItem = arrParsed.optJSONObject(idx) ?: continue
                                val fid = rawItem.optInt("fixtureId", rawItem.optInt("id", -1))
                                if (fid == -1 || listForUser.none { it.optInt("fixtureId", it.optInt("id", -1)) == fid }) {
                                    val fix = fixtureLookup[fid] ?: orderedFixtures.getOrNull(listForUser.size)
                                    val rawHome = rawItem.optString("home", rawItem.optString("h", ""))
                                    val rawAway = rawItem.optString("away", rawItem.optString("a", ""))
                                    val normalizedItem = JSONObject().apply {
                                        put("fixtureId", fid)
                                        put("home", resolveTeamName(rawHome, fix?.homeTeamName, "Home"))
                                        put("away", resolveTeamName(rawAway, fix?.awayTeamName, "Away"))
                                        put("homeScore", rawItem.optInt("homeScore", rawItem.optInt("hs", 0)))
                                        put("awayScore", rawItem.optInt("awayScore", rawItem.optInt("as", 0)))
                                    }
                                    listForUser.add(normalizedItem)
                                }
                            }
                        }
                        val candidates = grouped.map { (key, predsList) ->
                            val mergedArr = JSONArray().apply { predsList.forEach { put(it) } }
                            Triple(displayNames[key] ?: "Predictor", key.first, mergedArr.toString())
                        }
                        val msg = insertValidatedEntries(matchweek, candidates)
                        _statusMessage.value = msg
                        _scanProgressText.value = msg
                        _scanComplete.value = true
                        msg
                    } else {
                        val msg = "Frame ${frameMap.size} of $totalFrames scanned. Keep camera pointed to capture remaining frames."
                        _statusMessage.value = msg
                        _scanProgressText.value = msg
                        _scanComplete.value = false
                        msg
                    }
                }

                (payloadType == "FP_PARTICIPANT_PREDICTION_EXPORT" || payloadType == "FP_PEER_PICKS_SHARE") && json.has("predictions") -> {
                    val uname = json.optString("username", json.optString("u", "Predictor"))
                    val devId = json.optString("deviceId", json.optString("d", "DEV"))
                    val rawPreds = json.optJSONArray("predictions") ?: JSONArray()
                    val firstObj = rawPreds.optJSONObject(0)
                    val msg = if (firstObj != null && (firstObj.has("predictionsJson") || firstObj.has("username") || firstObj.has("u"))) {
                        val candidates = (0 until rawPreds.length()).map { i ->
                            val obj = rawPreds.getJSONObject(i)
                            val parsed = parsePredictionsArrayField(obj)
                            val normalized = normalizePredictionsArray(parsed, fixtureLookup, orderedFixtures)
                            Triple(
                                obj.optString("username", obj.optString("u", "Predictor")),
                                obj.optString("deviceId", obj.optString("d", "DEV")),
                                normalized.toString()
                            )
                        }
                        insertValidatedEntries(matchweek, candidates)
                    } else {
                        val normalized = normalizePredictionsArray(rawPreds, fixtureLookup, orderedFixtures)
                        insertValidatedEntries(
                            matchweek,
                            listOf(Triple(uname, devId, normalized.toString()))
                        )
                    }
                    _statusMessage.value = msg
                    _scanProgressText.value = msg
                    _scanComplete.value = true
                    msg
                }

                payloadType == "FP_ALL_PICKS_EXPORT" && json.has("predictions") -> {
                    val arr = json.getJSONArray("predictions")
                    val candidates = (0 until arr.length()).map { i ->
                        val obj = arr.getJSONObject(i)
                        val rawPicksArr = parsePredictionsArrayField(obj)
                        val normalized = normalizePredictionsArray(rawPicksArr, fixtureLookup, orderedFixtures)
                        Triple(
                            obj.optString("username", obj.optString("u", "Predictor")),
                            obj.optString("deviceId", obj.optString("d", "DEV")),
                            normalized.toString()
                        )
                    }
                    val msg = insertValidatedEntries(matchweek, candidates)
                    _statusMessage.value = msg
                    _scanProgressText.value = msg
                    _scanComplete.value = true
                    msg
                }

                payloadType == "FP_SUB" || json.has("p") || json.has("predictions") -> {
                    val deviceId = json.optString("deviceId", json.optString("d", "DEV"))
                    val username = json.optString("username", json.optString("u", "Predictor"))
                    val rawPredsArray = json.optJSONArray("predictions") ?: json.optJSONArray("p")
                    val normalizedPredsArray = normalizePredictionsArray(rawPredsArray, fixtureLookup, orderedFixtures)
                    if (totalFrames > 1) {
                        val subKey = "${matchweek}_${deviceId}_${username}_${json.optString("batchId", json.optString("b", "sub"))}"
                        val subMap = accumulatedSubFrames.getOrPut(subKey) { mutableMapOf() }
                        subMap[frameIdx] = normalizedPredsArray
                        if (subMap.size < totalFrames) {
                            val msg = "Frame ${subMap.size} of $totalFrames scanned for '@$username'. Keep camera aimed to capture remaining matches."
                            _statusMessage.value = msg
                            _scanProgressText.value = msg
                            _scanComplete.value = false
                            return msg
                        }
                        val combinedArray = JSONArray()
                        val seenFixtureIds = mutableSetOf<Int>()
                        subMap.toSortedMap().values.forEach { chunkArr ->
                            for (i in 0 until chunkArr.length()) {
                                val obj = chunkArr.getJSONObject(i)
                                val fId = obj.optInt("fixtureId")
                                if (seenFixtureIds.add(fId)) {
                                    val fix = fixtureLookup[fId] ?: orderedFixtures.getOrNull(combinedArray.length())
                                    val rawHome = obj.optString("home", obj.optString("h", ""))
                                    val rawAway = obj.optString("away", obj.optString("a", ""))
                                    obj.put("home", resolveTeamName(rawHome, fix?.homeTeamName, "Home"))
                                    obj.put("away", resolveTeamName(rawAway, fix?.awayTeamName, "Away"))
                                    combinedArray.put(obj)
                                }
                            }
                        }
                        accumulatedSubFrames.remove(subKey)
                        val msg = insertValidatedEntries(
                            matchweek,
                            listOf(Triple(username, deviceId, combinedArray.toString()))
                        )
                        _statusMessage.value = msg
                        _scanProgressText.value = msg
                        _scanComplete.value = true
                        msg
                    } else {
                        val msg = insertValidatedEntries(
                            matchweek,
                            listOf(Triple(username, deviceId, normalizedPredsArray.toString()))
                        )
                        _statusMessage.value = msg
                        _scanProgressText.value = msg
                        _scanComplete.value = true
                        msg
                    }
                }

                else -> {
                    val msg = "Unrecognized prediction payload."
                    _statusMessage.value = msg
                    msg
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            val msg = "Error parsing prediction payload: ${e.localizedMessage}"
            _statusMessage.value = msg
            msg
        }
    }

    private fun resolveTeamName(raw: String, fallback: String?, defaultLabel: String): String {
        val cleaned = raw.trim()
        val isPlaceholder = cleaned.isEmpty() ||
            cleaned.equals("Home", ignoreCase = true) ||
            cleaned.equals("Away", ignoreCase = true)
        if (!isPlaceholder) return cleaned
        return fallback?.trim()?.takeIf { it.isNotEmpty() } ?: defaultLabel
    }

    private fun normalizePredictionsArray(
        rawPredsArray: JSONArray?,
        fixtureLookup: Map<Int, AdminFixtureEntity> = emptyMap(),
        orderedFixtures: List<AdminFixtureEntity> = emptyList()
    ): JSONArray {
        val normalizedPredsArray = JSONArray()
        if (rawPredsArray != null) {
            for (i in 0 until rawPredsArray.length()) {
                val obj = rawPredsArray.getJSONObject(i)
                val fid = obj.optInt("fixtureId", obj.optInt("id"))
                val fix = fixtureLookup[fid] ?: orderedFixtures.getOrNull(i)
                val rawHome = obj.optString("home", obj.optString("h", ""))
                val rawAway = obj.optString("away", obj.optString("a", ""))
                val normalized = JSONObject().apply {
                    put("fixtureId", fid)
                    put("home", resolveTeamName(rawHome, fix?.homeTeamName, "Home"))
                    put("away", resolveTeamName(rawAway, fix?.awayTeamName, "Away"))
                    put("homeScore", obj.optInt("homeScore", obj.optInt("hs")))
                    put("awayScore", obj.optInt("awayScore", obj.optInt("as")))
                }
                normalizedPredsArray.put(normalized)
            }
        }
        return normalizedPredsArray
    }

    suspend fun generateGameweekSyncJsonPayload(requirePrizes: Boolean = true): JSONObject? = withContext(Dispatchers.Default) {
        try {
            val matchweek = selectedMatchweek.value
            val matchResults = dao.getMatchResultsForMatchweek(matchweek).first()
            val userPredictions = dao.getPredictionsForMatchweek(matchweek).first()

            val fPrize = firstPrize.value.trim()
            val sPrize = secondPrize.value.trim()
            val tPrize = thirdPrize.value.trim()
            val foPrize = fourthPrize.value.trim()
            val fiPrize = fifthPrize.value.trim()

            val pools = PrizePools.fromStrings(fPrize, sPrize, tPrize, foPrize, fiPrize, prizeMode.value)
            if (requirePrizes && !pools.hasAnyPositivePrize()) {
                return@withContext null
            }

            if (!isMatchweekLocked.value) {
                AdminSettings.lockPermanently(System.currentTimeMillis())
            }
            AdminSettings.markAllPicksShared()

            val resolvedResults = matchResults.filter { !it.isPending }
            val matchResultMap = resolvedResults.associateBy { it.fixtureId }
            val leaderboardRowsList = mutableListOf<LeaderboardRow>()

            userPredictions.forEach { userPred ->
                val rawPicks = AdminPredictionJsonCache.parse(userPred.predictionsJson)
                var userTotalPoints = 0
                var exactCount = 0
                var marginCount = 0
                var outcomeCount = 0

                for (i in rawPicks.indices) {
                    val raw = rawPicks[i]
                    val actual = matchResultMap[raw.fixtureId]
                    if (actual != null) {
                        val pts = ScoringCalculator.calculatePoints(
                            predHome = raw.homeScore,
                            predAway = raw.awayScore,
                            actualHome = actual.homeScore,
                            actualAway = actual.awayScore,
                            isCanceled = actual.isCanceled
                        )
                        userTotalPoints += pts
                        if (!actual.isCanceled) {
                            when (pts) {
                                3 -> exactCount++
                                2 -> marginCount++
                                1 -> outcomeCount++
                            }
                        }
                    }
                }

                leaderboardRowsList.add(
                    LeaderboardRow(
                        username = userPred.username,
                        deviceId = userPred.deviceId,
                        points = userTotalPoints,
                        exact = exactCount,
                        margin = marginCount,
                        outcome = outcomeCount,
                        predictionRows = emptyList()
                    )
                )
            }

            val ranked = PrizeCalculator.sortAndRankLeaderboard(leaderboardRowsList)
            val hasScoredMatches = leaderboardRowsList.any { it.points > 0 } ||
                resolvedResults.any { !it.isPending && !it.isCanceled }
            val pctSharesByRank = if (hasScoredMatches) {
                PrizeCalculator.computePercentageShares(ranked, pools)
            } else {
                emptyMap()
            }

            val mwFixtures = dao.getFixturesForMatchweekOnce(matchweek)
            val fixtureById = mwFixtures.associateBy { it.id }
            val fixtureRefs = mwFixtures.map {
                com.example.footballpredict.admin.util.MatchCompatibilityValidator.FixtureRef(
                    id = it.id,
                    homeTeam = it.homeTeamName,
                    awayTeam = it.awayTeamName
                )
            }
            val fixturesSig = com.example.footballpredict.admin.util.MatchCompatibilityValidator.computeSignature(fixtureRefs)

            val scoresJsonArray = JSONArray()
            resolvedResults.forEach { r ->
                val fx = fixtureById[r.fixtureId]
                scoresJsonArray.put(JSONObject().apply {
                    put("fixtureId", r.fixtureId)
                    if (fx != null) {
                        put("home", fx.homeTeamName)
                        put("away", fx.awayTeamName)
                    }
                    put("homeScore", r.homeScore)
                    put("awayScore", r.awayScore)
                    put("isCanceled", r.isCanceled)
                })
            }

            val leaderboardJsonArray = JSONArray()
            ranked.forEach { (rank, row) ->
                val pctShare = pctSharesByRank[rank] ?: 0.0
                val prizeStr = PrizeCalculator.formatPrizeShareText(rank, pctShare, isPercentMode = true)
                leaderboardJsonArray.put(
                    JSONObject().apply {
                        put("username", row.username)
                        put("deviceId", row.deviceId)
                        put("points", row.points)
                        put("exact", row.exact)
                        put("margin", row.margin)
                        put("outcome", row.outcome)
                        put("rank", rank)
                        put("prize", prizeStr)
                        put("prizePercentShare", pctShare)
                        put("prizeAmount", 0)
                    }
                )
            }

            val allPredictionsArray = JSONArray()
            userPredictions.forEach { up ->
                allPredictionsArray.put(JSONObject().apply {
                    put("username", up.username)
                    put("baseUsername", up.baseUsername)
                    put("isDuplicateUsername", up.isDuplicateUsername)
                    put("deviceId", up.deviceId)
                    put("matchweek", up.matchweek)
                    put("predictionsJson", up.predictionsJson)
                })
            }

            PayloadSigner.signAdminPayload(JSONObject().apply {
                put("type", "FP_STANDINGS_RESULTS_EXPORT")
                put("fromAdmin", true)
                put("isLocked", true)
                put("isStandingsShare", true)
                put("isAllPicksShare", true)
                put("lockedAt", AdminSettings.lockedAtTimestamp.value ?: System.currentTimeMillis())
                put("batchId", AdminSettings.currentBatchId.value)
                put("matchweek", matchweek)
                put("mw", matchweek)
                if (fixturesSig.isNotEmpty()) {
                    put("fixturesSignature", fixturesSig)
                    put("fixturesCount", fixtureRefs.size)
                }
                put("results", scoresJsonArray)
                put("leaderboard", leaderboardJsonArray)
                put("allPredictions", allPredictionsArray)
                if (pools.hasAnyPositivePrize()) {
                    put("prizeMode", PrizePools.MODE_PERCENT)
                    put("prizePercent", pools.toPercentageJsonObject())
                }
                put("exportedAt", System.currentTimeMillis())
            })
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun parsePredictionsArrayField(obj: JSONObject): JSONArray {
        return when {
            obj.has("predictionsJson") -> obj.optJSONArray("predictionsJson")
                ?: runCatching { JSONArray(obj.optString("predictionsJson", "[]")) }.getOrElse { JSONArray() }
            obj.has("predictions") -> obj.optJSONArray("predictions")
                ?: runCatching { JSONArray(obj.optString("predictions", "[]")) }.getOrElse { JSONArray() }
            obj.has("p") -> obj.optJSONArray("p") ?: JSONArray()
            else -> JSONArray()
        }
    }

    suspend fun generateGameweekSyncJsonFile(
        context: android.content.Context,
        requirePrizes: Boolean = false
    ): android.net.Uri? {
        return try {
            val matchweek = selectedMatchweek.value
            val payloadJson = generateGameweekSyncJsonPayload(requirePrizes = requirePrizes) ?: return null

            val file = File(context.cacheDir, "FootballPredict_Game${matchweek}_StandingsAndResults.fnc")
            FncFileCodec.writeFncFile(file, payloadJson)

            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrElse { ex ->
                if (ex is IllegalArgumentException && file.absolutePath.contains("robolectric", ignoreCase = true)) {
                    android.net.Uri.fromFile(file)
                } else {
                    throw ex
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun refreshAvailableBackups() {
        viewModelScope.launch {
            _isScanningBackups.value = true
            try {
                val mw = selectedMatchweek.value
                val fixtures = dao.getFixturesForMatchweekOnce(mw)
                _availableBackups.value = PredictionBackupManager.scanAvailableBackups(
                    context = getApplication(),
                    currentFixtures = fixtures,
                    currentMatchweek = mw
                )
            } finally {
                _isScanningBackups.value = false
            }
        }
    }

    fun createManualPredictionBackup(onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val mw = selectedMatchweek.value
            val created = PredictionBackupManager.createBackup(
                context = getApplication(),
                dao = dao,
                matchweek = mw,
                isAutoBackup = false,
                reasonTag = "manual"
            )
            if (created != null) {
                val lockText = if (created.isLocked) "Locked" else "Unlocked"
                _statusMessage.value = "Full backup saved for Game #$mw (${created.fixtureCount} fixtures, ${created.predictionCount} picks • $lockText)!"
                refreshAvailableBackups()
                onDone(true)
            } else {
                _statusMessage.value = "No fixtures, predictions, or results in Game #$mw to back up yet."
                onDone(false)
            }
        }
    }

    fun restorePredictionBackup(
        summary: PredictionBackupSummary,
        onComplete: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            predictionsMutex.withLock {
                val mw = selectedMatchweek.value
                val liveFixtures = dao.getFixturesForMatchweekOnce(mw)
                // Save a quick safety snapshot before overwriting if active predictions exist
                PredictionBackupManager.createBackup(getApplication(), dao, mw, isAutoBackup = true, reasonTag = "pre_restore")
                val result = PredictionBackupManager.restoreFromSummary(
                    context = getApplication(),
                    summary = summary,
                    dao = dao,
                    currentFixtures = liveFixtures,
                    restoreFixturesIfDifferent = true
                )
                _statusMessage.value = result.message
                if (result.success) {
                    val refreshedFixtures = dao.getFixturesForMatchweekOnce(result.restoredMatchweek)
                    _publishedFixtures.value = refreshedFixtures.map { it.toFixtureMap() }
                    exportDataToRootDirectory()
                    refreshAvailableBackups()
                }
                onComplete(result.success)
            }
        }
    }

    fun importPredictionBackupFromUri(
        context: android.content.Context,
        uri: android.net.Uri,
        onComplete: (Boolean) -> Unit = {}
    ) {
        viewModelScope.launch {
            predictionsMutex.withLock {
                val mw = selectedMatchweek.value
                val liveFixtures = dao.getFixturesForMatchweekOnce(mw)
                val result = PredictionBackupManager.restoreFromUri(
                    context = context,
                    uri = uri,
                    dao = dao,
                    currentFixtures = liveFixtures,
                    restoreFixturesIfDifferent = true
                )
                _statusMessage.value = result.message
                if (result.success) {
                    val refreshedFixtures = dao.getFixturesForMatchweekOnce(result.restoredMatchweek)
                    _publishedFixtures.value = refreshedFixtures.map { it.toFixtureMap() }
                    PredictionBackupManager.createBackup(getApplication(), dao, result.restoredMatchweek, isAutoBackup = false, reasonTag = "imported")
                    exportDataToRootDirectory()
                    refreshAvailableBackups()
                }
                onComplete(result.success)
            }
        }
    }

    fun deletePredictionBackup(summary: PredictionBackupSummary) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                PredictionBackupManager.deleteBackup(getApplication(), summary)
            }
            if (ok) {
                _statusMessage.value = "Deleted backup '${summary.fileName}'."
                refreshAvailableBackups()
            } else {
                _statusMessage.value = "Unable to delete backup."
            }
        }
    }

    suspend fun getShareableBackupUri(
        context: android.content.Context,
        summary: PredictionBackupSummary
    ): android.net.Uri? = withContext(Dispatchers.IO) {
        PredictionBackupManager.getShareableUriForBackup(context, summary)
    }

    companion object {
        fun computeRankedStandings(
            allPredictions: List<AdminPredictionEntity>,
            currentMatchResults: List<AdminMatchResultEntity>
        ): List<Pair<Int, LeaderboardRow>> {
            if (allPredictions.isEmpty()) return emptyList()
            val matchResultsMap = HashMap<Int, AdminMatchResultEntity>(currentMatchResults.size * 2)
            for (res in currentMatchResults) {
                if (!res.isPending) {
                    matchResultsMap[res.fixtureId] = res
                }
            }
            val list = ArrayList<LeaderboardRow>(allPredictions.size)
            if (matchResultsMap.isEmpty()) {
                for (pred in allPredictions) {
                    // Pre-warm cache on Dispatchers.Default so expanding Standings rows is instant
                    AdminPredictionJsonCache.parse(pred.predictionsJson)
                    list.add(
                        LeaderboardRow(
                            username = pred.username,
                            deviceId = pred.deviceId,
                            points = 0,
                            exact = 0,
                            margin = 0,
                            outcome = 0,
                            predictionRows = emptyList(),
                            isDuplicateUsername = pred.isDuplicateUsername,
                            predictionsJson = pred.predictionsJson
                        )
                    )
                }
            } else {
                for (pred in allPredictions) {
                    var userPoints = 0
                    var exacts = 0
                    var margins = 0
                    var outcomes = 0
                    val rawPicks = AdminPredictionJsonCache.parse(pred.predictionsJson)
                    for (i in rawPicks.indices) {
                        val raw = rawPicks[i]
                        val actual = matchResultsMap[raw.fixtureId] ?: continue
                        if (actual.isCanceled) continue
                        val pts = ScoringCalculator.calculatePoints(
                            predHome = raw.homeScore,
                            predAway = raw.awayScore,
                            actualHome = actual.homeScore,
                            actualAway = actual.awayScore,
                            isCanceled = false
                        )
                        userPoints += pts
                        when (pts) {
                            3 -> exacts++
                            2 -> margins++
                            1 -> outcomes++
                        }
                    }
                    list.add(
                        LeaderboardRow(
                            username = pred.username,
                            deviceId = pred.deviceId,
                            points = userPoints,
                            exact = exacts,
                            margin = margins,
                            outcome = outcomes,
                            predictionRows = emptyList(),
                            isDuplicateUsername = pred.isDuplicateUsername,
                            predictionsJson = pred.predictionsJson
                        )
                    )
                }
            }
            return PrizeCalculator.sortAndRankLeaderboard(list)
        }
    }
}

package com.example.footballpredict.admin.db

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.UUID

private val Context.adminSettingsDataStore by preferencesDataStore(name = "unbeaten_admin_settings")

object AdminSettings {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val KEY_MATCHWEEK = intPreferencesKey("selected_matchweek")
    private val KEY_BATCH_ID = stringPreferencesKey("current_batch_id")
    private val KEY_IS_LOCKED = booleanPreferencesKey("is_matchweek_locked")
    private val KEY_LOCKED_AT = longPreferencesKey("locked_at_timestamp")
    private val KEY_ALL_PICKS_SHARED = booleanPreferencesKey("is_all_picks_shared")
    private val KEY_ADMIN_PASSCODE_HASH = stringPreferencesKey("admin_passcode_hash")
    private val KEY_MW_STATES_JSON = stringPreferencesKey("matchweek_states_json")
    private val KEY_FIXTURES_POSTED = booleanPreferencesKey("is_fixtures_posted")
    private val KEY_STANDINGS_CALCULATED = booleanPreferencesKey("is_standings_calculated")
    private val KEY_STANDINGS_PDF_SAVED = booleanPreferencesKey("is_standings_pdf_saved")
    // Legacy top-level keys from older Admin builds (read-only migration fallback)
    private val KEY_LEGACY_FIRST_PRIZE = stringPreferencesKey("first_prize")
    private val KEY_LEGACY_SECOND_PRIZE = stringPreferencesKey("second_prize")
    private val KEY_LEGACY_THIRD_PRIZE = stringPreferencesKey("third_prize")
    private val KEY_LEGACY_FOURTH_PRIZE = stringPreferencesKey("fourth_prize")
    private val KEY_LEGACY_FIFTH_PRIZE = stringPreferencesKey("fifth_prize")
    private val KEY_LEGACY_PRIZE_MODE = stringPreferencesKey("prize_mode")
    private val KEY_LEGACY_ENTRY_FEE = stringPreferencesKey("entry_fee")

    data class MatchweekStateSnapshot(
        val batchId: String,
        val isLocked: Boolean = false,
        val lockedAt: Long? = null,
        val isAllPicksShared: Boolean = false,
        val isFixturesPosted: Boolean = false,
        val isStandingsCalculated: Boolean = false,
        val isStandingsPdfSaved: Boolean = false,
        val firstPrize: String = "",
        val secondPrize: String = "",
        val thirdPrize: String = "",
        val fourthPrize: String = "",
        val fifthPrize: String = "",
        val prizeMode: String = "NAKFA",
        val entryFee: String = "",
        val adminTake: String = ""
    )

    private data class MatchweekState(
        val batchId: String,
        val isLocked: Boolean = false,
        val lockedAt: Long? = null,
        val isAllPicksShared: Boolean = false,
        val isFixturesPosted: Boolean = false,
        val isStandingsCalculated: Boolean = false,
        val isStandingsPdfSaved: Boolean = false,
        val firstPrize: String = "",
        val secondPrize: String = "",
        val thirdPrize: String = "",
        val fourthPrize: String = "",
        val fifthPrize: String = "",
        val prizeMode: String = "NAKFA",
        val entryFee: String = "",
        val adminTake: String = ""
    ) {
        fun toSnapshot(): MatchweekStateSnapshot = MatchweekStateSnapshot(
            batchId = batchId,
            isLocked = isLocked,
            lockedAt = lockedAt,
            isAllPicksShared = isAllPicksShared,
            isFixturesPosted = isFixturesPosted,
            isStandingsCalculated = isStandingsCalculated,
            isStandingsPdfSaved = isStandingsPdfSaved,
            firstPrize = firstPrize,
            secondPrize = secondPrize,
            thirdPrize = thirdPrize,
            fourthPrize = fourthPrize,
            fifthPrize = fifthPrize,
            prizeMode = prizeMode,
            entryFee = entryFee,
            adminTake = adminTake
        )
    }

    private val mwStates = mutableMapOf<Int, MatchweekState>()

    @Volatile
    private var appContext: Context? = null

    private val _selectedMatchweek = MutableStateFlow(11)
    val selectedMatchweek: StateFlow<Int> = _selectedMatchweek.asStateFlow()

    private val _currentBatchId = MutableStateFlow("mw_11_init")
    val currentBatchId: StateFlow<String> = _currentBatchId.asStateFlow()

    private val _isMatchweekLocked = MutableStateFlow(false)
    val isMatchweekLocked: StateFlow<Boolean> = _isMatchweekLocked.asStateFlow()

    private val _lockedAtTimestamp = MutableStateFlow<Long?>(null)
    val lockedAtTimestamp: StateFlow<Long?> = _lockedAtTimestamp.asStateFlow()

    private val _isAllPicksShared = MutableStateFlow(false)
    val isAllPicksShared: StateFlow<Boolean> = _isAllPicksShared.asStateFlow()

    private val _isFixturesPosted = MutableStateFlow(false)
    val isFixturesPosted: StateFlow<Boolean> = _isFixturesPosted.asStateFlow()

    private val _isStandingsCalculated = MutableStateFlow(false)
    val isStandingsCalculated: StateFlow<Boolean> = _isStandingsCalculated.asStateFlow()

    private val _isStandingsPdfSaved = MutableStateFlow(false)
    val isStandingsPdfSaved: StateFlow<Boolean> = _isStandingsPdfSaved.asStateFlow()

    private val _firstPrize = MutableStateFlow("")
    val firstPrize: StateFlow<String> = _firstPrize.asStateFlow()

    private val _secondPrize = MutableStateFlow("")
    val secondPrize: StateFlow<String> = _secondPrize.asStateFlow()

    private val _thirdPrize = MutableStateFlow("")
    val thirdPrize: StateFlow<String> = _thirdPrize.asStateFlow()

    private val _fourthPrize = MutableStateFlow("")
    val fourthPrize: StateFlow<String> = _fourthPrize.asStateFlow()

    private val _fifthPrize = MutableStateFlow("")
    val fifthPrize: StateFlow<String> = _fifthPrize.asStateFlow()

    private val _prizeMode = MutableStateFlow("NAKFA")
    val prizeMode: StateFlow<String> = _prizeMode.asStateFlow()

    private val _entryFee = MutableStateFlow("")
    val entryFee: StateFlow<String> = _entryFee.asStateFlow()

    private val _adminTake = MutableStateFlow("")
    val adminTake: StateFlow<String> = _adminTake.asStateFlow()

    private val _hasFallbackPasscode = MutableStateFlow(false)
    val hasFallbackPasscode: StateFlow<Boolean> = _hasFallbackPasscode.asStateFlow()

    @Volatile
    private var storedPasscodeHash: String? = null

    @Synchronized
    private fun getOrCreateMwState(mw: Int): MatchweekState {
        return mwStates.getOrPut(mw) {
            MatchweekState(batchId = "mw_${mw}_init")
        }
    }

    @Synchronized
    private fun applyStateFlowsForMw(mw: Int) {
        val state = getOrCreateMwState(mw)
        _currentBatchId.value = state.batchId
        _isMatchweekLocked.value = state.isLocked
        _lockedAtTimestamp.value = state.lockedAt
        _isAllPicksShared.value = state.isAllPicksShared
        _isFixturesPosted.value = state.isFixturesPosted
        _isStandingsCalculated.value = state.isStandingsCalculated
        _isStandingsPdfSaved.value = state.isStandingsPdfSaved
        _firstPrize.value = state.firstPrize
        _secondPrize.value = state.secondPrize
        _thirdPrize.value = state.thirdPrize
        _fourthPrize.value = state.fourthPrize
        _fifthPrize.value = state.fifthPrize
        _prizeMode.value = state.prizeMode
        _entryFee.value = state.entryFee
        _adminTake.value = state.adminTake
    }

    @Synchronized
    private fun serializeMwStates(): String {
        val root = org.json.JSONObject()
        mwStates.forEach { (mw, st) ->
            root.put(mw.toString(), org.json.JSONObject().apply {
                put("batchId", st.batchId)
                put("isLocked", st.isLocked)
                put("lockedAt", st.lockedAt ?: 0L)
                put("isAllPicksShared", st.isAllPicksShared)
                put("isFixturesPosted", st.isFixturesPosted)
                put("isStandingsCalculated", st.isStandingsCalculated)
                put("isStandingsPdfSaved", st.isStandingsPdfSaved)
                put("firstPrize", st.firstPrize)
                put("secondPrize", st.secondPrize)
                put("thirdPrize", st.thirdPrize)
                put("fourthPrize", st.fourthPrize)
                put("fifthPrize", st.fifthPrize)
                put("prizeMode", st.prizeMode)
                put("entryFee", st.entryFee)
                put("adminTake", st.adminTake)
            })
        }
        return root.toString()
    }

    @Synchronized
    private fun loadMwStatesFromJson(raw: String?) {
        if (raw.isNullOrBlank()) return
        runCatching {
            val root = org.json.JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                runCatching {
                    val mw = k.toIntOrNull() ?: return@runCatching
                    val obj = root.optJSONObject(k) ?: return@runCatching
                    val lockedAtVal = obj.optLong("lockedAt", 0L).takeIf { it > 0L }
                    mwStates[mw] = MatchweekState(
                        batchId = obj.optString("batchId", "mw_${mw}_init").ifBlank { "mw_${mw}_init" },
                        isLocked = obj.optBoolean("isLocked", false),
                        lockedAt = lockedAtVal,
                        isAllPicksShared = obj.optBoolean("isAllPicksShared", false),
                        isFixturesPosted = obj.optBoolean("isFixturesPosted", false),
                        isStandingsCalculated = obj.optBoolean("isStandingsCalculated", false),
                        isStandingsPdfSaved = obj.optBoolean("isStandingsPdfSaved", false),
                        firstPrize = obj.optString("firstPrize", ""),
                        secondPrize = obj.optString("secondPrize", ""),
                        thirdPrize = obj.optString("thirdPrize", ""),
                        fourthPrize = obj.optString("fourthPrize", ""),
                        fifthPrize = obj.optString("fifthPrize", ""),
                        prizeMode = obj.optString("prizeMode", "NAKFA").ifBlank { "NAKFA" },
                        entryFee = obj.optString("entryFee", ""),
                        adminTake = obj.optString("adminTake", "")
                    )
                }
            }
        }
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        if (appContext != null) return
        appContext = ctx
        scope.launch {
            runCatching {
                val prefs = ctx.adminSettingsDataStore.data.first()
                loadMwStatesFromJson(prefs[KEY_MW_STATES_JSON])
                val savedMw = prefs[KEY_MATCHWEEK]
                val activeMw = if (savedMw != null && savedMw >= 1) {
                    savedMw
                } else {
                    com.example.footballpredict.admin.api.PremierLeagueSchedule2026_27.getRecommendedNextMatchweek()
                }
                _selectedMatchweek.value = activeMw
                if (!mwStates.containsKey(activeMw)) {
                    mwStates[activeMw] = MatchweekState(
                        batchId = prefs[KEY_BATCH_ID]?.takeIf { it.isNotBlank() } ?: "mw_${activeMw}_init",
                        isLocked = prefs[KEY_IS_LOCKED] ?: false,
                        lockedAt = prefs[KEY_LOCKED_AT]?.takeIf { it > 0L },
                        isAllPicksShared = prefs[KEY_ALL_PICKS_SHARED] ?: false,
                        isFixturesPosted = prefs[KEY_FIXTURES_POSTED] ?: false,
                        isStandingsCalculated = prefs[KEY_STANDINGS_CALCULATED] ?: false,
                        isStandingsPdfSaved = prefs[KEY_STANDINGS_PDF_SAVED] ?: false,
                        firstPrize = prefs[KEY_LEGACY_FIRST_PRIZE].orEmpty(),
                        secondPrize = prefs[KEY_LEGACY_SECOND_PRIZE].orEmpty(),
                        thirdPrize = prefs[KEY_LEGACY_THIRD_PRIZE].orEmpty(),
                        fourthPrize = prefs[KEY_LEGACY_FOURTH_PRIZE].orEmpty(),
                        fifthPrize = prefs[KEY_LEGACY_FIFTH_PRIZE].orEmpty(),
                        prizeMode = prefs[KEY_LEGACY_PRIZE_MODE]?.takeIf { it.isNotBlank() } ?: "NAKFA",
                        entryFee = prefs[KEY_LEGACY_ENTRY_FEE].orEmpty()
                    )
                }
                applyStateFlowsForMw(activeMw)
                prefs[KEY_ADMIN_PASSCODE_HASH]?.let {
                    if (it.isNotBlank()) {
                        storedPasscodeHash = it
                        _hasFallbackPasscode.value = true
                    }
                }
            }
        }
    }

    @Synchronized
    fun isMatchweekLockedFor(mw: Int): Boolean {
        return getOrCreateMwState(mw).isLocked
    }

    @Synchronized
    fun getMatchweekStateSnapshot(mw: Int): MatchweekStateSnapshot {
        return getOrCreateMwState(mw).toSnapshot()
    }

    @Synchronized
    fun restoreMatchweekState(
        matchweek: Int,
        snapshot: MatchweekStateSnapshot,
        selectMatchweek: Boolean = true
    ) {
        val resolvedMode = if (snapshot.prizeMode.equals("PERCENT", ignoreCase = true)) "PERCENT" else "NAKFA"
        val allowDecimal = resolvedMode == "PERCENT"
        val resolvedBatchId = snapshot.batchId.ifBlank { "mw_${matchweek}_init" }
        val resolvedLockedAt = if (snapshot.isLocked) snapshot.lockedAt?.takeIf { it > 0L } else null
        val restored = MatchweekState(
            batchId = resolvedBatchId,
            isLocked = snapshot.isLocked,
            lockedAt = resolvedLockedAt,
            isAllPicksShared = snapshot.isAllPicksShared,
            isFixturesPosted = snapshot.isFixturesPosted,
            isStandingsCalculated = snapshot.isStandingsCalculated,
            isStandingsPdfSaved = snapshot.isStandingsPdfSaved,
            firstPrize = sanitizePrizeInput(snapshot.firstPrize, allowDecimal),
            secondPrize = sanitizePrizeInput(snapshot.secondPrize, allowDecimal),
            thirdPrize = sanitizePrizeInput(snapshot.thirdPrize, allowDecimal),
            fourthPrize = sanitizePrizeInput(snapshot.fourthPrize, allowDecimal),
            fifthPrize = sanitizePrizeInput(snapshot.fifthPrize, allowDecimal),
            prizeMode = resolvedMode,
            entryFee = snapshot.entryFee.filter { it.isDigit() },
            adminTake = sanitizePrizeInput(snapshot.adminTake, allowDecimal)
        )
        mwStates[matchweek] = restored
        if (selectMatchweek) {
            _selectedMatchweek.value = matchweek
        }
        if (_selectedMatchweek.value == matchweek) {
            applyStateFlowsForMw(matchweek)
        }
        val activeMw = _selectedMatchweek.value
        val activeState = getOrCreateMwState(activeMw)
        val statesJson = serializeMwStates()
        persist { prefs ->
            prefs[KEY_MATCHWEEK] = activeMw
            prefs[KEY_BATCH_ID] = activeState.batchId
            prefs[KEY_IS_LOCKED] = activeState.isLocked
            if (activeState.lockedAt != null) {
                prefs[KEY_LOCKED_AT] = activeState.lockedAt
            } else {
                prefs.remove(KEY_LOCKED_AT)
            }
            prefs[KEY_ALL_PICKS_SHARED] = activeState.isAllPicksShared
            prefs[KEY_FIXTURES_POSTED] = activeState.isFixturesPosted
            prefs[KEY_STANDINGS_CALCULATED] = activeState.isStandingsCalculated
            prefs[KEY_STANDINGS_PDF_SAVED] = activeState.isStandingsPdfSaved
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun setFixturesPosted(posted: Boolean, matchweek: Int = _selectedMatchweek.value) {
        val current = getOrCreateMwState(matchweek)
        mwStates[matchweek] = current.copy(isFixturesPosted = posted)
        if (_selectedMatchweek.value == matchweek) {
            _isFixturesPosted.value = posted
        }
        val statesJson = serializeMwStates()
        persist { prefs ->
            if (_selectedMatchweek.value == matchweek) {
                prefs[KEY_FIXTURES_POSTED] = posted
            }
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun setMatchweek(matchweek: Int) {
        _selectedMatchweek.value = matchweek
        applyStateFlowsForMw(matchweek)
        val statesJson = serializeMwStates()
        val st = getOrCreateMwState(matchweek)
        persist { prefs ->
            prefs[KEY_MATCHWEEK] = matchweek
            prefs[KEY_BATCH_ID] = st.batchId
            prefs[KEY_IS_LOCKED] = st.isLocked
            if (st.lockedAt != null) prefs[KEY_LOCKED_AT] = st.lockedAt else prefs.remove(KEY_LOCKED_AT)
            prefs[KEY_ALL_PICKS_SHARED] = st.isAllPicksShared
            prefs[KEY_FIXTURES_POSTED] = st.isFixturesPosted
            prefs[KEY_STANDINGS_CALCULATED] = st.isStandingsCalculated
            prefs[KEY_STANDINGS_PDF_SAVED] = st.isStandingsPdfSaved
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun setStandingsCalculated(calculated: Boolean, matchweek: Int = _selectedMatchweek.value) {
        val current = getOrCreateMwState(matchweek)
        mwStates[matchweek] = current.copy(isStandingsCalculated = calculated)
        if (_selectedMatchweek.value == matchweek) {
            _isStandingsCalculated.value = calculated
        }
        val statesJson = serializeMwStates()
        persist { prefs ->
            if (_selectedMatchweek.value == matchweek) {
                prefs[KEY_STANDINGS_CALCULATED] = calculated
            }
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun setStandingsPdfSaved(saved: Boolean, matchweek: Int = _selectedMatchweek.value) {
        val current = getOrCreateMwState(matchweek)
        mwStates[matchweek] = current.copy(isStandingsPdfSaved = saved)
        if (_selectedMatchweek.value == matchweek) {
            _isStandingsPdfSaved.value = saved
        }
        val statesJson = serializeMwStates()
        persist { prefs ->
            if (_selectedMatchweek.value == matchweek) {
                prefs[KEY_STANDINGS_PDF_SAVED] = saved
            }
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    private fun sanitizePrizeInput(raw: String, allowDecimal: Boolean): String {
        if (!allowDecimal) return raw.filter { it.isDigit() }
        val sb = StringBuilder()
        var dotSeen = false
        for (ch in raw) {
            if (ch.isDigit()) {
                sb.append(ch)
            } else if (ch == '.' && !dotSeen) {
                dotSeen = true
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    @Synchronized
    fun setPrizeMode(mode: String, matchweek: Int = _selectedMatchweek.value) {
        val normalized = if (mode.equals("PERCENT", ignoreCase = true)) "PERCENT" else "NAKFA"
        val current = getOrCreateMwState(matchweek)
        mwStates[matchweek] = current.copy(prizeMode = normalized)
        if (_selectedMatchweek.value == matchweek) {
            _prizeMode.value = normalized
        }
        val statesJson = serializeMwStates()
        persist { prefs ->
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun setPrizes(
        first: String,
        second: String,
        third: String,
        fourth: String = "",
        fifth: String = "",
        matchweek: Int = _selectedMatchweek.value,
        mode: String? = null,
        adminTake: String? = null
    ) {
        val current = getOrCreateMwState(matchweek)
        val resolvedMode = when {
            mode == null -> current.prizeMode
            mode.equals("PERCENT", ignoreCase = true) -> "PERCENT"
            else -> "NAKFA"
        }
        val allowDecimal = resolvedMode == "PERCENT"
        val p1 = sanitizePrizeInput(first, allowDecimal)
        val p2 = sanitizePrizeInput(second, allowDecimal)
        val p3 = sanitizePrizeInput(third, allowDecimal)
        val p4 = sanitizePrizeInput(fourth, allowDecimal)
        val p5 = sanitizePrizeInput(fifth, allowDecimal)
        val resolvedTake = if (adminTake != null) {
            sanitizePrizeInput(adminTake, allowDecimal)
        } else {
            current.adminTake
        }
        mwStates[matchweek] = current.copy(
            firstPrize = p1,
            secondPrize = p2,
            thirdPrize = p3,
            fourthPrize = p4,
            fifthPrize = p5,
            prizeMode = resolvedMode,
            adminTake = resolvedTake
        )
        if (_selectedMatchweek.value == matchweek) {
            _firstPrize.value = p1
            _secondPrize.value = p2
            _thirdPrize.value = p3
            _fourthPrize.value = p4
            _fifthPrize.value = p5
            _prizeMode.value = resolvedMode
            _adminTake.value = resolvedTake
        }
        val statesJson = serializeMwStates()
        persist { prefs ->
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun setAdminTake(take: String, matchweek: Int = _selectedMatchweek.value) {
        val current = getOrCreateMwState(matchweek)
        val allowDecimal = current.prizeMode.equals("PERCENT", ignoreCase = true)
        val cleanTake = sanitizePrizeInput(take, allowDecimal)
        mwStates[matchweek] = current.copy(adminTake = cleanTake)
        if (_selectedMatchweek.value == matchweek) {
            _adminTake.value = cleanTake
        }
        val statesJson = serializeMwStates()
        persist { prefs ->
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun setEntryFee(fee: String, matchweek: Int = _selectedMatchweek.value) {
        val cleanFee = fee.filter { it.isDigit() }
        val current = getOrCreateMwState(matchweek)
        mwStates[matchweek] = current.copy(entryFee = cleanFee)
        if (_selectedMatchweek.value == matchweek) {
            _entryFee.value = cleanFee
        }
        val statesJson = serializeMwStates()
        persist { prefs ->
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun bumpBatchId(matchweek: Int = _selectedMatchweek.value) {
        val current = getOrCreateMwState(matchweek)
        if (current.isLocked) return
        val newBatchId = "mw_${matchweek}_${UUID.randomUUID().toString().take(8)}"
        mwStates[matchweek] = current.copy(batchId = newBatchId)
        if (_selectedMatchweek.value == matchweek) {
            _currentBatchId.value = newBatchId
        }
        val statesJson = serializeMwStates()
        persist { prefs ->
            if (_selectedMatchweek.value == matchweek) {
                prefs[KEY_BATCH_ID] = newBatchId
            }
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    /**
     * Permanently locks the current matchweek. There is intentionally NO unlock API for the
     * active matchweek — only starting a new matchweek after matches finish resets the lock.
     */
    @Synchronized
    fun lockPermanently(timestamp: Long = System.currentTimeMillis()) {
        val mw = _selectedMatchweek.value
        val current = getOrCreateMwState(mw)
        if (current.isLocked) return
        mwStates[mw] = current.copy(isLocked = true, lockedAt = timestamp)
        _isMatchweekLocked.value = true
        _lockedAtTimestamp.value = timestamp
        val statesJson = serializeMwStates()
        persist { prefs ->
            prefs[KEY_IS_LOCKED] = true
            prefs[KEY_LOCKED_AT] = timestamp
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun markAllPicksShared(timestamp: Long = System.currentTimeMillis()) {
        val mw = _selectedMatchweek.value
        if (!getOrCreateMwState(mw).isLocked) {
            lockPermanently(timestamp)
        }
        val current = getOrCreateMwState(mw)
        mwStates[mw] = current.copy(isAllPicksShared = true)
        _isAllPicksShared.value = true
        val statesJson = serializeMwStates()
        persist { prefs ->
            prefs[KEY_ALL_PICKS_SHARED] = true
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun clearCurrentMatchweekState(matchweek: Int = _selectedMatchweek.value) {
        val newBatchId = "mw_${matchweek}_${UUID.randomUUID().toString().take(8)}"
        mwStates[matchweek] = MatchweekState(
            batchId = newBatchId,
            isLocked = false,
            lockedAt = null,
            isAllPicksShared = false,
            isFixturesPosted = false,
            isStandingsCalculated = false,
            isStandingsPdfSaved = false,
            firstPrize = "",
            secondPrize = "",
            thirdPrize = "",
            fourthPrize = "",
            fifthPrize = ""
        )
        if (_selectedMatchweek.value == matchweek) {
            applyStateFlowsForMw(matchweek)
        }
        val statesJson = serializeMwStates()
        persist { prefs ->
            if (_selectedMatchweek.value == matchweek) {
                prefs[KEY_BATCH_ID] = newBatchId
                prefs[KEY_IS_LOCKED] = false
                prefs.remove(KEY_LOCKED_AT)
                prefs[KEY_ALL_PICKS_SHARED] = false
                prefs[KEY_FIXTURES_POSTED] = false
                prefs[KEY_STANDINGS_CALCULATED] = false
                prefs[KEY_STANDINGS_PDF_SAVED] = false
            }
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    @Synchronized
    fun startNewMatchweek(nextMatchweek: Int) {
        val newBatchId = "mw_${nextMatchweek}_${UUID.randomUUID().toString().take(8)}"
        mwStates[nextMatchweek] = MatchweekState(
            batchId = newBatchId,
            isLocked = false,
            lockedAt = null,
            isAllPicksShared = false,
            isFixturesPosted = false,
            isStandingsCalculated = false,
            isStandingsPdfSaved = false,
            firstPrize = "",
            secondPrize = "",
            thirdPrize = "",
            fourthPrize = "",
            fifthPrize = ""
        )
        _selectedMatchweek.value = nextMatchweek
        applyStateFlowsForMw(nextMatchweek)
        val statesJson = serializeMwStates()
        persist { prefs ->
            prefs[KEY_MATCHWEEK] = nextMatchweek
            prefs[KEY_BATCH_ID] = newBatchId
            prefs[KEY_IS_LOCKED] = false
            prefs.remove(KEY_LOCKED_AT)
            prefs[KEY_ALL_PICKS_SHARED] = false
            prefs[KEY_FIXTURES_POSTED] = false
            prefs[KEY_STANDINGS_CALCULATED] = false
            prefs[KEY_STANDINGS_PDF_SAVED] = false
            prefs[KEY_MW_STATES_JSON] = statesJson
        }
    }

    fun setFallbackPasscode(passcode: String) {
        val hash = sha256(passcode.trim())
        storedPasscodeHash = hash
        _hasFallbackPasscode.value = true
        persist { prefs ->
            prefs[KEY_ADMIN_PASSCODE_HASH] = hash
        }
    }

    fun verifyFallbackPasscode(passcode: String): Boolean {
        val existing = storedPasscodeHash ?: return false
        return MessageDigest.isEqual(
            sha256(passcode.trim()).toByteArray(Charsets.UTF_8),
            existing.toByteArray(Charsets.UTF_8)
        )
    }

    @Synchronized
    fun resetForTesting() {
        mwStates.clear()
        _selectedMatchweek.value = 11
        mwStates[11] = MatchweekState(batchId = "mw_11_init")
        applyStateFlowsForMw(11)
        storedPasscodeHash = null
        _hasFallbackPasscode.value = false
        appContext?.let { ctx ->
            scope.launch {
                runCatching { ctx.adminSettingsDataStore.edit { it.clear() } }
            }
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun persist(block: (MutablePreferences) -> Unit) {
        val ctx = appContext ?: return
        scope.launch {
            runCatching { ctx.adminSettingsDataStore.edit(block) }
        }
    }
}

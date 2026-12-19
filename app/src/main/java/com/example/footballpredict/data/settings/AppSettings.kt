package com.example.footballpredict.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.footballpredict.data.scoring.PrizePools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Context.appSettingsDataStore by preferencesDataStore(name = "unbeaten_app_settings")

object AppSettings {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val KEY_THEME = stringPreferencesKey("theme_mode")
    private val KEY_THEME_STYLE = stringPreferencesKey("theme_style")
    private val KEY_LANGUAGE = stringPreferencesKey("language")
    private val KEY_ADMIN_LOCKED = booleanPreferencesKey("is_admin_locked")
    private val KEY_ACTIVE_MATCHWEEK = intPreferencesKey("active_matchweek")
    private val KEY_LOCKED_AT = longPreferencesKey("admin_locked_at")
    private val KEY_LOCKED_BATCH_ID = stringPreferencesKey("locked_batch_id")
    private val KEY_CURRENT_BATCH_ID = stringPreferencesKey("current_batch_id")

    private fun prizePoolKey(matchweek: Int) = stringPreferencesKey("prize_pool_mw_$matchweek")

    @Volatile
    private var appContext: Context? = null

    private val prizePoolsCache = mutableMapOf<Int, PrizePools>()

    private val _themeMode = MutableStateFlow("Dark") // "Dark", "Light", "System"
    val themeMode: StateFlow<String> = _themeMode

    private val _themeStyle = MutableStateFlow("Classic") // "Classic", "PitchEmerald", "ChampionsGold", "DerbyCrimson", "NeonFloodlight", "RoyalPremier"
    val themeStyle: StateFlow<String> = _themeStyle

    private val _language = MutableStateFlow("English") // "English", "Arabic", "Tigrinya"
    val language: StateFlow<String> = _language

    private val _isAdminLocked = MutableStateFlow(false)
    val isAdminLocked: StateFlow<Boolean> = _isAdminLocked

    private val _activeMatchweek = MutableStateFlow(11)
    val activeMatchweek: StateFlow<Int> = _activeMatchweek

    private val _activePrizePools = MutableStateFlow(PrizePools())
    val activePrizePools: StateFlow<PrizePools> = _activePrizePools

    private val _adminLockedAt = MutableStateFlow<Long?>(null)
    val adminLockedAt: StateFlow<Long?> = _adminLockedAt

    private val _lockedBatchId = MutableStateFlow<String?>(null)
    val lockedBatchId: StateFlow<String?> = _lockedBatchId

    private val _currentBatchId = MutableStateFlow<String?>(null)
    val currentBatchId: StateFlow<String?> = _currentBatchId

    private val _pendingEditUsername = MutableStateFlow<String?>(null)
    val pendingEditUsername: StateFlow<String?> = _pendingEditUsername

    fun setPendingEditUsername(username: String?) {
        _pendingEditUsername.value = username
    }

    fun consumePendingEditUsername(): String? {
        val current = _pendingEditUsername.value
        _pendingEditUsername.value = null
        return current
    }

    fun init(context: Context) {
        val ctx = context.applicationContext
        if (appContext != null) return
        appContext = ctx
        scope.launch {
            runCatching {
                val prefs = ctx.appSettingsDataStore.data.first()
                prefs[KEY_THEME]?.let { _themeMode.value = it }
                prefs[KEY_THEME_STYLE]?.let { _themeStyle.value = it }
                prefs[KEY_LANGUAGE]?.let { _language.value = it }
                prefs[KEY_ADMIN_LOCKED]?.let { _isAdminLocked.value = it }
                val mw = prefs[KEY_ACTIVE_MATCHWEEK] ?: _activeMatchweek.value
                _activeMatchweek.value = mw
                prefs[KEY_LOCKED_AT]?.let { if (it > 0L) _adminLockedAt.value = it }
                prefs[KEY_LOCKED_BATCH_ID]?.let { if (it.isNotBlank()) _lockedBatchId.value = it }
                prefs[KEY_CURRENT_BATCH_ID]?.let { if (it.isNotBlank()) _currentBatchId.value = it }
                val storedPool = PrizePools.deserialize(prefs[prizePoolKey(mw)])
                prizePoolsCache[mw] = storedPool
                _activePrizePools.value = storedPool
            }
        }
    }

    fun setThemeMode(mode: String) {
        _themeMode.value = mode
        persist { it[KEY_THEME] = mode }
    }

    fun setThemeStyle(styleId: String) {
        _themeStyle.value = styleId
        persist { it[KEY_THEME_STYLE] = styleId }
    }

    fun setLanguage(lang: String) {
        _language.value = lang
        persist { it[KEY_LANGUAGE] = lang }
    }

    fun setActiveMatchweek(matchweek: Int, batchId: String? = _currentBatchId.value) {
        _activeMatchweek.value = matchweek
        _currentBatchId.value = batchId
        val cached = prizePoolsCache[matchweek]
        if (cached != null) {
            _activePrizePools.value = cached
        } else {
            _activePrizePools.value = PrizePools()
            val ctx = appContext
            if (ctx != null) {
                scope.launch {
                    runCatching {
                        val prefs = ctx.appSettingsDataStore.data.first()
                        val loaded = PrizePools.deserialize(prefs[prizePoolKey(matchweek)])
                        if (!prizePoolsCache.containsKey(matchweek)) {
                            prizePoolsCache[matchweek] = loaded
                            if (_activeMatchweek.value == matchweek) {
                                _activePrizePools.value = loaded
                            }
                        }
                    }
                }
            }
        }
        persist { prefs ->
            prefs[KEY_ACTIVE_MATCHWEEK] = matchweek
            if (batchId != null) prefs[KEY_CURRENT_BATCH_ID] = batchId else prefs.remove(KEY_CURRENT_BATCH_ID)
        }
    }

    fun setPrizePoolForMatchweek(matchweek: Int, pools: PrizePools) {
        prizePoolsCache[matchweek] = pools
        if (_activeMatchweek.value == matchweek) {
            _activePrizePools.value = pools
        }
        persist { prefs ->
            prefs[prizePoolKey(matchweek)] = pools.serialize()
        }
    }

    fun getPrizePoolForMatchweek(matchweek: Int): PrizePools {
        return prizePoolsCache[matchweek] ?: if (_activeMatchweek.value == matchweek) _activePrizePools.value else PrizePools()
    }

    fun clearPrizePoolForMatchweek(matchweek: Int) {
        prizePoolsCache.remove(matchweek)
        if (_activeMatchweek.value == matchweek) {
            _activePrizePools.value = PrizePools()
        }
        persist { prefs ->
            prefs.remove(prizePoolKey(matchweek))
        }
    }

    fun setAdminLocked(
        locked: Boolean,
        lockedAtTimestamp: Long? = if (locked) (_adminLockedAt.value ?: System.currentTimeMillis()) else null,
        batchId: String? = if (locked) _currentBatchId.value else null
    ) {
        _isAdminLocked.value = locked
        _adminLockedAt.value = if (locked) lockedAtTimestamp else null
        if (locked && batchId != null) {
            _lockedBatchId.value = batchId
        } else if (!locked) {
            _lockedBatchId.value = null
        }
        appContext?.let { ctx ->
            com.example.footballpredict.util.AllPicksReminderScheduler.markMatchweekLocked(
                ctx,
                _activeMatchweek.value,
                locked
            )
        }
        persist { prefs ->
            prefs[KEY_ADMIN_LOCKED] = locked
            if (locked && lockedAtTimestamp != null) prefs[KEY_LOCKED_AT] = lockedAtTimestamp else prefs.remove(KEY_LOCKED_AT)
            if (locked && batchId != null) prefs[KEY_LOCKED_BATCH_ID] = batchId else if (!locked) prefs.remove(KEY_LOCKED_BATCH_ID)
        }
    }

    fun resetForTesting() {
        _themeMode.value = "Dark"
        _themeStyle.value = "Classic"
        _isAdminLocked.value = false
        _activeMatchweek.value = 11
        prizePoolsCache.clear()
        _activePrizePools.value = PrizePools()
        _adminLockedAt.value = null
        _lockedBatchId.value = null
        _currentBatchId.value = null
        _pendingEditUsername.value = null
        appContext?.let { ctx ->
            scope.launch {
                runCatching { ctx.appSettingsDataStore.edit { it.clear() } }
            }
        }
    }

    private fun persist(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        val ctx = appContext ?: return
        scope.launch {
            runCatching {
                ctx.appSettingsDataStore.edit(block)
            }
        }
    }
}

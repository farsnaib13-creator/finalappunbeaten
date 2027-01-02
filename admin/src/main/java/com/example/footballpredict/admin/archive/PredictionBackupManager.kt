package com.example.footballpredict.admin.archive

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.footballpredict.admin.db.AdminDao
import com.example.footballpredict.admin.db.AdminFixtureEntity
import com.example.footballpredict.admin.db.AdminMatchResultEntity
import com.example.footballpredict.admin.db.AdminPredictionEntity
import com.example.footballpredict.admin.db.AdminSettings
import com.example.footballpredict.admin.db.AdminUserEntity
import com.example.footballpredict.admin.util.FncFileCodec
import com.example.footballpredict.admin.util.PayloadSigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PredictionBackupSummary(
    val id: String,
    val fileName: String,
    val filePath: String? = null,
    val contentUri: String? = null,
    val sourceLabel: String,
    val matchweek: Int,
    val fixturesFingerprint: String,
    val fixtureCount: Int,
    val fixturePreview: String,
    val predictionCount: Int,
    val participantPreview: String,
    val backupTimestamp: Long,
    val isLocked: Boolean,
    val isAutoBackup: Boolean,
    val matchesCurrentFixtures: Boolean,
    val resultsCount: Int = 0,
    val isFixturesPosted: Boolean = false,
    val isAllPicksShared: Boolean = false,
    val isStandingsCalculated: Boolean = false,
    val hasPrizes: Boolean = false,
    val entryFee: String = ""
)

data class RestoreBackupResult(
    val success: Boolean,
    val message: String,
    val restoredPredictionsCount: Int = 0,
    val restoredFixturesCount: Int = 0,
    val restoredMatchweek: Int = 0,
    val restoredResultsCount: Int = 0,
    val restoredIsLocked: Boolean = false
)

object PredictionBackupManager {

    private const val BACKUP_TYPE = "FP_ADMIN_PREDICTION_BACKUP"
    private const val DOCUMENTS_SUBDIR = "UnbeatenAdminBackups"
    private const val MAX_AUTO_BACKUPS_PER_FINGERPRINT = 8

    @Volatile
    private var lastAutoBackupKey: String? = null

    @Volatile
    private var lastAutoBackupAt: Long = 0L

    fun computeFixturesFingerprint(fixtures: List<AdminFixtureEntity>): String {
        if (fixtures.isEmpty()) return "NO_FIXTURES"
        val normalized = fixtures
            .map { "${it.homeTeamName.trim().lowercase(Locale.ROOT)}|${it.awayTeamName.trim().lowercase(Locale.ROOT)}" }
            .sorted()
            .joinToString(";")
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun computeFixturesFingerprintFromJson(fixturesArr: JSONArray): String {
        if (fixturesArr.length() == 0) return "NO_FIXTURES"
        val pairs = mutableListOf<String>()
        for (i in 0 until fixturesArr.length()) {
            val f = fixturesArr.optJSONObject(i) ?: continue
            val h = f.optString("homeTeamName", f.optString("home", "")).trim().lowercase(Locale.ROOT)
            val a = f.optString("awayTeamName", f.optString("away", "")).trim().lowercase(Locale.ROOT)
            if (h.isNotEmpty() || a.isNotEmpty()) {
                pairs.add("$h|$a")
            }
        }
        if (pairs.isEmpty()) return "NO_FIXTURES"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(pairs.sorted().joinToString(";").toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun internalBackupDir(context: Context): File {
        return File(context.filesDir, "prediction_backups").apply { if (!exists()) mkdirs() }
    }

    private fun externalAppBackupDir(context: Context): File? {
        val base = context.getExternalFilesDir("Backups") ?: return null
        return File(base, "Predictions").apply { if (!exists()) mkdirs() }
    }

    suspend fun createBackup(
        context: Context,
        dao: AdminDao,
        matchweek: Int,
        isAutoBackup: Boolean = false,
        reasonTag: String = if (isAutoBackup) "auto" else "manual"
    ): PredictionBackupSummary? = withContext(Dispatchers.IO) {
        try {
            val fixtures = dao.getFixturesForMatchweekOnce(matchweek)
            val predictions = dao.getPredictionsForMatchweek(matchweek).first()
            val results = dao.getMatchResultsForMatchweek(matchweek).first()
            if (fixtures.isEmpty() && predictions.isEmpty() && results.isEmpty()) return@withContext null

            val users = dao.getAllUsers().first()
            val mwState = AdminSettings.getMatchweekStateSnapshot(matchweek)
            val fingerprint = computeFixturesFingerprint(fixtures)
            val now = System.currentTimeMillis()

            if (isAutoBackup) {
                val dedupKey = "$matchweek|$fingerprint|${predictions.size}|${results.size}|${mwState.isLocked}|${mwState.isFixturesPosted}|${mwState.isAllPicksShared}|${mwState.isStandingsCalculated}|${mwState.batchId}"
                if (dedupKey == lastAutoBackupKey && (now - lastAutoBackupAt) < 2500L) {
                    return@withContext null
                }
                lastAutoBackupKey = dedupKey
                lastAutoBackupAt = now
            }

            val fixturesArr = JSONArray()
            fixtures.sortedWith(compareBy<AdminFixtureEntity> { it.sortOrder }.thenBy { it.id }).forEach { f ->
                fixturesArr.put(JSONObject().apply {
                    put("id", f.id)
                    put("matchweek", f.matchweek)
                    put("homeTeamId", f.homeTeamId)
                    put("homeTeamName", f.homeTeamName)
                    put("homeTeamShort", f.homeTeamShort)
                    put("awayTeamId", f.awayTeamId)
                    put("awayTeamName", f.awayTeamName)
                    put("awayTeamShort", f.awayTeamShort)
                    put("kickoffTimestamp", f.kickoffTimestamp)
                    put("date", f.date)
                    put("time", f.time)
                    put("league", f.league)
                    put("sortOrder", f.sortOrder)
                })
            }

            val predsArr = JSONArray()
            predictions.forEach { p ->
                predsArr.put(JSONObject().apply {
                    put("deviceId", p.deviceId)
                    put("username", p.username)
                    put("baseUsername", p.baseUsername)
                    put("matchweek", p.matchweek)
                    put("predictionsJson", p.predictionsJson)
                    put("submittedAtTimestamp", p.submittedAtTimestamp)
                    put("isDuplicateUsername", p.isDuplicateUsername)
                    put("isPaid", p.isPaid)
                    put("paidAtTimestamp", p.paidAtTimestamp)
                })
            }

            val resultsArr = JSONArray()
            results.forEach { r ->
                resultsArr.put(JSONObject().apply {
                    put("fixtureId", r.fixtureId)
                    put("matchweek", r.matchweek)
                    put("homeScore", r.homeScore)
                    put("awayScore", r.awayScore)
                    put("isCanceled", r.isCanceled)
                    put("isPending", r.isPending)
                })
            }

            val usersArr = JSONArray()
            users.forEach { u ->
                usersArr.put(JSONObject().apply {
                    put("deviceId", u.deviceId)
                    put("username", u.username)
                    put("age", u.age)
                    put("password", u.password)
                    put("activationKey", u.activationKey)
                    put("registeredAtTimestamp", u.registeredAtTimestamp)
                })
            }

            val payload = PayloadSigner.signAdminPayload(JSONObject().apply {
                put("type", BACKUP_TYPE)
                put("version", 2)
                put("fromAdmin", true)
                put("matchweek", matchweek)
                put("fixturesFingerprint", fingerprint)
                put("backupTimestamp", now)
                put("isAutoBackup", isAutoBackup)
                put("reason", reasonTag)
                put("isLocked", mwState.isLocked)
                put("lockedAt", mwState.lockedAt ?: 0L)
                put("isFixturesPosted", mwState.isFixturesPosted)
                put("isAllPicksShared", mwState.isAllPicksShared)
                put("isStandingsCalculated", mwState.isStandingsCalculated)
                put("isStandingsPdfSaved", mwState.isStandingsPdfSaved)
                put("batchId", mwState.batchId)
                put("prizes", JSONObject().apply {
                    put("first", mwState.firstPrize)
                    put("second", mwState.secondPrize)
                    put("third", mwState.thirdPrize)
                    put("fourth", mwState.fourthPrize)
                    put("fifth", mwState.fifthPrize)
                })
                put("prizeMode", mwState.prizeMode)
                put("entryFee", mwState.entryFee)
                put("adminTake", mwState.adminTake)
                put("fixtures", fixturesArr)
                put("predictions", predsArr)
                put("results", resultsArr)
                put("users", usersArr)
            })

            val timePart = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
            val prefix = if (isAutoBackup) "Auto" else "Manual"
            val lockTag = if (mwState.isLocked) "L" else "U"
            val fileName = "${prefix}_Game${matchweek}_${fingerprint.take(8)}_${fixtures.size}f_${predictions.size}p_${lockTag}_${timePart}.fnc"

            val internalFile = File(internalBackupDir(context), fileName)
            FncFileCodec.writeFncFile(internalFile, payload)
            pruneOldAutoBackups(internalBackupDir(context), fingerprint)

            externalAppBackupDir(context)?.let { extDir ->
                runCatching {
                    val extFile = File(extDir, fileName)
                    FncFileCodec.writeFncFile(extFile, payload)
                    pruneOldAutoBackups(extDir, fingerprint)
                }
            }

            // Mirror to shared Documents/UnbeatenAdminBackups (API 29+ zero-permission) so backups survive uninstall/reinstall
            runCatching {
                writeBackupToSharedDocuments(context, fileName, payload, isAutoBackup, matchweek, fingerprint)
            }

            parseSummaryFromJson(
                json = payload,
                id = internalFile.absolutePath,
                fileName = fileName,
                filePath = internalFile.absolutePath,
                contentUri = null,
                sourceLabel = if (isAutoBackup) "Auto Snapshot" else "Manual Backup",
                currentFingerprint = fingerprint,
                currentMatchweek = matchweek
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun pruneOldAutoBackups(dir: File, fingerprint: String) {
        val autoFiles = dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("Auto_") && it.name.contains(fingerprint.take(8)) }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        if (autoFiles.size > MAX_AUTO_BACKUPS_PER_FINGERPRINT) {
            autoFiles.drop(MAX_AUTO_BACKUPS_PER_FINGERPRINT).forEach { runCatching { it.delete() } }
        }
    }

    private fun writeBackupToSharedDocuments(
        context: Context,
        fileName: String,
        payload: JSONObject,
        isAutoBackup: Boolean,
        matchweek: Int,
        fingerprint: String
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val resolver = context.contentResolver
        val relPath = "${Environment.DIRECTORY_DOCUMENTS}/$DOCUMENTS_SUBDIR/"
        val targetName = if (isAutoBackup) {
            "Latest_Game${matchweek}_${fingerprint.take(8)}.fnc"
        } else {
            fileName
        }

        // Remove previous Latest auto file for same game/fingerprint to keep Documents clean
        if (isAutoBackup) {
            runCatching {
                resolver.delete(
                    MediaStore.Files.getContentUri("external"),
                    "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                    arrayOf(targetName, "%$DOCUMENTS_SUBDIR%")
                )
            }
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, targetName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
        }
        val uri = resolver.insert(MediaStore.Files.getContentUri("external"), values) ?: return
        val encoded = Base64.encodeToString(payload.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        resolver.openOutputStream(uri)?.use { os ->
            os.write(encoded.toByteArray(Charsets.UTF_8))
        }
    }

    suspend fun scanAvailableBackups(
        context: Context,
        currentFixtures: List<AdminFixtureEntity>,
        currentMatchweek: Int
    ): List<PredictionBackupSummary> = withContext(Dispatchers.IO) {
        val currentFp = computeFixturesFingerprint(currentFixtures)
        val found = mutableListOf<PredictionBackupSummary>()
        val seenDedupKeys = mutableSetOf<String>()

        fun addIfUnique(summary: PredictionBackupSummary?) {
            if (summary == null) return
            val dedup = "${summary.matchweek}|${summary.fixturesFingerprint}|${summary.fixtureCount}|${summary.predictionCount}|${summary.resultsCount}|${summary.isLocked}|${summary.backupTimestamp / 1000L}"
            if (seenDedupKeys.add(dedup)) {
                found.add(summary)
            }
        }

        // 1. Internal app backup directory
        internalBackupDir(context).listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".fnc") || it.name.endsWith(".json")) }
            ?.sortedByDescending { it.lastModified() }
            ?.forEach { file ->
                runCatching {
                    val json = FncFileCodec.readFncFile(file)
                    val summary = parseSummaryFromJson(
                        json = json,
                        id = file.absolutePath,
                        fileName = file.name,
                        filePath = file.absolutePath,
                        contentUri = null,
                        sourceLabel = if (json.optBoolean("isAutoBackup", false)) "Auto Snapshot" else "Saved Backup",
                        currentFingerprint = currentFp,
                        currentMatchweek = currentMatchweek
                    )
                    addIfUnique(summary)
                }
            }

        // 2. App external backup directory
        externalAppBackupDir(context)?.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".fnc") || it.name.endsWith(".json")) }
            ?.sortedByDescending { it.lastModified() }
            ?.forEach { file ->
                runCatching {
                    val json = FncFileCodec.readFncFile(file)
                    val summary = parseSummaryFromJson(
                        json = json,
                        id = file.absolutePath,
                        fileName = file.name,
                        filePath = file.absolutePath,
                        contentUri = null,
                        sourceLabel = "Device Backup",
                        currentFingerprint = currentFp,
                        currentMatchweek = currentMatchweek
                    )
                    addIfUnique(summary)
                }
            }

        // 2b. Legacy auto-saved admin_predictions.fnc from older Admin versions (external & internal app files)
        listOfNotNull(
            context.getExternalFilesDir(null)?.let { File(it, "FootballPredict/admin_predictions.fnc") },
            context.getExternalFilesDir(null)?.let { File(it, "admin_predictions.fnc") },
            File(context.filesDir, "FootballPredict/admin_predictions.fnc"),
            File(context.filesDir, "admin_predictions.fnc")
        ).filter { it.exists() && it.isFile }.forEach { legacyFile ->
            runCatching {
                val json = FncFileCodec.readFncFile(legacyFile)
                val summary = parseSummaryFromJson(
                    json = json,
                    id = legacyFile.absolutePath,
                    fileName = legacyFile.name,
                    filePath = legacyFile.absolutePath,
                    contentUri = null,
                    sourceLabel = "Legacy Saved Data",
                    currentFingerprint = currentFp,
                    currentMatchweek = currentMatchweek
                )
                addIfUnique(summary)
            }
        }

        // 3. Shared Documents/UnbeatenAdminBackups (survives app reinstalls on Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val projection = arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.RELATIVE_PATH
                )
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                val args = arrayOf("%$DOCUMENTS_SUBDIR%")
                context.contentResolver.query(
                    MediaStore.Files.getContentUri("external"),
                    projection,
                    selection,
                    args,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val rowId = cursor.getLong(idIdx)
                        val name = cursor.getString(nameIdx) ?: continue
                        if (!name.endsWith(".fnc") && !name.endsWith(".json")) continue
                        val uri = ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), rowId)
                        runCatching {
                            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            if (!raw.isNullOrBlank()) {
                                val json = FncFileCodec.decodeFncString(raw)
                                val summary = parseSummaryFromJson(
                                    json = json,
                                    id = uri.toString(),
                                    fileName = name,
                                    filePath = null,
                                    contentUri = uri.toString(),
                                    sourceLabel = "Documents Backup",
                                    currentFingerprint = currentFp,
                                    currentMatchweek = currentMatchweek
                                )
                                addIfUnique(summary)
                            }
                        }
                    }
                }
            }
        }

        found.sortedWith(
            compareByDescending<PredictionBackupSummary> { it.matchesCurrentFixtures }
                .thenByDescending { it.backupTimestamp }
        )
    }

    private fun parseSummaryFromJson(
        json: JSONObject,
        id: String,
        fileName: String,
        filePath: String?,
        contentUri: String?,
        sourceLabel: String,
        currentFingerprint: String,
        currentMatchweek: Int
    ): PredictionBackupSummary? {
        val type = json.optString("type", "")
        val isLegacyPredictionsFile = type.isBlank() && json.has("predictions")
        val isSupportedType = type == BACKUP_TYPE ||
            type == "FP_ALL_PICKS_EXPORT" ||
            type == "FP_STANDINGS_RESULTS_EXPORT" ||
            type == "FP_GAMEWEEK_ARCHIVE" ||
            isLegacyPredictionsFile
        if (!isSupportedType) return null

        val allPredsArr = json.optJSONArray("predictions") ?: json.optJSONArray("allPredictions") ?: JSONArray()
        val fixturesArr = json.optJSONArray("fixtures") ?: JSONArray()
        val resultsArr = json.optJSONArray("results") ?: JSONArray()
        val isFullBackup = type == BACKUP_TYPE
        if (isFullBackup) {
            if (allPredsArr.length() == 0 && fixturesArr.length() == 0 && resultsArr.length() == 0) return null
        } else {
            if (allPredsArr.length() == 0) return null
        }

        val mw = if (json.has("matchweek")) {
            json.optInt("matchweek", currentMatchweek)
        } else {
            val matchingCurrent = (0 until allPredsArr.length()).any {
                allPredsArr.optJSONObject(it)?.optInt("matchweek", -1) == currentMatchweek
            }
            if (matchingCurrent) currentMatchweek
            else allPredsArr.optJSONObject(0)?.optInt("matchweek", currentMatchweek) ?: currentMatchweek
        }

        val predsArr = if (isLegacyPredictionsFile) {
            JSONArray().apply {
                for (i in 0 until allPredsArr.length()) {
                    val obj = allPredsArr.optJSONObject(i) ?: continue
                    if (obj.optInt("matchweek", mw) == mw) put(obj)
                }
            }
        } else {
            allPredsArr
        }
        if (!isFullBackup && predsArr.length() == 0) return null

        val fp = json.optString("fixturesFingerprint", "").ifBlank {
            computeFixturesFingerprintFromJson(fixturesArr)
        }
        val ts = json.optLong(
            "backupTimestamp",
            json.optLong("exportedAt", json.optLong("archivedAt", System.currentTimeMillis()))
        )

        val fixtureLabels = mutableListOf<String>()
        for (i in 0 until fixturesArr.length()) {
            val f = fixturesArr.optJSONObject(i) ?: continue
            val hs = f.optString("homeTeamShort", f.optString("homeTeamName", "").take(3)).uppercase(Locale.ROOT)
            val ashort = f.optString("awayTeamShort", f.optString("awayTeamName", "").take(3)).uppercase(Locale.ROOT)
            if (hs.isNotBlank() && ashort.isNotBlank()) fixtureLabels.add("$hs-$ashort")
        }
        val fixturePreview = when {
            fixtureLabels.isEmpty() -> "Game #$mw snapshot"
            fixtureLabels.size <= 3 -> fixtureLabels.joinToString(" • ")
            else -> fixtureLabels.take(3).joinToString(" • ") + " (+${fixtureLabels.size - 3} more)"
        }

        val usernames = mutableListOf<String>()
        for (i in 0 until predsArr.length()) {
            val p = predsArr.optJSONObject(i) ?: continue
            val u = p.optString("username", "").trim()
            if (u.isNotEmpty()) usernames.add(u)
        }
        val participantPreview = when {
            usernames.isEmpty() -> if (predsArr.length() == 0) "No picks yet" else "No names"
            usernames.size <= 4 -> usernames.joinToString(", ")
            else -> usernames.take(4).joinToString(", ") + " (+${usernames.size - 4} more)"
        }

        val matchesCurrent = when {
            currentFingerprint != "NO_FIXTURES" && fp != "NO_FIXTURES" -> fp == currentFingerprint
            else -> mw == currentMatchweek
        }

        val prizesObj = json.optJSONObject("prizes")
        val hasPrizes = prizesObj != null && listOf("first", "second", "third", "fourth", "fifth").any {
            prizesObj.optString(it, "").isNotBlank()
        }

        return PredictionBackupSummary(
            id = id,
            fileName = fileName,
            filePath = filePath,
            contentUri = contentUri,
            sourceLabel = sourceLabel,
            matchweek = mw,
            fixturesFingerprint = fp,
            fixtureCount = fixturesArr.length(),
            fixturePreview = fixturePreview,
            predictionCount = predsArr.length(),
            participantPreview = participantPreview,
            backupTimestamp = ts,
            isLocked = json.optBoolean("isLocked", false),
            isAutoBackup = json.optBoolean("isAutoBackup", false),
            matchesCurrentFixtures = matchesCurrent,
            resultsCount = resultsArr.length(),
            isFixturesPosted = json.optBoolean("isFixturesPosted", false),
            isAllPicksShared = json.optBoolean("isAllPicksShared", false),
            isStandingsCalculated = json.optBoolean("isStandingsCalculated", false),
            hasPrizes = hasPrizes,
            entryFee = json.optString("entryFee", "")
        )
    }

    suspend fun restoreFromSummary(
        context: Context,
        summary: PredictionBackupSummary,
        dao: AdminDao,
        currentFixtures: List<AdminFixtureEntity>,
        restoreFixturesIfDifferent: Boolean = true
    ): RestoreBackupResult = withContext(Dispatchers.IO) {
        try {
            val json = when {
                summary.filePath != null -> {
                    val f = File(summary.filePath)
                    if (!f.exists()) return@withContext RestoreBackupResult(false, "Backup file no longer exists.")
                    FncFileCodec.readFncFile(f)
                }
                summary.contentUri != null -> {
                    val raw = context.contentResolver.openInputStream(Uri.parse(summary.contentUri))
                        ?.bufferedReader()?.use { it.readText() }
                        ?: return@withContext RestoreBackupResult(false, "Unable to read Documents backup.")
                    FncFileCodec.decodeFncString(raw)
                }
                else -> return@withContext RestoreBackupResult(false, "Invalid backup source.")
            }
            restoreFromJsonObject(json, dao, currentFixtures, restoreFixturesIfDifferent)
        } catch (e: Exception) {
            e.printStackTrace()
            RestoreBackupResult(false, "Failed to restore backup: ${e.message}")
        }
    }

    suspend fun restoreFromUri(
        context: Context,
        uri: Uri,
        dao: AdminDao,
        currentFixtures: List<AdminFixtureEntity>,
        restoreFixturesIfDifferent: Boolean = true
    ): RestoreBackupResult = withContext(Dispatchers.IO) {
        try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            if (bytes == null || bytes.isEmpty()) {
                return@withContext RestoreBackupResult(false, "Selected backup file is empty or unreadable.")
            }
            val raw = if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
                java.util.zip.GZIPInputStream(bytes.inputStream())
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
            } else {
                String(bytes, Charsets.UTF_8)
            }
            if (raw.isBlank()) {
                return@withContext RestoreBackupResult(false, "Selected backup file is empty or unreadable.")
            }
            val json = FncFileCodec.decodeFncString(raw)
            restoreFromJsonObject(json, dao, currentFixtures, restoreFixturesIfDifferent)
        } catch (e: Exception) {
            e.printStackTrace()
            RestoreBackupResult(false, "Invalid backup file: ${e.message}")
        }
    }

    suspend fun restoreFromJsonObject(
        json: JSONObject,
        dao: AdminDao,
        currentFixtures: List<AdminFixtureEntity>,
        restoreFixturesIfDifferent: Boolean = true
    ): RestoreBackupResult = withContext(Dispatchers.IO) {
        try {
            val type = json.optString("type", "")
            val isLegacyPredictionsFile = type.isBlank() && (json.has("predictions") || json.has("allPredictions"))
            val isSupported = type == BACKUP_TYPE ||
                type == "FP_ALL_PICKS_EXPORT" ||
                type == "FP_STANDINGS_RESULTS_EXPORT" ||
                type == "FP_GAMEWEEK_ARCHIVE" ||
                type == "FP_MASTER_ACCESS_REPORT" ||
                type == "FP_GAMEWEEK_SYNC" ||
                type == "FP_GAMEWEEK_RESULTS" ||
                type == "FP_PEER_STANDINGS_SHARE" ||
                isLegacyPredictionsFile
            if (!isSupported) {
                return@withContext RestoreBackupResult(false, "File is not a valid Admin prediction backup, archive, or export file.")
            }

            if (json.has(PayloadSigner.SIGNATURE_FIELD)) {
                val fromAdmin = json.optBoolean("fromAdmin", type != "FP_PEER_STANDINGS_SHARE")
                val sigOk = if (fromAdmin) {
                    PayloadSigner.verifyAdminPayload(json)
                } else {
                    PayloadSigner.verifyUserPayload(json)
                }
                if (!sigOk) {
                    return@withContext RestoreBackupResult(false, "Backup signature verification failed (file may be tampered).")
                }
            }

            val isFullAdminBackup = type == BACKUP_TYPE
            val allPredsArr = json.optJSONArray("predictions") ?: json.optJSONArray("allPredictions") ?: JSONArray()
            val fixturesArr = json.optJSONArray("fixtures") ?: JSONArray()
            val resultsArr = json.optJSONArray("results") ?: JSONArray()
            val usersArr = json.optJSONArray("users") ?: JSONArray()

            if (isFullAdminBackup) {
                if (allPredsArr.length() == 0 && fixturesArr.length() == 0 && resultsArr.length() == 0) {
                    return@withContext RestoreBackupResult(false, "Backup contains no fixtures, predictions, or results to restore.")
                }
            } else if (allPredsArr.length() == 0) {
                return@withContext RestoreBackupResult(false, "Backup contains no predictions to restore.")
            }

            val currentSelectedMw = AdminSettings.selectedMatchweek.value
            val backupMw = when {
                json.has("matchweek") -> json.optInt("matchweek", currentSelectedMw).coerceAtLeast(1)
                json.has("mw") -> json.optInt("mw", currentSelectedMw).coerceAtLeast(1)
                else -> {
                    val hasCurrent = (0 until allPredsArr.length()).any {
                        val item = allPredsArr.optJSONObject(it)
                        val itemMw = item?.optInt("matchweek", item.optInt("mw", -1)) ?: -1
                        itemMw == currentSelectedMw
                    }
                    if (hasCurrent) currentSelectedMw
                    else {
                        val firstItem = allPredsArr.optJSONObject(0)
                        (firstItem?.optInt("matchweek", firstItem.optInt("mw", currentSelectedMw)) ?: currentSelectedMw).coerceAtLeast(1)
                    }
                }
            }
            val predsArr = if (isLegacyPredictionsFile || type == "FP_MASTER_ACCESS_REPORT") {
                JSONArray().apply {
                    for (i in 0 until allPredsArr.length()) {
                        val obj = allPredsArr.optJSONObject(i) ?: continue
                        if (obj.optInt("matchweek", obj.optInt("mw", backupMw)) == backupMw) put(obj)
                    }
                }
            } else {
                allPredsArr
            }

            if (!isFullAdminBackup && predsArr.length() == 0) {
                return@withContext RestoreBackupResult(false, "Backup contains no predictions to restore for Game #$backupMw.")
            }

            val backupFixtures = mutableListOf<AdminFixtureEntity>()
            for (i in 0 until fixturesArr.length()) {
                val f = fixturesArr.optJSONObject(i) ?: continue
                backupFixtures.add(
                    AdminFixtureEntity(
                        id = f.optInt("id", backupMw * 100 + i + 1),
                        matchweek = f.optInt("matchweek", backupMw),
                        homeTeamId = f.optInt("homeTeamId", 1000 + i * 2),
                        homeTeamName = f.optString("homeTeamName", "Home"),
                        homeTeamShort = f.optString("homeTeamShort", "HOM"),
                        awayTeamId = f.optInt("awayTeamId", 1001 + i * 2),
                        awayTeamName = f.optString("awayTeamName", "Away"),
                        awayTeamShort = f.optString("awayTeamShort", "AWY"),
                        kickoffTimestamp = f.optLong("kickoffTimestamp", System.currentTimeMillis() + 86_400_000L),
                        date = f.optString("date", ""),
                        time = f.optString("time", "15:00"),
                        league = f.optString("league", "Premier League"),
                        sortOrder = f.optInt("sortOrder", i)
                    )
                )
            }

            val currentFp = computeFixturesFingerprint(currentFixtures)
            val backupFp = json.optString("fixturesFingerprint", "").ifBlank {
                computeFixturesFingerprint(backupFixtures)
            }
            val matchesLiveFixtures = currentFixtures.isNotEmpty() && backupFp != "NO_FIXTURES" && currentFp == backupFp

            val targetMw = if (isFullAdminBackup) {
                backupMw
            } else if (matchesLiveFixtures) {
                AdminSettings.selectedMatchweek.value
            } else {
                backupMw
            }
            var restoredFixturesCount = 0

            val activeFixtureList: List<AdminFixtureEntity> = if (isFullAdminBackup && restoreFixturesIfDifferent && json.has("fixtures")) {
                // Full backup restores exact fixture list (IDs, dates, kickoff times, leagues, sortOrder)
                val normalized = backupFixtures.map { it.copy(matchweek = targetMw) }
                dao.replaceFixturesForMatchweek(targetMw, normalized)
                restoredFixturesCount = normalized.size
                normalized
            } else if (matchesLiveFixtures) {
                currentFixtures
            } else if (backupFixtures.isNotEmpty() && restoreFixturesIfDifferent) {
                val normalized = backupFixtures.map { it.copy(matchweek = targetMw) }
                dao.replaceFixturesForMatchweek(targetMw, normalized)
                restoredFixturesCount = normalized.size
                normalized
            } else {
                dao.getFixturesForMatchweekOnce(targetMw)
            }

            // Map normalized team pair -> live fixture ID for seamless cross-install score remapping
            val liveFixtureByPair = activeFixtureList.associateBy {
                "${it.homeTeamName.trim().lowercase(Locale.ROOT)}|${it.awayTeamName.trim().lowercase(Locale.ROOT)}"
            }
            val backupFixtureById = backupFixtures.associateBy { it.id }

            // Replace predictions for targetMw cleanly with backed-up predictions (including 0 picks on full backup)
            dao.deletePredictionsForMatchweek(targetMw)
            var restoredCount = 0
            for (i in 0 until predsArr.length()) {
                val pObj = predsArr.optJSONObject(i) ?: continue
                val username = pObj.optString("username", "").trim()
                if (username.isEmpty()) continue
                val deviceId = pObj.optString("deviceId", "restored_dev_$i").ifBlank { "restored_dev_$i" }
                val baseUsername = pObj.optString("baseUsername", username.substringBefore(" (").trim()).ifBlank { username }
                val isDup = pObj.optBoolean("isDuplicateUsername", false)
                val isPaid = pObj.optBoolean("isPaid", false)
                val paidAt = pObj.optLong("paidAtTimestamp", 0L)
                val submittedAt = pObj.optLong("submittedAtTimestamp", System.currentTimeMillis())

                val rawPredsArr: JSONArray = when {
                    pObj.has("predictionsJson") -> pObj.optJSONArray("predictionsJson")
                        ?: runCatching { JSONArray(pObj.optString("predictionsJson", "[]")) }.getOrElse { JSONArray() }
                    pObj.has("predictions") -> pObj.optJSONArray("predictions")
                        ?: runCatching { JSONArray(pObj.optString("predictions", "[]")) }.getOrElse { JSONArray() }
                    pObj.has("p") -> pObj.optJSONArray("p") ?: JSONArray()
                    else -> JSONArray()
                }

                val remappedArr = JSONArray()
                for (j in 0 until rawPredsArr.length()) {
                    val m = rawPredsArr.optJSONObject(j) ?: continue
                    val oldFid = m.optInt("fixtureId", m.optInt("id", -1))
                    val home = m.optString("home", m.optString("h", backupFixtureById[oldFid]?.homeTeamName ?: "")).trim()
                    val away = m.optString("away", m.optString("a", backupFixtureById[oldFid]?.awayTeamName ?: "")).trim()
                    val pairKey = "${home.lowercase(Locale.ROOT)}|${away.lowercase(Locale.ROOT)}"
                    val liveMatch = liveFixtureByPair[pairKey]
                    val resolvedFid = liveMatch?.id ?: oldFid
                    remappedArr.put(JSONObject().apply {
                        put("fixtureId", resolvedFid)
                        put("home", liveMatch?.homeTeamName ?: home)
                        put("away", liveMatch?.awayTeamName ?: away)
                        put("homeScore", m.optInt("homeScore", m.optInt("hs", 0)))
                        put("awayScore", m.optInt("awayScore", m.optInt("as", 0)))
                    })
                }

                dao.insertPrediction(
                    AdminPredictionEntity(
                        deviceId = deviceId,
                        username = username,
                        matchweek = targetMw,
                        predictionsJson = remappedArr.toString(),
                        submittedAtTimestamp = submittedAt,
                        baseUsername = baseUsername,
                        isDuplicateUsername = isDup,
                        isPaid = isPaid,
                        paidAtTimestamp = paidAt
                    )
                )
                restoredCount++
            }

            // Restore match results:
            // - For full Admin backups, always replace targetMw results cleanly so edited or added results revert to the exact backed-up state.
            // - For partial exports, restore results whenever present in the file.
            var restoredResultsCount = 0
            val shouldReplaceResults = isFullAdminBackup || resultsArr.length() > 0
            if (shouldReplaceResults) {
                dao.deleteMatchResultsForMatchweek(targetMw)
                val restoredResults = mutableListOf<AdminMatchResultEntity>()
                for (i in 0 until resultsArr.length()) {
                    val r = resultsArr.optJSONObject(i) ?: continue
                    val oldFid = r.optInt("fixtureId", -1)
                    if (oldFid <= 0) continue
                    val bkFix = backupFixtureById[oldFid]
                    val mappedFid = if (bkFix != null) {
                        liveFixtureByPair["${bkFix.homeTeamName.trim().lowercase(Locale.ROOT)}|${bkFix.awayTeamName.trim().lowercase(Locale.ROOT)}"]?.id ?: oldFid
                    } else oldFid
                    restoredResults.add(
                        AdminMatchResultEntity(
                            fixtureId = mappedFid,
                            matchweek = targetMw,
                            homeScore = r.optInt("homeScore", 0),
                            awayScore = r.optInt("awayScore", 0),
                            isCanceled = r.optBoolean("isCanceled", false),
                            isPending = r.optBoolean("isPending", true)
                        )
                    )
                }
                if (restoredResults.isNotEmpty()) {
                    dao.insertMatchResults(restoredResults)
                    restoredResultsCount = restoredResults.size
                }
            }

            // Upsert any backed-up registered users so player accounts survive reinstalls without wiping newer registrations
            for (i in 0 until usersArr.length()) {
                val u = usersArr.optJSONObject(i) ?: continue
                val devId = u.optString("deviceId", "").trim()
                val uname = u.optString("username", "").trim()
                if (devId.isNotEmpty() && uname.isNotEmpty()) {
                    dao.insertUser(
                        AdminUserEntity(
                            deviceId = devId,
                            username = uname,
                            age = u.optInt("age", 18),
                            password = u.optString("password", ""),
                            activationKey = u.optString("activationKey", AdminUserEntity.generateExpectedKey(devId)),
                            registeredAtTimestamp = u.optLong("registeredAtTimestamp", System.currentTimeMillis())
                        )
                    )
                }
            }

            // Parse prizes & prize mode (supports Nakfa backups and Percent exports)
            val savedPrizeMode = json.optString("prizeMode", "NAKFA").ifBlank { "NAKFA" }
            val prizesObj = json.optJSONObject("prizes")
            val prizePercentObj = json.optJSONObject("prizePercent")
            var resolvedP1 = ""
            var resolvedP2 = ""
            var resolvedP3 = ""
            var resolvedP4 = ""
            var resolvedP5 = ""
            var resolvedPrizeMode = savedPrizeMode
            var hasPrizePayload = false
            if (prizesObj != null) {
                hasPrizePayload = true
                resolvedP1 = prizesObj.optString("first", "")
                resolvedP2 = prizesObj.optString("second", "")
                resolvedP3 = prizesObj.optString("third", "")
                resolvedP4 = prizesObj.optString("fourth", "")
                resolvedP5 = prizesObj.optString("fifth", "")
            } else if (prizePercentObj != null) {
                hasPrizePayload = true
                fun pctStr(key: String): String {
                    val v = prizePercentObj.optDouble(key, 0.0)
                    if (!v.isFinite() || v <= 0.0) return ""
                    return if (kotlin.math.abs(v - kotlin.math.round(v)) < 0.005) {
                        kotlin.math.round(v).toInt().toString()
                    } else {
                        String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
                    }
                }
                resolvedP1 = pctStr("first")
                resolvedP2 = pctStr("second")
                resolvedP3 = pctStr("third")
                resolvedP4 = pctStr("fourth")
                resolvedP5 = pctStr("fifth")
                resolvedPrizeMode = "PERCENT"
            }

            val restoredIsLocked: Boolean
            if (isFullAdminBackup) {
                // Restore EVERY matchweek state flag back to the exact backed-up snapshot
                val bkLocked = json.optBoolean("isLocked", false)
                val rawLockedAt = json.optLong("lockedAt", 0L)
                val bkLockedAt = if (bkLocked) {
                    rawLockedAt.takeIf { it > 0L }
                        ?: json.optLong("backupTimestamp", 0L).takeIf { it > 0L }
                        ?: System.currentTimeMillis()
                } else {
                    null
                }
                val bkBatchId = json.optString("batchId", "").ifBlank { "mw_${targetMw}_init" }
                val bkFixturesPosted = json.optBoolean("isFixturesPosted", false)
                val bkAllPicksShared = json.optBoolean("isAllPicksShared", false)
                val bkStandingsCalc = json.optBoolean("isStandingsCalculated", false)
                val bkStandingsPdf = json.optBoolean("isStandingsPdfSaved", false)
                val bkEntryFee = json.optString("entryFee", "")
                val bkAdminTake = json.optString("adminTake", "")

                AdminSettings.restoreMatchweekState(
                    matchweek = targetMw,
                    snapshot = AdminSettings.MatchweekStateSnapshot(
                        batchId = bkBatchId,
                        isLocked = bkLocked,
                        lockedAt = bkLockedAt,
                        isAllPicksShared = bkAllPicksShared,
                        isFixturesPosted = bkFixturesPosted,
                        isStandingsCalculated = bkStandingsCalc,
                        isStandingsPdfSaved = bkStandingsPdf,
                        firstPrize = resolvedP1,
                        secondPrize = resolvedP2,
                        thirdPrize = resolvedP3,
                        fourthPrize = resolvedP4,
                        fifthPrize = resolvedP5,
                        prizeMode = resolvedPrizeMode,
                        entryFee = bkEntryFee,
                        adminTake = bkAdminTake
                    ),
                    selectMatchweek = true
                )
                restoredIsLocked = bkLocked
            } else {
                // Partial export / legacy file: update only explicitly provided fields without wiping unrelated flags
                val existingState = AdminSettings.getMatchweekStateSnapshot(targetMw)
                val hasAnyPrize = hasPrizePayload && listOf(resolvedP1, resolvedP2, resolvedP3, resolvedP4, resolvedP5).any { it.isNotBlank() }
                val savedEntryFee = json.optString("entryFee", "")
                val savedAdminTake = json.optString("adminTake", "")
                val fileLocked = json.optBoolean("isLocked", false)
                val mergedLocked = existingState.isLocked || fileLocked
                val mergedLockedAt = if (mergedLocked) {
                    existingState.lockedAt
                        ?: json.optLong("lockedAt", 0L).takeIf { it > 0L }
                        ?: System.currentTimeMillis()
                } else null
                val mergedBatchId = json.optString("batchId", "").ifBlank { existingState.batchId }
                val mergedFixturesPosted = existingState.isFixturesPosted || json.optBoolean("isFixturesPosted", false)
                val mergedAllPicksShared = existingState.isAllPicksShared || json.optBoolean("isAllPicksShared", false) || type == "FP_ALL_PICKS_EXPORT"
                val mergedStandingsCalc = existingState.isStandingsCalculated || json.optBoolean("isStandingsCalculated", false) || type == "FP_STANDINGS_RESULTS_EXPORT"

                AdminSettings.restoreMatchweekState(
                    matchweek = targetMw,
                    snapshot = existingState.copy(
                        batchId = mergedBatchId,
                        isLocked = mergedLocked,
                        lockedAt = mergedLockedAt,
                        isAllPicksShared = mergedAllPicksShared,
                        isFixturesPosted = mergedFixturesPosted,
                        isStandingsCalculated = mergedStandingsCalc,
                        firstPrize = if (hasAnyPrize) resolvedP1 else existingState.firstPrize,
                        secondPrize = if (hasAnyPrize) resolvedP2 else existingState.secondPrize,
                        thirdPrize = if (hasAnyPrize) resolvedP3 else existingState.thirdPrize,
                        fourthPrize = if (hasAnyPrize) resolvedP4 else existingState.fourthPrize,
                        fifthPrize = if (hasAnyPrize) resolvedP5 else existingState.fifthPrize,
                        prizeMode = if (hasAnyPrize) resolvedPrizeMode else existingState.prizeMode,
                        entryFee = if (savedEntryFee.isNotBlank()) savedEntryFee else existingState.entryFee,
                        adminTake = if (savedAdminTake.isNotBlank()) savedAdminTake else existingState.adminTake
                    ),
                    selectMatchweek = true
                )
                restoredIsLocked = mergedLocked
            }

            val parts = mutableListOf<String>()
            if (restoredFixturesCount > 0) parts.add("$restoredFixturesCount fixtures")
            parts.add("$restoredCount predictions")
            if (restoredResultsCount > 0) parts.add("$restoredResultsCount results")
            val lockLabel = if (restoredIsLocked) "Locked" else "Unlocked"
            RestoreBackupResult(
                success = true,
                message = "Restored Game #$targetMw (${parts.joinToString(", ")} • $lockLabel)!",
                restoredPredictionsCount = restoredCount,
                restoredFixturesCount = restoredFixturesCount,
                restoredMatchweek = targetMw,
                restoredResultsCount = restoredResultsCount,
                restoredIsLocked = restoredIsLocked
            )
        } catch (e: Exception) {
            e.printStackTrace()
            RestoreBackupResult(false, "Restore error: ${e.message}")
        }
    }

    fun deleteBackup(context: Context, summary: PredictionBackupSummary): Boolean {
        return try {
            when {
                summary.filePath != null -> File(summary.filePath).delete()
                summary.contentUri != null -> context.contentResolver.delete(Uri.parse(summary.contentUri), null, null) > 0
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun getShareableUriForBackup(context: Context, summary: PredictionBackupSummary): Uri? {
        return try {
            when {
                summary.filePath != null -> {
                    val src = File(summary.filePath)
                    if (!src.exists()) return null
                    val cacheCopy = File(context.cacheDir, src.name)
                    src.copyTo(cacheCopy, overwrite = true)
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheCopy)
                }
                summary.contentUri != null -> {
                    val raw = context.contentResolver.openInputStream(Uri.parse(summary.contentUri))?.readBytes() ?: return null
                    val cacheCopy = File(context.cacheDir, summary.fileName)
                    cacheCopy.writeBytes(raw)
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheCopy)
                }
                else -> null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}

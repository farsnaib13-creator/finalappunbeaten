package com.example.footballpredict.util

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Verifies that imported predictions, all-picks, or standings payloads match the exact
 * fixtures loaded for a given Game Number — preventing mismatched data from being imported
 * even when the Game Number (`matchweek`) is identical.
 */
object MatchCompatibilityValidator {

    data class FixtureRef(
        val id: Int,
        val homeTeam: String,
        val awayTeam: String
    )

    fun normalizeTeam(name: String): String =
        name.trim().lowercase().replace(Regex("\\s+"), " ")

    fun isPlaceholderTeam(name: String): Boolean {
        val c = name.trim()
        return c.isEmpty() ||
            c.equals("Home", ignoreCase = true) ||
            c.equals("Away", ignoreCase = true)
    }

    fun computeSignature(fixtures: List<FixtureRef>): String {
        if (fixtures.isEmpty()) return ""
        val canonical = fixtures
            .sortedWith(
                compareBy<FixtureRef> { it.id }
                    .thenBy { normalizeTeam(it.homeTeam) }
                    .thenBy { normalizeTeam(it.awayTeam) }
            )
            .joinToString(";") { "${it.id}:${normalizeTeam(it.homeTeam)}|${normalizeTeam(it.awayTeam)}" }
        val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    /**
     * Returns `null` if the incoming [json] is compatible with [localFixtures],
     * or a clear user-facing error message explaining the match mismatch.
     */
    fun validatePayloadAgainstLocalFixtures(
        matchweek: Int,
        localFixtures: List<FixtureRef>,
        json: JSONObject,
        isFreshFixturesImport: Boolean = false
    ): String? {
        if (isFreshFixturesImport || localFixtures.isEmpty()) return null

        val localSig = computeSignature(localFixtures)
        val localById = localFixtures.associateBy { it.id }
        val localPairSet = localFixtures.map {
            normalizeTeam(it.homeTeam) to normalizeTeam(it.awayTeam)
        }.toSet()

        val incomingSig = json.optString("fixturesSignature", json.optString("fSig", "")).trim()
        if (incomingSig.isNotEmpty() && incomingSig != localSig) {
            return "Matches mismatch for Game #$matchweek! Even though the Game Number matches, the fixtures in this file are different from your loaded Game #$matchweek matches. Please import the matching Matches file first."
        }

        val incomingCount = json.optInt("fixturesCount", -1)
        if (incomingCount > 0 && incomingCount != localFixtures.size) {
            return "Matches mismatch for Game #$matchweek! Your Game #$matchweek has ${localFixtures.size} matches, but this file is for $incomingCount matches."
        }

        if (json.has("fixtures")) {
            val arr = json.optJSONArray("fixtures")
            if (arr != null && arr.length() > 0) {
                val incomingRefs = mutableListOf<FixtureRef>()
                for (i in 0 until arr.length()) {
                    val fObj = arr.optJSONObject(i) ?: continue
                    val id = fObj.optInt("id", fObj.optInt("fixtureId", 0))
                    val h = fObj.optString("homeTeamName", fObj.optString("home", ""))
                    val a = fObj.optString("awayTeamName", fObj.optString("away", ""))
                    incomingRefs.add(FixtureRef(id, h, a))
                }
                if (incomingRefs.isNotEmpty() && computeSignature(incomingRefs) != localSig) {
                    return "Matches mismatch for Game #$matchweek! The matches inside this file do not match your loaded Game #$matchweek fixtures."
                }
            }
        }

        val pickItems = extractAllPickItems(json)
        for (item in pickItems) {
            val fid = item.optInt("fixtureId", item.optInt("id", -1))
            val rawHome = item.optString("home", item.optString("h", "")).trim()
            val rawAway = item.optString("away", item.optString("a", "")).trim()

            if (fid > 0) {
                val localFix = localById[fid]
                    ?: return "Matches mismatch for Game #$matchweek! Imported picks reference match #$fid which is not in your loaded Game #$matchweek matches."
                val homeMismatch = !isPlaceholderTeam(rawHome) &&
                    normalizeTeam(rawHome) != normalizeTeam(localFix.homeTeam)
                val awayMismatch = !isPlaceholderTeam(rawAway) &&
                    normalizeTeam(rawAway) != normalizeTeam(localFix.awayTeam)
                if (homeMismatch || awayMismatch) {
                    return "Matches mismatch for Game #$matchweek! Imported '$rawHome vs $rawAway' does not match your loaded match '${localFix.homeTeam} vs ${localFix.awayTeam}'."
                }
            } else if (!isPlaceholderTeam(rawHome) && !isPlaceholderTeam(rawAway)) {
                if ((normalizeTeam(rawHome) to normalizeTeam(rawAway)) !in localPairSet) {
                    return "Matches mismatch for Game #$matchweek! Imported '$rawHome vs $rawAway' is not in your loaded Game #$matchweek matches."
                }
            }
        }

        if (json.has("results")) {
            val resultsArr = json.optJSONArray("results")
            if (resultsArr != null) {
                for (i in 0 until resultsArr.length()) {
                    val resObj = resultsArr.optJSONObject(i) ?: continue
                    val fid = resObj.optInt("fixtureId", resObj.optInt("id", -1))
                    val rawHome = resObj.optString("home", resObj.optString("homeTeamName", "")).trim()
                    val rawAway = resObj.optString("away", resObj.optString("awayTeamName", "")).trim()
                    if (fid > 0) {
                        val localFix = localById[fid]
                            ?: return "Matches mismatch for Game #$matchweek! Imported result references match #$fid which is not in your loaded Game #$matchweek matches."
                        val homeMismatch = !isPlaceholderTeam(rawHome) &&
                            normalizeTeam(rawHome) != normalizeTeam(localFix.homeTeam)
                        val awayMismatch = !isPlaceholderTeam(rawAway) &&
                            normalizeTeam(rawAway) != normalizeTeam(localFix.awayTeam)
                        if (homeMismatch || awayMismatch) {
                            return "Matches mismatch for Game #$matchweek! Imported result '$rawHome vs $rawAway' does not match '${localFix.homeTeam} vs ${localFix.awayTeam}'."
                        }
                    }
                }
            }
        }

        return null
    }

    private fun extractAllPickItems(json: JSONObject): List<JSONObject> {
        val result = mutableListOf<JSONObject>()

        fun collectFromArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                when {
                    obj.has("predictionsJson") -> {
                        val nested = obj.optJSONArray("predictionsJson")
                            ?: runCatching { JSONArray(obj.optString("predictionsJson", "[]")) }.getOrNull()
                        collectFromArray(nested)
                    }
                    obj.has("predictions") -> {
                        val nested = obj.optJSONArray("predictions")
                            ?: runCatching { JSONArray(obj.optString("predictions", "[]")) }.getOrNull()
                        collectFromArray(nested)
                    }
                    obj.has("p") -> collectFromArray(obj.optJSONArray("p"))
                    else -> result.add(obj)
                }
            }
        }

        if (json.has("allPredictions")) collectFromArray(json.optJSONArray("allPredictions"))
        if (json.has("predictions")) collectFromArray(json.optJSONArray("predictions"))
        if (json.has("p")) collectFromArray(json.optJSONArray("p"))
        return result
    }
}

package com.example.footballpredict.data.scoring

import android.util.LruCache
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicLong

/**
 * Thread-safe, memory-bounded LRU cache for parsed participant `predictionsJson` payloads.
 *
 * Keying strictly on the immutable JSON string guarantees automatic invalidation whenever
 * a participant's predictions change, while avoiding repeated `JSONArray` allocations during
 * LazyColumn scrolling, row expansion, head-to-head comparison, and live standings scoring.
 */
object PredictionJsonCache {

    data class RawPick(
        val fixtureId: Int,
        val home: String,
        val away: String,
        val homeScore: Int,
        val awayScore: Int
    )

    private const val MAX_ENTRIES = 1500
    private val cache = LruCache<String, List<RawPick>>(MAX_ENTRIES)
    private val parseCount = AtomicLong(0L)

    fun parse(predictionsJson: String?): List<RawPick> {
        if (predictionsJson.isNullOrBlank()) return emptyList()
        val trimmed = predictionsJson.trim()
        if (trimmed == "[]" || trimmed.length < 2) return emptyList()

        cache.get(trimmed)?.let { return it }

        val parsed = parseUncached(trimmed)
        cache.put(trimmed, parsed)
        return parsed
    }

    fun prewarm(jsonPayloads: Iterable<String>) {
        for (json in jsonPayloads) {
            parse(json)
        }
    }

    fun resolveHomeName(rawHome: String, fallbackHome: String?): String {
        return if (rawHome.isBlank() || rawHome.equals("Home", ignoreCase = true)) {
            fallbackHome?.takeIf { it.isNotBlank() } ?: "Home"
        } else {
            rawHome
        }
    }

    fun resolveAwayName(rawAway: String, fallbackAway: String?): String {
        return if (rawAway.isBlank() || rawAway.equals("Away", ignoreCase = true)) {
            fallbackAway?.takeIf { it.isNotBlank() } ?: "Away"
        } else {
            rawAway
        }
    }

    fun clear() {
        cache.evictAll()
        parseCount.set(0L)
    }

    internal fun totalParsesForTesting(): Long = parseCount.get()

    private fun parseUncached(json: String): List<RawPick> {
        parseCount.incrementAndGet()
        return try {
            val arr = JSONArray(json)
            val len = arr.length()
            if (len == 0) return emptyList()
            val list = ArrayList<RawPick>(len)
            for (i in 0 until len) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    RawPick(
                        fixtureId = obj.optInt("fixtureId", obj.optInt("id", -1)),
                        home = obj.optString("home", obj.optString("h", "")).trim(),
                        away = obj.optString("away", obj.optString("a", "")).trim(),
                        homeScore = obj.optInt("homeScore", obj.optInt("hs", 0)),
                        awayScore = obj.optInt("awayScore", obj.optInt("as", 0))
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}

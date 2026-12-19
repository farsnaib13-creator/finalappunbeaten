package com.example.footballpredict.admin.scoring

import com.example.footballpredict.admin.LeaderboardRow
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

data class PrizePools(
    val first: Int = 0,
    val second: Int = 0,
    val third: Int = 0,
    val fourth: Int = 0,
    val fifth: Int = 0
) {
    fun asList(): List<Int> = listOf(first, second, third, fourth, fifth)

    fun poolForRank(rank: Int): Int = when (rank) {
        1 -> first
        2 -> second
        3 -> third
        4 -> fourth
        5 -> fifth
        else -> 0
    }

    fun hasAnyPositivePrize(): Boolean =
        first > 0 || second > 0 || third > 0 || fourth > 0 || fifth > 0

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("first", first)
        put("second", second)
        put("third", third)
        put("fourth", fourth)
        put("fifth", fifth)
    }

    fun toCompactArray(): JSONArray = JSONArray().apply {
        put(first)
        put(second)
        put(third)
        put(fourth)
        put(fifth)
    }

    companion object {
        fun fromStrings(
            first: String,
            second: String,
            third: String,
            fourth: String = "",
            fifth: String = ""
        ): PrizePools = PrizePools(
            first = (first.trim().toIntOrNull() ?: 0).coerceAtLeast(0),
            second = (second.trim().toIntOrNull() ?: 0).coerceAtLeast(0),
            third = (third.trim().toIntOrNull() ?: 0).coerceAtLeast(0),
            fourth = (fourth.trim().toIntOrNull() ?: 0).coerceAtLeast(0),
            fifth = (fifth.trim().toIntOrNull() ?: 0).coerceAtLeast(0)
        )
    }
}

object PrizeCalculator {

    val leaderboardComparator: Comparator<LeaderboardRow> =
        compareByDescending<LeaderboardRow> { it.points }
            .thenByDescending { it.exact }
            .thenByDescending { it.margin }
            .thenByDescending { it.outcome }

    fun sortAndRankLeaderboard(rows: List<LeaderboardRow>): List<Pair<Int, LeaderboardRow>> {
        val sorted = rows.sortedWith(leaderboardComparator)
        val result = mutableListOf<Pair<Int, LeaderboardRow>>()
        var currentRank = 1
        sorted.forEachIndexed { index, item ->
            if (index > 0) {
                val prev = sorted[index - 1]
                val isTied = item.points == prev.points &&
                    item.exact == prev.exact &&
                    item.margin == prev.margin &&
                    item.outcome == prev.outcome
                if (isTied) {
                    result.add(result.last().first to item)
                } else {
                    currentRank = index + 1
                    result.add(currentRank to item)
                }
            } else {
                result.add(1 to item)
            }
        }
        return result
    }

    /**
     * Computes per-player payouts using absorbed-position prize splitting:
     * - Groups consecutive entries in [ranked] that share the same score/rank.
     * - If a tied group of k entries starts at 1-based position r, sums prizePool indices
     *   (r - 1) through (r + k - 2), treating out-of-bounds indices as 0.
     * - Divides that combined sum equally by k and rounds DOWN to 2 decimal places so total
     *   payouts never exceed the prize pool.
     * - Advances the position counter by k (skipping absorbed positions) for the next group.
     */
    fun computePrizeShares(
        ranked: List<Pair<Int, LeaderboardRow>>,
        pools: PrizePools
    ): Map<Int, Double> {
        val prizePool = pools.asList()
        val shares = mutableMapOf<Int, Double>()
        var i = 0
        var position = 1
        while (i < ranked.size) {
            val groupRank = ranked[i].first
            var j = i
            while (j < ranked.size && ranked[j].first == groupRank) {
                j++
            }
            val k = j - i
            var combinedSum = 0L
            for (idx in (position - 1)..(position + k - 2)) {
                if (idx in prizePool.indices) {
                    combinedSum += prizePool[idx].toLong()
                }
            }
            val payout = if (combinedSum > 0L && k > 0) {
                BigDecimal.valueOf(combinedSum)
                    .divide(BigDecimal.valueOf(k.toLong()), 2, RoundingMode.DOWN)
                    .toDouble()
            } else {
                0.0
            }
            shares[groupRank] = payout
            position += k
            i = j
        }
        return shares
    }

    fun formatAmount(amount: Double): String {
        return String.format(Locale.US, "%.2f", amount.coerceAtLeast(0.0))
    }

    fun ordinalRankLabel(rank: Int): String = when (rank) {
        1 -> "1st"
        2 -> "2nd"
        3 -> "3rd"
        4 -> "4th"
        5 -> "5th"
        else -> "${rank}th"
    }

    fun formatPrizeShareText(rank: Int, share: Double): String {
        if (share <= 0.0) return ""
        return "${formatAmount(share)} Nakfa (${ordinalRankLabel(rank)} Place Share)"
    }
}

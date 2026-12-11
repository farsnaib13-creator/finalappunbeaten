package com.example.footballpredict.admin.scoring

import com.example.footballpredict.admin.LeaderboardRow

data class PrizePools(
    val first: Int = 0,
    val second: Int = 0,
    val third: Int = 0,
    val fourth: Int = 0,
    val fifth: Int = 0
) {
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
     * Computes per-player integer Nakfa shares for ranks 1..5 using 1224 competition ranking:
     * all players tied at rank R split rank R's prize pool equally (pool[R] / countAtRank[R]).
     */
    fun computePrizeShares(
        ranked: List<Pair<Int, LeaderboardRow>>,
        pools: PrizePools
    ): Map<Int, Int> {
        val shares = mutableMapOf<Int, Int>()
        for (rank in 1..5) {
            val pool = pools.poolForRank(rank)
            val count = ranked.count { it.first == rank }
            shares[rank] = if (count > 0 && pool > 0) pool / count else 0
        }
        return shares
    }

    fun ordinalRankLabel(rank: Int): String = when (rank) {
        1 -> "1st"
        2 -> "2nd"
        3 -> "3rd"
        4 -> "4th"
        5 -> "5th"
        else -> "${rank}th"
    }

    fun formatPrizeShareText(rank: Int, share: Int): String {
        if (share <= 0) return ""
        return "$share Nakfa (${ordinalRankLabel(rank)} Place Share)"
    }
}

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
    val fifth: Int = 0,
    val mode: String = MODE_NAKFA,
    val firstDecimal: Double = first.toDouble(),
    val secondDecimal: Double = second.toDouble(),
    val thirdDecimal: Double = third.toDouble(),
    val fourthDecimal: Double = fourth.toDouble(),
    val fifthDecimal: Double = fifth.toDouble(),
    val adminTake: Double = 0.0,
    val totalCollected: Double = 0.0
) {
    val isPercentMode: Boolean
        get() = mode.equals(MODE_PERCENT, ignoreCase = true)

    fun asList(): List<Int> = listOf(first, second, third, fourth, fifth)

    fun asDecimalList(): List<Double> = listOf(
        firstDecimal,
        secondDecimal,
        thirdDecimal,
        fourthDecimal,
        fifthDecimal
    )

    fun totalDecimal(): Double = asDecimalList().sum()

    fun poolForRank(rank: Int): Int = when (rank) {
        1 -> first
        2 -> second
        3 -> third
        4 -> fourth
        5 -> fifth
        else -> 0
    }

    fun hasAnyPositivePrize(): Boolean = asDecimalList().any { it > 0.0 }

    /**
     * Gross Nakfa denominator used to convert player Nakfa tiers into user-facing percentages.
     * Accounts for total money collected (e.g. 50 Nfk × users entered) and admin take:
     * gross = max(totalCollected, sum(1st..5th) + adminTake).
     */
    fun grossPoolDenominatorBd(): BigDecimal {
        val prizesSumBd = asDecimalList().fold(BigDecimal.ZERO) { acc, v ->
            acc.add(BigDecimal.valueOf(v.coerceAtLeast(0.0)))
        }
        val takeBd = BigDecimal.valueOf(adminTake.coerceAtLeast(0.0))
        val allocatedGrossBd = prizesSumBd.add(takeBd)
        val collectedBd = BigDecimal.valueOf(totalCollected.coerceAtLeast(0.0))
        return if (collectedBd > allocatedGrossBd) collectedBd else allocatedGrossBd
    }

    fun grossPoolDenominator(): Double = grossPoolDenominatorBd().toDouble()

    /**
     * Net share available for players after subtracting Admin Take.
     * In NAKFA mode: (totalCollected - adminTake).coerceAtLeast(0.0).
     * In PERCENT mode: (100.0 - adminTake).coerceAtLeast(0.0).
     */
    fun availableForPlayers(): Double {
        val safeTake = adminTake.coerceAtLeast(0.0)
        return if (isPercentMode) {
            (100.0 - safeTake).coerceAtLeast(0.0)
        } else {
            (totalCollected.coerceAtLeast(0.0) - safeTake).coerceAtLeast(0.0)
        }
    }

    /**
     * Converts either Nakfa amounts or direct Percentage inputs into 5 tier percentage weights
     * (each 0.0..100.0) of the GROSS collected pool so the User App ONLY receives the users'
     * exact share percentages and NEVER receives admin take or Nakfa totals.
     */
    fun toPercentageWeights(): List<Double> {
        val raw = asDecimalList()
        val total = raw.sum()
        if (total <= 0.0) return listOf(0.0, 0.0, 0.0, 0.0, 0.0)
        if (isPercentMode) {
            return raw.map {
                BigDecimal.valueOf(it.coerceAtLeast(0.0))
                    .setScale(6, RoundingMode.HALF_UP)
                    .toDouble()
            }
        }
        val grossBd = grossPoolDenominatorBd()
        if (grossBd <= BigDecimal.ZERO) return listOf(0.0, 0.0, 0.0, 0.0, 0.0)
        val hundred = BigDecimal.valueOf(100L)
        return raw.map { v ->
            if (v <= 0.0) 0.0
            else BigDecimal.valueOf(v)
                .multiply(hundred)
                .divide(grossBd, 6, RoundingMode.HALF_UP)
                .toDouble()
        }
    }

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("first", first)
        put("second", second)
        put("third", third)
        put("fourth", fourth)
        put("fifth", fifth)
    }

    fun toPercentageJsonObject(): JSONObject {
        val weights = toPercentageWeights()
        return JSONObject().apply {
            put("first", weights[0])
            put("second", weights[1])
            put("third", weights[2])
            put("fourth", weights[3])
            put("fifth", weights[4])
        }
    }

    fun toCompactPercentageArray(): JSONArray {
        val weights = toPercentageWeights()
        return JSONArray().apply {
            weights.forEach { put(it) }
        }
    }

    fun toCompactArray(): JSONArray = JSONArray().apply {
        put(first)
        put(second)
        put(third)
        put(fourth)
        put(fifth)
    }

    companion object {
        const val MODE_NAKFA = "NAKFA"
        const val MODE_PERCENT = "PERCENT"
        const val DEFAULT_ENTRY_FEE_NAKFA = 50

        fun fromStrings(
            first: String,
            second: String,
            third: String,
            fourth: String = "",
            fifth: String = "",
            mode: String = MODE_NAKFA,
            adminTake: String = "",
            totalCollected: Double = 0.0
        ): PrizePools {
            val d1 = (first.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
            val d2 = (second.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
            val d3 = (third.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
            val d4 = (fourth.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
            val d5 = (fifth.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
            val dTake = (adminTake.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
            val normalizedMode = if (mode.equals(MODE_PERCENT, ignoreCase = true)) MODE_PERCENT else MODE_NAKFA
            return PrizePools(
                first = d1.toInt(),
                second = d2.toInt(),
                third = d3.toInt(),
                fourth = d4.toInt(),
                fifth = d5.toInt(),
                mode = normalizedMode,
                firstDecimal = d1,
                secondDecimal = d2,
                thirdDecimal = d3,
                fourthDecimal = d4,
                fifthDecimal = d5,
                adminTake = dTake,
                totalCollected = totalCollected.coerceAtLeast(0.0)
            )
        }
    }
}

object PrizeCalculator {

    val leaderboardComparator: Comparator<LeaderboardRow> =
        compareByDescending<LeaderboardRow> { it.points }
            .thenBy { it.username.lowercase(Locale.ROOT) }

    fun sortAndRankLeaderboard(rows: List<LeaderboardRow>): List<Pair<Int, LeaderboardRow>> {
        val sorted = rows.sortedWith(leaderboardComparator)
        val result = mutableListOf<Pair<Int, LeaderboardRow>>()
        var currentRank = 1
        sorted.forEachIndexed { index, item ->
            if (index > 0) {
                val prev = sorted[index - 1]
                val isTied = item.points == prev.points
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
     * Computes per-player payouts (in Nakfa when [pools.mode] is NAKFA, or in % when PERCENT)
     * using absorbed-position prize splitting, rounded DOWN to 2 decimal places.
     */
    fun computePrizeShares(
        ranked: List<Pair<Int, LeaderboardRow>>,
        pools: PrizePools
    ): Map<Int, Double> {
        val prizePool = pools.asDecimalList()
        return computeSharesFromTierValues(ranked, prizePool)
    }

    /**
     * Always computes per-player percentage shares (0..100%) using absorbed-position tie splitting.
     * In Nakfa mode, divides exact BigDecimal Nakfa totals directly so repeating-decimal pools
     * (e.g. 100/100/100 split 4 ways = 25%) never lose a cent from intermediate rounding.
     */
    fun computePercentageShares(
        ranked: List<Pair<Int, LeaderboardRow>>,
        pools: PrizePools
    ): Map<Int, Double> {
        val raw = pools.asDecimalList()
        if (pools.isPercentMode) {
            return computeSharesFromTierValues(ranked, raw)
        }
        val grossBd = pools.grossPoolDenominatorBd()
        if (raw.sum() <= 0.0 || grossBd <= BigDecimal.ZERO) {
            return ranked.associate { it.first to 0.0 }
        }
        val hundred = BigDecimal.valueOf(100L)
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
            var combinedNakfa = BigDecimal.ZERO
            for (idx in (position - 1)..(position + k - 2)) {
                if (idx in raw.indices && raw[idx] > 0.0) {
                    combinedNakfa = combinedNakfa.add(BigDecimal.valueOf(raw[idx]))
                }
            }
            val payoutPct = if (combinedNakfa > BigDecimal.ZERO && k > 0) {
                combinedNakfa
                    .multiply(hundred)
                    .divide(grossBd.multiply(BigDecimal.valueOf(k.toLong())), 2, RoundingMode.DOWN)
                    .toDouble()
            } else {
                0.0
            }
            shares[groupRank] = payoutPct
            position += k
            i = j
        }
        return shares
    }

    private fun computeSharesFromTierValues(
        ranked: List<Pair<Int, LeaderboardRow>>,
        tierValues: List<Double>
    ): Map<Int, Double> {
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
            var combinedSum = BigDecimal.ZERO
            for (idx in (position - 1)..(position + k - 2)) {
                if (idx in tierValues.indices && tierValues[idx] > 0.0) {
                    combinedSum = combinedSum.add(BigDecimal.valueOf(tierValues[idx]))
                }
            }
            val payout = if (combinedSum > BigDecimal.ZERO && k > 0) {
                combinedSum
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

    /**
     * Formats a Nakfa pool total cleanly: whole numbers omit decimals ("1000 Nfk"),
     * fractional amounts preserve 2 decimal places ("1000.50 Nfk").
     */
    fun formatNakfaCompact(amount: Double): String {
        val safe = amount.coerceAtLeast(0.0)
        val scaled = BigDecimal.valueOf(safe).setScale(2, RoundingMode.HALF_UP)
        val isWhole = scaled.stripTrailingZeros().scale() <= 0
        return if (isWhole) {
            "${scaled.toBigInteger()} Nfk"
        } else {
            "${scaled.toPlainString()} Nfk"
        }
    }

    fun formatPercent(percent: Double): String {
        val safe = percent.coerceAtLeast(0.0)
        val scaled = BigDecimal.valueOf(safe).setScale(2, RoundingMode.DOWN).stripTrailingZeros()
        return "${scaled.toPlainString()}%"
    }

    fun formatShareBadge(share: Double, isPercentMode: Boolean): String {
        if (share <= 0.0) return ""
        return if (isPercentMode) formatPercent(share) else "${formatAmount(share)} Nfk"
    }

    fun ordinalRankLabel(rank: Int): String = when (rank) {
        1 -> "1st"
        2 -> "2nd"
        3 -> "3rd"
        4 -> "4th"
        5 -> "5th"
        else -> "${rank}th"
    }

    fun formatPrizeShareText(rank: Int, share: Double, isPercentMode: Boolean = false): String {
        if (share <= 0.0) return ""
        return if (isPercentMode) {
            "${formatPercent(share)} (${ordinalRankLabel(rank)} Place Share)"
        } else {
            "${formatAmount(share)} Nakfa (${ordinalRankLabel(rank)} Place Share)"
        }
    }
}

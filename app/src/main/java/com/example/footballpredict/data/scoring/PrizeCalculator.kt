package com.example.footballpredict.data.scoring

import com.example.footballpredict.data.db.LeaderboardEntity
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
    val percentWeights: List<Double>? = null
) {
    fun asList(): List<Int> = listOf(first, second, third, fourth, fifth)

    fun hasAnyPositivePrize(): Boolean =
        (percentWeights?.any { it > 0.0 } == true) ||
            first > 0 || second > 0 || third > 0 || fourth > 0 || fifth > 0

    /**
     * Always resolves to 5 tier percentage weights (0..100%) so the User App displays
     * percentage shares ONLY without exposing any total Nakfa pool.
     */
    fun effectivePercentageWeights(): List<Double> {
        val explicit = percentWeights
        if (explicit != null && explicit.any { it > 0.0 }) {
            return List(5) { idx -> explicit.getOrNull(idx)?.coerceAtLeast(0.0) ?: 0.0 }
        }
        val raw = asList()
        val total = raw.sum()
        if (total <= 0) return listOf(0.0, 0.0, 0.0, 0.0, 0.0)
        val totalBd = BigDecimal.valueOf(total.toLong())
        val hundred = BigDecimal.valueOf(100L)
        return raw.map { v ->
            if (v <= 0) 0.0
            else BigDecimal.valueOf(v.toLong())
                .multiply(hundred)
                .divide(totalBd, 6, RoundingMode.HALF_UP)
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
        val weights = effectivePercentageWeights()
        return JSONObject().apply {
            put("first", weights[0])
            put("second", weights[1])
            put("third", weights[2])
            put("fourth", weights[3])
            put("fifth", weights[4])
        }
    }

    fun toCompactPercentageArray(): JSONArray {
        val weights = effectivePercentageWeights()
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

    fun serialize(): String {
        val weights = percentWeights
        return if (weights != null && weights.any { it > 0.0 }) {
            "PCT:" + List(5) { idx -> weights.getOrNull(idx) ?: 0.0 }.joinToString(",")
        } else {
            "$first,$second,$third,$fourth,$fifth"
        }
    }

    companion object {
        fun fromPercentages(
            first: Double = 0.0,
            second: Double = 0.0,
            third: Double = 0.0,
            fourth: Double = 0.0,
            fifth: Double = 0.0
        ): PrizePools = PrizePools(
            percentWeights = listOf(
                first.coerceAtLeast(0.0),
                second.coerceAtLeast(0.0),
                third.coerceAtLeast(0.0),
                fourth.coerceAtLeast(0.0),
                fifth.coerceAtLeast(0.0)
            )
        )

        fun deserialize(raw: String?): PrizePools {
            if (raw.isNullOrBlank()) return PrizePools()
            if (raw.startsWith("PCT:")) {
                val parts = raw.removePrefix("PCT:").split(",")
                return PrizePools(
                    percentWeights = List(5) { idx ->
                        (parts.getOrNull(idx)?.trim()?.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                    }
                )
            }
            val parts = raw.split(",")
            return PrizePools(
                first = (parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0),
                second = (parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0),
                third = (parts.getOrNull(2)?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0),
                fourth = (parts.getOrNull(3)?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0),
                fifth = (parts.getOrNull(4)?.trim()?.toIntOrNull() ?: 0).coerceAtLeast(0)
            )
        }

        fun fromPayloadJson(json: JSONObject): PrizePools? {
            val pctObj = json.optJSONObject("prizePercent")
            if (pctObj != null) {
                return fromPercentages(
                    first = pctObj.optDouble("first", 0.0),
                    second = pctObj.optDouble("second", 0.0),
                    third = pctObj.optDouble("third", 0.0),
                    fourth = pctObj.optDouble("fourth", 0.0),
                    fifth = pctObj.optDouble("fifth", 0.0)
                )
            }
            val pctArr = json.optJSONArray("ppPct")
            if (pctArr != null && pctArr.length() > 0) {
                return fromPercentages(
                    first = pctArr.optDouble(0, 0.0),
                    second = pctArr.optDouble(1, 0.0),
                    third = pctArr.optDouble(2, 0.0),
                    fourth = pctArr.optDouble(3, 0.0),
                    fifth = pctArr.optDouble(4, 0.0)
                )
            }
            val poolObj = json.optJSONObject("prizePool")
            if (poolObj != null) {
                val legacy = PrizePools(
                    first = poolObj.optInt("first", 0).coerceAtLeast(0),
                    second = poolObj.optInt("second", 0).coerceAtLeast(0),
                    third = poolObj.optInt("third", 0).coerceAtLeast(0),
                    fourth = poolObj.optInt("fourth", 0).coerceAtLeast(0),
                    fifth = poolObj.optInt("fifth", 0).coerceAtLeast(0)
                )
                return PrizePools(
                    first = legacy.first,
                    second = legacy.second,
                    third = legacy.third,
                    fourth = legacy.fourth,
                    fifth = legacy.fifth,
                    percentWeights = legacy.effectivePercentageWeights()
                )
            }
            val ppArr = json.optJSONArray("pp")
            if (ppArr != null && ppArr.length() > 0) {
                val legacy = PrizePools(
                    first = ppArr.optInt(0, 0).coerceAtLeast(0),
                    second = ppArr.optInt(1, 0).coerceAtLeast(0),
                    third = ppArr.optInt(2, 0).coerceAtLeast(0),
                    fourth = ppArr.optInt(3, 0).coerceAtLeast(0),
                    fifth = ppArr.optInt(4, 0).coerceAtLeast(0)
                )
                return PrizePools(
                    first = legacy.first,
                    second = legacy.second,
                    third = legacy.third,
                    fourth = legacy.fourth,
                    fifth = legacy.fifth,
                    percentWeights = legacy.effectivePercentageWeights()
                )
            }
            return null
        }
    }
}

object PrizeCalculator {

    val leaderboardComparator: Comparator<LeaderboardEntity> =
        compareByDescending<LeaderboardEntity> { it.points }
            .thenByDescending { it.exactScores }
            .thenByDescending { it.marginScores }
            .thenByDescending { it.outcomeScores }
            .thenBy { it.username.lowercase(Locale.ROOT) }

    fun sortAndRankLeaderboard(rows: List<LeaderboardEntity>): List<Pair<Int, LeaderboardEntity>> {
        val sorted = rows.sortedWith(leaderboardComparator)
        val result = mutableListOf<Pair<Int, LeaderboardEntity>>()
        var currentRank = 1
        sorted.forEachIndexed { index, item ->
            if (index > 0) {
                val prev = sorted[index - 1]
                val isTied = item.points == prev.points &&
                    item.exactScores == prev.exactScores &&
                    item.marginScores == prev.marginScores &&
                    item.outcomeScores == prev.outcomeScores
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
     * Computes per-player payouts using absorbed-position prize splitting on integer tiers.
     */
    fun computePrizeShares(
        ranked: List<Pair<Int, LeaderboardEntity>>,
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

    private val ROUNDING_SNAP_EPSILON = BigDecimal("0.00005")
    private val ONE_CENT = BigDecimal("0.01")

    /**
     * Divides [combined] by [divisor] and floors to 2 decimal places, snapping up by 0.01
     * ONLY when within 0.00005 of an exact cent (recovering exact fractions like 99.9999/4 = 25%
     * without ever rounding true repeating fractions like 100/3 = 33.33% up past 100%).
     */
    private fun roundDownPercentShare(combined: BigDecimal, divisor: Int): Double {
        if (combined <= BigDecimal.ZERO || divisor <= 0) return 0.0
        val exact = combined.divide(BigDecimal.valueOf(divisor.toLong()), 8, RoundingMode.HALF_UP)
        val floored = exact.setScale(2, RoundingMode.DOWN)
        val nextCent = floored.add(ONE_CENT)
        return if (nextCent.subtract(exact) <= ROUNDING_SNAP_EPSILON) {
            nextCent.toDouble()
        } else {
            floored.toDouble()
        }
    }

    /**
     * Computes per-player percentage shares (0..100%) using absorbed-position tie splitting,
     * rounded DOWN to 2 decimal places so total shares never exceed 100%.
     */
    fun computePercentageShares(
        ranked: List<Pair<Int, LeaderboardEntity>>,
        pools: PrizePools
    ): Map<Int, Double> {
        val weights = pools.effectivePercentageWeights()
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
            var combinedPct = BigDecimal.ZERO
            for (idx in (position - 1)..(position + k - 2)) {
                if (idx in weights.indices && weights[idx] > 0.0) {
                    combinedPct = combinedPct.add(BigDecimal.valueOf(weights[idx]))
                }
            }
            val pctShare = roundDownPercentShare(combinedPct, k)
            shares[groupRank] = pctShare
            position += k
            i = j
        }
        return shares
    }

    fun formatAmount(amount: Double): String {
        return String.format(Locale.US, "%.2f", amount.coerceAtLeast(0.0))
    }

    fun formatPercent(percent: Double): String {
        val safe = percent.coerceAtLeast(0.0)
        val scaled = BigDecimal.valueOf(safe).setScale(2, RoundingMode.DOWN).stripTrailingZeros()
        return "${scaled.toPlainString()}%"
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
        return "${formatPercent(share)} (${ordinalRankLabel(rank)} Place Share)"
    }

    /**
     * Computes a structured 1st..5th prize tier breakdown strictly following the 1224
     * absorbed-position tie-splitting rule, converting Nakfa pools to percentages automatically.
     * Never exposes Nakfa totals.
     */
    fun computeTierDistributions(
        ranked: List<Pair<Int, LeaderboardEntity>>,
        pools: PrizePools
    ): List<PrizeTierDistribution> {
        val weights = pools.effectivePercentageWeights()
        if (weights.none { it > 0.0 }) return emptyList()

        // Map each 1-based slot index (1..5) to its owning group (if ranked players exist)
        data class GroupSpan(
            val groupRank: Int,
            val startPos: Int,
            val endPos: Int,
            val perPlayerPercent: Double,
            val combinedBasePercent: Double,
            val absorbedPositions: List<Int>,
            val players: List<LeaderboardEntity>
        )

        val spansByRank = mutableMapOf<Int, GroupSpan>()
        val absorbedSlotOwner = mutableMapOf<Int, Int>() // slotPos (2..5) -> owning groupRank

        var i = 0
        var position = 1
        while (i < ranked.size && position <= 5) {
            val groupRank = ranked[i].first
            var j = i
            while (j < ranked.size && ranked[j].first == groupRank) {
                j++
            }
            val k = j - i
            val playersInGroup = ranked.subList(i, j).map { it.second }
            val startPos = position
            val endPos = position + k - 1

            var combinedPct = BigDecimal.ZERO
            val absorbed = mutableListOf<Int>()
            for (slot in startPos..endPos) {
                val idx = slot - 1
                if (idx in weights.indices && weights[idx] > 0.0) {
                    combinedPct = combinedPct.add(BigDecimal.valueOf(weights[idx]))
                    absorbed.add(slot)
                }
            }
            val perPlayerPct = roundDownPercentShare(combinedPct, k)

            if (startPos in 1..5) {
                spansByRank[startPos] = GroupSpan(
                    groupRank = groupRank,
                    startPos = startPos,
                    endPos = endPos,
                    perPlayerPercent = perPlayerPct,
                    combinedBasePercent = roundDownPercentShare(combinedPct, 1),
                    absorbedPositions = absorbed,
                    players = playersInGroup
                )
                for (slot in (startPos + 1)..minOf(endPos, 5)) {
                    absorbedSlotOwner[slot] = groupRank
                }
            }

            position += k
            i = j
        }

        val distributions = mutableListOf<PrizeTierDistribution>()
        for (tier in 1..5) {
            val baseWeight = weights[tier - 1]
            if (baseWeight <= 0.0) continue

            val span = spansByRank[tier]
            val ownerRank = absorbedSlotOwner[tier]

            when {
                span != null -> {
                    distributions.add(
                        PrizeTierDistribution(
                            tierRank = tier,
                            basePercent = BigDecimal.valueOf(baseWeight).setScale(2, RoundingMode.HALF_UP).toDouble(),
                            effectivePerPlayerPercent = span.perPlayerPercent,
                            combinedPercent = span.combinedBasePercent,
                            tiedCount = span.players.size,
                            absorbedPositions = span.absorbedPositions,
                            absorbedIntoRank = null,
                            players = span.players
                        )
                    )
                }
                ownerRank != null -> {
                    distributions.add(
                        PrizeTierDistribution(
                            tierRank = tier,
                            basePercent = BigDecimal.valueOf(baseWeight).setScale(2, RoundingMode.HALF_UP).toDouble(),
                            effectivePerPlayerPercent = 0.0,
                            combinedPercent = 0.0,
                            tiedCount = 0,
                            absorbedPositions = emptyList(),
                            absorbedIntoRank = ownerRank,
                            players = emptyList()
                        )
                    )
                }
                else -> {
                    // No ranked player occupies this tier yet — display its base percentage share
                    val baseRounded = BigDecimal.valueOf(baseWeight).setScale(2, RoundingMode.DOWN).toDouble()
                    distributions.add(
                        PrizeTierDistribution(
                            tierRank = tier,
                            basePercent = BigDecimal.valueOf(baseWeight).setScale(2, RoundingMode.HALF_UP).toDouble(),
                            effectivePerPlayerPercent = baseRounded,
                            combinedPercent = baseRounded,
                            tiedCount = 0,
                            absorbedPositions = listOf(tier),
                            absorbedIntoRank = null,
                            players = emptyList()
                        )
                    )
                }
            }
        }
        return distributions
    }
}

data class PrizeTierDistribution(
    val tierRank: Int,
    val basePercent: Double,
    val effectivePerPlayerPercent: Double,
    val combinedPercent: Double,
    val tiedCount: Int,
    val absorbedPositions: List<Int>,
    val absorbedIntoRank: Int?,
    val players: List<LeaderboardEntity>
) {
    val isTied: Boolean get() = tiedCount > 1
    val isAbsorbed: Boolean get() = absorbedIntoRank != null
}

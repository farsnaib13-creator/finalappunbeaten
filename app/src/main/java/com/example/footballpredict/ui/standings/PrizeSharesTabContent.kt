package com.example.footballpredict.ui.standings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.footballpredict.R
import com.example.footballpredict.data.db.LeaderboardEntity
import com.example.footballpredict.data.scoring.PrizeCalculator
import com.example.footballpredict.data.scoring.PrizePools
import com.example.footballpredict.data.scoring.PrizeTierDistribution

private val TierGold = Color(0xFFF59E0B)
private val TierSilver = Color(0xFF94A3B8)
private val TierBronze = Color(0xFFCD7F32)
private val TierEmerald = Color(0xFF10B981)
private val TierSky = Color(0xFF0EA5E9)

private fun tierAccentColor(rank: Int): Color = when (rank) {
    1 -> TierGold
    2 -> TierSilver
    3 -> TierBronze
    4 -> TierEmerald
    else -> TierSky
}

private fun tierBadgeForeground(rank: Int): Color = when (rank) {
    1, 2 -> Color(0xFF0F172A)
    else -> Color.White
}

/**
 * Compact, high-contrast live Prize Shares label strip displayed at the top of User Standings.
 * Shows the exact percentage share each place (1st..5th) gets in the current standings state
 * under the 1224 absorbed-position tie-splitting rule, converting Nakfa pools to % automatically
 * without ever exposing Nakfa totals.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StandingsLivePrizeSharesBanner(
    activePrizePools: PrizePools,
    allRankedLeaderboard: List<Pair<Int, LeaderboardEntity>>,
    modifier: Modifier = Modifier
) {
    val distributions = remember(allRankedLeaderboard, activePrizePools) {
        PrizeCalculator.computeTierDistributions(allRankedLeaderboard, activePrizePools)
    }
    if (!activePrizePools.hasAnyPositivePrize() || distributions.isEmpty()) return

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val bannerBrush = if (isDark) {
        Brush.linearGradient(
            colors = listOf(Color(0xFF132A1E), Color(0xFF0F2636))
        )
    } else {
        Brush.linearGradient(
            colors = listOf(Color(0xFF064E3B), Color(0xFF0F766E))
        )
    }
    val pctHighlight = Color(0xFF6EE7B7)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("standings_live_prize_labels_card"),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, TierGold.copy(alpha = 0.35f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(bannerBrush)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Title Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = TierGold.copy(alpha = 0.22f),
                        shape = CircleShape,
                        modifier = Modifier.size(26.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.EmojiEvents,
                                contentDescription = stringResource(R.string.prize_shares_live_banner_title),
                                tint = Color(0xFFFDE68A),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.prize_shares_live_banner_title),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.6.sp,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = stringResource(R.string.prize_shares_rule_badge),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFDE68A),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Proportional visual split bar (live active tiers)
            val barTiers = distributions.filter { !it.isAbsorbed && it.combinedPercent > 0.0 }
            val barSum = barTiers.sumOf { it.combinedPercent }.coerceAtLeast(1.0)
            if (barTiers.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.14f)),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    barTiers.forEach { dist ->
                        val weight = (dist.combinedPercent / barSum).toFloat().coerceAtLeast(0.05f)
                        Box(
                            modifier = Modifier
                                .weight(weight)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(tierAccentColor(dist.tierRank))
                        )
                    }
                }
            }

            // Live Prize Share Labels (1st .. 5th)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                distributions.forEach { dist ->
                    LivePrizeTierLabelPill(
                        distribution = dist,
                        pctHighlight = pctHighlight
                    )
                }
            }
        }
    }
}

@Composable
private fun LivePrizeTierLabelPill(
    distribution: PrizeTierDistribution,
    pctHighlight: Color
) {
    val accent = tierAccentColor(distribution.tierRank)
    val badgeFg = tierBadgeForeground(distribution.tierRank)
    val ordinal = PrizeCalculator.ordinalRankLabel(distribution.tierRank)

    if (distribution.isAbsorbed) {
        Surface(
            color = Color.White.copy(alpha = 0.08f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            modifier = Modifier.testTag("standings_prize_tier_absorbed_${distribution.tierRank}")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = ordinal,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = stringResource(
                        R.string.prize_shares_absorbed_short,
                        distribution.absorbedIntoRank ?: 1
                    ),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        return
    }

    Surface(
        color = Color.White.copy(alpha = 0.13f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.75f)),
        modifier = Modifier.testTag("standings_prize_tier_card_${distribution.tierRank}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                color = accent,
                shape = CircleShape,
                modifier = Modifier.size(22.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = ordinal,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = badgeFg,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Column {
                Text(
                    text = PrizeCalculator.formatPercent(distribution.effectivePerPlayerPercent),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = pctHighlight,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("standings_prize_tier_pct_${distribution.tierRank}")
                )
                if (distribution.isTied) {
                    Text(
                        text = stringResource(R.string.prize_shares_tied_each, distribution.tiedCount),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFDE68A),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.testTag("standings_prize_tier_tie_note_${distribution.tierRank}")
                    )
                }
            }
        }
    }
}

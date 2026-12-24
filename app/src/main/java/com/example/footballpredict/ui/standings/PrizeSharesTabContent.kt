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
import com.example.footballpredict.data.scoring.PrizeCalculator
import com.example.footballpredict.data.scoring.PrizePools
import com.example.footballpredict.data.settings.AppStrings
import java.math.BigDecimal
import java.math.RoundingMode

private val TierGold = Color(0xFFFFD700)
private val TierSilver = Color(0xFFC0C0C0)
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

private data class AdminBasePrizeTier(
    val rank: Int,
    val percent: Double
)

private fun formatBaseTierPercent(percent: Double): String {
    val safe = percent.coerceAtLeast(0.0)
    val scaled = BigDecimal.valueOf(safe).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
    return "${scaled.toPlainString()}%"
}

/**
 * Compact Prize Shares banner displayed at the top of User Standings.
 * Shows ONLY the base 1st–5th percentage shares configured by the Admin
 * (automatically converting Nakfa pools to percentages without ever exposing Nakfa totals,
 * and without live tie-splitting/division here — earned shares appear next to each winner's points).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StandingsAdminPrizeSharesBanner(
    activePrizePools: PrizePools,
    modifier: Modifier = Modifier
) {
    val tiers = remember(activePrizePools) {
        if (!activePrizePools.hasAnyPositivePrize()) {
            emptyList()
        } else {
            activePrizePools.effectivePercentageWeights()
                .mapIndexedNotNull { idx, weight ->
                    if (weight > 0.0) AdminBasePrizeTier(rank = idx + 1, percent = weight) else null
                }
        }
    }
    if (tiers.isEmpty()) return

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
            .testTag("standings_prize_shares_card"),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, TierGold.copy(alpha = 0.4f)),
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
                                contentDescription = AppStrings.get("prize_shares_banner_title"),
                                tint = Color(0xFFFDE68A),
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    Text(
                        text = AppStrings.get("prize_shares_banner_title"),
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
                        text = AppStrings.get("prize_shares_pool_badge"),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFDE68A),
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Proportional visual bar for Admin's 1st–5th shares
            val barSum = tiers.sumOf { it.percent }.coerceAtLeast(1.0)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.14f)),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                tiers.forEach { tier ->
                    val weight = (tier.percent / barSum).toFloat().coerceAtLeast(0.05f)
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(tierAccentColor(tier.rank))
                    )
                }
            }

            // Admin Base Prize Share Labels (1st .. 5th)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tiers.forEach { tier ->
                    AdminBasePrizeTierPill(
                        tier = tier,
                        pctHighlight = pctHighlight
                    )
                }
            }
        }
    }
}

@Composable
private fun AdminBasePrizeTierPill(
    tier: AdminBasePrizeTier,
    pctHighlight: Color
) {
    val accent = tierAccentColor(tier.rank)
    val badgeFg = tierBadgeForeground(tier.rank)
    val ordinal = PrizeCalculator.ordinalRankLabel(tier.rank)

    Surface(
        color = Color.White.copy(alpha = 0.13f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.75f)),
        modifier = Modifier.testTag("standings_prize_tier_card_${tier.rank}")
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
            Text(
                text = formatBaseTierPercent(tier.percent),
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = pctHighlight,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.testTag("standings_prize_tier_pct_${tier.rank}")
            )
        }
    }
}

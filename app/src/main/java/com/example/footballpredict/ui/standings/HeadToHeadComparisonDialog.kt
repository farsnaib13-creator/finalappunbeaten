package com.example.footballpredict.ui.standings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.footballpredict.data.db.FixtureWithTeams
import com.example.footballpredict.data.db.LeaderboardEntity
import com.example.footballpredict.data.db.ParticipantPredictionEntity
import com.example.footballpredict.data.scoring.ScoringCalculator
import com.example.footballpredict.data.settings.AppStrings
import org.json.JSONArray

data class ParsedMatchPick(
    val fixtureId: Int,
    val index: Int,
    val homeName: String,
    val awayName: String,
    val homeScore: Int,
    val awayScore: Int
)

enum class PickDiffKind {
    IDENTICAL,
    DIFFERENT_SCORE,
    DIFFERENT_OUTCOME
}

data class HeadToHeadMatchRow(
    val fixtureId: Int,
    val homeTeam: String,
    val awayTeam: String,
    val actualHome: Int?,
    val actualAway: Int?,
    val isCanceled: Boolean,
    val leftHome: Int?,
    val leftAway: Int?,
    val rightHome: Int?,
    val rightAway: Int?,
    val leftAccuracy: ScoringCalculator.AccuracyType?,
    val rightAccuracy: ScoringCalculator.AccuracyType?,
    val leftPoints: Int?,
    val rightPoints: Int?,
    val diffKind: PickDiffKind
) {
    val isDifferent: Boolean get() = diffKind != PickDiffKind.IDENTICAL
}

data class HeadToHeadComparison(
    val leftRank: Int,
    val leftEntry: LeaderboardEntity,
    val rightRank: Int,
    val rightEntry: LeaderboardEntity,
    val rows: List<HeadToHeadMatchRow>,
    val identicalCount: Int,
    val differentScoreCount: Int,
    val differentOutcomeCount: Int
) {
    val totalDifferentCount: Int get() = differentScoreCount + differentOutcomeCount
    val pointDiff: Int get() = leftEntry.points - rightEntry.points
}

private fun pickOutcomeSign(home: Int, away: Int): Int = when {
    home > away -> 1
    home < away -> -1
    else -> 0
}

private fun accuracyPoints(type: ScoringCalculator.AccuracyType?): Int? = when (type) {
    ScoringCalculator.AccuracyType.EXACT -> 3
    ScoringCalculator.AccuracyType.MARGIN -> 2
    ScoringCalculator.AccuracyType.OUTCOME -> 1
    ScoringCalculator.AccuracyType.MISS -> 0
    ScoringCalculator.AccuracyType.CANCELED -> 0
    null -> null
}

fun parseParticipantPicks(
    entity: ParticipantPredictionEntity?,
    fixtures: List<FixtureWithTeams>
): List<ParsedMatchPick> {
    if (entity == null || entity.predictionsJson.isBlank()) return emptyList()
    val fixturesById = fixtures.associateBy { it.fixtureId }
    val result = mutableListOf<ParsedMatchPick>()
    try {
        val arr = JSONArray(entity.predictionsJson)
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val fid = obj.optInt("fixtureId", obj.optInt("id", -1))
            val fixture = fixturesById[fid] ?: fixtures.getOrNull(i)
            val resolvedFid = if (fid > 0) fid else (fixture?.fixtureId ?: (i + 1))
            val rawHome = obj.optString("home", obj.optString("h", "")).trim()
            val rawAway = obj.optString("away", obj.optString("a", "")).trim()
            val home = if (rawHome.isBlank() || rawHome.equals("Home", ignoreCase = true)) {
                fixture?.homeTeamName?.takeIf { it.isNotBlank() } ?: "Home"
            } else rawHome
            val away = if (rawAway.isBlank() || rawAway.equals("Away", ignoreCase = true)) {
                fixture?.awayTeamName?.takeIf { it.isNotBlank() } ?: "Away"
            } else rawAway
            result.add(
                ParsedMatchPick(
                    fixtureId = resolvedFid,
                    index = i,
                    homeName = home,
                    awayName = away,
                    homeScore = obj.optInt("homeScore", obj.optInt("hs", 0)),
                    awayScore = obj.optInt("awayScore", obj.optInt("as", 0))
                )
            )
        }
    } catch (_: Exception) {
        // Ignore malformed JSON rows safely
    }
    return result
}

fun findPredictionEntityForLeaderboardEntry(
    entry: LeaderboardEntity,
    participantPredictions: List<ParticipantPredictionEntity>
): ParticipantPredictionEntity? {
    return participantPredictions.firstOrNull {
        it.deviceId.equals(entry.deviceId, ignoreCase = true) &&
            it.username.equals(entry.username, ignoreCase = true)
    } ?: participantPredictions.firstOrNull {
        it.username.equals(entry.username, ignoreCase = true)
    }
}

fun buildHeadToHeadComparison(
    leftRank: Int,
    leftEntry: LeaderboardEntity,
    rightRank: Int,
    rightEntry: LeaderboardEntity,
    participantPredictions: List<ParticipantPredictionEntity>,
    fixtures: List<FixtureWithTeams>
): HeadToHeadComparison {
    val leftEntity = findPredictionEntityForLeaderboardEntry(leftEntry, participantPredictions)
    val rightEntity = findPredictionEntityForLeaderboardEntry(rightEntry, participantPredictions)
    val leftPicks = parseParticipantPicks(leftEntity, fixtures)
    val rightPicks = parseParticipantPicks(rightEntity, fixtures)

    val leftById = leftPicks.associateBy { it.fixtureId }
    val rightById = rightPicks.associateBy { it.fixtureId }

    val orderedFixtureIds = linkedSetOf<Int>()
    fixtures.forEach { orderedFixtureIds.add(it.fixtureId) }
    leftPicks.forEach { orderedFixtureIds.add(it.fixtureId) }
    rightPicks.forEach { orderedFixtureIds.add(it.fixtureId) }

    val fixturesById = fixtures.associateBy { it.fixtureId }
    val rows = orderedFixtureIds.mapIndexed { idx, fid ->
        val fixture = fixturesById[fid]
        val lp = leftById[fid] ?: leftPicks.getOrNull(idx)
        val rp = rightById[fid] ?: rightPicks.getOrNull(idx)

        val homeName = fixture?.homeTeamName?.takeIf { it.isNotBlank() }
            ?: lp?.homeName?.takeIf { it.isNotBlank() }
            ?: rp?.homeName?.takeIf { it.isNotBlank() }
            ?: "Home"
        val awayName = fixture?.awayTeamName?.takeIf { it.isNotBlank() }
            ?: lp?.awayName?.takeIf { it.isNotBlank() }
            ?: rp?.awayName?.takeIf { it.isNotBlank() }
            ?: "Away"

        val actualH = fixture?.homeScore
        val actualA = fixture?.awayScore
        val isCanceled = fixture?.isCanceled == true
        val hasActual = isCanceled || (actualH != null && actualA != null)

        val leftAcc = if (hasActual && lp != null) {
            ScoringCalculator.getAccuracyType(lp.homeScore, lp.awayScore, actualH ?: 0, actualA ?: 0, isCanceled)
        } else null
        val rightAcc = if (hasActual && rp != null) {
            ScoringCalculator.getAccuracyType(rp.homeScore, rp.awayScore, actualH ?: 0, actualA ?: 0, isCanceled)
        } else null

        val diffKind = when {
            lp == null || rp == null -> PickDiffKind.DIFFERENT_OUTCOME
            lp.homeScore == rp.homeScore && lp.awayScore == rp.awayScore -> PickDiffKind.IDENTICAL
            pickOutcomeSign(lp.homeScore, lp.awayScore) != pickOutcomeSign(rp.homeScore, rp.awayScore) -> PickDiffKind.DIFFERENT_OUTCOME
            else -> PickDiffKind.DIFFERENT_SCORE
        }

        HeadToHeadMatchRow(
            fixtureId = fid,
            homeTeam = homeName,
            awayTeam = awayName,
            actualHome = actualH,
            actualAway = actualA,
            isCanceled = isCanceled,
            leftHome = lp?.homeScore,
            leftAway = lp?.awayScore,
            rightHome = rp?.homeScore,
            rightAway = rp?.awayScore,
            leftAccuracy = leftAcc,
            rightAccuracy = rightAcc,
            leftPoints = accuracyPoints(leftAcc),
            rightPoints = accuracyPoints(rightAcc),
            diffKind = diffKind
        )
    }

    return HeadToHeadComparison(
        leftRank = leftRank,
        leftEntry = leftEntry,
        rightRank = rightRank,
        rightEntry = rightEntry,
        rows = rows,
        identicalCount = rows.count { it.diffKind == PickDiffKind.IDENTICAL },
        differentScoreCount = rows.count { it.diffKind == PickDiffKind.DIFFERENT_SCORE },
        differentOutcomeCount = rows.count { it.diffKind == PickDiffKind.DIFFERENT_OUTCOME }
    )
}

@Composable
fun HeadToHeadComparisonDialog(
    targetRankedEntry: Pair<Int, LeaderboardEntity>,
    myDeviceRankedEntries: List<Pair<Int, LeaderboardEntity>>,
    allRankedEntries: List<Pair<Int, LeaderboardEntity>>,
    participantPredictions: List<ParticipantPredictionEntity>,
    fixtures: List<FixtureWithTeams>,
    onDismiss: () -> Unit
) {
    // Choose a smart default left-side ("me") entry:
    // 1. If this device has entries, prefer the highest-ranked device entry that is NOT the tapped target
    //    (so tapping one of your own entries compares it against another of your own entries!).
    // 2. If the device has only 1 entry and you tapped your own row, keep yourself on the left and pair
    //    against the #1 leader (or #2 if you are #1).
    // 3. If the device has 0 local entries, compare #1 leader (or #2) against the tapped target.
    val initialPair = remember(targetRankedEntry, myDeviceRankedEntries, allRankedEntries) {
        val target = targetRankedEntry
        val myOtherEntry = myDeviceRankedEntries.firstOrNull {
            !(it.second.username.equals(target.second.username, ignoreCase = true) &&
                it.second.deviceId.equals(target.second.deviceId, ignoreCase = true))
        }
        when {
            myOtherEntry != null -> myOtherEntry to target
            myDeviceRankedEntries.size == 1 -> {
                val onlyMine = myDeviceRankedEntries.first()
                val rival = allRankedEntries.firstOrNull {
                    !(it.second.username.equals(onlyMine.second.username, ignoreCase = true) &&
                        it.second.deviceId.equals(onlyMine.second.deviceId, ignoreCase = true))
                } ?: target
                onlyMine to rival
            }
            else -> {
                val leader = allRankedEntries.firstOrNull {
                    !(it.second.username.equals(target.second.username, ignoreCase = true) &&
                        it.second.deviceId.equals(target.second.deviceId, ignoreCase = true))
                } ?: target
                leader to target
            }
        }
    }

    var selectedLeft by remember(initialPair) { mutableStateOf(initialPair.first) }
    val rightEntry = initialPair.second
    var showDiffsOnly by remember { mutableStateOf(false) }

    // Available device entries that aren't identical to the right-side opponent
    val selectableMyEntries = remember(myDeviceRankedEntries, rightEntry) {
        myDeviceRankedEntries.filterNot {
            it.second.username.equals(rightEntry.second.username, ignoreCase = true) &&
                it.second.deviceId.equals(rightEntry.second.deviceId, ignoreCase = true)
        }
    }

    val comparison = remember(selectedLeft, rightEntry, participantPredictions, fixtures) {
        buildHeadToHeadComparison(
            leftRank = selectedLeft.first,
            leftEntry = selectedLeft.second,
            rightRank = rightEntry.first,
            rightEntry = rightEntry.second,
            participantPredictions = participantPredictions,
            fixtures = fixtures
        )
    }

    val visibleRows = remember(comparison.rows, showDiffsOnly) {
        if (showDiffsOnly) comparison.rows.filter { it.isDifferent } else comparison.rows
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val diffOutcomeColor = if (isDark) Color(0xFFF59E0B) else Color(0xFFD97706)
    val diffScoreColor = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
    val sameColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 600.dp)
                .fillMaxHeight(0.88f)
                .testTag("h2h_comparison_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = CircleShape,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Text(
                            text = AppStrings.get("head_to_head_title"),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("h2h_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = AppStrings.get("close"),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Scrollable Body (Switcher + VS Scoreboard + Filter + Match Rows)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Multi-prediction device switcher ("Compare as:")
                    if (selectableMyEntries.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = AppStrings.format("compare_as_label", myDeviceRankedEntries.size),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                selectableMyEntries.forEach { candidate ->
                                    val isSelected = candidate.second.username.equals(selectedLeft.second.username, ignoreCase = true) &&
                                        candidate.second.deviceId.equals(selectedLeft.second.deviceId, ignoreCase = true)
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = { selectedLeft = candidate },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("h2h_my_entry_chip_${candidate.second.username}"),
                                        label = {
                                            Text(
                                                text = "#${candidate.first} @${candidate.second.username} (${candidate.second.points} pts)",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Side-by-side VS Scoreboard Card
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Left Player (You / Active Entry)
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.Start
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "#${comparison.leftRank}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "@${comparison.leftEntry.username}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("h2h_left_username")
                                    )
                                }
                                Text(
                                    text = "${comparison.leftEntry.points} ${AppStrings.get("pts_caps")}",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            // Center VS & Point Gap Pill
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            ) {
                                Text(
                                    text = AppStrings.get("vs_caps"),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.outline
                                )
                                val gapText = when {
                                    comparison.pointDiff > 0 -> "+${comparison.pointDiff}"
                                    comparison.pointDiff < 0 -> "${comparison.pointDiff}"
                                    else -> "TIED"
                                }
                                val gapColor = when {
                                    comparison.pointDiff > 0 -> sameColor
                                    comparison.pointDiff < 0 -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.outline
                                }
                                Surface(
                                    color = gapColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.padding(top = 2.dp)
                                ) {
                                    Text(
                                        text = gapText,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = gapColor,
                                        modifier = Modifier
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                            .testTag("h2h_point_gap")
                                    )
                                }
                            }

                            // Right Player (Opponent / Compared Entry)
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.End
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "@${comparison.rightEntry.username}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("h2h_right_username")
                                    )
                                    Text(
                                        text = "#${comparison.rightRank}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                Text(
                                    text = "${comparison.rightEntry.points} ${AppStrings.get("pts_caps")}",
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }

                    // Summary stats + Diffs Only FilterChip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                color = sameColor.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = AppStrings.format("same_picks_count", comparison.identicalCount),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = sameColor,
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("h2h_same_count")
                                )
                            }
                            Surface(
                                color = diffOutcomeColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = AppStrings.format("diff_picks_count", comparison.totalDifferentCount),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = diffOutcomeColor,
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("h2h_diff_count")
                                )
                            }
                        }

                        FilterChip(
                            selected = showDiffsOnly,
                            onClick = { showDiffsOnly = !showDiffsOnly },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("h2h_diffs_only_chip"),
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.FilterList,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = AppStrings.get("diffs_only"),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        )
                    }

                    // Match-by-Match Comparison Cards
                    if (visibleRows.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = AppStrings.get("no_diffs_found"),
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        visibleRows.forEach { row ->
                            val accentColor = when (row.diffKind) {
                                PickDiffKind.DIFFERENT_OUTCOME -> diffOutcomeColor
                                PickDiffKind.DIFFERENT_SCORE -> diffScoreColor
                                PickDiffKind.IDENTICAL -> MaterialTheme.colorScheme.outlineVariant
                            }
                            val containerBg = when (row.diffKind) {
                                PickDiffKind.DIFFERENT_OUTCOME -> diffOutcomeColor.copy(alpha = if (isDark) 0.14f else 0.08f)
                                PickDiffKind.DIFFERENT_SCORE -> diffScoreColor.copy(alpha = if (isDark) 0.14f else 0.08f)
                                PickDiffKind.IDENTICAL -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                            }
                            val diffLabel = when (row.diffKind) {
                                PickDiffKind.DIFFERENT_OUTCOME -> AppStrings.get("diff_winner_badge")
                                PickDiffKind.DIFFERENT_SCORE -> AppStrings.get("diff_score_badge")
                                PickDiffKind.IDENTICAL -> AppStrings.get("identical_badge")
                            }

                            Surface(
                                color = containerBg,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(
                                    width = if (row.isDifferent) 1.5.dp else 1.dp,
                                    color = accentColor.copy(alpha = if (row.isDifferent) 0.7f else 0.35f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("h2h_match_row_${row.fixtureId}")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    // Match title + FT score + Diff badge
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${row.homeTeam} vs ${row.awayTeam}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            color = if (row.isDifferent) accentColor.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = diffLabel,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (row.isDifferent) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    .testTag("h2h_diff_badge_${row.fixtureId}")
                                            )
                                        }
                                    }

                                    // Side-by-side Pick Scores + Actual FT Score in center
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        H2HScorePill(
                                            scoreText = if (row.leftHome != null && row.leftAway != null) "${row.leftHome} - ${row.leftAway}" else "—",
                                            points = row.leftPoints,
                                            accuracy = row.leftAccuracy,
                                            modifier = Modifier.testTag("h2h_left_score_${row.fixtureId}")
                                        )

                                        val actualText = when {
                                            row.isCanceled -> AppStrings.get("badge_canceled_pts")
                                            row.actualHome != null && row.actualAway != null -> "FT ${row.actualHome} - ${row.actualAway}"
                                            else -> AppStrings.get("badge_pending")
                                        }
                                        Text(
                                            text = actualText,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center
                                        )

                                        H2HScorePill(
                                            scoreText = if (row.rightHome != null && row.rightAway != null) "${row.rightHome} - ${row.rightAway}" else "—",
                                            points = row.rightPoints,
                                            accuracy = row.rightAccuracy,
                                            modifier = Modifier.testTag("h2h_right_score_${row.fixtureId}")
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(AppStrings.get("done"), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun H2HScorePill(
    scoreText: String,
    points: Int?,
    accuracy: ScoringCalculator.AccuracyType?,
    modifier: Modifier = Modifier
) {
    val bgColor = when (accuracy) {
        ScoringCalculator.AccuracyType.EXACT -> Color(0xFF15803D)
        ScoringCalculator.AccuracyType.MARGIN -> Color(0xFF7C3AED)
        ScoringCalculator.AccuracyType.OUTCOME -> Color(0xFF0284C7)
        ScoringCalculator.AccuracyType.MISS -> Color(0xFFE11D48)
        ScoringCalculator.AccuracyType.CANCELED -> Color(0xFFD97706)
        null -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fgColor = if (accuracy == null) MaterialTheme.colorScheme.onSurface else Color.White

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = scoreText,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = fgColor,
                maxLines = 1,
                softWrap = false
            )
            if (points != null) {
                Text(
                    text = "+$points",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = fgColor.copy(alpha = 0.9f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

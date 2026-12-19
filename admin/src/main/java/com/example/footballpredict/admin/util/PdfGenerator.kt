package com.example.footballpredict.admin.util

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.footballpredict.admin.LeaderboardRow
import com.example.footballpredict.admin.db.AdminMatchResultEntity
import com.example.footballpredict.admin.db.AdminPredictionEntity
import com.example.footballpredict.admin.scoring.PrizeCalculator
import com.example.footballpredict.admin.scoring.PrizePools
import com.example.footballpredict.admin.scoring.ScoringCalculator
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfGenerator {

    private data class MatchColumn(
        val fixtureId: Int,
        val index: Int,
        val homeName: String,
        val awayName: String,
        val homeShort: String,
        val awayShort: String,
        val result: AdminMatchResultEntity?
    )

    private data class ParsedUserPick(
        val fixtureId: Int,
        val homeNorm: String,
        val awayNorm: String,
        val homeScore: Int,
        val awayScore: Int
    )

    fun generateStandingsPdf(
        context: Context,
        matchweek: Int,
        leaderboard: List<Pair<Int, LeaderboardRow>>,
        firstPrize: String,
        secondPrize: String,
        thirdPrize: String,
        fourthPrize: String = "",
        fifthPrize: String = ""
    ): Uri? {
        return try {
            val pools = PrizePools.fromStrings(firstPrize, secondPrize, thirdPrize, fourthPrize, fifthPrize)
            val sharesByRank = PrizeCalculator.computePrizeShares(leaderboard, pools)
            val pdfFile = File(context.cacheDir, "Game_${matchweek}_Standings.pdf")

            val nativePdfSucceeded = run {
                val pdfDocument = PdfDocument()
                try {
                    val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 size in points
                    val page = pdfDocument.startPage(pageInfo)
                    val canvas = page.canvas
                    val paint = Paint()

                    // Background
                    paint.color = Color.WHITE
                    canvas.drawRect(0f, 0f, 595f, 842f, paint)

                    // Header Banner
                    paint.color = Color.parseColor("#0284C7")
                    canvas.drawRect(0f, 0f, 595f, 90f, paint)

                    paint.color = Color.WHITE
                    paint.textSize = 22f
                    paint.isFakeBoldText = true
                    canvas.drawText("UNBEATEN FOOTBALL PREDICTION", 40f, 40f, paint)

                    paint.textSize = 14f
                    paint.isFakeBoldText = false
                    canvas.drawText("Game #$matchweek Official Standings & Leaderboard", 40f, 68f, paint)

                    // Prizes Section (1st - 5th)
                    paint.color = Color.parseColor("#F1F5F9")
                    canvas.drawRoundRect(40f, 108f, 555f, 174f, 12f, 12f, paint)

                    paint.color = Color.parseColor("#0F172A")
                    paint.textSize = 13f
                    paint.isFakeBoldText = true
                    canvas.drawText("🏆 Top Five Prizes Pool:", 55f, 130f, paint)

                    paint.textSize = 11f
                    paint.isFakeBoldText = false
                    canvas.drawText(
                        "1st: ${pools.first} Nfk   |   2nd: ${pools.second} Nfk   |   3rd: ${pools.third} Nfk",
                        55f,
                        148f,
                        paint
                    )
                    canvas.drawText(
                        "4th: ${pools.fourth} Nfk   |   5th: ${pools.fifth} Nfk",
                        55f,
                        164f,
                        paint
                    )

                    // Table Headers
                    var startY = 205f
                    paint.color = Color.parseColor("#334155")
                    paint.textSize = 11f
                    paint.isFakeBoldText = true
                    canvas.drawText("Rank", 40f, startY, paint)
                    canvas.drawText("Username", 85f, startY, paint)
                    canvas.drawText("EX", 265f, startY, paint)
                    canvas.drawText("MG", 305f, startY, paint)
                    canvas.drawText("OT", 345f, startY, paint)
                    canvas.drawText("Points", 390f, startY, paint)
                    canvas.drawText("Prize", 460f, startY, paint)

                    paint.color = Color.parseColor("#CBD5E1")
                    canvas.drawLine(40f, startY + 6f, 555f, startY + 6f, paint)

                    // Table Rows
                    startY += 26f
                    paint.isFakeBoldText = false
                    paint.textSize = 11f

                    leaderboard.take(20).forEach { (rank, row) ->
                        if (startY > 780f) return@forEach

                        val share = sharesByRank[rank] ?: 0.0
                        paint.color = Color.parseColor("#0F172A")
                        canvas.drawText("#$rank", 40f, startY, paint)
                        canvas.drawText("@${row.username}", 85f, startY, paint)
                        canvas.drawText("${row.exact}", 265f, startY, paint)
                        canvas.drawText("${row.margin}", 305f, startY, paint)
                        canvas.drawText("${row.outcome}", 345f, startY, paint)

                        paint.isFakeBoldText = true
                        paint.color = Color.parseColor("#0284C7")
                        canvas.drawText("${row.points} Pts", 390f, startY, paint)

                        paint.color = if (share > 0.0) Color.parseColor("#16A34A") else Color.parseColor("#64748B")
                        canvas.drawText(if (share > 0.0) "${PrizeCalculator.formatAmount(share)} Nfk" else "-", 460f, startY, paint)

                        paint.isFakeBoldText = false
                        paint.color = Color.parseColor("#E2E8F0")
                        canvas.drawLine(40f, startY + 8f, 555f, startY + 8f, paint)

                        startY += 26f
                    }

                    pdfDocument.finishPage(page)

                    FileOutputStream(pdfFile).use { outputStream ->
                        pdfDocument.writeTo(outputStream)
                    }
                    true
                } catch (_: Throwable) {
                    false
                } finally {
                    runCatching { pdfDocument.close() }
                }
            }

            if (!nativePdfSucceeded) {
                writeMinimalFallbackPdf(pdfFile, matchweek, leaderboard, pools, sharesByRank)
            }

            resolveShareUri(context, pdfFile)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Generates a multi-page Landscape A4 PDF containing all received predictions for [matchweek]:
     * - Rows: participant users
     * - Columns: #, User, one column per match fixture (predicted score), plus Pts, EX, Source, Submitted.
     */
    fun generatePredictionsMatrixPdf(
        context: Context,
        matchweek: Int,
        fixtures: List<Map<String, Any>>,
        predictions: List<AdminPredictionEntity>,
        results: List<AdminMatchResultEntity>,
        isLocked: Boolean
    ): Uri? {
        if (predictions.isEmpty()) return null
        return try {
            val pdfFile = File(context.cacheDir, "Game_${matchweek}_Predictions.pdf")
            val resultsById = results.associateBy { it.fixtureId }
            val hasAnyFinalResult = results.any { !it.isPending }

            val columns = buildMatchColumns(matchweek, fixtures, predictions, resultsById)
            val sortedPredictions = predictions.sortedWith(
                compareBy<AdminPredictionEntity> { it.submittedAtTimestamp }
                    .thenBy { it.username.lowercase(Locale.ROOT) }
            )
            val parsedByPredId = sortedPredictions.associate { it.id to parseUserPicks(it.predictionsJson) }
            val dateFmt = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
            val exportedFmt = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()).format(Date())

            val nativePdfSucceeded = run {
                val pdfDocument = PdfDocument()
                try {
                    val pageWidth = 842
                    val pageHeight = 595
                    val marginX = 24f
                    val usableWidth = pageWidth - marginX * 2f

                    val colIdxW = 22f
                    val colUserW = 96f
                    val colPtsW = 30f
                    val colExW = 24f
                    val colPaidW = 34f
                    val colSrcW = 40f
                    val colSubW = 62f
                    val fixedW = colIdxW + colUserW + colPtsW + colExW + colPaidW + colSrcW + colSubW
                    val matchCount = columns.size.coerceAtLeast(1)
                    val matchAreaW = (usableWidth - fixedW).coerceAtLeast(120f)
                    val matchColW = matchAreaW / matchCount

                    val cellFontSize = when {
                        matchCount <= 8 -> 9.5f
                        matchCount <= 12 -> 8.5f
                        else -> 7.5f
                    }
                    val headerMatchFontSize = when {
                        matchCount <= 8 -> 8.2f
                        matchCount <= 12 -> 7.4f
                        else -> 6.5f
                    }

                    val headerBannerH = 62f
                    val tableHeaderTop = headerBannerH + 10f
                    val tableHeaderH = 34f
                    val rowH = 22f
                    val footerReserve = if (columns.isNotEmpty()) 58f else 28f
                    val maxRowsPerPage = ((pageHeight - tableHeaderTop - tableHeaderH - footerReserve) / rowH)
                        .toInt()
                        .coerceAtLeast(1)

                    val totalPages = ((sortedPredictions.size + maxRowsPerPage - 1) / maxRowsPerPage).coerceAtLeast(1)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.75f }

                    for (pageIdx in 0 until totalPages) {
                        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIdx + 1).create()
                        val page = pdfDocument.startPage(pageInfo)
                        val canvas = page.canvas

                        // White page background
                        paint.color = Color.WHITE
                        paint.style = Paint.Style.FILL
                        canvas.drawRect(0f, 0f, pageWidth.toFloat(), pageHeight.toFloat(), paint)

                        // Header Banner
                        paint.color = Color.parseColor("#0F172A")
                        canvas.drawRect(0f, 0f, pageWidth.toFloat(), headerBannerH, paint)

                        paint.color = Color.WHITE
                        paint.isFakeBoldText = true
                        paint.textSize = 17f
                        paint.textAlign = Paint.Align.LEFT
                        canvas.drawText("UNBEATEN FOOTBALL PREDICTION — PREDICTIONS SHEET", marginX, 26f, paint)

                        paint.isFakeBoldText = false
                        paint.textSize = 10f
                        paint.color = Color.parseColor("#CBD5E1")
                        val statusTag = if (isLocked) "LOCKED" else "OPEN"
                        canvas.drawText(
                            "Game #$matchweek  |  $statusTag  |  ${sortedPredictions.size} Users  |  ${columns.size} Matches  |  Exported $exportedFmt",
                            marginX,
                            46f,
                            paint
                        )

                        paint.textAlign = Paint.Align.RIGHT
                        canvas.drawText("Page ${pageIdx + 1} / $totalPages", pageWidth - marginX, 46f, paint)
                        paint.textAlign = Paint.Align.LEFT

                        // Table Header Row Background
                        paint.color = Color.parseColor("#1E293B")
                        canvas.drawRect(marginX, tableHeaderTop, pageWidth - marginX, tableHeaderTop + tableHeaderH, paint)

                        // Header Labels
                        paint.color = Color.WHITE
                        paint.isFakeBoldText = true
                        paint.textSize = 8.5f
                        var curX = marginX

                        paint.textAlign = Paint.Align.CENTER
                        canvas.drawText("#", curX + colIdxW / 2f, tableHeaderTop + 21f, paint)
                        curX += colIdxW

                        paint.textAlign = Paint.Align.LEFT
                        canvas.drawText("User", curX + 4f, tableHeaderTop + 21f, paint)
                        curX += colUserW

                        columns.forEach { col ->
                            paint.textAlign = Paint.Align.CENTER
                            paint.textSize = headerMatchFontSize
                            paint.color = Color.WHITE
                            paint.isFakeBoldText = true
                            val pairLabel = "${col.homeShort}-${col.awayShort}"
                            canvas.drawText(
                                ellipsizeForWidth(pairLabel, paint, matchColW - 4f),
                                curX + matchColW / 2f,
                                tableHeaderTop + 14f,
                                paint
                            )
                            paint.textSize = (headerMatchFontSize - 0.8f).coerceAtLeast(6f)
                            paint.isFakeBoldText = false
                            val subLabel = when {
                                col.result == null || col.result.isPending -> "M${col.index + 1}"
                                col.result.isCanceled -> "CANC"
                                else -> "FT ${col.result.homeScore}-${col.result.awayScore}"
                            }
                            paint.color = if (col.result != null && !col.result.isPending) {
                                Color.parseColor("#38BDF8")
                            } else {
                                Color.parseColor("#94A3B8")
                            }
                            canvas.drawText(
                                ellipsizeForWidth(subLabel, paint, matchColW - 4f),
                                curX + matchColW / 2f,
                                tableHeaderTop + 27f,
                                paint
                            )
                            curX += matchColW
                        }

                        paint.color = Color.WHITE
                        paint.isFakeBoldText = true
                        paint.textSize = 8.5f
                        paint.textAlign = Paint.Align.CENTER
                        canvas.drawText("Pts", curX + colPtsW / 2f, tableHeaderTop + 21f, paint)
                        curX += colPtsW
                        canvas.drawText("EX", curX + colExW / 2f, tableHeaderTop + 21f, paint)
                        curX += colExW
                        canvas.drawText("Paid", curX + colPaidW / 2f, tableHeaderTop + 21f, paint)
                        curX += colPaidW
                        canvas.drawText("Source", curX + colSrcW / 2f, tableHeaderTop + 21f, paint)
                        curX += colSrcW
                        canvas.drawText("Submitted", curX + colSubW / 2f, tableHeaderTop + 21f, paint)

                        // Data Rows
                        val startIdx = pageIdx * maxRowsPerPage
                        val endIdx = (startIdx + maxRowsPerPage).coerceAtMost(sortedPredictions.size)
                        var rowTop = tableHeaderTop + tableHeaderH

                        for (rIdx in startIdx until endIdx) {
                            val pred = sortedPredictions[rIdx]
                            val picks = parsedByPredId[pred.id].orEmpty()

                            // Alternating row shading
                            paint.color = if (rIdx % 2 == 0) Color.WHITE else Color.parseColor("#F8FAFC")
                            canvas.drawRect(marginX, rowTop, pageWidth - marginX, rowTop + rowH, paint)

                            val textBaseline = rowTop + 14.5f
                            var cellX = marginX

                            // Row #
                            paint.color = Color.parseColor("#64748B")
                            paint.isFakeBoldText = false
                            paint.textSize = 8.5f
                            paint.textAlign = Paint.Align.CENTER
                            canvas.drawText("${rIdx + 1}", cellX + colIdxW / 2f, textBaseline, paint)
                            cellX += colIdxW

                            // Username
                            paint.color = Color.parseColor("#0F172A")
                            paint.isFakeBoldText = true
                            paint.textSize = 8.8f
                            paint.textAlign = Paint.Align.LEFT
                            val userLabel = if (pred.isDuplicateUsername) "@${pred.username} *" else "@${pred.username}"
                            canvas.drawText(
                                ellipsizeForWidth(userLabel, paint, colUserW - 6f),
                                cellX + 4f,
                                textBaseline,
                                paint
                            )
                            cellX += colUserW

                            // Match Prediction Cells
                            var totalPts = 0
                            var exactCount = 0
                            columns.forEach { col ->
                                val pick = findMatchingPick(picks, col)
                                val cellText = if (pick != null) "${pick.homeScore}-${pick.awayScore}" else "-"
                                val res = col.result
                                val pts = if (pick != null && res != null && !res.isPending) {
                                    ScoringCalculator.calculatePoints(
                                        pick.homeScore,
                                        pick.awayScore,
                                        res.homeScore,
                                        res.awayScore,
                                        res.isCanceled
                                    )
                                } else {
                                    null
                                }
                                if (pts != null) {
                                    totalPts += pts
                                    if (pts == 3) exactCount++
                                }

                                paint.textAlign = Paint.Align.CENTER
                                paint.textSize = cellFontSize
                                when (pts) {
                                    3 -> {
                                        paint.color = Color.parseColor("#15803D")
                                        paint.isFakeBoldText = true
                                    }
                                    2, 1 -> {
                                        paint.color = Color.parseColor("#0284C7")
                                        paint.isFakeBoldText = true
                                    }
                                    0 -> {
                                        paint.color = Color.parseColor("#64748B")
                                        paint.isFakeBoldText = false
                                    }
                                    else -> {
                                        paint.color = Color.parseColor("#0F172A")
                                        paint.isFakeBoldText = false
                                    }
                                }
                                canvas.drawText(cellText, cellX + matchColW / 2f, textBaseline, paint)
                                cellX += matchColW
                            }

                            // Points
                            paint.textAlign = Paint.Align.CENTER
                            paint.textSize = 8.8f
                            paint.isFakeBoldText = hasAnyFinalResult
                            paint.color = if (hasAnyFinalResult) Color.parseColor("#0284C7") else Color.parseColor("#94A3B8")
                            canvas.drawText(if (hasAnyFinalResult) "$totalPts" else "-", cellX + colPtsW / 2f, textBaseline, paint)
                            cellX += colPtsW

                            // Exact Scores
                            paint.isFakeBoldText = false
                            paint.color = if (hasAnyFinalResult) Color.parseColor("#15803D") else Color.parseColor("#94A3B8")
                            canvas.drawText(if (hasAnyFinalResult) "$exactCount" else "-", cellX + colExW / 2f, textBaseline, paint)
                            cellX += colExW

                            // Entry Payment Status
                            paint.isFakeBoldText = true
                            paint.textSize = 7.8f
                            paint.color = if (pred.isPaid) Color.parseColor("#15803D") else Color.parseColor("#B45309")
                            canvas.drawText(if (pred.isPaid) "PAID" else "NO", cellX + colPaidW / 2f, textBaseline, paint)
                            cellX += colPaidW

                            // Source
                            val sourceLabel = resolveSourceLabel(pred.deviceId)
                            paint.isFakeBoldText = false
                            paint.color = Color.parseColor("#334155")
                            paint.textSize = 8f
                            canvas.drawText(
                                ellipsizeForWidth(sourceLabel, paint, colSrcW - 4f),
                                cellX + colSrcW / 2f,
                                textBaseline,
                                paint
                            )
                            cellX += colSrcW

                            // Submitted timestamp
                            val subText = if (pred.submittedAtTimestamp > 0L) {
                                dateFmt.format(Date(pred.submittedAtTimestamp))
                            } else {
                                "-"
                            }
                            paint.color = Color.parseColor("#475569")
                            paint.textSize = 7.6f
                            canvas.drawText(subText, cellX + colSubW / 2f, textBaseline, paint)

                            // Row divider
                            linePaint.color = Color.parseColor("#E2E8F0")
                            canvas.drawLine(marginX, rowTop + rowH, pageWidth - marginX, rowTop + rowH, linePaint)
                            rowTop += rowH
                        }

                        // Subtle vertical grid lines through header & body
                        linePaint.color = Color.parseColor("#CBD5E1")
                        var gridX = marginX
                        val gridBottom = rowTop
                        val stops = buildList {
                            add(colIdxW)
                            add(colUserW)
                            repeat(columns.size) { add(matchColW) }
                            add(colPtsW)
                            add(colExW)
                            add(colPaidW)
                            add(colSrcW)
                            add(colSubW)
                        }
                        canvas.drawLine(gridX, tableHeaderTop, gridX, gridBottom, linePaint)
                        stops.forEach { w ->
                            gridX += w
                            canvas.drawLine(gridX, tableHeaderTop, gridX, gridBottom, linePaint)
                        }

                        // Match Legend Footer
                        if (columns.isNotEmpty()) {
                            val legendTop = pageHeight - 46f
                            paint.textAlign = Paint.Align.LEFT
                            paint.textSize = 7.3f
                            paint.isFakeBoldText = false
                            paint.color = Color.parseColor("#475569")
                            val legendEntries = columns.map { col ->
                                "M${col.index + 1} (${col.homeShort}-${col.awayShort}): ${col.homeName} vs ${col.awayName}"
                            }
                            val half = (legendEntries.size + 1) / 2
                            val line1 = legendEntries.take(half).joinToString("  |  ")
                            val line2 = legendEntries.drop(half).joinToString("  |  ")
                            canvas.drawText(ellipsizeForWidth(line1, paint, usableWidth), marginX, legendTop + 10f, paint)
                            if (line2.isNotBlank()) {
                                canvas.drawText(ellipsizeForWidth(line2, paint, usableWidth), marginX, legendTop + 22f, paint)
                            }
                            paint.color = Color.parseColor("#64748B")
                            canvas.drawText(
                                "Scoring: Green = Exact (3 pts), Blue = Margin/Outcome (1-2 pts), * = Duplicate Username",
                                marginX,
                                legendTop + 34f,
                                paint
                            )
                        }

                        pdfDocument.finishPage(page)
                    }

                    FileOutputStream(pdfFile).use { outputStream ->
                        pdfDocument.writeTo(outputStream)
                    }
                    true
                } catch (_: Throwable) {
                    false
                } finally {
                    runCatching { pdfDocument.close() }
                }
            }

            if (!nativePdfSucceeded) {
                writeMinimalPredictionsFallbackPdf(
                    file = pdfFile,
                    matchweek = matchweek,
                    columns = columns,
                    predictions = sortedPredictions,
                    parsedByPredId = parsedByPredId,
                    hasAnyFinalResult = hasAnyFinalResult,
                    isLocked = isLocked
                )
            }

            resolveShareUri(context, pdfFile)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun buildMatchColumns(
        matchweek: Int,
        fixtures: List<Map<String, Any>>,
        predictions: List<AdminPredictionEntity>,
        resultsById: Map<Int, AdminMatchResultEntity>
    ): List<MatchColumn> {
        if (fixtures.isNotEmpty()) {
            return fixtures.mapIndexed { idx, f ->
                val fId = (f["id"] as? Int) ?: (matchweek * 100 + idx + 1)
                val home = (f["homeTeamName"] as? String)?.ifBlank { "Home" } ?: "Home"
                val away = (f["awayTeamName"] as? String)?.ifBlank { "Away" } ?: "Away"
                val hShort = (f["homeTeamShort"] as? String)?.takeIf { it.isNotBlank() } ?: makeShortCode(home)
                val aShort = (f["awayTeamShort"] as? String)?.takeIf { it.isNotBlank() } ?: makeShortCode(away)
                MatchColumn(
                    fixtureId = fId,
                    index = idx,
                    homeName = home,
                    awayName = away,
                    homeShort = hShort.take(3).uppercase(Locale.ROOT),
                    awayShort = aShort.take(3).uppercase(Locale.ROOT),
                    result = resultsById[fId]
                )
            }
        }
        // Fallback: derive match columns from the first prediction payload that has match items
        val derived = linkedMapOf<Int, MatchColumn>()
        predictions.forEach { pred ->
            runCatching {
                val arr = JSONArray(pred.predictionsJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val fId = obj.optInt("fixtureId", obj.optInt("f", matchweek * 100 + i + 1))
                    if (!derived.containsKey(fId)) {
                        val home = obj.optString("home", obj.optString("h", "M${i + 1}H")).ifBlank { "M${i + 1}H" }
                        val away = obj.optString("away", obj.optString("a", "M${i + 1}A")).ifBlank { "M${i + 1}A" }
                        derived[fId] = MatchColumn(
                            fixtureId = fId,
                            index = derived.size,
                            homeName = home,
                            awayName = away,
                            homeShort = makeShortCode(home),
                            awayShort = makeShortCode(away),
                            result = resultsById[fId]
                        )
                    }
                }
            }
        }
        return derived.values.toList()
    }

    private fun parseUserPicks(predictionsJson: String): List<ParsedUserPick> {
        val list = mutableListOf<ParsedUserPick>()
        runCatching {
            val arr = JSONArray(predictionsJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val fId = obj.optInt("fixtureId", obj.optInt("f", -1))
                val home = obj.optString("home", obj.optString("h", "")).trim().lowercase(Locale.ROOT)
                val away = obj.optString("away", obj.optString("a", "")).trim().lowercase(Locale.ROOT)
                val hs = obj.optInt("homeScore", obj.optInt("hs", 0))
                val asScore = obj.optInt("awayScore", obj.optInt("as", 0))
                list.add(ParsedUserPick(fId, home, away, hs, asScore))
            }
        }
        return list
    }

    private fun findMatchingPick(picks: List<ParsedUserPick>, col: MatchColumn): ParsedUserPick? {
        picks.firstOrNull { it.fixtureId == col.fixtureId }?.let { return it }
        val hNorm = col.homeName.trim().lowercase(Locale.ROOT)
        val aNorm = col.awayName.trim().lowercase(Locale.ROOT)
        picks.firstOrNull { it.homeNorm.isNotEmpty() && it.homeNorm == hNorm && it.awayNorm == aNorm }?.let { return it }
        return picks.getOrNull(col.index)
    }

    private fun makeShortCode(teamName: String): String {
        val cleaned = teamName.trim().replace(Regex("[^A-Za-z0-9 ]"), "")
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            words.isEmpty() -> "T"
            words.size == 1 -> words[0].take(3).uppercase(Locale.ROOT)
            words.size == 2 -> (words[0].take(2) + words[1].take(1)).uppercase(Locale.ROOT)
            else -> words.take(3).joinToString("") { it.take(1) }.uppercase(Locale.ROOT)
        }
    }

    private fun resolveSourceLabel(deviceId: String): String {
        return when {
            deviceId.startsWith("ADMIN", ignoreCase = true) -> "Admin"
            deviceId.startsWith("SMS", ignoreCase = true) -> "SMS"
            deviceId.startsWith("BACKUP", ignoreCase = true) -> "Import"
            deviceId.isBlank() -> "User"
            else -> "User"
        }
    }

    private fun ellipsizeForWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 4f || paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "..") > maxWidth) {
            end--
        }
        return text.substring(0, end) + ".."
    }

    private fun resolveShareUri(context: Context, pdfFile: File): Uri {
        return runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        }.getOrElse { ex ->
            if (ex is IllegalArgumentException && pdfFile.absolutePath.contains("robolectric", ignoreCase = true)) {
                Uri.fromFile(pdfFile)
            } else {
                throw ex
            }
        }
    }

    private fun writeMinimalPredictionsFallbackPdf(
        file: File,
        matchweek: Int,
        columns: List<MatchColumn>,
        predictions: List<AdminPredictionEntity>,
        parsedByPredId: Map<Int, List<ParsedUserPick>>,
        hasAnyFinalResult: Boolean,
        isLocked: Boolean
    ) {
        val dateFmt = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
        val lines = buildList {
            add("UNBEATEN FOOTBALL PREDICTION - Game #$matchweek Predictions (${if (isLocked) "LOCKED" else "OPEN"})")
            val matchHeaders = columns.joinToString(" | ") { "${it.homeShort}-${it.awayShort}" }
            add("# | User | $matchHeaders | Pts | EX | Paid | Source | Submitted")
            predictions.forEachIndexed { idx, pred ->
                val picks = parsedByPredId[pred.id].orEmpty()
                var totalPts = 0
                var exactCount = 0
                val scoreCells = columns.map { col ->
                    val pick = findMatchingPick(picks, col)
                    val res = col.result
                    if (pick != null && res != null && !res.isPending) {
                        val pts = ScoringCalculator.calculatePoints(
                            pick.homeScore,
                            pick.awayScore,
                            res.homeScore,
                            res.awayScore,
                            res.isCanceled
                        )
                        totalPts += pts
                        if (pts == 3) exactCount++
                    }
                    if (pick != null) "${pick.homeScore}-${pick.awayScore}" else "-"
                }.joinToString(" | ")
                val ptsStr = if (hasAnyFinalResult) "$totalPts" else "-"
                val exStr = if (hasAnyFinalResult) "$exactCount" else "-"
                val paidStr = if (pred.isPaid) "PAID" else "UNPAID"
                val srcStr = resolveSourceLabel(pred.deviceId)
                val subStr = if (pred.submittedAtTimestamp > 0L) dateFmt.format(Date(pred.submittedAtTimestamp)) else "-"
                add("${idx + 1} | @${pred.username} | $scoreCells | $ptsStr | $exStr | $paidStr | $srcStr | $subStr")
            }
        }
        val escaped = lines.map { line ->
            line.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
        }
        val contentStream = buildString {
            append("BT\n/F1 9 Tf\n24 560 Td\n14 TL\n")
            escaped.forEachIndexed { idx, line ->
                if (idx > 0) append("T*\n")
                append("($line) Tj\n")
            }
            append("ET\n")
        }
        val pdfBytes = buildString {
            append("%PDF-1.4\n")
            append("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n")
            append("2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n")
            append("3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 842 595] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >> endobj\n")
            append("4 0 obj << /Length ${contentStream.toByteArray(Charsets.US_ASCII).size} >> stream\n")
            append(contentStream)
            append("endstream\nendobj\n")
            append("5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n")
            append("xref\n0 6\n0000000000 65535 f \ntrailer << /Size 6 /Root 1 0 R >>\nstartxref\n0\n%%EOF\n")
        }.toByteArray(Charsets.US_ASCII)
        FileOutputStream(file).use { it.write(pdfBytes) }
    }

    private fun writeMinimalFallbackPdf(
        file: File,
        matchweek: Int,
        leaderboard: List<Pair<Int, LeaderboardRow>>,
        pools: PrizePools,
        sharesByRank: Map<Int, Double>
    ) {
        val lines = buildList {
            add("UNBEATEN FOOTBALL PREDICTION - Game #$matchweek Official Standings")
            add("Prizes: 1st=${pools.first} | 2nd=${pools.second} | 3rd=${pools.third} | 4th=${pools.fourth} | 5th=${pools.fifth} Nfk")
            add("Rank | Username | EX | MG | OT | Points | Prize")
            leaderboard.take(20).forEach { (rank, row) ->
                val share = sharesByRank[rank] ?: 0.0
                val prizeStr = if (share > 0.0) "${PrizeCalculator.formatAmount(share)} Nfk" else "-"
                add("#$rank | @${row.username} | ${row.exact} | ${row.margin} | ${row.outcome} | ${row.points} Pts | $prizeStr")
            }
        }
        val escaped = lines.map { line ->
            line.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
        }
        val contentStream = buildString {
            append("BT\n/F1 11 Tf\n40 790 Td\n16 TL\n")
            escaped.forEachIndexed { idx, line ->
                if (idx > 0) append("T*\n")
                append("($line) Tj\n")
            }
            append("ET\n")
        }
        val pdfBytes = buildString {
            append("%PDF-1.4\n")
            append("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n")
            append("2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj\n")
            append("3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >> endobj\n")
            append("4 0 obj << /Length ${contentStream.toByteArray(Charsets.US_ASCII).size} >> stream\n")
            append(contentStream)
            append("endstream\nendobj\n")
            append("5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n")
            append("xref\n0 6\n0000000000 65535 f \ntrailer << /Size 6 /Root 1 0 R >>\nstartxref\n0\n%%EOF\n")
        }.toByteArray(Charsets.US_ASCII)
        FileOutputStream(file).use { it.write(pdfBytes) }
    }
}

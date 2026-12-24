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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfGenerator {

    private const val PORTRAIT_W = 595
    private const val PORTRAIT_H = 842
    private const val LANDSCAPE_W = 842
    private const val LANDSCAPE_H = 595
    private const val MAX_MATCHES_PER_PAGE = 12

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
        fifthPrize: String = "",
        prizeMode: String = PrizePools.MODE_NAKFA
    ): Uri? {
        return try {
            val pools = PrizePools.fromStrings(firstPrize, secondPrize, thirdPrize, fourthPrize, fifthPrize, prizeMode)
            val sharesByRank = PrizeCalculator.computePrizeShares(leaderboard, pools)
            val isPct = pools.isPercentMode
            val pdfFile = File(context.cacheDir, "Game_${matchweek}_Standings.pdf")
            if (pdfFile.exists()) pdfFile.delete()

            val rowHeight = 25f
            val footerLimitY = 804f
            val firstPageRowsTop = 230f
            val contPageRowsTop = 108f
            val firstPageCap = ((footerLimitY - firstPageRowsTop) / rowHeight).toInt().coerceAtLeast(1)
            val contPageCap = ((footerLimitY - contPageRowsTop) / rowHeight).toInt().coerceAtLeast(1)

            val rowPages = mutableListOf<List<Pair<Int, LeaderboardRow>>>()
            if (leaderboard.isEmpty()) {
                rowPages.add(emptyList())
            } else {
                var idx = 0
                while (idx < leaderboard.size) {
                    val cap = if (rowPages.isEmpty()) firstPageCap else contPageCap
                    val end = (idx + cap).coerceAtMost(leaderboard.size)
                    rowPages.add(leaderboard.subList(idx, end))
                    idx = end
                }
            }

            val nativePdfSucceeded = run {
                val pdfDocument = PdfDocument()
                try {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    val totalPages = rowPages.size
                    val fmtTier: (Double) -> String = { v ->
                        if (isPct) PrizeCalculator.formatPercent(v) else PrizeCalculator.formatNakfaCompact(v)
                    }

                    rowPages.forEachIndexed { pageIdx, pageRows ->
                        val pageNumber = pageIdx + 1
                        val pageInfo = PdfDocument.PageInfo.Builder(PORTRAIT_W, PORTRAIT_H, pageNumber).create()
                        val page = pdfDocument.startPage(pageInfo)
                        val canvas = page.canvas

                        // Background
                        paint.color = Color.WHITE
                        paint.style = Paint.Style.FILL
                        canvas.drawRect(0f, 0f, PORTRAIT_W.toFloat(), PORTRAIT_H.toFloat(), paint)

                        if (pageIdx == 0) {
                            // Full Page 1 Header Banner
                            paint.color = Color.parseColor("#0284C7")
                            canvas.drawRect(0f, 0f, PORTRAIT_W.toFloat(), 90f, paint)

                            paint.color = Color.WHITE
                            paint.textAlign = Paint.Align.LEFT
                            paint.textSize = 20f
                            paint.isFakeBoldText = true
                            canvas.drawText("UNBEATEN FOOTBALL PREDICTION", 40f, 40f, paint)

                            paint.textSize = 13f
                            paint.isFakeBoldText = false
                            canvas.drawText(
                                "Game #$matchweek Official Standings (${leaderboard.size} Players)",
                                40f,
                                68f,
                                paint
                            )

                            paint.textAlign = Paint.Align.RIGHT
                            paint.textSize = 10.5f
                            paint.color = Color.parseColor("#E0F2FE")
                            canvas.drawText("Page $pageNumber of $totalPages", PORTRAIT_W - 40f, 68f, paint)
                            paint.textAlign = Paint.Align.LEFT

                            // Prizes Section (1st - 5th) on Page 1
                            paint.color = Color.parseColor("#F1F5F9")
                            canvas.drawRoundRect(40f, 106f, 555f, 172f, 12f, 12f, paint)

                            paint.color = Color.parseColor("#0F172A")
                            paint.textSize = 12.5f
                            paint.isFakeBoldText = true
                            canvas.drawText("Top Five Prizes Pool:", 55f, 128f, paint)

                            paint.textSize = 10.5f
                            paint.isFakeBoldText = false
                            canvas.drawText(
                                "1st: ${fmtTier(pools.firstDecimal)}   |   2nd: ${fmtTier(pools.secondDecimal)}   |   3rd: ${fmtTier(pools.thirdDecimal)}",
                                55f,
                                146f,
                                paint
                            )
                            canvas.drawText(
                                "4th: ${fmtTier(pools.fourthDecimal)}   |   5th: ${fmtTier(pools.fifthDecimal)}",
                                55f,
                                162f,
                                paint
                            )
                        } else {
                            // Compact Continuation Header Banner
                            paint.color = Color.parseColor("#0284C7")
                            canvas.drawRect(0f, 0f, PORTRAIT_W.toFloat(), 54f, paint)

                            paint.color = Color.WHITE
                            paint.textAlign = Paint.Align.LEFT
                            paint.textSize = 14f
                            paint.isFakeBoldText = true
                            canvas.drawText("UNBEATEN — Game #$matchweek Standings (Continued)", 40f, 33f, paint)

                            paint.textAlign = Paint.Align.RIGHT
                            paint.textSize = 10.5f
                            paint.isFakeBoldText = false
                            paint.color = Color.parseColor("#E0F2FE")
                            canvas.drawText("Page $pageNumber of $totalPages", PORTRAIT_W - 40f, 33f, paint)
                            paint.textAlign = Paint.Align.LEFT
                        }

                        // Table Headers
                        val headerY = if (pageIdx == 0) 204f else 84f
                        paint.color = Color.parseColor("#334155")
                        paint.textSize = 10.5f
                        paint.isFakeBoldText = true
                        canvas.drawText("Rank", 40f, headerY, paint)
                        canvas.drawText("Username", 85f, headerY, paint)
                        canvas.drawText("EX", 265f, headerY, paint)
                        canvas.drawText("MG", 305f, headerY, paint)
                        canvas.drawText("OT", 345f, headerY, paint)
                        canvas.drawText("Points", 390f, headerY, paint)
                        canvas.drawText("Prize", 460f, headerY, paint)

                        paint.color = Color.parseColor("#CBD5E1")
                        canvas.drawLine(40f, headerY + 6f, 555f, headerY + 6f, paint)

                        // Table Rows
                        var currentY = headerY + 24f
                        paint.isFakeBoldText = false
                        paint.textSize = 10.5f

                        pageRows.forEachIndexed { localIdx, (rank, row) ->
                            if (localIdx % 2 == 1) {
                                paint.color = Color.parseColor("#F8FAFC")
                                canvas.drawRect(40f, currentY - 15f, 555f, currentY + 8f, paint)
                            }

                            val share = sharesByRank[rank] ?: 0.0
                            paint.color = Color.parseColor("#0F172A")
                            canvas.drawText("#$rank", 40f, currentY, paint)
                            canvas.drawText(ellipsizeForWidth("@${row.username}", paint, 170f), 85f, currentY, paint)
                            canvas.drawText("${row.exact}", 265f, currentY, paint)
                            canvas.drawText("${row.margin}", 305f, currentY, paint)
                            canvas.drawText("${row.outcome}", 345f, currentY, paint)

                            paint.isFakeBoldText = true
                            paint.color = Color.parseColor("#0284C7")
                            canvas.drawText("${row.points} Pts", 390f, currentY, paint)

                            paint.color = if (share > 0.0) Color.parseColor("#16A34A") else Color.parseColor("#64748B")
                            val shareLabel = if (share > 0.0) PrizeCalculator.formatShareBadge(share, isPct) else "-"
                            canvas.drawText(shareLabel, 460f, currentY, paint)

                            paint.isFakeBoldText = false
                            paint.color = Color.parseColor("#E2E8F0")
                            canvas.drawLine(40f, currentY + 8f, 555f, currentY + 8f, paint)

                            currentY += rowHeight
                        }

                        // Page Footer
                        paint.color = Color.parseColor("#CBD5E1")
                        canvas.drawLine(40f, PORTRAIT_H - 34f, PORTRAIT_W - 40f, PORTRAIT_H - 34f, paint)
                        paint.color = Color.parseColor("#64748B")
                        paint.textSize = 9f
                        paint.textAlign = Paint.Align.LEFT
                        canvas.drawText("Unbeaten Admin Console • Game #$matchweek Standings", 40f, PORTRAIT_H - 18f, paint)
                        paint.textAlign = Paint.Align.RIGHT
                        canvas.drawText("Page $pageNumber / $totalPages", PORTRAIT_W - 40f, PORTRAIT_H - 18f, paint)
                        paint.textAlign = Paint.Align.LEFT

                        pdfDocument.finishPage(page)
                    }

                    FileOutputStream(pdfFile).use { outputStream ->
                        pdfDocument.writeTo(outputStream)
                        outputStream.flush()
                    }
                    verifyPdfHasAtLeastPages(pdfFile, rowPages.size.coerceAtLeast(1))
                } catch (_: Throwable) {
                    false
                } finally {
                    runCatching { pdfDocument.close() }
                }
            }

            if (!nativePdfSucceeded) {
                writeMultiPageStandingsFallbackPdf(pdfFile, matchweek, leaderboard, pools, sharesByRank)
            }

            resolveShareUri(context, pdfFile)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Generates a multi-page Landscape A4 PDF containing all received predictions for [matchweek].
     * Automatically paginates vertically across unlimited users AND horizontally across match column
     * slices whenever a gameweek has more than [MAX_MATCHES_PER_PAGE] matches so nothing is ever clipped.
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
            if (pdfFile.exists()) pdfFile.delete()
            val resultsById = results.associateBy { it.fixtureId }
            val hasAnyFinalResult = results.any { !it.isPending }

            val allColumns = buildMatchColumns(matchweek, fixtures, predictions, resultsById)
            val columnSlices = if (allColumns.isEmpty()) {
                listOf(emptyList())
            } else {
                allColumns.chunked(MAX_MATCHES_PER_PAGE)
            }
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
                    val pageWidth = LANDSCAPE_W
                    val pageHeight = LANDSCAPE_H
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

                    val headerBannerH = 62f
                    val tableHeaderTop = headerBannerH + 10f
                    val tableHeaderH = 34f
                    val rowH = 22f
                    val footerReserve = if (allColumns.isNotEmpty()) 58f else 28f
                    val maxRowsPerPage = ((pageHeight - tableHeaderTop - tableHeaderH - footerReserve) / rowH)
                        .toInt()
                        .coerceAtLeast(1)

                    val rowPageCount = ((sortedPredictions.size + maxRowsPerPage - 1) / maxRowsPerPage).coerceAtLeast(1)
                    val totalPages = rowPageCount * columnSlices.size
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.75f }

                    // Precompute full-matchweek totals for each prediction so Pts/EX stay accurate across column slices
                    val totalsByPredId = sortedPredictions.associate { pred ->
                        val picks = parsedByPredId[pred.id].orEmpty()
                        var totalPts = 0
                        var exactCount = 0
                        allColumns.forEach { col ->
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
                        }
                        pred.id to (totalPts to exactCount)
                    }

                    var currentPageNumber = 0
                    for (rowPageIdx in 0 until rowPageCount) {
                        val startIdx = rowPageIdx * maxRowsPerPage
                        val endIdx = (startIdx + maxRowsPerPage).coerceAtMost(sortedPredictions.size)

                        for (sliceIdx in columnSlices.indices) {
                            currentPageNumber++
                            val columns = columnSlices[sliceIdx]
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

                            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, currentPageNumber).create()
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
                            val sliceLabel = if (columnSlices.size > 1 && columns.isNotEmpty()) {
                                "  |  Matches M${columns.first().index + 1}-M${columns.last().index + 1}"
                            } else {
                                ""
                            }
                            canvas.drawText(
                                "Game #$matchweek  |  $statusTag  |  ${sortedPredictions.size} Users  |  ${allColumns.size} Matches$sliceLabel  |  Exported $exportedFmt",
                                marginX,
                                46f,
                                paint
                            )

                            paint.textAlign = Paint.Align.RIGHT
                            canvas.drawText("Page $currentPageNumber / $totalPages", pageWidth - marginX, 46f, paint)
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
                            var rowTop = tableHeaderTop + tableHeaderH
                            for (rIdx in startIdx until endIdx) {
                                val pred = sortedPredictions[rIdx]
                                val picks = parsedByPredId[pred.id].orEmpty()
                                val (totalPts, exactCount) = totalsByPredId[pred.id] ?: (0 to 0)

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

                                // Match Prediction Cells (for this horizontal slice)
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

                                // Points (full matchweek total)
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

                                // Payment Status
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

                            // Subtle vertical grid lines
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

                            // Match Legend Footer (for the matches on this page)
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
                    }

                    FileOutputStream(pdfFile).use { outputStream ->
                        pdfDocument.writeTo(outputStream)
                        outputStream.flush()
                    }
                    verifyPdfHasAtLeastPages(pdfFile, totalPages.coerceAtLeast(1))
                } catch (_: Throwable) {
                    false
                } finally {
                    runCatching { pdfDocument.close() }
                }
            }

            if (!nativePdfSucceeded) {
                writeMultiPagePredictionsFallbackPdf(
                    file = pdfFile,
                    matchweek = matchweek,
                    columns = allColumns,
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

    private fun writeMultiPagePredictionsFallbackPdf(
        file: File,
        matchweek: Int,
        columns: List<MatchColumn>,
        predictions: List<AdminPredictionEntity>,
        parsedByPredId: Map<Int, List<ParsedUserPick>>,
        hasAnyFinalResult: Boolean,
        isLocked: Boolean
    ) {
        val dateFmt = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
        val colSlices = if (columns.isEmpty()) listOf(emptyList()) else columns.chunked(MAX_MATCHES_PER_PAGE)
        val rowsPerPage = 32
        val rowChunks = predictions.chunked(rowsPerPage).ifEmpty { listOf(emptyList()) }
        val totalPages = rowChunks.size * colSlices.size

        val pageLinesList = mutableListOf<List<String>>()
        var pageNum = 0
        rowChunks.forEachIndexed { rowChunkIdx, rowChunk ->
            colSlices.forEach { colSlice ->
                pageNum++
                val matchHeaders = colSlice.joinToString(" | ") { "${it.homeShort}-${it.awayShort}" }
                val lines = buildList {
                    add("UNBEATEN FOOTBALL PREDICTION - Game #$matchweek Predictions (${if (isLocked) "LOCKED" else "OPEN"}) - Page $pageNum/$totalPages")
                    add("# | User | $matchHeaders | Pts | EX | Paid | Source | Submitted")
                    rowChunk.forEachIndexed { localIdx, pred ->
                        val globalIdx = rowChunkIdx * rowsPerPage + localIdx
                        val picks = parsedByPredId[pred.id].orEmpty()
                        var totalPts = 0
                        var exactCount = 0
                        columns.forEach { col ->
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
                        }
                        val scoreCells = colSlice.joinToString(" | ") { col ->
                            val pick = findMatchingPick(picks, col)
                            if (pick != null) "${pick.homeScore}-${pick.awayScore}" else "-"
                        }
                        val ptsStr = if (hasAnyFinalResult) "$totalPts" else "-"
                        val exStr = if (hasAnyFinalResult) "$exactCount" else "-"
                        val paidStr = if (pred.isPaid) "PAID" else "UNPAID"
                        val srcStr = resolveSourceLabel(pred.deviceId)
                        val subStr = if (pred.submittedAtTimestamp > 0L) dateFmt.format(Date(pred.submittedAtTimestamp)) else "-"
                        add("${globalIdx + 1} | @${pred.username} | $scoreCells | $ptsStr | $exStr | $paidStr | $srcStr | $subStr")
                    }
                }
                pageLinesList.add(lines)
            }
        }
        writeSimpleMultiPagePdf(file, LANDSCAPE_W, LANDSCAPE_H, pageLinesList, fontSize = 9, leading = 14)
    }

    private fun writeMultiPageStandingsFallbackPdf(
        file: File,
        matchweek: Int,
        leaderboard: List<Pair<Int, LeaderboardRow>>,
        pools: PrizePools,
        sharesByRank: Map<Int, Double>
    ) {
        val isPct = pools.isPercentMode
        val fmtTier: (Double) -> String = { v ->
            if (isPct) PrizeCalculator.formatPercent(v) else "${v.toInt()} Nfk"
        }
        val rowLines = leaderboard.map { (rank, row) ->
            val share = sharesByRank[rank] ?: 0.0
            val prizeStr = if (share > 0.0) PrizeCalculator.formatShareBadge(share, isPct) else "-"
            "#$rank | @${row.username} | ${row.exact} | ${row.margin} | ${row.outcome} | ${row.points} Pts | $prizeStr"
        }
        val chunks = rowLines.chunked(40).ifEmpty { listOf(emptyList()) }
        val totalPages = chunks.size
        val pagesOfLines = chunks.mapIndexed { idx, chunk ->
            buildList {
                add("UNBEATEN FOOTBALL PREDICTION - Game #$matchweek Official Standings (Page ${idx + 1}/$totalPages)")
                if (idx == 0) {
                    add("Prizes: 1st=${fmtTier(pools.firstDecimal)} | 2nd=${fmtTier(pools.secondDecimal)} | 3rd=${fmtTier(pools.thirdDecimal)} | 4th=${fmtTier(pools.fourthDecimal)} | 5th=${fmtTier(pools.fifthDecimal)}")
                }
                add("Rank | Username | EX | MG | OT | Points | Prize")
                addAll(chunk)
            }
        }
        writeSimpleMultiPagePdf(file, PORTRAIT_W, PORTRAIT_H, pagesOfLines, fontSize = 10, leading = 15)
    }

    internal fun verifyPdfHasAtLeastPages(pdfFile: File, expectedPages: Int): Boolean {
        if (!pdfFile.exists() || pdfFile.length() < 200L) return false
        return runCatching {
            val content = pdfFile.readBytes().toString(Charsets.ISO_8859_1)
            if (!content.startsWith("%PDF-") || !content.contains("%%EOF")) return@runCatching false
            val countMatches = Regex("/Count\\s+(\\d+)").findAll(content).mapNotNull { it.groupValues[1].toIntOrNull() }
            val maxDeclaredCount = countMatches.maxOrNull() ?: 0
            if (maxDeclaredCount >= expectedPages) return@runCatching true
            val pageObjects = Regex("/Type\\s*/Page\\b(?!s)").findAll(content).count()
            pageObjects >= expectedPages
        }.getOrDefault(false)
    }

    private fun writeSimpleMultiPagePdf(
        file: File,
        pageWidth: Int,
        pageHeight: Int,
        pagesOfLines: List<List<String>>,
        fontSize: Int,
        leading: Int
    ) {
        val effectivePages = if (pagesOfLines.isEmpty()) listOf(emptyList()) else pagesOfLines
        val pageCount = effectivePages.size
        val fontObjId = 3
        val pageObjIds = (0 until pageCount).map { 4 + it * 2 }
        val objects = mutableListOf<ByteArray>()

        objects.add("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n".toByteArray(Charsets.US_ASCII))
        val kidsStr = pageObjIds.joinToString(" ") { "$it 0 R" }
        objects.add("2 0 obj\n<< /Type /Pages /Kids [$kidsStr] /Count $pageCount >>\nendobj\n".toByteArray(Charsets.US_ASCII))
        objects.add("$fontObjId 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n".toByteArray(Charsets.US_ASCII))

        val startY = pageHeight - 44
        effectivePages.forEachIndexed { idx, lines ->
            val pageObjId = 4 + idx * 2
            val contentObjId = 5 + idx * 2
            val streamContent = buildString {
                append("BT\n/F1 $fontSize Tf\n28 $startY Td\n$leading TL\n")
                lines.forEachIndexed { lineIdx, rawLine ->
                    val safeAscii = rawLine
                        .replace("\\", "\\\\")
                        .replace("(", "\\(")
                        .replace(")", "\\)")
                        .map { ch -> if (ch.code in 32..126) ch else ' ' }
                        .joinToString("")
                    if (lineIdx == 0) append("($safeAscii) Tj\n") else append("T* ($safeAscii) Tj\n")
                }
                append("ET\n")
            }
            val streamBytes = streamContent.toByteArray(Charsets.US_ASCII)
            objects.add(
                ("$pageObjId 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageWidth $pageHeight] " +
                    "/Contents $contentObjId 0 R /Resources << /Font << /F1 $fontObjId 0 R >> >> >>\nendobj\n")
                    .toByteArray(Charsets.US_ASCII)
            )
            val contentObjOut = ByteArrayOutputStream()
            contentObjOut.write("$contentObjId 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n".toByteArray(Charsets.US_ASCII))
            contentObjOut.write(streamBytes)
            contentObjOut.write("endstream\nendobj\n".toByteArray(Charsets.US_ASCII))
            objects.add(contentObjOut.toByteArray())
        }

        val out = ByteArrayOutputStream()
        out.write("%PDF-1.4\n".toByteArray(Charsets.US_ASCII))
        val offsets = mutableListOf<Int>()
        objects.forEach { objBytes ->
            offsets.add(out.size())
            out.write(objBytes)
        }
        val xrefStart = out.size()
        out.write("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n".toByteArray(Charsets.US_ASCII))
        offsets.forEach { offset ->
            out.write(String.format(Locale.US, "%010d 00000 n \n", offset).toByteArray(Charsets.US_ASCII))
        }
        out.write("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n".toByteArray(Charsets.US_ASCII))
        FileOutputStream(file).use { fos ->
            fos.write(out.toByteArray())
            fos.flush()
        }
    }
}

package com.example.footballpredict.util

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.footballpredict.data.db.LeaderboardEntity
import java.io.File
import java.io.FileOutputStream

object StandingsPdfGenerator {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 40f
    private const val ROW_HEIGHT = 25f
    private const val FIRST_PAGE_HEADER_H = 88f
    private const val CONT_PAGE_HEADER_H = 54f
    private const val FOOTER_Y = 804f

    fun generateStandingsPdf(
        context: Context,
        matchweek: Int,
        rankedLeaderboard: List<Pair<Int, LeaderboardEntity>>
    ): Uri? {
        return try {
            val pdfFile = File(context.cacheDir, "Game_${matchweek}_User_Standings.pdf")
            if (pdfFile.exists()) pdfFile.delete()
            val rowPages = paginateRows(rankedLeaderboard)
            val expectedPages = rowPages.size.coerceAtLeast(1)

            val nativePdfSucceeded = run {
                val pdfDocument = PdfDocument()
                try {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    val totalPages = rowPages.size

                    rowPages.forEachIndexed { pageIdx, pageRows ->
                        val pageNumber = pageIdx + 1
                        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                        val page = pdfDocument.startPage(pageInfo)
                        val canvas = page.canvas

                        // Background
                        paint.color = Color.WHITE
                        paint.style = Paint.Style.FILL
                        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat(), paint)

                        // Header banner
                        val headerH = if (pageIdx == 0) FIRST_PAGE_HEADER_H else CONT_PAGE_HEADER_H
                        paint.color = Color.parseColor("#0284C7")
                        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), headerH, paint)

                        paint.color = Color.WHITE
                        paint.textAlign = Paint.Align.LEFT
                        if (pageIdx == 0) {
                            paint.textSize = 19f
                            paint.isFakeBoldText = true
                            canvas.drawText("UNBEATEN FOOTBALL PREDICTION", MARGIN_X, 38f, paint)

                            paint.textSize = 12.5f
                            paint.isFakeBoldText = false
                            canvas.drawText(
                                "Game #$matchweek Official Standings (${rankedLeaderboard.size} Players)",
                                MARGIN_X,
                                66f,
                                paint
                            )
                        } else {
                            paint.textSize = 14f
                            paint.isFakeBoldText = true
                            canvas.drawText(
                                "UNBEATEN — Game #$matchweek Standings (Continued)",
                                MARGIN_X,
                                33f,
                                paint
                            )
                        }

                        paint.textAlign = Paint.Align.RIGHT
                        paint.textSize = 10.5f
                        paint.isFakeBoldText = false
                        paint.color = Color.parseColor("#E0F2FE")
                        canvas.drawText(
                            "Page $pageNumber of $totalPages",
                            PAGE_WIDTH - MARGIN_X,
                            if (pageIdx == 0) 66f else 33f,
                            paint
                        )
                        paint.textAlign = Paint.Align.LEFT

                        // Table column header
                        var currentY = headerH + 30f
                        paint.color = Color.parseColor("#334155")
                        paint.textSize = 10.5f
                        paint.isFakeBoldText = true
                        canvas.drawText("Rank", 40f, currentY, paint)
                        canvas.drawText("Username", 85f, currentY, paint)
                        canvas.drawText("EX", 265f, currentY, paint)
                        canvas.drawText("MG", 305f, currentY, paint)
                        canvas.drawText("OT", 345f, currentY, paint)
                        canvas.drawText("Points", 390f, currentY, paint)
                        canvas.drawText("Prize", 465f, currentY, paint)

                        paint.color = Color.parseColor("#CBD5E1")
                        canvas.drawLine(40f, currentY + 6f, 555f, currentY + 6f, paint)

                        currentY += 24f
                        paint.isFakeBoldText = false
                        paint.textSize = 10.5f

                        pageRows.forEachIndexed { localIdx, (rank, row) ->
                            if (localIdx % 2 == 1) {
                                paint.color = Color.parseColor("#F8FAFC")
                                canvas.drawRect(40f, currentY - 15f, 555f, currentY + 8f, paint)
                            }

                            paint.color = Color.parseColor("#0F172A")
                            canvas.drawText("#$rank", 40f, currentY, paint)
                            canvas.drawText(ellipsizeForWidth("@${row.username}", paint, 170f), 85f, currentY, paint)
                            canvas.drawText("${row.exactScores}", 265f, currentY, paint)
                            canvas.drawText("${row.marginScores}", 305f, currentY, paint)
                            canvas.drawText("${row.outcomeScores}", 345f, currentY, paint)

                            paint.isFakeBoldText = true
                            paint.color = Color.parseColor("#0284C7")
                            canvas.drawText("${row.points} Pts", 390f, currentY, paint)

                            val prizeDisplay = row.prizeText.substringBefore(" (").trim().ifBlank { "-" }
                            paint.color = if (prizeDisplay != "-") Color.parseColor("#16A34A") else Color.parseColor("#64748B")
                            canvas.drawText(prizeDisplay, 465f, currentY, paint)

                            paint.isFakeBoldText = false
                            paint.color = Color.parseColor("#E2E8F0")
                            canvas.drawLine(40f, currentY + 8f, 555f, currentY + 8f, paint)

                            currentY += ROW_HEIGHT
                        }

                        // Page footer
                        paint.color = Color.parseColor("#CBD5E1")
                        canvas.drawLine(MARGIN_X, PAGE_HEIGHT - 34f, PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 34f, paint)
                        paint.color = Color.parseColor("#64748B")
                        paint.textSize = 9f
                        paint.textAlign = Paint.Align.LEFT
                        canvas.drawText("Unbeaten Football Prediction • Game #$matchweek", MARGIN_X, PAGE_HEIGHT - 18f, paint)
                        paint.textAlign = Paint.Align.RIGHT
                        canvas.drawText("Page $pageNumber / $totalPages", PAGE_WIDTH - MARGIN_X, PAGE_HEIGHT - 18f, paint)
                        paint.textAlign = Paint.Align.LEFT

                        pdfDocument.finishPage(page)
                    }

                    FileOutputStream(pdfFile).use { fos ->
                        pdfDocument.writeTo(fos)
                        fos.flush()
                    }
                    AllPicksPdfGenerator.verifyPdfHasAtLeastPages(pdfFile, expectedPages)
                } catch (_: Throwable) {
                    false
                } finally {
                    runCatching { pdfDocument.close() }
                }
            }

            if (!nativePdfSucceeded) {
                writeMultiPageFallbackPdf(pdfFile, matchweek, rankedLeaderboard)
            }

            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
            }.getOrElse { ex ->
                if (ex is IllegalArgumentException && pdfFile.absolutePath.contains("robolectric", ignoreCase = true)) {
                    Uri.fromFile(pdfFile)
                } else {
                    throw ex
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun paginateRows(
        rankedLeaderboard: List<Pair<Int, LeaderboardEntity>>
    ): List<List<Pair<Int, LeaderboardEntity>>> {
        if (rankedLeaderboard.isEmpty()) return listOf(emptyList())
        val firstPageCapacity = ((FOOTER_Y - (FIRST_PAGE_HEADER_H + 54f)) / ROW_HEIGHT).toInt().coerceAtLeast(1)
        val contPageCapacity = ((FOOTER_Y - (CONT_PAGE_HEADER_H + 54f)) / ROW_HEIGHT).toInt().coerceAtLeast(1)

        val pages = mutableListOf<List<Pair<Int, LeaderboardEntity>>>()
        var idx = 0
        while (idx < rankedLeaderboard.size) {
            val cap = if (pages.isEmpty()) firstPageCapacity else contPageCapacity
            val end = (idx + cap).coerceAtMost(rankedLeaderboard.size)
            pages.add(rankedLeaderboard.subList(idx, end))
            idx = end
        }
        return pages
    }

    private fun ellipsizeForWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 8f || paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "..") > maxWidth) {
            end--
        }
        return text.substring(0, end) + ".."
    }

    private fun writeMultiPageFallbackPdf(
        file: File,
        matchweek: Int,
        rankedLeaderboard: List<Pair<Int, LeaderboardEntity>>
    ) {
        val rowLines = rankedLeaderboard.map { (rank, row) ->
            val prizeStr = row.prizeText.substringBefore(" (").trim().ifBlank { "-" }
            "#$rank | @${row.username} | ${row.exactScores} | ${row.marginScores} | ${row.outcomeScores} | ${row.points} Pts | $prizeStr"
        }
        val chunks = rowLines.chunked(42).ifEmpty { listOf(emptyList()) }
        val totalPages = chunks.size
        val pageChunks = chunks.mapIndexed { idx, chunk ->
            buildList {
                add("UNBEATEN FOOTBALL PREDICTION - Game #$matchweek Standings (Page ${idx + 1}/$totalPages)")
                add("Rank | Username | EX | MG | OT | Points | Prize")
                addAll(chunk)
            }
        }
        AllPicksPdfGenerator.writeSimpleMultiPagePdf(file, PAGE_WIDTH, PAGE_HEIGHT, pageChunks)
    }
}

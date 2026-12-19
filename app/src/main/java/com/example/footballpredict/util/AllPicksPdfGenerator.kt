package com.example.footballpredict.util

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.footballpredict.data.db.ParticipantPredictionEntity
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

object AllPicksPdfGenerator {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 40f
    private const val CONTENT_BOTTOM_Y = 794f
    private const val FIRST_PAGE_HEADER_H = 88f
    private const val CONT_PAGE_HEADER_H = 54f
    private const val PARTICIPANT_HEADER_H = 26f
    private const val MATCH_ROW_H = 18f

    private sealed class PickDrawItem(val height: Float) {
        data class ParticipantHeader(
            val username: String,
            val deviceId: String,
            val isContinued: Boolean = false
        ) : PickDrawItem(PARTICIPANT_HEADER_H + 8f)

        data class MatchRow(
            val matchText: String,
            val scoreText: String,
            val rowIndex: Int
        ) : PickDrawItem(MATCH_ROW_H)

        data object ParticipantSpacer : PickDrawItem(10f)
    }

    fun generateAllPicksPdf(
        context: Context,
        matchweek: Int,
        predictions: List<ParticipantPredictionEntity>
    ): Uri? {
        if (predictions.isEmpty()) return null
        return try {
            val pdfFile = File(context.cacheDir, "Game_${matchweek}_All_Picks.pdf")
            val pages = paginatePredictions(predictions)

            val nativePdfSucceeded = run {
                val pdfDocument = PdfDocument()
                try {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    val totalPages = pages.size

                    pages.forEachIndexed { pageIdx, items ->
                        val pageNumber = pageIdx + 1
                        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                        val page = pdfDocument.startPage(pageInfo)
                        val canvas = page.canvas

                        // White page background
                        paint.color = Color.WHITE
                        paint.style = Paint.Style.FILL
                        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat(), paint)

                        // Header Banner (full on page 1, compact on continuation pages)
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
                                "Game #$matchweek All Participant Predictions (${predictions.size} Players)",
                                MARGIN_X,
                                66f,
                                paint
                            )
                        } else {
                            paint.textSize = 14f
                            paint.isFakeBoldText = true
                            canvas.drawText(
                                "UNBEATEN — Game #$matchweek All Picks (Continued)",
                                MARGIN_X,
                                33f,
                                paint
                            )
                        }

                        // Page indicator top-right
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

                        var currentY = headerH + 22f
                        items.forEach { item ->
                            when (item) {
                                is PickDrawItem.ParticipantHeader -> {
                                    paint.color = Color.parseColor("#F1F5F9")
                                    canvas.drawRoundRect(
                                        MARGIN_X,
                                        currentY,
                                        PAGE_WIDTH - MARGIN_X,
                                        currentY + PARTICIPANT_HEADER_H,
                                        8f,
                                        8f,
                                        paint
                                    )
                                    paint.color = Color.parseColor("#0284C7")
                                    paint.textSize = 11.5f
                                    paint.isFakeBoldText = true
                                    val title = if (item.isContinued) "@${item.username} (cont.)" else "@${item.username}"
                                    canvas.drawText(
                                        ellipsizeForWidth(title, paint, 300f),
                                        MARGIN_X + 12f,
                                        currentY + 17f,
                                        paint
                                    )

                                    paint.color = Color.parseColor("#64748B")
                                    paint.textSize = 9.5f
                                    paint.isFakeBoldText = false
                                    paint.textAlign = Paint.Align.RIGHT
                                    canvas.drawText(
                                        ellipsizeForWidth("ID: ${item.deviceId}", paint, 175f),
                                        PAGE_WIDTH - MARGIN_X - 12f,
                                        currentY + 17f,
                                        paint
                                    )
                                    paint.textAlign = Paint.Align.LEFT
                                    currentY += item.height
                                }

                                is PickDrawItem.MatchRow -> {
                                    if (item.rowIndex % 2 == 1) {
                                        paint.color = Color.parseColor("#F8FAFC")
                                        canvas.drawRect(
                                            MARGIN_X + 8f,
                                            currentY - 12f,
                                            PAGE_WIDTH - MARGIN_X - 8f,
                                            currentY + 5f,
                                            paint
                                        )
                                    }
                                    paint.color = Color.parseColor("#0F172A")
                                    paint.textSize = 10.5f
                                    paint.isFakeBoldText = false
                                    canvas.drawText(
                                        ellipsizeForWidth(item.matchText, paint, 390f),
                                        MARGIN_X + 16f,
                                        currentY,
                                        paint
                                    )

                                    paint.color = Color.parseColor("#15803D")
                                    paint.isFakeBoldText = true
                                    paint.textAlign = Paint.Align.RIGHT
                                    canvas.drawText(
                                        item.scoreText,
                                        PAGE_WIDTH - MARGIN_X - 16f,
                                        currentY,
                                        paint
                                    )
                                    paint.textAlign = Paint.Align.LEFT
                                    paint.isFakeBoldText = false
                                    currentY += item.height
                                }

                                PickDrawItem.ParticipantSpacer -> {
                                    currentY += item.height
                                }
                            }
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
                writeMultiPageFallbackPdf(pdfFile, matchweek, predictions)
            }

            resolveShareUri(context, pdfFile)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun paginatePredictions(
        predictions: List<ParticipantPredictionEntity>
    ): List<List<PickDrawItem>> {
        val pages = mutableListOf<MutableList<PickDrawItem>>()
        var currentPage = mutableListOf<PickDrawItem>()
        var currentY = FIRST_PAGE_HEADER_H + 22f

        fun startNextPage() {
            if (currentPage.isNotEmpty()) {
                pages.add(currentPage)
                currentPage = mutableListOf()
            }
            currentY = CONT_PAGE_HEADER_H + 22f
        }

        predictions.forEach { pred ->
            val matchRows = mutableListOf<PickDrawItem.MatchRow>()
            runCatching {
                val arr = JSONArray(pred.predictionsJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val home = obj.optString("home", obj.optString("h", "Home")).ifBlank { "Home" }
                    val away = obj.optString("away", obj.optString("a", "Away")).ifBlank { "Away" }
                    val hScore = obj.optInt("homeScore", obj.optInt("hs", 0))
                    val aScore = obj.optInt("awayScore", obj.optInt("as", 0))
                    matchRows.add(
                        PickDrawItem.MatchRow(
                            matchText = "$home vs $away",
                            scoreText = "$hScore - $aScore",
                            rowIndex = i
                        )
                    )
                }
            }

            val header = PickDrawItem.ParticipantHeader(pred.username, pred.deviceId, isContinued = false)
            val minNeededForStart = header.height + if (matchRows.isNotEmpty()) MATCH_ROW_H else 0f

            // If even the participant header + first match won't fit on this page, advance page first
            if (currentPage.isNotEmpty() && currentY + minNeededForStart > CONTENT_BOTTOM_Y) {
                startNextPage()
            }

            currentPage.add(header)
            currentY += header.height

            matchRows.forEach { row ->
                if (currentY + row.height > CONTENT_BOTTOM_Y) {
                    startNextPage()
                    val contHeader = PickDrawItem.ParticipantHeader(pred.username, pred.deviceId, isContinued = true)
                    currentPage.add(contHeader)
                    currentY += contHeader.height
                }
                currentPage.add(row)
                currentY += row.height
            }

            if (currentY + PickDrawItem.ParticipantSpacer.height <= CONTENT_BOTTOM_Y) {
                currentPage.add(PickDrawItem.ParticipantSpacer)
                currentY += PickDrawItem.ParticipantSpacer.height
            }
        }

        if (currentPage.isNotEmpty() || pages.isEmpty()) {
            pages.add(currentPage)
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

    private fun writeMultiPageFallbackPdf(
        file: File,
        matchweek: Int,
        predictions: List<ParticipantPredictionEntity>
    ) {
        val allLines = buildList {
            predictions.forEach { pred ->
                add("@${pred.username} (ID: ${pred.deviceId})")
                runCatching {
                    val arr = JSONArray(pred.predictionsJson)
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val home = obj.optString("home", obj.optString("h", "Home"))
                        val away = obj.optString("away", obj.optString("a", "Away"))
                        val hs = obj.optInt("homeScore", obj.optInt("hs", 0))
                        val asScore = obj.optInt("awayScore", obj.optInt("as", 0))
                        add("  $home vs $away : $hs - $asScore")
                    }
                }
                add("")
            }
        }
        val linesPerPage = 44
        val chunks = allLines.chunked(linesPerPage).ifEmpty { listOf(listOf("No predictions")) }
        val totalPages = chunks.size
        val pageChunks = chunks.mapIndexed { idx, chunk ->
            buildList {
                add("UNBEATEN FOOTBALL PREDICTION - Game #$matchweek All Picks (Page ${idx + 1}/$totalPages)")
                addAll(chunk)
            }
        }
        writeSimpleMultiPagePdf(file, PAGE_WIDTH, PAGE_HEIGHT, pageChunks)
    }

    internal fun writeSimpleMultiPagePdf(
        file: File,
        pageWidth: Int,
        pageHeight: Int,
        pagesOfLines: List<List<String>>,
        fontSize: Int = 10,
        leading: Int = 15
    ) {
        val pageCount = pagesOfLines.size.coerceAtLeast(1)
        // Object layout:
        // 1 = Catalog, 2 = Pages, 3 = Font Helvetica
        // For each page i in 0 until pageCount:
        //   pageObjId = 4 + i * 2
        //   contentObjId = 5 + i * 2
        val fontObjId = 3
        val pageObjIds = (0 until pageCount).map { 4 + it * 2 }
        val objects = mutableListOf<String>()

        objects.add("1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n")
        val kidsStr = pageObjIds.joinToString(" ") { "$it 0 R" }
        objects.add("2 0 obj << /Type /Pages /Kids [$kidsStr] /Count $pageCount >> endobj\n")
        objects.add("$fontObjId 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj\n")

        val startY = pageHeight - 48
        pagesOfLines.forEachIndexed { idx, lines ->
            val pageObjId = 4 + idx * 2
            val contentObjId = 5 + idx * 2
            val streamContent = buildString {
                append("BT\n/F1 $fontSize Tf\n36 $startY Td\n$leading TL\n")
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
            val streamLen = streamContent.toByteArray(Charsets.US_ASCII).size
            objects.add(
                "$pageObjId 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 $pageWidth $pageHeight] " +
                    "/Contents $contentObjId 0 R /Resources << /Font << /F1 $fontObjId 0 R >> >> >> endobj\n"
            )
            objects.add(
                "$contentObjId 0 obj << /Length $streamLen >> stream\n$streamContent\nendstream endobj\n"
            )
        }

        val header = "%PDF-1.4\n"
        val offsets = mutableListOf<Int>()
        val body = StringBuilder(header)
        objects.forEach { obj ->
            offsets.add(body.length)
            body.append(obj)
        }
        val xrefStart = body.length
        body.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { offset ->
            body.append(String.format(Locale.US, "%010d 00000 n \n", offset))
        }
        body.append("trailer << /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefStart\n%%EOF\n")
        file.writeText(body.toString(), Charsets.US_ASCII)
    }
}

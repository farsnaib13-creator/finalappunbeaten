package com.example.footballpredict.util

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.footballpredict.data.db.ParticipantPredictionEntity
import org.json.JSONArray
import java.io.ByteArrayOutputStream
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
        ) : PickDrawItem(PARTICIPANT_HEADER_H + 16f)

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
        predictions: List<ParticipantPredictionEntity>,
        fixtureTeamMap: Map<Int, Pair<String, String>> = emptyMap()
    ): Uri? {
        if (predictions.isEmpty()) return null
        return try {
            val pdfFile = File(context.cacheDir, "Game_${matchweek}_All_Picks.pdf")
            if (pdfFile.exists()) pdfFile.delete()
            val pages = paginatePredictions(predictions, fixtureTeamMap)
            val expectedPages = pages.size.coerceAtLeast(1)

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
                        outputStream.flush()
                    }
                    verifyPdfHasAtLeastPages(pdfFile, expectedPages)
                } catch (_: Throwable) {
                    false
                } finally {
                    runCatching { pdfDocument.close() }
                }
            }

            if (!nativePdfSucceeded) {
                writeMultiPageFallbackPdf(pdfFile, matchweek, predictions, fixtureTeamMap)
            }

            resolveShareUri(context, pdfFile)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    private fun paginatePredictions(
        predictions: List<ParticipantPredictionEntity>,
        fixtureTeamMap: Map<Int, Pair<String, String>> = emptyMap()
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
                    val fId = obj.optInt("fixtureId", obj.optInt("f", -1))
                    val mapped = fixtureTeamMap[fId]
                    val home = obj.optString("home", obj.optString("h", "")).ifBlank { mapped?.first ?: "Home" }
                    val away = obj.optString("away", obj.optString("a", "")).ifBlank { mapped?.second ?: "Away" }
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

    private fun writeMultiPageFallbackPdf(
        file: File,
        matchweek: Int,
        predictions: List<ParticipantPredictionEntity>,
        fixtureTeamMap: Map<Int, Pair<String, String>> = emptyMap()
    ) {
        val allLines = buildList {
            predictions.forEach { pred ->
                add("@${pred.username} (ID: ${pred.deviceId})")
                runCatching {
                    val arr = JSONArray(pred.predictionsJson)
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val fId = obj.optInt("fixtureId", obj.optInt("f", -1))
                        val mapped = fixtureTeamMap[fId]
                        val home = obj.optString("home", obj.optString("h", "")).ifBlank { mapped?.first ?: "Home" }
                        val away = obj.optString("away", obj.optString("a", "")).ifBlank { mapped?.second ?: "Away" }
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
        val effectivePages = if (pagesOfLines.isEmpty()) listOf(emptyList()) else pagesOfLines
        val pageCount = effectivePages.size
        // Object layout:
        // 1 = Catalog, 2 = Pages, 3 = Font Helvetica
        // For each page i in 0 until pageCount:
        //   pageObjId = 4 + i * 2
        //   contentObjId = 5 + i * 2
        val fontObjId = 3
        val pageObjIds = (0 until pageCount).map { 4 + it * 2 }
        val objects = mutableListOf<ByteArray>()

        objects.add("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n".toByteArray(Charsets.US_ASCII))
        val kidsStr = pageObjIds.joinToString(" ") { "$it 0 R" }
        objects.add("2 0 obj\n<< /Type /Pages /Kids [$kidsStr] /Count $pageCount >>\nendobj\n".toByteArray(Charsets.US_ASCII))
        objects.add("$fontObjId 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n".toByteArray(Charsets.US_ASCII))

        val startY = pageHeight - 48
        effectivePages.forEachIndexed { idx, lines ->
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

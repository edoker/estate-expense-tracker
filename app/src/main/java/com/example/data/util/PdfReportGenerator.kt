package com.example.data.util

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.data.model.Expense
import com.example.data.model.ProjectMember
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfReportGenerator {

    private const val PAGE_WIDTH = 595 // Standard A4 width in points
    private const val PAGE_HEIGHT = 842 // Standard A4 height in points
    private const val MARGIN = 36f

    fun generateReport(
        context: Context,
        projectName: String,
        dateRangeLabel: String,
        transactions: List<Expense>,
        members: Map<String, ProjectMember>,
        memberFilterLabel: String? = null
    ): File {
        val pdfDocument = PdfDocument()

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        val totalGave = transactions.filter { !it.isIncome }.sumOf { it.amount }
        val totalGot = transactions.filter { it.isIncome }.sumOf { it.amount }
        val netBalance = totalGot - totalGave

        val dateFormat = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.getDefault())
        val generatedTimestamp = dateFormat.format(Date())

        val allPayerUids = (transactions.filter { !it.isIncome }.map { it.paidByUid } + members.keys).distinct()
        val spendingByMember = allPayerUids.mapNotNull { uid ->
            val spent = transactions.filter { !it.isIncome && it.paidByUid == uid }.sumOf { it.amount }
            val member = members[uid]
            val name = member?.name?.ifBlank { member.email.substringBefore("@") }
                ?: if (uid.isNotBlank()) "Partner (${uid.take(4)})" else "Partner"
            if (spent > 0.0 || (members.containsKey(uid) && allPayerUids.size <= 4)) {
                Triple(name, spent, if (totalGave > 0) (spent / totalGave * 100) else 0.0)
            } else null
        }.sortedByDescending { it.second }

        val memberKpiHeight = if (spendingByMember.size > 3) 58f else 46f
        val footerTopY = PAGE_HEIGHT - MARGIN - 16f
        val firstPageTableStartY = MARGIN + 74f + 54f + 12f + memberKpiHeight + 14f + 24f
        val otherPageTableStartY = MARGIN + 36f + 24f

        val tagMeasurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val tagColumnMaxWidth = 96f

        data class PreparedRow(
            val expense: Expense,
            val tagLines: List<String>,
            val rowHeight: Float
        )

        val preparedRows = transactions.map { txn ->
            val tagStr = TagUtils.formatTagsForReport(txn.tags)
            val lines = if (tagStr.isEmpty()) {
                listOf("-")
            } else {
                wrapTextToLines(tagStr, tagMeasurePaint, tagColumnMaxWidth, maxLines = 2)
            }
            val height = if (lines.size > 1) 30f else 22f
            PreparedRow(txn, lines, height)
        }

        // Pre-paginate rows accurately using dynamic heights
        val pages = mutableListOf<List<PreparedRow>>()
        if (preparedRows.isEmpty()) {
            pages.add(emptyList())
        } else {
            var currentPageRows = mutableListOf<PreparedRow>()
            var currentY = firstPageTableStartY
            for (row in preparedRows) {
                if (currentPageRows.isNotEmpty() && currentY + row.rowHeight > footerTopY) {
                    pages.add(currentPageRows)
                    currentPageRows = mutableListOf()
                    currentY = otherPageTableStartY
                }
                currentPageRows.add(row)
                currentY += row.rowHeight
            }
            if (currentPageRows.isNotEmpty()) {
                pages.add(currentPageRows)
            }
        }
        val totalPages = pages.size

        for (pageIdx in pages.indices) {
            val pageNumber = pageIdx + 1
            val pageRows = pages[pageIdx]
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val page = pdfDocument.startPage(pageInfo)
            val canvas = page.canvas

            var y = MARGIN

            // Draw Header on First Page
            if (pageNumber == 1) {
                // Header Banner
                paint.color = Color.rgb(24, 43, 73) // Deep Navy
                paint.style = Paint.Style.FILL
                val headerRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 64f)
                canvas.drawRoundRect(headerRect, 8f, 8f, paint)

                textPaint.color = Color.WHITE
                textPaint.textSize = 18f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                canvas.drawText("SPENDSYNC REPORT", MARGIN + 16f, y + 28f, textPaint)

                textPaint.textSize = 10.5f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                textPaint.color = Color.rgb(210, 225, 245)
                val periodText = if (memberFilterLabel.isNullOrBlank()) {
                    "Project: $projectName   |   Period: $dateRangeLabel"
                } else {
                    "Project: $projectName   |   Period: $dateRangeLabel   |   Member: $memberFilterLabel"
                }
                canvas.drawText(periodText, MARGIN + 16f, y + 48f, textPaint)

                y += 74f

                // Summary Cards
                val cardWidth = (PAGE_WIDTH - (MARGIN * 2) - 16f) / 3f
                val cardHeight = 54f

                // Card 1: Total Received (You Got)
                drawSummaryCard(
                    canvas, MARGIN, y, cardWidth, cardHeight,
                    title = "TOTAL RECEIVED (YOU GOT)",
                    amountStr = formatIndianCurrency(totalGot),
                    bgColor = Color.rgb(235, 248, 238),
                    accentColor = Color.rgb(46, 125, 50)
                )

                // Card 2: Total Paid (You Gave)
                drawSummaryCard(
                    canvas, MARGIN + cardWidth + 8f, y, cardWidth, cardHeight,
                    title = "TOTAL PAID (YOU GAVE)",
                    amountStr = formatIndianCurrency(totalGave),
                    bgColor = Color.rgb(254, 242, 242),
                    accentColor = Color.rgb(211, 47, 47)
                )

                // Card 3: Net Balance
                val netColor = if (netBalance >= 0) Color.rgb(46, 125, 50) else Color.rgb(211, 47, 47)
                val netPrefix = if (netBalance > 0) "+" else ""
                drawSummaryCard(
                    canvas, MARGIN + (cardWidth * 2) + 16f, y, cardWidth, cardHeight,
                    title = "NET BALANCE",
                    amountStr = "$netPrefix${formatIndianCurrency(netBalance)}",
                    bgColor = Color.rgb(243, 244, 246),
                    accentColor = netColor
                )

                y += cardHeight + 12f

                // -------------------------------------------------------------
                // KPI: Total Spent by Each Member
                // -------------------------------------------------------------
                val memberCardRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + memberKpiHeight)

                paint.color = Color.rgb(248, 250, 252)
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(memberCardRect, 6f, 6f, paint)

                paint.color = Color.rgb(226, 232, 240)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1f
                canvas.drawRoundRect(memberCardRect, 6f, 6f, paint)

                textPaint.color = Color.rgb(71, 85, 105)
                textPaint.textSize = 8f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                canvas.drawText("TOTAL SPENT BY MEMBER (EXPENSE BREAKDOWN)", MARGIN + 12f, y + 14f, textPaint)

                if (spendingByMember.isEmpty()) {
                    textPaint.color = Color.rgb(148, 163, 184)
                    textPaint.textSize = 9f
                    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
                    canvas.drawText("No member expense spending recorded in this period.", MARGIN + 12f, y + 32f, textPaint)
                } else {
                    val count = minOf(spendingByMember.size, 6)
                    val colCount = if (count <= 3) count else 3
                    val itemWidth = (PAGE_WIDTH - (MARGIN * 2) - 24f) / colCount

                    for (idx in 0 until count) {
                        val (memName, spentAmount, pct) = spendingByMember[idx]
                        val rowIdx = idx / colCount
                        val colIdx = idx % colCount
                        val itemX = MARGIN + 12f + (colIdx * itemWidth)
                        val itemY = y + 28f + (rowIdx * 20f)

                        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        textPaint.textSize = 8.5f
                        textPaint.color = Color.rgb(30, 41, 59)
                        val truncatedName = if (memName.length > 15) memName.substring(0, 13) + ".." else memName
                        canvas.drawText("$truncatedName:", itemX, itemY, textPaint)

                        val nameWidth = textPaint.measureText("$truncatedName: ")
                        textPaint.color = Color.rgb(211, 47, 47)
                        textPaint.textSize = 9f
                        canvas.drawText(formatIndianCurrency(spentAmount), itemX + nameWidth, itemY, textPaint)

                        val amtWidth = textPaint.measureText(formatIndianCurrency(spentAmount))
                        textPaint.color = Color.rgb(100, 116, 139)
                        textPaint.textSize = 7.5f
                        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                        canvas.drawText(" (${pct.toInt()}%)", itemX + nameWidth + amtWidth + 2f, itemY, textPaint)
                    }
                }

                y += memberKpiHeight + 14f
            } else {
                // Secondary Page Header
                paint.color = Color.rgb(245, 247, 250)
                paint.style = Paint.Style.FILL
                canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 28f, paint)

                textPaint.color = Color.rgb(55, 65, 81)
                textPaint.textSize = 10f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val subHeader = if (memberFilterLabel.isNullOrBlank()) {
                    "Project: $projectName (Continued)  |  $dateRangeLabel"
                } else {
                    "Project: $projectName (Continued)  |  $dateRangeLabel  |  Member: $memberFilterLabel"
                }
                canvas.drawText(subHeader, MARGIN + 8f, y + 18f, textPaint)

                y += 36f
            }

            // Table Header
            val tableTop = y
            paint.color = Color.rgb(229, 231, 235)
            paint.style = Paint.Style.FILL
            canvas.drawRect(MARGIN, tableTop, PAGE_WIDTH - MARGIN, tableTop + 24f, paint)

            textPaint.color = Color.rgb(17, 24, 39)
            textPaint.textSize = 9f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

            val colDate = MARGIN + 6f
            val colType = MARGIN + 62f
            val colParty = MARGIN + 114f
            val colTags = MARGIN + 236f
            val colMode = MARGIN + 340f
            val colHandled = MARGIN + 394f
            val colAmount = PAGE_WIDTH - MARGIN - 6f

            canvas.drawText("Date", colDate, tableTop + 16f, textPaint)
            canvas.drawText("Type", colType, tableTop + 16f, textPaint)
            canvas.drawText("Party", colParty, tableTop + 16f, textPaint)
            canvas.drawText("Tags", colTags, tableTop + 16f, textPaint)
            canvas.drawText("Mode", colMode, tableTop + 16f, textPaint)
            canvas.drawText("Paid By", colHandled, tableTop + 16f, textPaint)

            textPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText("Amount", colAmount, tableTop + 16f, textPaint)
            textPaint.textAlign = Paint.Align.LEFT

            y += 24f

            // Table Rows
            if (pageRows.isEmpty()) {
                textPaint.color = Color.GRAY
                textPaint.textSize = 11f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
                canvas.drawText("No transactions found for the selected period.", MARGIN + 12f, y + 24f, textPaint)
                y += 40f
            } else {
                pageRows.forEachIndexed { idx, prepared ->
                    val txn = prepared.expense
                    val isEven = idx % 2 == 0
                    val rowHeight = prepared.rowHeight

                    if (isEven) {
                        paint.color = Color.rgb(249, 250, 251)
                        paint.style = Paint.Style.FILL
                        canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + rowHeight, paint)
                    }

                    textPaint.textSize = 8.5f
                    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)

                    // Date
                    textPaint.color = Color.rgb(55, 65, 81)
                    val dateStr = txn.date.formatDate()
                    canvas.drawText(dateStr, colDate, y + 14f, textPaint)

                    // Type
                    val isIncome = txn.isIncome
                    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    if (isIncome) {
                        textPaint.color = Color.rgb(46, 125, 50)
                        canvas.drawText("YOU GOT", colType, y + 14f, textPaint)
                    } else {
                        textPaint.color = Color.rgb(211, 47, 47)
                        canvas.drawText("YOU GAVE", colType, y + 14f, textPaint)
                    }

                    // Party Name (truncated cleanly to column width)
                    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                    textPaint.color = Color.rgb(17, 24, 39)
                    val partyText = truncateToWidth(txn.supplierName, textPaint, 116f)
                    canvas.drawText(partyText, colParty, y + 14f, textPaint)

                    // Tags (1 or 2 wrapped lines in accent navy-blue)
                    textPaint.textSize = 8f
                    textPaint.color = if (txn.tags.isEmpty()) Color.rgb(148, 163, 184) else Color.rgb(47, 95, 138)
                    prepared.tagLines.forEachIndexed { lineIdx, lineText ->
                        canvas.drawText(lineText, colTags, y + 13.5f + (lineIdx * 10f), textPaint)
                    }

                    // Mode
                    textPaint.textSize = 8.5f
                    textPaint.color = Color.rgb(75, 85, 99)
                    val modeText = truncateToWidth(txn.paymentMode.ifBlank { "UPI" }, textPaint, 50f)
                    canvas.drawText(modeText, colMode, y + 14f, textPaint)

                    // Handled By
                    val handler = members[txn.paidByUid]?.name?.ifBlank { members[txn.paidByUid]?.email } ?: "Partner"
                    val handlerText = truncateToWidth(handler, textPaint, 60f)
                    canvas.drawText(handlerText, colHandled, y + 14f, textPaint)

                    // Amount
                    textPaint.textAlign = Paint.Align.RIGHT
                    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    if (isIncome) {
                        textPaint.color = Color.rgb(46, 125, 50)
                        canvas.drawText("+${formatIndianCurrency(txn.amount)}", colAmount, y + 14f, textPaint)
                    } else {
                        textPaint.color = Color.rgb(211, 47, 47)
                        canvas.drawText("-${formatIndianCurrency(txn.amount)}", colAmount, y + 14f, textPaint)
                    }
                    textPaint.textAlign = Paint.Align.LEFT

                    y += rowHeight
                }
            }

            // Footer
            val footerY = PAGE_HEIGHT - MARGIN + 12f
            paint.color = Color.rgb(209, 213, 219)
            paint.strokeWidth = 0.8f
            canvas.drawLine(MARGIN, footerY - 14f, PAGE_WIDTH - MARGIN, footerY - 14f, paint)

            textPaint.textSize = 8.5f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textPaint.color = Color.rgb(107, 114, 128)
            canvas.drawText("Generated on $generatedTimestamp  •  SpendSync", MARGIN, footerY, textPaint)

            textPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText("Page $pageNumber of $totalPages", PAGE_WIDTH - MARGIN, footerY, textPaint)
            textPaint.textAlign = Paint.Align.LEFT

            pdfDocument.finishPage(page)
        }

        val reportsDir = File(context.cacheDir, "reports")
        if (!reportsDir.exists()) {
            reportsDir.mkdirs()
        }

        val cleanProject = projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val outputFile = File(reportsDir, "SpendSync_${cleanProject}_$timestamp.pdf")

        FileOutputStream(outputFile).use { out ->
            pdfDocument.writeTo(out)
        }
        pdfDocument.close()

        return outputFile
    }

    private fun drawSummaryCard(
        canvas: Canvas,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        title: String,
        amountStr: String,
        bgColor: Int,
        accentColor: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = bgColor
        paint.style = Paint.Style.FILL
        val cardRect = RectF(x, y, x + width, y + height)
        canvas.drawRoundRect(cardRect, 6f, 6f, paint)

        paint.color = accentColor
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawRoundRect(cardRect, 6f, 6f, paint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        textPaint.color = Color.rgb(75, 85, 99)
        textPaint.textSize = 8f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText(title, x + 10f, y + 18f, textPaint)

        textPaint.color = accentColor
        textPaint.textSize = 14f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText(amountStr, x + 10f, y + 42f, textPaint)
    }

    private fun truncateToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellipsisWidth = paint.measureText(ellipsis)
        if (ellipsisWidth >= maxWidth) return ellipsis
        var end = text.length
        while (end > 1 && paint.measureText(text, 0, end) + ellipsisWidth > maxWidth) {
            end--
        }
        return text.substring(0, end).trimEnd() + ellipsis
    }

    private fun wrapTextToLines(
        text: String,
        paint: Paint,
        maxWidth: Float,
        maxLines: Int
    ): List<String> {
        if (text.isBlank()) return listOf("-")
        if (paint.measureText(text) <= maxWidth || maxLines <= 1) {
            return listOf(truncateToWidth(text, paint, maxWidth))
        }

        val tokens = text.split(", ").filter { it.isNotBlank() }
        val lines = mutableListOf<String>()
        var currentLine = ""

        for (index in tokens.indices) {
            val token = tokens[index]
            val candidate = if (currentLine.isEmpty()) token else "$currentLine, $token"
            if (paint.measureText(candidate) <= maxWidth) {
                currentLine = candidate
            } else {
                if (currentLine.isEmpty()) {
                    // Single token exceeds maxWidth
                    if (lines.size == maxLines - 1) {
                        val remaining = tokens.subList(index, tokens.size).joinToString(", ")
                        lines.add(truncateToWidth(remaining, paint, maxWidth))
                        return lines
                    } else {
                        lines.add(truncateToWidth(token, paint, maxWidth))
                    }
                } else {
                    lines.add(currentLine)
                    if (lines.size == maxLines - 1) {
                        val remaining = tokens.subList(index, tokens.size).joinToString(", ")
                        lines.add(truncateToWidth(remaining, paint, maxWidth))
                        return lines
                    } else {
                        currentLine = token
                    }
                }
            }
        }

        if (currentLine.isNotEmpty() && lines.size < maxLines) {
            lines.add(truncateToWidth(currentLine, paint, maxWidth))
        }
        return if (lines.isEmpty()) listOf("-") else lines
    }

    fun openPdf(context: Context, file: File) {
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(Intent.createChooser(intent, "Open Report"))
        } catch (e: Exception) {
            // Fallback to share
            sharePdf(context, file)
        }
    }

    fun sharePdf(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share Report"))
    }
}

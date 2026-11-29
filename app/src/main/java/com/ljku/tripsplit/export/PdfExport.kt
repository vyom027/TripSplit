package com.ljku.tripsplit.export

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.common.Dates
import com.ljku.tripsplit.ui.design.LightTsColors
import java.io.OutputStream
import kotlin.math.max

/**
 * A4 (595 x 842 pt) report: title, dates, totals, balances, settle-up plan and every expense.
 * Long text wraps; tables continue on a new page (with their header repeated) when a page fills.
 */
internal class PdfExport(private val model: ExportModel) {

    private val doc = PdfDocument()
    private var page: PdfDocument.Page? = null
    private var canvas: Canvas? = null
    private var pageNumber = 0
    private var y = 0f

    private val colors = LightTsColors
    private val primary = colors.textPrimary.toArgb()
    private val secondary = colors.textSecondary.toArgb()
    private val positive = colors.positive.toArgb()
    private val negative = colors.negative.toArgb()

    private val titlePaint = textPaint(20f, bold = true, color = primary)
    private val headingPaint = textPaint(13f, bold = true, color = primary)
    private val bodyPaint = textPaint(9.5f, bold = false, color = primary)
    private val bodyBoldPaint = textPaint(9.5f, bold = true, color = primary)
    private val mutedPaint = textPaint(9f, bold = false, color = secondary)
    private val headerCellPaint = textPaint(8.5f, bold = true, color = secondary)
    private val positivePaint = textPaint(9.5f, bold = true, color = positive)
    private val negativePaint = textPaint(9.5f, bold = true, color = negative)
    private val linePaint = Paint().apply {
        color = colors.separator.toArgb()
        strokeWidth = 0.75f
    }
    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors.surfaceSecondary.toArgb() }

    fun writeTo(out: OutputStream) {
        try {
            newPage()
            drawHeader()
            drawBalances()
            drawSettlePlan()
            drawExpenses()
            finishPage()
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    // ------------------------------------------------------------------ sections

    private fun drawHeader() {
        val title = layout(model.trip.name.ifBlank { "Trip" }, titlePaint, CONTENT_WIDTH)
        drawLayout(title, MARGIN, y)
        y += title.height + 4f

        val subtitle = listOfNotNull(
            model.dateRange,
            "${model.peopleCount} ${if (model.peopleCount == 1) "person" else "people"}",
            "Exported ${Dates.date(System.currentTimeMillis())}"
        ).joinToString(" · ")
        val sub = layout(subtitle, mutedPaint, CONTENT_WIDTH)
        drawLayout(sub, MARGIN, y)
        y += sub.height + 14f

        // Totals panel.
        val panelHeight = 50f
        val c = canvas ?: return
        c.drawRoundRect(RectF(MARGIN, y, MARGIN + CONTENT_WIDTH, y + panelHeight), 8f, 8f, panelPaint)
        val cells = listOf(
            "Group spent" to Money.format(model.groupTotal),
            "Personal" to Money.format(model.personalTotal),
            "Expenses" to model.expenses.size.toString()
        )
        val cellWidth = CONTENT_WIDTH / cells.size
        val valuePaint = titlePaint.copyWithSize(15f)
        cells.forEachIndexed { index, (label, value) ->
            val x = MARGIN + index * cellWidth + 12f
            drawText(label, x, y + 10f, headerCellPaint, maxWidth = cellWidth - 24f)
            drawText(value, x, y + 24f, valuePaint, maxWidth = cellWidth - 24f)
        }
        y += panelHeight + 22f
    }

    private fun drawBalances() {
        drawHeading("Balances")
        val columns = listOf(
            Col("Person", 175f),
            Col("Paid", 110f, alignEnd = true),
            Col("Share", 110f, alignEnd = true),
            Col("Balance", 120f, alignEnd = true)
        )
        drawTableHeader(columns)
        for (row in model.balanceRows) {
            val statusPaint = when {
                Money.isSettled(row.balance) -> mutedPaint
                row.balance > 0 -> positivePaint
                else -> negativePaint
            }
            drawTableRow(
                columns,
                listOf(row.name, Money.format(row.paid), Money.format(row.share), balanceStatus(row.balance)),
                listOf(bodyBoldPaint, bodyPaint, bodyPaint, statusPaint)
            ) { drawTableHeader(columns) }
        }
        y += 18f
    }

    private fun drawSettlePlan() {
        drawHeading("Settle-up plan")
        if (model.debts.isEmpty()) {
            drawParagraph("Everyone is settled up.")
            y += 18f
            return
        }
        val columns = listOf(Col("Who pays whom", 395f), Col("Amount", 120f, alignEnd = true))
        drawTableHeader(columns)
        for (tx in model.debts) {
            drawTableRow(
                columns,
                listOf("${model.name(tx.fromMemberId)} pays ${model.name(tx.toMemberId)}", Money.format(tx.amount)),
                listOf(bodyPaint, bodyBoldPaint)
            ) { drawTableHeader(columns) }
        }
        y += 18f
    }

    private fun drawExpenses() {
        drawHeading("Expenses")
        if (model.expenses.isEmpty()) {
            drawParagraph("No expenses recorded yet.")
            return
        }
        val columns = listOf(
            Col("Date", 62f),
            Col("Description", 178f),
            Col("Category", 70f),
            Col("Paid by", 120f),
            Col("Amount", 85f, alignEnd = true)
        )
        drawTableHeader(columns)
        for (expense in model.expenses) {
            val description = buildString {
                append(expense.description.ifBlank { "Expense" }.take(MAX_NOTE_CHARS))
                if (expense.isPersonal) append(" · Personal")
                expense.notes?.takeIf { it.isNotBlank() }?.let { append("\n").append(it.trim().take(MAX_NOTE_CHARS)) }
            }
            drawTableRow(
                columns,
                listOf(
                    Dates.date(expense.date),
                    description,
                    expense.category,
                    model.paidByText(expense),
                    Money.format(expense.totalAmount)
                ),
                listOf(mutedPaint, bodyPaint, mutedPaint, bodyPaint, bodyBoldPaint)
            ) { drawTableHeader(columns) }
        }
    }

    // ------------------------------------------------------------------ tables

    private class Col(val title: String, val width: Float, val alignEnd: Boolean = false)

    private fun drawHeading(text: String) {
        // Keep a heading together with at least its first rows.
        ensureSpace(HEADING_HEIGHT + 3 * MIN_ROW_HEIGHT)
        drawText(text, MARGIN, y, headingPaint)
        y += HEADING_HEIGHT
    }

    private fun drawParagraph(text: String) {
        val l = layout(text, bodyPaint, CONTENT_WIDTH)
        ensureSpace(l.height.toFloat())
        drawLayout(l, MARGIN, y)
        y += l.height + 6f
    }

    private fun drawTableHeader(columns: List<Col>) {
        ensureSpace(MIN_ROW_HEIGHT * 2)
        var x = MARGIN
        var height = 0f
        for (col in columns) {
            val l = layout(col.title, headerCellPaint, (col.width - 2 * CELL_PAD_X).toInt(), col.alignEnd)
            drawLayout(l, x + CELL_PAD_X, y)
            height = max(height, l.height.toFloat())
            x += col.width
        }
        y += height + CELL_PAD_Y
        canvas?.drawLine(MARGIN, y, MARGIN + CONTENT_WIDTH, y, linePaint)
    }

    /** Draws one row; when it doesn't fit, starts a new page and calls [onNewPage] first. */
    private fun drawTableRow(
        columns: List<Col>,
        cells: List<String>,
        paints: List<TextPaint>,
        onNewPage: () -> Unit = {}
    ) {
        val layouts = columns.mapIndexed { index, col ->
            layout(cells[index], paints[index], (col.width - 2 * CELL_PAD_X).toInt(), col.alignEnd)
        }
        val rowHeight = (layouts.maxOf { it.height } + 2 * CELL_PAD_Y).coerceAtLeast(MIN_ROW_HEIGHT)
        if (ensureSpace(rowHeight)) onNewPage()
        var x = MARGIN
        layouts.forEachIndexed { index, l ->
            drawLayout(l, x + CELL_PAD_X, y + CELL_PAD_Y)
            x += columns[index].width
        }
        y += rowHeight
        canvas?.drawLine(MARGIN, y, MARGIN + CONTENT_WIDTH, y, linePaint)
    }

    // ------------------------------------------------------------------ pages

    /** Starts a new page when [height] doesn't fit. Returns true when it did. */
    private fun ensureSpace(height: Float): Boolean {
        if (y + height <= PAGE_HEIGHT - MARGIN - FOOTER_HEIGHT) return false
        finishPage()
        newPage()
        return true
    }

    private fun newPage() {
        pageNumber++
        val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
        val p = doc.startPage(info)
        page = p
        canvas = p.canvas
        y = MARGIN
    }

    private fun finishPage() {
        val p = page ?: return
        val footerY = PAGE_HEIGHT - MARGIN + 6f
        canvas?.drawLine(MARGIN, footerY - 8f, MARGIN + CONTENT_WIDTH, footerY - 8f, linePaint)
        val left = "TripSplit · ${model.trip.name}"
        drawText(left, MARGIN, footerY, mutedPaint, maxWidth = CONTENT_WIDTH - 80f)
        val right = "Page $pageNumber"
        drawText(right, MARGIN + CONTENT_WIDTH - mutedPaint.measureText(right), footerY, mutedPaint)
        doc.finishPage(p)
        page = null
        canvas = null
    }

    // ------------------------------------------------------------------ drawing helpers

    private fun layout(text: CharSequence, paint: TextPaint, width: Int, alignEnd: Boolean = false): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
            .setAlignment(if (alignEnd) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()

    private fun layout(text: CharSequence, paint: TextPaint, width: Float): StaticLayout =
        layout(text, paint, width.toInt())

    private fun drawLayout(layout: StaticLayout, x: Float, top: Float) {
        val c = canvas ?: return
        c.save()
        c.translate(x, top)
        layout.draw(c)
        c.restore()
    }

    /** Single line of text whose top edge is at [top]. */
    private fun drawText(text: String, x: Float, top: Float, paint: TextPaint, maxWidth: Float = CONTENT_WIDTH) {
        val c = canvas ?: return
        val clipped = android.text.TextUtils.ellipsize(text, paint, maxWidth, android.text.TextUtils.TruncateAt.END)
        c.drawText(clipped, 0, clipped.length, x, top - paint.ascent(), paint)
    }

    private fun textPaint(size: Float, bold: Boolean, color: Int): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

    private fun TextPaint.copyWithSize(size: Float): TextPaint = TextPaint(this).apply { textSize = size }

    private companion object {
        const val PAGE_WIDTH = 595
        const val PAGE_HEIGHT = 842
        const val MARGIN = 40f
        const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN
        const val FOOTER_HEIGHT = 18f
        const val HEADING_HEIGHT = 24f
        const val MIN_ROW_HEIGHT = 20f
        const val CELL_PAD_X = 4f
        const val CELL_PAD_Y = 5f

        /** Keeps a single row from growing taller than a page. */
        const val MAX_NOTE_CHARS = 400
    }
}

package com.ljku.tripsplit.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import com.ljku.tripsplit.domain.Money
import com.ljku.tripsplit.ui.design.DarkTsColors
import com.ljku.tripsplit.ui.design.LightTsColors
import kotlin.math.max

/**
 * 1080 x 1350 summary card (Instagram portrait size): trip name, dates, group total, balances and
 * the settle-up plan, in the app's light or dark colours. Flat colours only, no gradients.
 */
internal object ImageExport {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    private const val OUTER = 48f
    private const val PAD = 56f
    private const val ROW = 54f
    private const val SECTION_GAP = 32f

    fun render(model: ExportModel, dark: Boolean): Bitmap {
        val c = if (dark) DarkTsColors else LightTsColors
        val textPrimary = c.textPrimary.toArgb()
        val textSecondary = c.textSecondary.toArgb()

        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(c.background.toArgb())

        val card = RectF(OUTER, OUTER, WIDTH - OUTER, HEIGHT - OUTER)
        canvas.drawRoundRect(card, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.surface.toArgb() })
        if (dark) {
            canvas.drawRoundRect(card, 56f, 56f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = c.separator.toArgb()
            })
        }

        val left = card.left + PAD
        val right = card.right - PAD
        val width = right - left
        val bottomLimit = card.bottom - PAD - 48f // room for the footer
        var y = card.top + PAD

        val brand = paint(30f, Typeface.BOLD, c.accent.toArgb())
        val title = paint(60f, Typeface.BOLD, textPrimary)
        val subtitle = paint(32f, Typeface.NORMAL, textSecondary)
        val label = paint(30f, Typeface.NORMAL, textSecondary)
        val hero = paint(84f, Typeface.BOLD, textPrimary)
        val heading = paint(36f, Typeface.BOLD, textPrimary)
        val rowText = paint(34f, Typeface.NORMAL, textPrimary)
        val rowStrong = paint(34f, Typeface.BOLD, textPrimary)
        val positive = paint(34f, Typeface.BOLD, c.positive.toArgb())
        val negative = paint(34f, Typeface.BOLD, c.negative.toArgb())
        val muted = paint(34f, Typeface.NORMAL, textSecondary)
        val footer = paint(28f, Typeface.NORMAL, c.textTertiary.toArgb())
        val divider = Paint().apply {
            color = c.separator.toArgb()
            strokeWidth = 2f
        }

        y = text(canvas, "TripSplit", left, y, brand, width) + 12f

        val tripName = model.trip.name.ifBlank { "Trip" }
        val name = StaticLayout.Builder
            .obtain(tripName, 0, tripName.length, title, width.toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(left, y)
        name.draw(canvas)
        canvas.restore()
        y += name.height + 8f

        val sub = listOfNotNull(
            model.dateRange,
            "${model.peopleCount} ${if (model.peopleCount == 1) "person" else "people"}"
        ).joinToString(" · ")
        y = text(canvas, sub, left, y, subtitle, width) + SECTION_GAP

        y = text(canvas, "Group total", left, y, label, width) + 4f
        y = text(canvas, Money.format(model.groupTotal), left, y, hero, width) + SECTION_GAP

        canvas.drawLine(left, y, right, y, divider)
        y += SECTION_GAP

        // Fit both lists into the space left, giving each at least a couple of rows.
        val headingHeight = lineHeight(heading) + 12f
        val planCount = max(model.debts.size, 1)
        val slots = ((bottomLimit - y - 2 * headingHeight - 2 * SECTION_GAP) / ROW).toInt().coerceAtLeast(2)
        var balanceSlots = model.balanceRows.size
        var planSlots = planCount
        while (balanceSlots + planSlots > slots && (balanceSlots > 2 || planSlots > 2)) {
            if (balanceSlots >= planSlots && balanceSlots > 2) balanceSlots-- else planSlots--
        }

        y = text(canvas, "Balances", left, y, heading, width) + 12f
        val balanceShown = shownCount(model.balanceRows.size, balanceSlots)
        model.balanceRows.take(balanceShown).forEach { balance ->
            val statusPaint = when {
                Money.isSettled(balance.balance) -> muted
                balance.balance > 0 -> positive
                else -> negative
            }
            drawRow(canvas, balance.name, balanceStatus(balance.balance), left, right, y, rowText, statusPaint)
            y += ROW
        }
        if (balanceShown < model.balanceRows.size) {
            text(canvas, "and ${model.balanceRows.size - balanceShown} more", left, y, muted, width)
            y += ROW
        }

        y += SECTION_GAP - 12f
        y = text(canvas, "Settle-up plan", left, y, heading, width) + 12f
        if (model.debts.isEmpty()) {
            text(canvas, "Everyone is settled up.", left, y, muted, width)
        } else {
            val planShown = shownCount(model.debts.size, planSlots)
            model.debts.take(planShown).forEach { tx ->
                drawRow(
                    canvas,
                    "${model.name(tx.fromMemberId)} pays ${model.name(tx.toMemberId)}",
                    Money.format(tx.amount),
                    left, right, y, rowText, rowStrong
                )
                y += ROW
            }
            if (planShown < model.debts.size) {
                text(canvas, "and ${model.debts.size - planShown} more", left, y, muted, width)
            }
        }

        val footerText = "Made with TripSplit"
        canvas.drawText(
            footerText,
            card.centerX() - footer.measureText(footerText) / 2f,
            card.bottom - PAD + 8f - footer.ascent(),
            footer
        )
        return bitmap
    }

    /** When the list doesn't fit, one slot is used for an "and N more" line. */
    private fun shownCount(size: Int, slots: Int): Int = if (size <= slots) size else (slots - 1).coerceAtLeast(1)

    /** Name on the left (ellipsized), value on the right. */
    private fun drawRow(
        canvas: Canvas,
        start: String,
        end: String,
        left: Float,
        right: Float,
        top: Float,
        startPaint: TextPaint,
        endPaint: TextPaint
    ) {
        val endWidth = endPaint.measureText(end)
        val gap = 24f
        val startText = TextUtils.ellipsize(start, startPaint, (right - left - endWidth - gap).coerceAtLeast(0f), TextUtils.TruncateAt.END)
        val baselineOffset = -startPaint.ascent()
        canvas.drawText(startText, 0, startText.length, left, top + baselineOffset, startPaint)
        canvas.drawText(end, right - endWidth, top + baselineOffset, endPaint)
    }

    /** Draws one ellipsized line with its top at [top]; returns the bottom. */
    private fun text(canvas: Canvas, value: String, left: Float, top: Float, paint: TextPaint, width: Float): Float {
        val clipped = TextUtils.ellipsize(value, paint, width, TextUtils.TruncateAt.END)
        canvas.drawText(clipped, 0, clipped.length, left, top - paint.ascent(), paint)
        return top + lineHeight(paint)
    }

    private fun lineHeight(paint: TextPaint): Float = paint.descent() - paint.ascent()

    private fun paint(size: Float, style: Int, color: Int): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(Typeface.DEFAULT, style)
        }
}

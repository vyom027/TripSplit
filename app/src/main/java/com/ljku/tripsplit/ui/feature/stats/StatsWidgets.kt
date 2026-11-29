package com.ljku.tripsplit.ui.feature.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ljku.tripsplit.ui.design.CapsuleShape
import com.ljku.tripsplit.ui.design.Categories
import com.ljku.tripsplit.ui.design.Motion
import com.ljku.tripsplit.ui.design.Radius
import com.ljku.tripsplit.ui.design.Spacing
import com.ljku.tripsplit.ui.design.Ts
import kotlin.math.max
import kotlin.math.min

/** One bar of a [BarChart]. [label] is the short axis label ("12", "Mar"). */
@Immutable
data class ChartBar(val key: Long, val label: String, val amount: Long)

/**
 * Simple vertical bar chart drawn on a Canvas. The highest bar is full accent, the rest are a
 * lighter accent. The whole chart is one accessibility node described by [contentDescription];
 * the numbers it shows are also written out in text next to it by the caller.
 */
@Composable
internal fun BarChart(
    bars: List<ChartBar>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    highlightIndex: Int = -1,
    chartHeight: Dp = 160.dp,
) {
    val colors = Ts.colors
    val reducedMotion = Ts.reducedMotion
    val progress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) progress.snapTo(1f) else progress.animateTo(1f, Motion.move())
    }
    val maxAmount = remember(bars) { max(bars.maxOfOrNull { it.amount } ?: 0L, 1L) }
    val showAllLabels = bars.size <= 8

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { this.contentDescription = contentDescription },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight),
        ) {
            val count = bars.size
            if (count == 0) return@Canvas
            val baseline = size.height - 1.dp.toPx()
            drawLine(
                color = colors.separator,
                start = Offset(0f, baseline),
                end = Offset(size.width, baseline),
                strokeWidth = 1.dp.toPx(),
            )
            val slot = size.width / count
            val barWidth = min(slot * 0.62f, 28.dp.toPx())
            val corner = min(barWidth / 2f, Radius.xs.toPx())
            val minVisible = 2.dp.toPx()
            val rtl = layoutDirection == LayoutDirection.Rtl
            bars.forEachIndexed { index, bar ->
                if (bar.amount <= 0) return@forEachIndexed
                val fraction = bar.amount.toFloat() / maxAmount.toFloat()
                val height = max(baseline * fraction * progress.value, minVisible)
                val position = if (rtl) count - 1 - index else index
                val left = slot * position + (slot - barWidth) / 2f
                val emphasised = highlightIndex < 0 || index == highlightIndex
                drawRoundRect(
                    color = if (emphasised) colors.accent else colors.accent.copy(alpha = 0.45f),
                    topLeft = Offset(left, baseline - height),
                    size = Size(barWidth, height),
                    cornerRadius = CornerRadius(corner, corner),
                )
            }
        }
        if (bars.isNotEmpty()) {
            if (showAllLabels) {
                Row(modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs)) {
                    bars.forEach { bar ->
                        Text(
                            text = bar.label,
                            style = Ts.type.caption,
                            color = colors.textSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.xs),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(text = bars.first().label, style = Ts.type.caption, color = colors.textSecondary, maxLines = 1)
                    Text(text = bars.last().label, style = Ts.type.caption, color = colors.textSecondary, maxLines = 1)
                }
            }
        }
    }
}

/** Thin rounded progress track. [fraction] is clamped to 0..1. */
@Composable
internal fun ThinBar(
    fraction: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(Spacing.sm)
            .clip(CapsuleShape)
            .background(if (colors.isDark) colors.surfaceHigh else colors.separator),
    ) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .clip(CapsuleShape)
                    .background(color),
            )
        }
    }
}

/** Category icon on a soft tinted tile (decorative: the category name is always shown as text). */
@Composable
internal fun CategoryTile(categoryKey: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val style = Categories.of(categoryKey)
    val tint = style.color()
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(Radius.md))
            .background(tint.copy(alpha = if (Ts.colors.isDark) 0.18f else 0.12f)),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Icon(
            imageVector = style.icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

/**
 * Rows of an inset grouped list rendered as separate LazyColumn items: the first row gets the
 * top corners, the last the bottom corners, all on the solid surface colour.
 */
internal fun Modifier.groupedItem(index: Int, count: Int, surface: Color): Modifier {
    val top = if (index == 0) Radius.xl else 0.dp
    val bottom = if (index == count - 1) Radius.xl else 0.dp
    return this
        .fillMaxWidth()
        .clip(RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom))
        .background(surface)
}

/**
 * Lets a child ignore the list's horizontal content padding (used for GlassLargeTitle, which
 * brings its own Spacing.lg padding, so it lines up with the cards' edges like iOS).
 */
internal fun Modifier.bleedHorizontally(amount: Dp): Modifier = layout { measurable, constraints ->
    val extra = (amount * 2).roundToPx()
    val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
    val placeable = measurable.measure(
        constraints.copy(minWidth = min(constraints.minWidth + extra, maxWidth), maxWidth = maxWidth),
    )
    val width = (placeable.width - extra).coerceAtLeast(0)
    layout(width, placeable.height) { placeable.place(-extra / 2, 0) }
}

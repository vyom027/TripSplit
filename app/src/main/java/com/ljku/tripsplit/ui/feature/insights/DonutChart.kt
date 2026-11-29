package com.ljku.tripsplit.ui.feature.insights

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ljku.tripsplit.ui.design.Motion
import com.ljku.tripsplit.ui.design.Ts
import kotlin.math.max

/**
 * Donut of [values] drawn clockwise from 12 o'clock with small gaps between slices. Decorative on
 * its own: the caller sets the accessibility description and always shows a full legend.
 */
@Composable
internal fun DonutChart(
    values: List<Long>,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 22.dp,
) {
    val trackColor = if (Ts.colors.isDark) Ts.colors.surfaceHigh else Ts.colors.separator
    val reducedMotion = Ts.reducedMotion
    val progress = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) progress.snapTo(1f) else progress.animateTo(1f, Motion.move())
    }
    val total = remember(values) { values.sum() }

    Canvas(modifier = modifier) {
        val stroke = strokeWidth.toPx()
        val diameter = size.minDimension - stroke
        if (diameter <= 0f) return@Canvas
        val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
        val arcSize = Size(diameter, diameter)
        drawCircle(color = trackColor, radius = diameter / 2f, style = Stroke(width = stroke))
        if (total <= 0L) return@Canvas

        val visible = values.count { it > 0 }
        val gap = if (visible > 1) 2f else 0f
        val sweepTotal = 360f * progress.value
        var start = -90f
        values.forEachIndexed { index, value ->
            if (value <= 0) return@forEachIndexed
            val sweep = sweepTotal * (value.toFloat() / total.toFloat())
            drawArc(
                color = colors.getOrElse(index) { trackColor },
                startAngle = start + gap / 2f,
                sweepAngle = max(sweep - gap, 0.5f),
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Butt),
            )
            start += sweep
        }
    }
}

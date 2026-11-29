package com.ljku.tripsplit.ui.feature.intro

import android.graphics.Matrix
import android.graphics.PathMeasure
import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan
import android.graphics.Path as AndroidPath

private val Cobalt = Color(0xFF2952FF)

/** Whole intro in ms: draw the TS, fill it, then zoom through it into the app. */
const val INTRO_TOTAL_MS = 1850
private const val TOTAL_MS = INTRO_TOTAL_MS.toFloat()

/**
 * Scale for the app underneath the intro at intro progress [t]: it settles from slightly enlarged
 * to normal size while the white screen dissolves, so the logo feels like a doorway into the app.
 */
fun introAppScale(t: Float): Float = 1.08f - 0.08f * phase(t, 1450f, 1850f, ::easeOut)

/**
 * Launch intro. A blue line sweeps in from the left and traces the TS mark in one stroke, the mark
 * fills in, pulls back for a beat, then zooms towards the viewer and fades while the white screen
 * dissolves and the app settles in underneath ([introAppScale]). Tap anywhere to skip.
 * [progress] is owned by the caller so the app layer can follow it.
 */
@Composable
fun IntroSplash(progress: Animatable<Float, AnimationVector1D>, onFinished: () -> Unit) {
    val scope = rememberCoroutineScope()
    val shapes = remember { TsShapes() }

    // Dark status-bar icons while the white intro is up; restore the app's own setting after.
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val before = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = true
        onDispose { if (before != null) controller.isAppearanceLightStatusBars = before }
    }

    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(INTRO_TOTAL_MS, easing = LinearEasing))
        onFinished()
    }

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - phase(progress.value, 1450f, 1800f, ::easeInOut) }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                scope.launch {
                    progress.snapTo(1f)
                    onFinished()
                }
            },
    ) {
        val t = progress.value
        val markWidth = min(size.width * 0.46f, size.height * 0.34f)
        val unit = markWidth / 620f
        val matrix = Matrix().apply {
            postTranslate(-420f, -420f)
            postSkew(tan(Math.toRadians(-20.0)).toFloat(), 0f)
            postScale(unit, unit)
            postTranslate(size.width / 2f, size.height / 2f)
        }
        val stroke = Stroke(width = 14f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val filled = shapes.mapped(matrix).map { it.asComposePath() }

        // Exit: a small pull-back, then the mark zooms towards the viewer and fades.
        val pullBack = phase(t, 1300f, 1420f, ::easeOut)
        val push = phase(t, 1420f, 1850f, ::easeInCubic)
        val zoom = (1f - 0.1f * pullBack) * (1f + 4.5f * push)
        val markFade = 1f - phase(t, 1520f, 1780f, ::easeOut)

        drawRect(Color.White)
        withTransform({ scale(zoom, zoom, Offset(size.width / 2f, size.height / 2f)) }) {
            // Blue fill: fades in once the outline closes, fades out as it zooms past.
            val fill = phase(t, 1000f, 1250f, ::easeOut) * markFade
            if (fill > 0f) for (p in filled) drawPath(p, Cobalt.copy(alpha = fill))

            // The line: lead-in from the left edge, then the outline of T, top bar and S in order.
            val strokeAlpha = 1f - phase(t, 1100f, 1300f, ::easeOut)
            if (strokeAlpha > 0f) {
                val leadHead = phase(t, 0f, 260f, ::easeInOut)
                val leadTail = phase(t, 260f, 520f, ::easeInOut)
                if (leadHead > leadTail) {
                    val a = shapes.leadPoint(leadTail, matrix)
                    val b = shapes.leadPoint(leadHead, matrix)
                    drawLine(Cobalt.copy(alpha = strokeAlpha), Offset(a[0], a[1]), Offset(b[0], b[1]), stroke.width, StrokeCap.Round)
                }
                val outline = phase(t, 200f, 1100f, ::easeInOut)
                if (outline > 0f) {
                    for (seg in shapes.outlineUpTo(outline, matrix)) {
                        drawPath(seg.asComposePath(), Cobalt.copy(alpha = strokeAlpha), style = stroke)
                    }
                }
            }
        }
    }
}

/** 0..1 progress of [t] (0..1 of the whole intro) through the window [fromMs, toMs]. */
internal fun phase(t: Float, fromMs: Float, toMs: Float, ease: (Float) -> Float): Float {
    val ms = t * TOTAL_MS
    return ease(((ms - fromMs) / (toMs - fromMs)).coerceIn(0f, 1f))
}

private fun easeInOut(x: Float): Float = if (x < 0.5f) 4 * x * x * x else 1 - (-2f * x + 2f).pow(3) / 2
internal fun easeOut(x: Float): Float = 1 - (1 - x).pow(3)
private fun easeInCubic(x: Float): Float = x * x * x

/** The TS mark on its upright 1000 grid (stroke 80), before the 20 degree slant. */
private class TsShapes {
    private val t = AndroidPath().apply {
        moveTo(150f, 150f); lineTo(440f, 150f); lineTo(440f, 230f); lineTo(330f, 230f)
        lineTo(330f, 518f); lineTo(250f, 518f); lineTo(250f, 230f); lineTo(150f, 230f); close()
    }
    private val bar = AndroidPath().apply {
        moveTo(470f, 150f); lineTo(690f, 150f); lineTo(690f, 230f); lineTo(470f, 230f); close()
    }
    private val s = AndroidPath().apply {
        moveTo(690f, 300f); lineTo(520f, 300f)
        arcTo(circle(520f, 417.5f, 117.5f), 270f, -180f)
        lineTo(600f, 535f)
        arcTo(circle(600f, 572.5f, 37.5f), -90f, 180f)
        lineTo(355f, 610f); lineTo(355f, 530f); lineTo(275f, 530f); lineTo(275f, 690f); lineTo(600f, 690f)
        arcTo(circle(600f, 572.5f, 117.5f), 90f, -180f)
        lineTo(520f, 455f)
        arcTo(circle(520f, 417.5f, 37.5f), 90f, 180f)
        lineTo(690f, 380f); close()
    }
    private val parts = listOf(t, bar, s)
    private val lengths = parts.map { PathMeasure(it, true).length }
    private val total = lengths.sum()

    fun mapped(matrix: Matrix): List<AndroidPath> = parts.map { AndroidPath(it).apply { transform(matrix) } }

    /** Outline drawn from the start up to [fraction] of its total length, as one path per part. */
    fun outlineUpTo(fraction: Float, matrix: Matrix): List<AndroidPath> {
        var remaining = fraction * total
        val out = ArrayList<AndroidPath>(3)
        for ((i, part) in parts.withIndex()) {
            if (remaining <= 0f) break
            val take = min(remaining, lengths[i])
            val dst = AndroidPath()
            PathMeasure(part, true).getSegment(0f, take, dst, true)
            dst.transform(matrix)
            out += dst
            remaining -= take
        }
        return out
    }

    /** A point on the lead-in line, which runs from far left of the mark to the T's top-left corner. */
    fun leadPoint(fraction: Float, matrix: Matrix): FloatArray {
        val pts = floatArrayOf(-900f + (150f + 900f) * fraction, 150f)
        matrix.mapPoints(pts)
        return pts
    }

    private fun circle(cx: Float, cy: Float, r: Float) = RectF(cx - r, cy - r, cx + r, cy + r)
}

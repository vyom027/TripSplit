package com.ljku.tripsplit.ui.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** Spacing scale. Only these values are allowed for padding, gaps and margins. */
object Spacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 40.dp
    val huge = 48.dp
    val giant = 64.dp
}

/** Corner radius scale. Anything fully rounded uses [CapsuleShape] instead. */
object Radius {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
}

/** Fully rounded ends (pills, capsules, circles when square). */
val CapsuleShape = RoundedCornerShape(percent = 50)

/**
 * Motion tokens. Movement uses [MOVE_MS], colour and opacity use [FADE_MS]; nothing is shorter
 * than 200ms. When [Ts.reducedMotion] is true, replace movement with a plain fade.
 */
object Motion {
    val Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    const val MOVE_MS = 500
    const val FADE_MS = 300
    const val MIN_MS = 200

    fun <T> move(): TweenSpec<T> = tween(durationMillis = MOVE_MS, easing = Easing)

    fun <T> fade(): TweenSpec<T> = tween(durationMillis = FADE_MS, easing = Easing)

    /** Bouncy "liquid" spring for press feedback and sliding selection indicators. */
    fun <T> pressSpring(): SpringSpec<T> = spring(dampingRatio = 0.6f, stiffness = 500f)

    /** Softer spring for indicators that travel further (tab droplet, segmented thumb). */
    fun <T> slideSpring(): SpringSpec<T> = spring(dampingRatio = 0.78f, stiffness = 380f)
}

/** Minimum touch target for anything interactive. */
val MinTouchTarget = 48.dp

/*
 * Portions adapted from Backdrop (https://github.com/Kyant0/AndroidLiquidGlass) catalog samples
 * (InteractiveHighlight, LiquidButton, DampedDragAnimation), Copyright 2025 Kyant, Apache License 2.0.
 * Modified for TripSplit: the press state never consumes touches (clickable keeps working), the
 * glow is drawn by the glass specular layer, and the droplet stretch uses the speed's magnitude.
 */
package com.ljku.tripsplit.ui.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

/** Springy press: damping 0.5 overshoots, so the glass swells past its size and settles. */
internal val GlassPressSpring: SpringSpec<Float> = spring(dampingRatio = 0.5f, stiffness = 300f)

/**
 * Press progress (0 = rest, 1 = pressed; overshoots) and the finger position of one glass control.
 * The glass specular layer reads both while drawing (glow), [glassPress] reads them in its
 * graphicsLayer (swell, rubber-band, stretch), so a press never recomposes anything.
 */
@Stable
class GlassPressState internal constructor(private val scope: CoroutineScope) {
    private val anim = Animatable(0f)
    private var fingerJob: Job? = null

    /** Current press progress. */
    val progress: Float get() = anim.value

    /** Finger position in the element's local pixels, Unspecified before the first touch. */
    var finger: Offset by mutableStateOf(Offset.Unspecified)
        private set

    internal var down: Offset = Offset.Zero
        private set

    internal fun onDown(position: Offset) {
        fingerJob?.cancel()
        down = position
        finger = position
        scope.launch { anim.animateTo(1f, GlassPressSpring) }
    }

    internal fun onMove(position: Offset) {
        finger = position
    }

    internal fun onUp() {
        scope.launch { anim.animateTo(0f, GlassPressSpring) }
        val from = finger
        val to = down
        if (from != to && from != Offset.Unspecified) {
            fingerJob = scope.launch {
                animate(
                    typeConverter = Offset.VectorConverter,
                    initialValue = from,
                    targetValue = to,
                    animationSpec = spring(dampingRatio = 0.5f, stiffness = 300f),
                ) { value, _ -> finger = value }
            }
        }
    }
}

@Composable
fun rememberGlassPressState(): GlassPressState {
    val scope = rememberCoroutineScope()
    return remember(scope) { GlassPressState(scope) }
}

/**
 * iOS 26 press: the glass swells by [swell] with a springy overshoot, follows the finger a
 * little (rubber band) and stretches toward it. Put it BEFORE liquidGlass (and pass the same
 * [state] to liquidGlass for the glow). It only observes touches, so clickable still works.
 * Reduced motion keeps the glow (in liquidGlass) and drops the movement.
 */
fun Modifier.glassPress(state: GlassPressState, swell: Dp, reducedMotion: Boolean): Modifier = this
    .graphicsLayer {
        if (reducedMotion) return@graphicsLayer
        val p = state.progress
        if (size.height <= 0f || size.width <= 0f) return@graphicsLayer
        val k = swell.toPx() / size.height
        val s = 1f + k * p
        val finger = state.finger
        val o = if (finger == Offset.Unspecified || p <= 0.001f) Offset.Zero else finger - state.down
        val m = size.minDimension
        translationX = m * tanh(0.05f * o.x / m)
        translationY = m * tanh(0.05f * o.y / m)
        val a = atan2(o.y, o.x)
        scaleX = s + k * abs(cos(a) * o.x / size.maxDimension) * min(size.width / size.height, 1f)
        scaleY = s + k * abs(sin(a) * o.y / size.maxDimension) * min(size.height / size.width, 1f)
    }
    .pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            state.onDown(down.position)
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                // A scroll or drag took the gesture over: let go.
                if (change.isConsumed && change.position != change.previousPosition) break
                state.onMove(change.position)
            }
            state.onUp()
        }
    }

/**
 * Squash and stretch of a moving droplet for a speed in items per second: wider and flatter the
 * faster it moves, at most 15% wider and 10% flatter. Returns (scaleX, scaleY) multipliers.
 */
internal fun dropletStretch(itemsPerSecond: Float): Pair<Float, Float> {
    val v = abs(itemsPerSecond) / 10f
    val sx = 1f / (1f - (v * 0.75f).coerceIn(0f, 0.13f))
    val sy = 1f - (v * 0.25f).coerceIn(0f, 0.1f)
    return sx to sy
}

/** Spring the tab droplet travels with. */
internal fun <T> dropletMoveSpring(): AnimationSpec<T> = spring(dampingRatio = 0.8f, stiffness = 400f)

/** Spring for the droplet swelling (fast, no overshoot) and settling back (a small wobble). */
internal val DropletPressSpring: SpringSpec<Float> = spring(dampingRatio = 1f, stiffness = 1000f)
internal val DropletReleaseSpring: SpringSpec<Float> = spring(dampingRatio = 0.6f, stiffness = 300f)

/**
 * Runs a float animation frame by frame, but advances its clock by at most [maxStepMs] per frame.
 * When a frame stalls (a page composing on a weak phone), the motion pauses instead of jumping to
 * its end, so short, meaningful motion (the droplet travelling between tabs) is always seen.
 */
internal suspend fun animateStallTolerant(
    from: Float,
    to: Float,
    initialVelocity: Float,
    spec: AnimationSpec<Float>,
    maxStepMs: Long = 24L,
    onFrame: (value: Float, velocity: Float) -> Unit,
) {
    val anim = TargetBasedAnimation(spec, Float.VectorConverter, from, to, initialVelocity)
    val maxStep = maxStepMs * 1_000_000L
    var play = 0L
    var last = -1L
    while (true) {
        val now = withFrameNanos { it }
        if (last >= 0L) play += min(now - last, maxStep)
        last = now
        val done = anim.isFinishedFromNanos(play)
        onFrame(if (done) to else anim.getValueFromNanos(play), if (done) 0f else anim.typeConverter.convertFromVector(anim.getVelocityVectorFromNanos(play)))
        if (done) break
    }
}

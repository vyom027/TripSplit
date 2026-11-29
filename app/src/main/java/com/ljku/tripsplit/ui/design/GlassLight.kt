package com.ljku.tripsplit.ui.design

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Direction the light falls on liquid glass from, in degrees (screen space, y down; 225 = upper
 * left). The rim highlight reads it while drawing, so a change only re-draws the small specular
 * layers, never the refraction.
 */
object GlassLight {
    const val BASE_ANGLE = 225f
    const val MAX_SWING = 35f

    private val angle = mutableFloatStateOf(BASE_ANGLE)

    val angleDeg: Float get() = angle.floatValue

    internal fun publish(value: Float) {
        angle.floatValue = value
    }

    /**
     * Light angle for a gravity vector (device axes, m/s^2). Tilting the phone sideways swings the
     * highlight with the world, so it stays near the top-left and moves at most [MAX_SWING].
     * Returns null when the phone lies flat (the in-plane gravity is too small to mean anything).
     */
    internal fun angleFor(gx: Float, gy: Float): Float? {
        if (hypot(gx, gy) < FLAT_THRESHOLD) return null
        val tilt = Math.toDegrees(atan2(gx, gy).toDouble()).toFloat()
        return BASE_ANGLE + (tilt * TILT_FACTOR).coerceIn(-MAX_SWING, MAX_SWING)
    }

    private const val FLAT_THRESHOLD = 2f
    private const val TILT_FACTOR = 0.6f
}

/**
 * Feeds [GlassLight] from the gravity sensor (accelerometer as a fallback) at about 15 Hz,
 * batched. Runs only while the activity is resumed, on API 33+ (only the shader rim follows the
 * light), on the Full and Lens tiers (a tilt only re-records the small rim layers, never the
 * refraction), outside power saving and without reduced motion. Otherwise the
 * light stays at [GlassLight.BASE_ANGLE].
 */
@Composable
internal fun GlassLightSensor() {
    val view = LocalView.current
    if (view.isInEditMode) return
    val enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !Ts.reducedMotion &&
        GlassQuality.tier != GlassTier.Frosted
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(enabled, lifecycleOwner, context) {
        if (!enabled) {
            GlassLight.publish(GlassLight.BASE_ANGLE)
            return@DisposableEffect onDispose { }
        }
        val listener = GravityLightListener(context)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> listener.start()
                Lifecycle.Event.ON_PAUSE -> listener.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) listener.start()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            listener.stop()
        }
    }
}

private class GravityLightListener(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private var registered = false
    private var gx = 0f
    private var gy = 0f
    private var primed = false
    private var smoothed = GlassLight.BASE_ANGLE
    private var published = GlassLight.BASE_ANGLE

    fun start() {
        if (registered) return
        val sm = sensorManager ?: return
        if (powerManager?.isPowerSaveMode == true) return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        registered = sm.registerListener(this, sensor, SAMPLING_US, MAX_LATENCY_US)
    }

    fun stop() {
        if (registered) sensorManager?.unregisterListener(this)
        registered = false
        primed = false
        smoothed = GlassLight.BASE_ANGLE
        published = GlassLight.BASE_ANGLE
        GlassLight.publish(GlassLight.BASE_ANGLE)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        if (!primed) {
            gx = x
            gy = y
            primed = true
        } else {
            // Low-pass the vector (not the angle), so there is no wrap-around at +-180 degrees.
            gx += VECTOR_SMOOTHING * (x - gx)
            gy += VECTOR_SMOOTHING * (y - gy)
        }
        val target = GlassLight.angleFor(gx, gy) ?: GlassLight.BASE_ANGLE
        smoothed += ANGLE_EASE * (target - smoothed)
        if (abs(smoothed - published) >= PUBLISH_STEP) {
            published = smoothed
            GlassLight.publish(smoothed)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val SAMPLING_US = 66_000
        const val MAX_LATENCY_US = 200_000
        const val VECTOR_SMOOTHING = 0.15f
        const val ANGLE_EASE = 0.35f
        const val PUBLISH_STEP = 1.5f
    }
}

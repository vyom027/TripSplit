package com.ljku.tripsplit.ui.design

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.View
import android.view.Window
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView

/**
 * How much work liquid glass may do on this device.
 *  - [Full]: lens refraction everywhere, plus blur where readable content sits on glass.
 *  - [Lens]: lens refraction with half the blur on small layers, no colour dispersion, no tilt light.
 *  - [Frosted]: no RenderEffect at all; a static frosted tint with the same rim and highlight.
 *    Only used below API 31, where RenderEffect does not exist. On API 31+ the automatic
 *    step-down stops at [Lens]: measured on a weak Mali GPU, Lens costs about the same as Frosted,
 *    and Frosted turns all glass into flat fills.
 */
enum class GlassTier { Full, Lens, Frosted }

/**
 * Per-device glass quality. Starts at [GlassTier.Full]; [GlassQualityMonitor] steps it down when
 * measured GPU frame times stay above the frame budget, and the choice is kept in its own small
 * SharedPreferences file so the phone does not have to find out again on every launch.
 */
object GlassQuality {
    private const val TAG = "GlassQuality"
    private const val PREFS_NAME = "glass_quality"
    private const val KEY_TIER = "tier"
    private const val KEY_IMPL = "impl"

    /** Bump when the glass rendering changes so every device measures itself again. */
    private const val IMPL_VERSION = 5

    /** Read while drawing, so glass redraws itself when the tier changes. */
    var tier: GlassTier by mutableStateOf(GlassTier.Full)
        private set

    private var prefs: SharedPreferences? = null

    internal fun load(context: Context) {
        if (prefs != null) return
        val p = (context.applicationContext ?: context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = p
        val saved = if (p.getInt(KEY_IMPL, 0) == IMPL_VERSION) {
            GlassTier.entries.getOrNull(p.getInt(KEY_TIER, 0)) ?: GlassTier.Full
        } else {
            GlassTier.Full
        }
        tier = if (saved == GlassTier.Frosted) GlassTier.Lens else saved
    }

    /**
     * Moves one tier down from [from] (ignored if the tier already changed). Main thread only.
     * A hot, throttled phone also steps down, but only for this run: the choice is saved only
     * when the phone was not throttling, so a warm afternoon does not cost the glass for good.
     */
    internal fun stepDown(context: Context, from: GlassTier, gpuMedianMs: Float, budgetMs: Float) {
        // Full -> Lens only; Frosted is reserved for API < 31 (see GlassTier).
        if (tier != from || from != GlassTier.Full) return
        val next = GlassTier.Lens
        tier = next
        val throttled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.currentThermalStatus?.let { it >= PowerManager.THERMAL_STATUS_MODERATE } == true
        if (!throttled) prefs?.edit()?.putInt(KEY_IMPL, IMPL_VERSION)?.putInt(KEY_TIER, next.ordinal)?.apply()
        Log.i(
            TAG,
            "GPU median %.1f ms over a %.1f ms frame budget, glass now %s%s".format(
                gpuMedianMs, budgetMs, next, if (throttled) " (thermal throttling, not saved)" else "",
            ),
        )
    }
}

/**
 * Watches this window's GPU frame times (API 31+, where glass uses RenderEffect) and lowers
 * [GlassQuality.tier] from Full to Lens when two windows of frames in a row have a GPU median above 75% of the
 * display's frame budget. Frames are only drawn while something moves, so this measures the
 * screens the person actually scrolls. Put it once near the root of the activity's content.
 */
@Composable
internal fun GlassQualityMonitor() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val view = LocalView.current
    if (view.isInEditMode) return
    val tier = GlassQuality.tier
    if (tier != GlassTier.Full) return
    DisposableEffect(view, tier) {
        val window = view.context.findActivity()?.window
        if (window == null) {
            onDispose { }
        } else {
            val sampler = GlassFrameSampler(view, tier)
            window.addOnFrameMetricsAvailableListener(sampler, Handler(Looper.getMainLooper()))
            onDispose { window.removeOnFrameMetricsAvailableListener(sampler) }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private class GlassFrameSampler(
    private val view: View,
    private val tier: GlassTier,
) : Window.OnFrameMetricsAvailableListener {
    private val samples = LongArray(WINDOW_FRAMES)
    private var count = 0
    private var slowWindows = 0
    private val startedAt = SystemClock.uptimeMillis()

    override fun onFrameMetricsAvailable(window: Window, frameMetrics: FrameMetrics, dropCountSinceLastInvocation: Int) {
        // Skip start-up and the first frames of a tier (shader compilation, first layer allocations).
        if (SystemClock.uptimeMillis() - startedAt < WARM_UP_MS) return
        if (frameMetrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
        val gpu = frameMetrics.getMetric(FrameMetrics.GPU_DURATION)
        if (gpu <= 0L) return
        samples[count++] = gpu
        if (count < WINDOW_FRAMES) return
        count = 0
        samples.sort()
        val median = samples[WINDOW_FRAMES / 2]
        val refreshRate = view.display?.refreshRate?.takeIf { it >= 30f } ?: 60f
        val budget = 1_000_000_000L / refreshRate
        slowWindows = if (median > budget * SLOW_FRACTION) slowWindows + 1 else 0
        if (slowWindows >= SLOW_WINDOWS_TO_STEP) {
            slowWindows = 0
            GlassQuality.stepDown(view.context, tier, median / 1_000_000f, budget / 1_000_000f)
        }
    }

    private companion object {
        const val WINDOW_FRAMES = 60
        const val WARM_UP_MS = 2_000L
        const val SLOW_FRACTION = 0.75f
        const val SLOW_WINDOWS_TO_STEP = 2
    }
}

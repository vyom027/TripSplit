package com.ljku.tripsplit.ui.design

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// ---------------------------------------------------------------------------------------------
// Theme mode + persistence
// ---------------------------------------------------------------------------------------------

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Persists the user's light/dark choice in SharedPreferences ("theme_prefs" / "theme_mode"). */
class ThemePreferences(context: Context) {
    private val prefs = (context.applicationContext ?: context)
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(parseThemeMode(prefs.getString(KEY_THEME_MODE, null)))
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    private companion object {
        const val PREFS_NAME = "theme_prefs"
        const val KEY_THEME_MODE = "theme_mode"

        /** Unknown or missing values fall back to [ThemeMode.SYSTEM]. */
        fun parseThemeMode(raw: String?): ThemeMode =
            ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }
}

val LocalThemePreferences = staticCompositionLocalOf<ThemePreferences?> { null }

// ---------------------------------------------------------------------------------------------
// Colours
// ---------------------------------------------------------------------------------------------

@Immutable
data class TsColors(
    val background: Color,
    val surface: Color,
    val surfaceSecondary: Color,
    val surfaceHigh: Color,
    val separator: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    /** Only for non-essential hints (placeholders, disabled meta text). */
    val textTertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val positive: Color,
    val negative: Color,
    val warning: Color,
    /** Dim layer behind sheets and dialogs. */
    val scrim: Color,
    val isDark: Boolean,
)

internal val LightTsColors = TsColors(
    background = Color(0xFFF2F2F7),
    surface = Color(0xFFFFFFFF),
    surfaceSecondary = Color(0xFFF7F7FA),
    surfaceHigh = Color(0xFFFFFFFF),
    separator = Color(0xFFE5E5EA),
    textPrimary = Color(0xFF0B0B0F),
    textSecondary = Color(0xFF6B6B73),
    textTertiary = Color(0xFF8E8E93),
    accent = Color(0xFF0A66D6),
    onAccent = Color(0xFFFFFFFF),
    positive = Color(0xFF1B8A4B),
    negative = Color(0xFFD92D20),
    warning = Color(0xFFB25E00),
    scrim = Color.Black.copy(alpha = 0.28f),
    isDark = false,
)

internal val DarkTsColors = TsColors(
    background = Color(0xFF000000),
    surface = Color(0xFF181818),
    surfaceSecondary = Color(0xFF1F1F1F),
    surfaceHigh = Color(0xFF272727),
    separator = Color(0xFF313131),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFA1A1A6),
    textTertiary = Color(0xFF7C7C82),
    accent = Color(0xFF4C9DFF),
    onAccent = Color(0xFF000000),
    positive = Color(0xFF34C759),
    negative = Color(0xFFFF6B5E),
    warning = Color(0xFFFFB340),
    scrim = Color.Black.copy(alpha = 0.55f),
    isDark = true,
)

val LocalTsColors = staticCompositionLocalOf { LightTsColors }
val LocalTsTypography = staticCompositionLocalOf { TsTypography() }

/** True when the system "Remove animations" setting is on (animator duration scale == 0). */
val LocalReducedMotion = staticCompositionLocalOf { false }

/** Entry point for design tokens inside composables: `Ts.colors.accent`, `Ts.type.body`. */
object Ts {
    val colors: TsColors
        @Composable
        @ReadOnlyComposable
        get() = LocalTsColors.current

    val type: TsTypography
        @Composable
        @ReadOnlyComposable
        get() = LocalTsTypography.current

    val reducedMotion: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalReducedMotion.current
}

// ---------------------------------------------------------------------------------------------
// Material 3 mapping (so stock M3 widgets match)
// ---------------------------------------------------------------------------------------------

private fun lightScheme(c: TsColors): ColorScheme = lightColorScheme(
    primary = c.accent,
    onPrimary = c.onAccent,
    primaryContainer = Color(0xFFDCE9FA),
    onPrimaryContainer = Color(0xFF06356F),
    inversePrimary = Color(0xFF4C9DFF),
    secondary = c.accent,
    onSecondary = c.onAccent,
    secondaryContainer = Color(0xFFDCE9FA),
    onSecondaryContainer = Color(0xFF06356F),
    tertiary = c.positive,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDDF1E4),
    onTertiaryContainer = Color(0xFF0B4A27),
    background = c.background,
    onBackground = c.textPrimary,
    surface = c.surface,
    onSurface = c.textPrimary,
    surfaceVariant = c.surfaceSecondary,
    onSurfaceVariant = c.textSecondary,
    surfaceTint = c.surface,
    inverseSurface = Color(0xFF1F1F1F),
    inverseOnSurface = Color.White,
    error = c.negative,
    onError = Color.White,
    errorContainer = Color(0xFFFDE4E2),
    onErrorContainer = Color(0xFF7A1610),
    outline = c.textTertiary,
    outlineVariant = c.separator,
    scrim = Color.Black,
    surfaceBright = c.surface,
    surfaceContainer = c.surface,
    surfaceContainerHigh = c.surface,
    surfaceContainerHighest = c.surfaceSecondary,
    surfaceContainerLow = c.surface,
    surfaceContainerLowest = c.surface,
    surfaceDim = c.background,
)

private fun darkScheme(c: TsColors): ColorScheme = darkColorScheme(
    primary = c.accent,
    onPrimary = c.onAccent,
    primaryContainer = Color(0xFF0D2A4F),
    onPrimaryContainer = Color(0xFFD4E6FF),
    inversePrimary = Color(0xFF0A66D6),
    secondary = c.accent,
    onSecondary = c.onAccent,
    secondaryContainer = Color(0xFF0D2A4F),
    onSecondaryContainer = Color(0xFFD4E6FF),
    tertiary = c.positive,
    onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF0F3A22),
    onTertiaryContainer = Color(0xFFBDEFCD),
    background = c.background,
    onBackground = c.textPrimary,
    surface = c.surface,
    onSurface = c.textPrimary,
    surfaceVariant = c.surfaceSecondary,
    onSurfaceVariant = c.textSecondary,
    surfaceTint = c.surface,
    inverseSurface = Color(0xFFF2F2F7),
    inverseOnSurface = Color(0xFF0B0B0F),
    error = c.negative,
    onError = Color.Black,
    errorContainer = Color(0xFF4A1410),
    onErrorContainer = Color(0xFFFFD9D5),
    outline = c.textTertiary,
    outlineVariant = c.separator,
    scrim = Color.Black,
    surfaceBright = c.surfaceHigh,
    surfaceContainer = c.surfaceSecondary,
    surfaceContainerHigh = c.surfaceHigh,
    surfaceContainerHighest = c.surfaceHigh,
    surfaceContainerLow = c.surface,
    surfaceContainerLowest = c.surface,
    surfaceDim = c.background,
)

private val LightColorScheme = lightScheme(LightTsColors)
private val DarkColorScheme = darkScheme(DarkTsColors)

private val TsShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.sm),
    small = RoundedCornerShape(Radius.md),
    medium = RoundedCornerShape(Radius.lg),
    large = RoundedCornerShape(Radius.xl),
    extraLarge = RoundedCornerShape(Radius.xl),
)

// ---------------------------------------------------------------------------------------------
// Theme
// ---------------------------------------------------------------------------------------------

@Composable
fun TripSplitTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colors = if (dark) DarkTsColors else LightTsColors
    val context = LocalContext.current
    val reducedMotion = remember(context) { context.isReducedMotionEnabled() }
    remember(context) { GlassQuality.load(context) }
    val tsTypography = remember { TsTypography() }
    val materialTypography = remember { tsMaterialTypography() }

    // Edge-to-edge is enabled by the Activity; here we only flip system bar icon colours.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    MaterialTheme(
        colorScheme = if (dark) DarkColorScheme else LightColorScheme,
        typography = materialTypography,
        shapes = TsShapes,
    ) {
        CompositionLocalProvider(
            LocalTsColors provides colors,
            LocalTsTypography provides tsTypography,
            LocalReducedMotion provides reducedMotion,
            LocalContentColor provides colors.textPrimary,
        ) {
            GlassQualityMonitor()
            GlassLightSensor()
            content()
        }
    }
}

internal fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current != null) {
        if (current is Activity) return current
        current = (current as? ContextWrapper)?.baseContext
    }
    return null
}

private fun Context.isReducedMotionEnabled(): Boolean = try {
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
} catch (e: Exception) {
    false
}

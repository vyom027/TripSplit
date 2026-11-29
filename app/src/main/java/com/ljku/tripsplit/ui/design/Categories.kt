package com.ljku.tripsplit.ui.design

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Attractions
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Hotel
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import com.ljku.tripsplit.domain.SETTLEMENT_CATEGORY

/**
 * Visual identity of an expense category. Light colours keep >= 4.5:1 on white, dark colours
 * keep >= 4.5:1 on the dark surface, so they work as icon and text colours in both themes.
 */
@Immutable
data class CategoryStyle(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val lightColor: Color,
    val darkColor: Color,
) {
    @Composable
    @ReadOnlyComposable
    fun color(): Color = if (Ts.colors.isDark) darkColor else lightColor
}

object Categories {
    val Food = CategoryStyle("Food", "Food", Icons.Rounded.Restaurant, Color(0xFFB83E0B), Color(0xFFFF9F5A))
    val Transport = CategoryStyle("Transport", "Transport", Icons.Rounded.DirectionsCar, Color(0xFF0B6F78), Color(0xFF4FD1C5))
    val Stay = CategoryStyle("Stay", "Stay", Icons.Rounded.Hotel, Color(0xFF7A5230), Color(0xFFC9A27E))
    val Activities = CategoryStyle("Activities", "Activities", Icons.Rounded.Attractions, Color(0xFF2A7330), Color(0xFF6FCF7C))
    val Shopping = CategoryStyle("Shopping", "Shopping", Icons.Rounded.ShoppingBag, Color(0xFFB8336A), Color(0xFFFF7AA8))
    val Other = CategoryStyle("Other", "Other", Icons.Rounded.Category, Color(0xFF5F6B7A), Color(0xFFA3ADBA))

    /** Not a user-pickable category; used for settlement entries in activity lists. */
    val Settlement = CategoryStyle(
        SETTLEMENT_CATEGORY,
        "Settlement",
        Icons.Rounded.SwapHoriz,
        Color(0xFF6B6B73),
        Color(0xFFA1A1A6),
    )

    /** User-pickable categories, in display order. */
    val all: List<CategoryStyle> = listOf(Food, Transport, Stay, Activities, Shopping, Other)

    /** Unknown or null keys map to [Other]; "Settlement" maps to [Settlement]. */
    fun of(key: String?): CategoryStyle {
        if (key.isNullOrBlank()) return Other
        val trimmed = key.trim()
        if (trimmed.equals(SETTLEMENT_CATEGORY, ignoreCase = true)) return Settlement
        return all.firstOrNull { it.key.equals(trimmed, ignoreCase = true) } ?: Other
    }
}

/**
 * Trip accent colours: muted, pleasant, no purple, and all readable with white text (>= 4.5:1,
 * checked by TripAccentsTest). Tiles draw the same accent in light and dark mode, so the ratio
 * holds in both.
 */
object TripAccents {
    val all: List<Pair<Int, String>> = listOf(
        0xFF2B6CB0.toInt() to "Ocean",
        0xFF0F7C80.toInt() to "Lagoon",
        0xFF2F7D4F.toInt() to "Forest",
        0xFFB5502A.toInt() to "Sunset",
        0xFFA23A6B.toInt() to "Berry",
        0xFF8F6000.toInt() to "Ochre",
    )

    /** The trip's accent as a palette colour, or a stable pick from the palette based on [id]. */
    fun colorFor(accent: Int?, id: String): Color = Color(paletteAccent(accent, id))

    /**
     * Text and icon colour for anything drawn on a trip accent: white, unless dark text would
     * contrast better (never the case for the current palette).
     */
    fun contentColorFor(accent: Color): Color =
        if (accent.luminance() < WHITE_TEXT_MAX_LUMINANCE) Color.White else Color(0xFF0B0B0F)

    /**
     * Accents stored by older versions (version 1 Violet #5B3FE8, Emerald #10B981, Cyan #06B6D4,
     * Amber #F59E0B, Rose #EC4899, Coral #EF4444, and the purple Dusk #5A4FA8) are too light for
     * white text, or purple. Anything not in [all] maps to the palette accent nearest in hue.
     */
    internal fun paletteAccent(accent: Int?, id: String): Int {
        if (accent == null) return all[stableIndex(id, all.size)].first
        if (all.any { it.first == accent }) return accent
        val hue = hueOf(accent) ?: return all[stableIndex(id, all.size)].first
        return all.minBy { hueDistance(hue, hueOf(it.first) ?: 0f) }.first
    }

    /** White and black text contrast equally at this relative luminance ((L + 0.05)^2 = 1.05 * 0.05). */
    private const val WHITE_TEXT_MAX_LUMINANCE = 0.179f

    /** Hue in degrees, or null for greys, whose hue means nothing. */
    private fun hueOf(argb: Int): Float? {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val delta = max - minOf(r, g, b)
        if (delta < 0.08f) return null
        val sector = when (max) {
            r -> ((g - b) / delta).mod(6f)
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        return sector * 60f
    }

    private fun hueDistance(a: Float, b: Float): Float {
        val d = kotlin.math.abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }
}

/** Same input, same index, on every device and every run (String.hashCode is specified). */
internal fun stableIndex(key: String, size: Int): Int {
    if (size <= 0) return 0
    val mod = key.hashCode() % size
    return if (mod < 0) mod + size else mod
}

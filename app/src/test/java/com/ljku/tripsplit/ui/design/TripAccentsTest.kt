package com.ljku.tripsplit.ui.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class TripAccentsTest {

    @Test
    fun everyPaletteAccentKeepsWhiteTextReadable() {
        TripAccents.all.forEach { (argb, label) ->
            assertTrue("$label contrast", 1.05 / (luminance(argb) + 0.05) >= 4.5)
            // Below this luminance TripAccents.contentColorFor picks white.
            assertTrue("$label luminance", luminance(argb) < 0.179)
        }
    }

    @Test
    fun legacyAccentsMapToTheNearestPaletteAccent() {
        val expected = mapOf(
            0xFF5B3FE8 to "Ocean", // v1 Violet
            0xFF10B981 to "Forest", // v1 Emerald
            0xFF06B6D4 to "Lagoon", // v1 Cyan
            0xFFF59E0B to "Ochre", // v1 Amber
            0xFFEC4899 to "Berry", // v1 Rose
            0xFFEF4444 to "Sunset", // v1 Coral
            0xFF5A4FA8 to "Ocean", // the old purple Dusk
        )
        expected.forEach { (legacy, name) ->
            val mapped = TripAccents.paletteAccent(legacy.toInt(), "trip")
            assertEquals(name, TripAccents.all.first { it.first == mapped }.second)
        }
    }

    @Test
    fun paletteAccentsStayAndEverythingElseLandsInThePalette() {
        TripAccents.all.forEach { (argb, _) -> assertEquals(argb, TripAccents.paletteAccent(argb, "trip")) }
        val palette = TripAccents.all.map { it.first }.toSet()
        assertTrue(TripAccents.paletteAccent(null, "trip-1") in palette)
        assertTrue(TripAccents.paletteAccent(0xFF808080.toInt(), "trip-1") in palette)
        assertTrue(TripAccents.paletteAccent(0xFFFFEB3B.toInt(), "trip-1") in palette)
    }

    private fun luminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val c = (argb shr shift and 0xFF) / 255.0
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
}

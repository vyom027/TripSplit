package com.ljku.tripsplit.ui.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassMathTest {

    @Test
    fun specularIsBrightestOnTheEdgeFacingTheLight() {
        val lit = specularIntensity(normalDeg = 225f, lightDeg = 225f, falloff = 1.5f, backFactor = 0.45f)
        val opposite = specularIntensity(normalDeg = 45f, lightDeg = 225f, falloff = 1.5f, backFactor = 0.45f)
        val side = specularIntensity(normalDeg = 135f, lightDeg = 225f, falloff = 1.5f, backFactor = 0.45f)
        assertEquals(1f, lit, 1e-4f)
        assertEquals(0.45f, opposite, 1e-4f)
        assertEquals(0f, side, 1e-4f)
    }

    @Test
    fun lightVectorPointsUpperLeftAtBaseAngle() {
        val (x, y) = lightVector(GlassLight.BASE_ANGLE)
        assertEquals(-0.7071f, x, 1e-3f)
        assertEquals(-0.7071f, y, 1e-3f)
    }

    @Test
    fun lightAngleStaysNearUpperLeftAndIsClamped() {
        // Held upright: gravity along +y, no tilt.
        assertEquals(GlassLight.BASE_ANGLE, GlassLight.angleFor(0f, 9.8f)!!, 1e-3f)
        // Tilted far to one side: swing is clamped.
        val tilted = GlassLight.angleFor(9.8f, 0.5f)!!
        assertEquals(GlassLight.BASE_ANGLE + GlassLight.MAX_SWING, tilted, 1e-3f)
        val other = GlassLight.angleFor(-9.8f, 0.5f)!!
        assertEquals(GlassLight.BASE_ANGLE - GlassLight.MAX_SWING, other, 1e-3f)
    }

    @Test
    fun lightAngleIsUnknownWhenThePhoneLiesFlat() {
        assertNull(GlassLight.angleFor(0.3f, 0.4f))
    }

    @Test
    fun dropletStretchesWithSpeedAndIsCapped() {
        val (restX, restY) = dropletStretch(0f)
        assertEquals(1f, restX, 1e-6f)
        assertEquals(1f, restY, 1e-6f)
        val (fastX, fastY) = dropletStretch(100f)
        assertEquals(1f / 0.87f, fastX, 1e-4f)
        assertEquals(0.9f, fastY, 1e-4f)
        // Direction does not matter.
        assertEquals(dropletStretch(-1f), dropletStretch(1f))
        val (midX, midY) = dropletStretch(1f)
        assertTrue(midX > 1f && midX < fastX)
        assertTrue(midY < 1f && midY > fastY)
    }

    @Test
    fun colorControlsIdentityAndContrast() {
        val identity = colorControlsMatrix(saturation = 1f, brightness = 0f, contrast = 1f)
        val expected = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        for (i in expected.indices) assertEquals(expected[i], identity[i], 1e-5f)
        // Contrast 0.5 maps white to 0.75 and black to 0.25 (in 0..255 units).
        val m = colorControlsMatrix(saturation = 1f, brightness = 0f, contrast = 0.5f)
        val white = (m[0] + m[1] + m[2]) * 255f + m[4]
        val black = m[4]
        assertEquals(191.25f, white, 0.01f)
        assertEquals(63.75f, black, 0.01f)
    }
}

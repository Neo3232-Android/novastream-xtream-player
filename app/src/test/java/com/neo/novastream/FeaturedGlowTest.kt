package com.neo.novastream

import com.neo.novastream.ui.featuredGlowBloomAlpha
import com.neo.novastream.ui.featuredGlowDimFactor
import com.neo.novastream.ui.featuredGlowIdleAlpha
import com.neo.novastream.ui.featuredGlowSpreadDp
import com.neo.novastream.ui.featuredGlowTouchFraction
import com.neo.novastream.ui.featuredGlowTouchShift
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturedGlowTest {
    // v1.2.349/v1.2.352 emergency rollbacks: the 0.50 idle-alpha max and
    // 0.45 dim-factor expectations below are glow-engine values,
    // unrelated to the v1.2.348 coloured-shadow alphas (also
    // 0.50/0.45) removed by the rollback. Expectations unchanged.
    @Test
    fun `idle rays are balanced and lively - always present`() {
        // Mohammed: not so subtle, not overwhelming, always there.
        assertEquals(0.40f, featuredGlowIdleAlpha(0f), 0.001f)
        assertEquals(0.50f, featuredGlowIdleAlpha(1f), 0.001f)
        assertTrue(featuredGlowIdleAlpha(0.5f) in 0.40f..0.52f)
        // Breathing clamps inside the balanced band.
        assertEquals(0.40f, featuredGlowIdleAlpha(-1f), 0.001f)
        assertEquals(0.50f, featuredGlowIdleAlpha(2f), 0.001f)
    }

    @Test
    fun `rays are shorter than v1_2_255 and bloom reaches further`() {
        assertEquals(22f, featuredGlowSpreadDp(0f), 0.001f)
        assertEquals(30f, featuredGlowSpreadDp(1f), 0.001f)
        assertTrue(featuredGlowSpreadDp(0f) < 30f)
        assertTrue(featuredGlowSpreadDp(0.5f) > featuredGlowSpreadDp(0f))
    }

    @Test
    fun `touch bloom brightens, release settles to lively idle`() {
        assertEquals(0f, featuredGlowBloomAlpha(0f), 0.001f)
        assertEquals(0.42f, featuredGlowBloomAlpha(1f), 0.001f)
    }

    @Test
    fun `no scroll dimming - centred page is always full`() {
        // Mohammed: light faded while scrolling in v1.2.255.
        // The dim factor has no scrolling input at all now.
        assertEquals(1f, featuredGlowDimFactor(0f), 0.001f)
    }

    @Test
    fun `off-centre pages glow softer so pages never double up`() {
        assertEquals(0.45f, featuredGlowDimFactor(1f), 0.001f)
        assertTrue(featuredGlowDimFactor(0.5f) < featuredGlowDimFactor(0f))
        assertEquals(0.45f, featuredGlowDimFactor(5f), 0.001f)
    }

    @Test
    fun `featured runs on the effects engine - no strokes no scroll gate`() {
        // v1.2.255 contour lines (perimeter strokes) and the
        // v1.2.256 clipped band (bright bitmap edge) may not
        // return: Featured is a thin preset over the engine.
        val path = "app/src/main/java/com/neo/novastream/ui/FeaturedGlow.kt"
        val candidates = listOf(File(path), File("../$path"), File("../../$path"))
        val source = candidates.first { it.exists() }.readText()
        assertFalse(source.contains("drawRoundRect"))
        assertFalse(source.contains("ScrollGate"))
        assertFalse(source.contains("Stroke("))
        assertTrue(source.contains("EffectPresets.ambientRays"))
        assertTrue(source.contains("ambientEffect"))
    }

    @Test
    fun `touch fraction clamps inside the card`() {
        assertEquals(0f, featuredGlowTouchFraction(-50f, 400f), 0.001f)
        assertEquals(0.5f, featuredGlowTouchFraction(200f, 400f), 0.001f)
        assertEquals(1f, featuredGlowTouchFraction(900f, 400f), 0.001f)
        assertEquals(0.5f, featuredGlowTouchFraction(10f, 0f), 0.001f)
    }

    @Test
    fun `touch colour shift mirrors in arabic rtl`() {
        assertEquals(0f, featuredGlowTouchShift(0f, rtl = false), 0.001f)
        assertEquals(1f, featuredGlowTouchShift(1f, rtl = false), 0.001f)
        assertEquals(1f, featuredGlowTouchShift(0f, rtl = true), 0.001f)
        assertEquals(0f, featuredGlowTouchShift(1f, rtl = true), 0.001f)
        assertEquals(0.5f, featuredGlowTouchShift(0.5f, rtl = true), 0.001f)
    }
}

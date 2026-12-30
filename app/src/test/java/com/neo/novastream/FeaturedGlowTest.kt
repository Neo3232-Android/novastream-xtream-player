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
    // B Vivid (Mohammed chose preview B 2026-12-30):
    // alpha 1.00 peak. The 0.45 dim-factor expectation is a
    // glow-engine value, unrelated to coloured-shadow
    // alphas removed by earlier rollbacks.
    @Test
    fun `idle rays are balanced and lively - always present`() {
        // Mohammed: not so subtle, not overwhelming, always there.
        assertEquals(0.94f, featuredGlowIdleAlpha(0f), 0.001f)
        assertEquals(1.0f, featuredGlowIdleAlpha(1f), 0.001f)
        assertTrue(featuredGlowIdleAlpha(0.5f) in 0.94f..1.0f)
        // Breathing clamps inside the balanced band.
        assertEquals(0.94f, featuredGlowIdleAlpha(-1f), 0.001f)
        assertEquals(1.0f, featuredGlowIdleAlpha(2f), 0.001f)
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
        assertTrue(source.contains("EffectPresets.strongArtBleed"))
        assertTrue(source.contains("ambientEffect"))
    }

    @Test
    fun `strong art bleed B params even all around`() {
        val spec = com.neo.novastream.ui.effects.EffectPresets
            .strongArtBleed(
                listOf(
                    androidx.compose.ui.graphics.Color.Gray,
                    androidx.compose.ui.graphics.Color.DarkGray,
                ),
            )
        assertEquals(1.0f, spec.idleAlphaMax, 0.001f)
        assertEquals(0.94f, spec.idleAlphaMin, 0.001f)
        // Grey is a dark hue: Equal Light + Wider spread.
        assertEquals(26f, spec.spreadDp, 0.001f)
        // Vertical reach equals sideways: all around.
        assertEquals(
            spec.spreadDp,
            com.neo.novastream.ui.effects
                .effectVerticalReachDp(spec, 0f),
            0.001f,
        )
        assertEquals(0.9f, spec.innerPassAlphaFactor, 0.001f)
        assertEquals(0.5f, spec.innerPassSpreadFactor, 0.001f)
        assertEquals(0.93f, spec.falloffSharpness, 0.001f)
        // Grey two-colour palette still padded to 3 stops.
        assertEquals(3, spec.safeColors.size)
        // Two-pass falloff: strong at edge, zero at reach.
        val edge = com.neo.novastream.ui.effects
            .effectCombinedFalloff(spec, 0f, 30f)
        val mid = com.neo.novastream.ui.effects
            .effectCombinedFalloff(spec, 15f, 30f)
        val far = com.neo.novastream.ui.effects
            .effectCombinedFalloff(spec, 30f, 30f)
        assertTrue(edge > 0.95f)
        assertTrue(mid in 0.3f..0.95f)
        assertEquals(0f, far, 0.001f)
    }

    @Test
    fun `equal light wider - dark hues spread bright unchanged`() {
        val presets = com.neo.novastream.ui.effects.EffectPresets
        // Dark blue light stop: perceived luminance below
        // Digger pink -> wider 26dp (narrowed from 30), blur scaled.
        val blue = presets.strongArtBleed(
            listOf(
                androidx.compose.ui.graphics.Color.hsl(
                    240f, 0.70f, 0.72f,
                ),
                androidx.compose.ui.graphics.Color.hsl(
                    240f, 0.65f, 0.42f,
                ),
            ),
        )
        assertEquals(26f, blue.spreadDp, 0.001f)
        assertEquals(0.93f, blue.falloffSharpness, 0.001f)
        assertEquals(26f, blue.neighbourFadeDp, 0.001f)
        // Digger pink itself: bright, unchanged 22dp.
        val pink = presets.strongArtBleed(
            listOf(
                androidx.compose.ui.graphics.Color(0xFFE58BB4),
                androidx.compose.ui.graphics.Color(0xFF7E1E4F),
            ),
        )
        assertEquals(22f, pink.spreadDp, 0.001f)
        assertEquals(1.1f, pink.falloffSharpness, 0.001f)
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

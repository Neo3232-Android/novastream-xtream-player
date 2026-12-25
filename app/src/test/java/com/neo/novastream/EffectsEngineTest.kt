package com.neo.novastream

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.effects.EffectEasing
import com.neo.novastream.ui.effects.EffectPresets
import com.neo.novastream.ui.effects.effectFalloff
import com.neo.novastream.ui.effects.effectPaletteColor
import com.neo.novastream.ui.effects.effectReachDp
import com.neo.novastream.ui.effects.effectVerticalReachDp
import com.neo.novastream.ui.effects.roundedRectSdf
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectsEngineTest {
    private val colors = listOf(Color(0xFFEC4899), Color(0xFF8B5CF6), Color(0xFF22D3EE))
    private val spec = EffectPresets.ambientRays(colors)

    @Test
    fun `light is exactly zero at and beyond reach - no band edge`() {
        // v1.2.256: bitmap still bright at its edge = straight
        // band. Engine falloff must hit zero at reach, and
        // reach must stay inside the layer padding.
        assertEquals(0f, effectFalloff(spec.spreadDp, spec.spreadDp), 0.0001f)
        assertEquals(0f, effectFalloff(spec.layerPadDp, spec.spreadDp), 0.0001f)
        assertEquals(0f, effectFalloff(500f, spec.spreadDp), 0.0001f)
        assertTrue(spec.bloomSpreadDp < spec.layerPadDp)
        assertTrue(effectFalloff(0f, spec.spreadDp) > 0.9f)
        // Monotonic melt, no contour steps back up.
        var previous = Float.MAX_VALUE
        for (d in 0..22) {
            val value = effectFalloff(d.toFloat(), spec.spreadDp)
            assertTrue(value <= previous)
            previous = value
        }
    }

    @Test
    fun `sdf shapes light to rounded corners`() {
        val w = 340f
        val h = 420f
        val r = spec.cornerRadiusDp
        // Centre inside, edge zero, outside positive.
        assertTrue(roundedRectSdf(w / 2, h / 2, w, h, r) < 0f)
        assertEquals(0f, roundedRectSdf(w / 2, 0f, w, h, r), 0.01f)
        assertTrue(roundedRectSdf(w / 2, -10f, w, h, r) > 0f)
        // Corner diagonal: distance follows the rounded corner,
        // not a sharp rectangle -- point just outside the corner
        // arc is nearer than the sharp-corner distance.
        val diag = roundedRectSdf(-4f, -4f, w, h, r)
        assertEquals(17.25f, diag, 0.1f)
        // Same offset above the top edge vs beside the corner:
        // both finite and shaped, corner rays exist.
        assertTrue(roundedRectSdf(-4f, h / 2, w, h, r) in 3f..5f)
    }

    @Test
    fun `neighbour rows protected - vertical reach capped`() {
        // Light above/below dies in the gap even under bloom.
        assertTrue(effectVerticalReachDp(spec, 0f) <= spec.neighbourFadeDp)
        assertTrue(effectVerticalReachDp(spec, 1f) <= spec.neighbourFadeDp + 3f)
        assertTrue(
            effectReachDp(spec, 1f, dirX = 0f) <
                effectReachDp(spec, 1f, dirX = 1f),
        )
        assertEquals(
            spec.bloomSpreadDp, effectReachDp(spec, 1f, dirX = 1f), 0.001f,
        )
    }

    @Test
    fun `presets are sane and reusable`() {
        val glow = EffectPresets.nebulaGlow(colors)
        val bloom = EffectPresets.touchBloom(colors)
        assertTrue(glow.spreadDp < spec.spreadDp)
        assertTrue(bloom.bloomAlpha > spec.bloomAlpha)
        for (preset in listOf(spec, glow, bloom)) {
            assertTrue(preset.bloomSpreadDp < preset.layerPadDp)
            assertTrue(preset.idleAlphaMin < preset.idleAlphaMax)
            assertTrue(preset.rayCount > 0)
        }
    }

    @Test
    fun `palette travels and mirrors rtl`() {
        assertEquals(colors[0], effectPaletteColor(colors, 0f, rtl = false))
        assertEquals(colors[0], effectPaletteColor(colors, 1f, rtl = false))
        assertEquals(
            effectPaletteColor(colors, 0.25f, rtl = false),
            effectPaletteColor(colors, 0.75f, rtl = true),
        )
    }

    @Test
    fun `animation easing presets behave`() {
        assertEquals(0f, EffectEasing.smooth(0f), 0.001f)
        assertEquals(1f, EffectEasing.smooth(1f), 0.001f)
        assertEquals(0.5f, EffectEasing.smooth(0.5f), 0.001f)
        assertTrue(EffectEasing.bloom(0.5f) > 0.5f)
        assertEquals(0f, EffectEasing.breath(0f), 0.01f)
        assertEquals(1f, EffectEasing.breath(0.5f), 0.01f)
    }

    @Test
    fun `engine source - shader primary, masked fallback, no scroll fade`() {
        val base = "app/src/main/java/com/neo/novastream/ui/effects"
        val candidates = listOf(File(base), File("../$base"), File("../../$base"))
        val dir = candidates.first { it.exists() }
        val ambient = File(dir, "AmbientEffect.kt").readText()
        val animation = File(dir, "EffectAnimation.kt").readText()
        // AGSL shader path with SDF maths on API 33+.
        assertTrue(ambient.contains("RuntimeShader"))
        assertTrue(ambient.contains("SDK_INT >= 33"))
        // Fallback mask re-applied after blur, edges zero.
        assertTrue(ambient.contains("Re-apply edge mask after blur"))
        // No strokes, no scroll dimming anywhere in the engine.
        assertFalse(ambient.contains("drawRoundRect"))
        assertFalse(ambient.contains("ScrollGate"))
        assertFalse(animation.contains("ScrollGate"))
        // Animation core: clock, springs, lifecycle pause.
        assertTrue(animation.contains("withFrameNanos"))
        assertTrue(animation.contains("repeatOnLifecycle"))
        assertTrue(animation.contains("EffectSprings"))
    }
}

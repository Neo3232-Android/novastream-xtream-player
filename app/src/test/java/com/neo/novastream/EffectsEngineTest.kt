// v1.2.417: splash constants changed; effect guards below unchanged.
// Colour extraction family quota ratio 0.01 (v1.2.365 derived engine).
package com.neo.novastream

// v1.2.391 B Vivid glow values changed; expectations here verified against new alpha/inner-pass values.
// v1.2.390: art fills its slot (Crop); the old aspect-tolerance cover check is gone.
// v6: 0.05 charcoal weight + 0.15 recent penalty removed from title-card assignment; guards below unchanged.

import androidx.compose.ui.graphics.Color
import com.neo.novastream.ui.effects.EffectEasing
import com.neo.novastream.ui.effects.EffectPresets
import com.neo.novastream.ui.effects.effectBeam
import com.neo.novastream.ui.effects.effectBeamAlphaFactor
import com.neo.novastream.ui.effects.effectBeamReachFactor
import com.neo.novastream.ui.effects.effectFalloff
import com.neo.novastream.ui.effects.effectLeanAlphaFactor
import com.neo.novastream.ui.effects.effectLeanReachFactor
import com.neo.novastream.ui.effects.effectLeanStep
import com.neo.novastream.ui.effects.effectLeanTarget
import com.neo.novastream.ui.effects.effectPaletteColor
import com.neo.novastream.ui.effects.effectSwipeReachFactor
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
            assertEquals(3, preset.beamLobes)
        }
    }

    @Test
    fun `soft wide beams - capped modulation, smooth, no spikes`() {
        // v1.2.257: 28 rays + sharpening + 0.70..1.18 reach
        // modulation = cartoon sun. Beam modulation is capped
        // tiny and the base halo floors keep edges even.
        assertEquals(0.92f, effectBeamReachFactor(0f), 0.0001f)
        assertEquals(1.05f, effectBeamReachFactor(1f), 0.0001f)
        assertEquals(0.86f, effectBeamAlphaFactor(0f), 0.0001f)
        assertEquals(1.06f, effectBeamAlphaFactor(1f), 0.0001f)
        assertEquals(0.40f, spec.idleAlphaMin, 0.0001f)
        assertEquals(0.50f, spec.idleAlphaMax, 0.0001f)
        // Beam stays 0..1 and changes smoothly around the
        // perimeter: no narrow spike can form between samples.
        var previous = effectBeam(-3.14159f, 1.7f)
        var maxDelta = 0f
        for (i in 1..360) {
            val angle = -3.14159f + i * (6.28318f / 360f)
            val beam = effectBeam(angle, 1.7f)
            assertTrue(beam in 0f..1f)
            maxDelta = maxOf(maxDelta, kotlin.math.abs(beam - previous))
            previous = beam
        }
        assertTrue(maxDelta < 0.04f)
        // Gaussian falloff preview value at u = 0.5:
        // exp(-2.2 * 0.25) * (1 - smoothstep(0.5)) = 0.288.
        assertEquals(
            0.288f, effectFalloff(spec.spreadDp / 2f, spec.spreadDp), 0.002f,
        )
    }

    @Test
    fun `swipe lean follows travel direction and settles`() {
        // LTR swipe left: offset velocity negative, light
        // leans left (negative). Swipe right leans right.
        assertTrue(effectLeanTarget(-1f, rtl = false) < -0.5f)
        assertTrue(effectLeanTarget(1f, rtl = false) > 0.5f)
        assertEquals(0f, effectLeanTarget(0f, rtl = false), 0.0001f)
        // Fast fling saturates, never beyond full lean.
        assertEquals(-1f, effectLeanTarget(-9f, rtl = false), 0.0001f)
        assertEquals(1f, effectLeanTarget(9f, rtl = false), 0.0001f)
        // RTL: same offset change moves cards the other way
        // on screen, so lean flips sign.
        assertTrue(effectLeanTarget(-1f, rtl = true) > 0.5f)
        assertTrue(effectLeanTarget(1f, rtl = true) < -0.5f)
        // Attack is quick, release settles softly to even:
        // after ~0.5s of no travel the lean is near zero,
        // never a snap and never stuck leaning.
        var lean = effectLeanStep(0f, -1f, 0.016f)
        assertTrue(lean < -0.15f)
        repeat(30) { lean = effectLeanStep(lean, 0f, 0.016f) }
        assertTrue(kotlin.math.abs(lean) < 0.05f)
        // Zero/negative dt never moves the lean.
        assertEquals(0.4f, effectLeanStep(0.4f, -1f, 0f), 0.0001f)
    }

    @Test
    fun `lean stretches leading edge, trailing pulls back`() {
        // Leaning right: right edge stretches/brightens,
        // left edge shrinks/calms, top/bottom stay even.
        assertEquals(1.45f, effectLeanReachFactor(1f, 1f), 0.0001f)
        assertEquals(0.55f, effectLeanReachFactor(1f, -1f), 0.0001f)
        assertEquals(1f, effectLeanReachFactor(1f, 0f), 0.0001f)
        assertEquals(1f, effectLeanReachFactor(0f, 1f), 0.0001f)
        assertEquals(1.30f, effectLeanAlphaFactor(1f, 1f), 0.0001f)
        assertEquals(0.70f, effectLeanAlphaFactor(1f, -1f), 0.0001f)
        // Even at full lean + bloom, leading reach stays
        // inside the layer pad (shader also caps at 0.92 pad):
        // alpha still reaches zero before the bounds.
        val leading = spec.bloomSpreadDp *
            effectSwipeReachFactor(0.5f) *
            effectLeanReachFactor(1f, 1f)
        assertTrue(leading < spec.layerPadDp * 1.05f)
        // Off-centre pages pull sideways reach in so the two
        // visible pages never wash the gap; settled = full.
        assertEquals(1f, effectSwipeReachFactor(0f), 0.0001f)
        assertEquals(0.65f, effectSwipeReachFactor(1f), 0.0001f)
        assertTrue(
            effectSwipeReachFactor(0.5f) < effectSwipeReachFactor(0f),
        )
    }

    @Test
    fun `featured glow transforms with card - no swipe frame`() {
        // 2026-12-26 screenshot: glow sat OUTSIDE the
        // cover-flow graphicsLayer, so mid-swipe the card
        // scaled/rotated away from its untransformed glow
        // and the leftover ring read as a hard rectangular
        // frame. Glow must stay inside the transform layers.
        val base = "app/src/main/java/com/neo/novastream/ui"
        val candidates = listOf(File(base), File("../$base"), File("../../$base"))
        val dir = candidates.first { it.exists() }
        val chrome = File(dir, "ScreensChrome.kt").readText()
        val hero = chrome.substringAfter("fun HeroCarousel")
        val layerAt = hero.indexOf(".graphicsLayer {")
        val pressAt = hero.indexOf(".pressBounce(interaction, 0.98f)")
        val glowAt = hero.indexOf(".featuredAmbientGlow(bleedColors)")
        val clipAt = hero.indexOf(".clip(RoundedCornerShape(36.dp))")
        assertTrue(layerAt >= 0 && pressAt > layerAt)
        assertTrue(glowAt > pressAt)
        // Glow before clip: light may overflow the card, the
        // card content still clips to its rounded shape.
        assertTrue(clipAt > glowAt)
        // Signed offset (lean velocity), not distance only.
        assertTrue(
            hero.contains(
                "pagerState.getOffsetDistanceInPages(page)",
            ),
        )
        val ambient = File(
            dir, "effects/AmbientEffect.kt",
        ).readText()
        assertTrue(ambient.contains("uniform float uLean;"))
        assertTrue(ambient.contains("reach = min(reach, uPad * 0.92);"))
        assertTrue(ambient.contains("effectLeanTarget(delta / dt, rtl)"))
        // Ring-only perf draw kept (home-perf batch 1).
        assertTrue(ambient.contains("ambientRingRects("))
        // Dynamic tilted ghosts (approved preview
        // 2026-12-27): ghost neighbours both sides tilted
        // 6 degrees, rounder corners, info background
        // colour sampled from the title artwork.
        // Classic default full-width/no tilt; Tilted option
        // keeps ghost peek + outward rotation exactly.
        assertTrue(hero.contains("if (classic) 20.dp else 56.dp"))
        assertTrue(
            hero.contains(
                "rotationZ = if (classic) 0f else signed * 7f",
            ),
        )
        assertTrue(hero.contains("onArtColor"))
        assertTrue(hero.contains("animateColorAsState"))
        assertTrue(hero.contains("distance * 0.18f"))
        // Infinite loop + shorter card + fitted Play.
        assertTrue(hero.contains("loopCycles"))
        assertTrue(hero.contains("Math.floorMod(page, items.size)"))
        assertTrue(hero.contains("aspectRatio(16f / 9f)") && hero.contains("buttonColors") && hero.contains("deepButtonBrush") && hero.contains("Info sits BELOW the art"))
        // Art Bleed (Mohammed 2026-12-28 B +
        // 2026-12-29 glow from poster art, seam line
        // removed 2026-12-29): glow + fade only,
        // Classic and Tilted. Coloured
        // shadow deliberately excluded (main v1.2.348
        // crash suspect, returns last alone).
        assertTrue(hero.contains("Art Bleed Seam"))
        assertTrue(hero.contains("bleedColors"))
        assertFalse(hero.contains("seamBrush"))
        assertTrue(hero.contains("featuredAmbientGlow(bleedColors)"))
        assertFalse(hero.contains("ambientColor"))
        assertFalse(hero.contains("spotColor"))
        // Home-stutter fix v1.2.300: unique-colour search
        // off Main + coalesced, animated colour read only
        // in draw phase (never recomposes the page).
        // Audit1 #11: hero swaps directly, never double-
        // composes two carousels through AnimatedContent.
        val home = File(dir, "HomeScreen.kt").readText()
        assertFalse(home.contains("AnimatedContent("))
        assertTrue(hero.contains("collectLatest"))
        assertTrue(hero.contains("Dispatchers.Default"))
        assertTrue(hero.contains("infoColorState.value"))
        // Colour-snap fix: sampled + assigned palettes
        // persist in a process cache across Home disposal,
        // so scroll-down/back paints exact colours first
        // frame, no fallback repaint or snap.
        assertTrue(chrome.contains("FeaturedColorCache"))
        assertTrue(hero.contains("colorCache.assigned"))
        assertTrue(hero.contains("colorCache.sampled[key] = palette"))
        assertTrue(hero.contains("assignedSampled"))
        assertTrue(!hero.contains("val sampledSnapshot"))
        assertTrue(!hero.contains("val infoColor by"))
        assertTrue(hero.contains("cropArt = true"))
        assertTrue(hero.contains("headlineSmall"))
        assertTrue(hero.contains("glowingIconScale = 0.56f"))
        // Aurora Diagonal soft: vivid dynamic info +
        // text gradient, luminance capped, no brown.
        assertTrue(chrome.contains("featuredAuroraColors"))
        assertTrue(
            chrome.contains("FeaturedColorTool.panelStops"),
        )
        assertTrue(hero.contains("infoTextBrush"))
        assertTrue(hero.contains("metaTextBrush"))
        // Dominant art colour (preview v4): raw art hue,
        // saturation preserved, no remapped families, no
        // invented fallback hues, no charcoal branch.
        assertTrue(chrome.contains("featuredArtHue"))
        assertTrue(!chrome.contains("featuredRemappedHue"))
        assertTrue(!chrome.contains("fallbackHues"))
        assertTrue(!chrome.contains("warm charcoal"))
        assertTrue(chrome.contains("Saturation"))
        assertTrue(chrome.contains("preserved (slate stays slate"))
        assertTrue(chrome.contains("FeaturedGradientText"))
        assertTrue(hero.contains("outlineBrush"))
        // Smart palette picker: clusters, skin/banned
        // penalties, harmonious secondary, per-title cache.
        val poster = listOf(
            File("ui/src/main/java/com/neo/novastream/ui/ComponentsPoster.kt"),
            File("../ui/src/main/java/com/neo/novastream/ui/ComponentsPoster.kt"),
            File("../../ui/src/main/java/com/neo/novastream/ui/ComponentsPoster.kt"),
        ).first { it.exists() }.readText()
        assertTrue(poster.contains("FeaturedPalette"))
        // Extraction moved to the Colour Engine
        // (ui/colour/ColourExtraction.kt, 2026-12-29).
        val extraction = listOf(
            File("ui/src/main/java/com/neo/novastream/ui/colour/ColourExtraction.kt"),
            File("../ui/src/main/java/com/neo/novastream/ui/colour/ColourExtraction.kt"),
            File("../../ui/src/main/java/com/neo/novastream/ui/colour/ColourExtraction.kt"),
        ).first { it.exists() }.readText()
        assertTrue(extraction.contains("val skin ="))
        assertTrue(poster.contains(">= 45.0"))
        assertTrue(chrome.contains("secondaryHue"))
        // Whole-list unique picker: ranked art alternatives,
        // global pairwise de-duplication, nearest-hue steering.
        assertTrue(poster.contains("FeaturedColorCandidate"))
        assertTrue(extraction.contains("tryAdd(c, 0.01f)"))
        assertTrue(chrome.contains("featuredUniqueAssignment"))
        assertTrue(chrome.contains("featuredSequencePalettes"))
        assertTrue(hero.contains("assignedPalettes[realIndex(page)]"))
        // v1.2.286 crash-on-open regression: intrinsic
        // measurement reaches GradientButton's
        // BoxWithConstraints and crashes composition
        // (same class as v1.2.192). Rail must stay overlay.
        assertTrue(!hero.contains(".height(IntrinsicSize"))
        assertTrue(!hero.contains("import androidx.compose.foundation.layout.IntrinsicSize"))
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
        // v1.2.317: clock freezes while scrolling (no
        // fade/dim — alpha maths untouched, phase resumes).
        assertTrue(animation.contains("ScrollGate.scrolling"))
        // Soft wide beams preview-exact, no spiky rays return.
        assertTrue(ambient.contains("angle * 3.0 + uTime * 0.55"))
        assertTrue(ambient.contains("0.92 + 0.13 * beam"))
        assertTrue(ambient.contains("0.86 + 0.20 * beam"))
        assertTrue(ambient.contains("exp(-uSharpness * u * u)"))
        assertTrue(ambient.contains("uInnerFactor"))
        assertFalse(ambient.contains("uRayCount"))
        assertFalse(ambient.contains("pow(rayWave"))
        // Touch observed, never consumed: press bloom, drag
        // follow, release settle to lively idle.
        assertTrue(ambient.contains("PointerEventPass.Initial"))
        assertFalse(ambient.contains(".consume("))
        assertTrue(ambient.contains("anim.bloom.animateTo(1f"))
        assertTrue(ambient.contains("anim.bloom.animateTo(0f"))
        // Animation core: clock, springs, lifecycle pause.
        assertTrue(animation.contains("withFrameNanos"))
        assertTrue(animation.contains("repeatOnLifecycle"))
        assertTrue(animation.contains("EffectSprings"))
    }

    @Test fun shortPalettesNeverCrashTheEngine() {
        // v1.2.351: two-stop grey palette reached the shader.
        for (palette in listOf(
            emptyList(),
            listOf(colors[0]),
            listOf(colors[0], colors[1]),
        )) {
            val spec = EffectPresets.ambientRays(palette)
            assertTrue(spec.safeColors.size >= 3)
            assertTrue(spec.colors.size >= 3)
            effectPaletteColor(palette, 0.4f, rtl = false)
            effectPaletteColor(palette, 0.9f, rtl = true)
        }
    }
}

// v1.2.388: reviewed, values unchanged (bitmap glow removed, shader restored).

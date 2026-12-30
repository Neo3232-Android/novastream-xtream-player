package com.neo.novastream.ui.effects

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// Streamora effects engine (Mohammed, 2026-12-25): reusable
// premium light/motion for Kotlin + Jetpack Compose, built
// after hand-rolled Featured glow shipped contour lines
// (v1.2.255) and a clipped horizontal band (v1.2.256). The
// engine owns the hard parts once -- card-shaped light,
// zero-alpha edges, neighbour protection, touch reaction,
// animation clock -- so every card/poster/button reuses a
// preset instead of copy-pasted drawing code.
//
// This file is the pure-math core: spec, presets, rounded-rect
// signed distance, falloff and palette. It is unit-tested
// directly, and the AGSL shader mirrors the same maths.

/**
 * One ambient-light effect description. Distances in dp.
 *
 * [spreadDp] is how far rays reach sideways past the card;
 * [neighbourFadeDp] caps vertical reach so light fades fully
 * in the gap and never washes the rows above/below.
 * [layerPadDp] is the oversized draw-layer padding: always
 * larger than any reach, so alpha is exactly zero before the
 * layer bounds -- the v1.2.256 band cannot exist.
 */
data class EffectSpec(
    val colors: List<Color>,
    val cornerRadiusDp: Float = 28f,
    val spreadDp: Float = 22f,
    val bloomSpreadDp: Float = 30f,
    val neighbourFadeDp: Float = 15f,
    val layerPadDp: Float = 36f,
    val beamLobes: Int = 3,
    val idleAlphaMin: Float = 0.40f,
    val idleAlphaMax: Float = 0.50f,
    val bloomAlpha: Float = 0.42f,
    val breathPeriodMs: Int = 2_600,
    // Strong Art Bleed two-pass halo (Mohammed B,
    // 2026-12-29): tighter inner pass composited in the
    // same draw, 0.8x alpha at half spread. 0 = one pass.
    val innerPassAlphaFactor: Float = 0f,
    val innerPassSpreadFactor: Float = 0.5f,
    // Gaussian falloff sharpness: lower = wider/softer
    // blur (B blur 44dp over 22dp spread -> 1.1).
    val falloffSharpness: Float = 2.2f,
    val driftPeriodMs: Int = 5_200,
    val sheenPeriodMs: Int = 7_000,
) {
    /** Always at least three stops, whatever the caller
     *  passed. The shader/fallback read stops 0, 1 and 2;
     *  a two-colour grey-art palette crashed v1.2.351. */
    val safeColors: List<Color> get() = normalizedEffectColors(colors)
}

/** Pad any palette to the three stops the engine reads:
 *  empty -> neutral grey, one -> repeated, two -> first
 *  repeated as third (cyclic travel A-B-A). */
internal fun normalizedEffectColors(colors: List<Color>): List<Color> =
    when {
        colors.size >= 3 -> colors
        colors.size == 2 -> listOf(colors[0], colors[1], colors[0])
        colors.size == 1 -> listOf(colors[0], colors[0], colors[0])
        else -> listOf(Color.Gray, Color.DarkGray, Color.Gray)
    }

/** Named presets: apply with one line, tune by copying. */
object EffectPresets {
    /** Featured card: shorter lively rays, touch bloom. */
    fun ambientRays(colors: List<Color>): EffectSpec =
        EffectSpec(colors = normalizedEffectColors(colors))

    /**
     * Featured Strong Art Bleed, B Vivid strength
     * (Mohammed chose preview-featured-glow-b-vivid
     * 2026-12-30): idle alpha 0.94-1.00 (was 0.82-0.90),
     * inner pass 0.9x, same spread/blur geometry as the
     * approved Strong bleed, even top/sides/bottom.
     * Vivid colour stops live in FeaturedColorTool
     * .bleedColors. Coloured shadow excluded.
     */
    fun strongArtBleed(colors: List<Color>): EffectSpec {
        val stops = normalizedEffectColors(colors)
        // Equal Light + Wider (Mohammed B 2026-12-29):
        // dark hues (light-stop perceived luminance below
        // Digger pink #E58BB4) spread 22 -> 26dp (narrowed
        // from 30dp at Mohammed request 2026-12-29) with
        // blur scaled proportionally (sharpness 1.1 ->
        // 0.93); bright hues unchanged. Cached spec per
        // colour set, no per-frame work.
        val wide = perceivedLuminance(stops[0]) <
            perceivedLuminance(Color(0xFFE58BB4))
        val spread = if (wide) 26f else 22f
        return EffectSpec(
            colors = stops,
            cornerRadiusDp = 36f,
            spreadDp = spread,
            bloomSpreadDp = if (wide) 33f else 30f,
            neighbourFadeDp = spread,
            layerPadDp = if (wide) 52f else 48f,
            idleAlphaMin = 0.94f,
            idleAlphaMax = 1.0f,
            innerPassAlphaFactor = 0.9f,
            innerPassSpreadFactor = 0.5f,
            falloffSharpness = if (wide) 0.93f else 1.1f,
        )
    }

    /** WCAG relative luminance: perceived light. */
    internal fun perceivedLuminance(color: Color): Float {
        fun lin(c: Float): Float =
            if (c <= 0.03928f) c / 12.92f
            else ((c + 0.055f) / 1.055f).pow(2.4f)
        return 0.2126f * lin(color.red) +
            0.7152f * lin(color.green) +
            0.0722f * lin(color.blue)
    }

    /** Calmer halo for posters/buttons: shorter, softer. */
    fun nebulaGlow(colors: List<Color>): EffectSpec = EffectSpec(
        colors = normalizedEffectColors(colors),
        spreadDp = 14f,
        bloomSpreadDp = 20f,
        neighbourFadeDp = 10f,
        beamLobes = 3,
        idleAlphaMin = 0.22f,
        idleAlphaMax = 0.34f,
    )

    /** Touch-bloom emphasis variant of [ambientRays]. */
    fun touchBloom(colors: List<Color>): EffectSpec = EffectSpec(
        colors = normalizedEffectColors(colors),
        bloomAlpha = 0.55f,
        bloomSpreadDp = 32f,
    )
}

/** Idle strength: balanced breathing band, always present. */
internal fun effectIdleAlpha(spec: EffectSpec, breath: Float): Float =
    spec.idleAlphaMin + (spec.idleAlphaMax - spec.idleAlphaMin) *
        breath.coerceIn(0f, 1f)

/** Ray reach grows a little under touch bloom. */
internal fun effectSpreadDp(spec: EffectSpec, bloom: Float): Float =
    spec.spreadDp + (spec.bloomSpreadDp - spec.spreadDp) *
        bloom.coerceIn(0f, 1f)

/**
 * Vertical reach is neighbour-capped even under bloom, so the
 * light always dies inside the gap above/below the card.
 */
internal fun effectVerticalReachDp(spec: EffectSpec, bloom: Float): Float =
    min(effectSpreadDp(spec, bloom), spec.neighbourFadeDp + 3f * bloom.coerceIn(0f, 1f))

/** Off-centre carousel pages glow softer; scrolling never dims. */
internal fun effectDimFactor(pageDistance: Float): Float =
    1f - 0.55f * pageDistance.coerceIn(0f, 1f)

/**
 * Swipe-direction lean (Mohammed, 2026-12-26): while the
 * Featured pager moves, the light leans/stretches/blooms
 * toward the direction of travel and settles back to even
 * when the page lands. [offsetVelocity] is signed pages/sec
 * of the page offset; in LTR a leftward swipe drives the
 * offset negative (cards move left), in RTL the same offset
 * change moves cards right, so the screen direction flips.
 * Returns -1 (full left lean) .. +1 (full right lean).
 */
internal fun effectLeanTarget(
    offsetVelocity: Float,
    rtl: Boolean,
): Float {
    val screenVelocity = if (rtl) -offsetVelocity else offsetVelocity
    return (screenVelocity * 0.6f).coerceIn(-1f, 1f)
}

/**
 * Smooth lean toward [target]: fast attack while swiping so
 * the light reacts with the finger, slower release so it
 * settles softly instead of snapping even on page land.
 */
internal fun effectLeanStep(
    current: Float,
    target: Float,
    dtSeconds: Float,
): Float {
    if (dtSeconds <= 0f) return current
    val rate = if (abs(target) > abs(current)) 14f else 6f
    val blend = min(1f, dtSeconds * rate)
    return current + (target - current) * blend
}

/**
 * Asymmetric reach under lean: the leading edge (dirX sign
 * matching lean) stretches up to 1.45x, the trailing edge
 * shrinks to 0.55x, top/bottom (dirX ~ 0) stay even. This
 * also stops both pages' glow stacking into a bright band
 * in the page gap: the gap side of the departing card is
 * its trailing edge, so it pulls back while the arriving
 * card's leading edge blooms into the gap.
 */
internal fun effectLeanReachFactor(lean: Float, dirX: Float): Float =
    1f + 0.45f * lean.coerceIn(-1f, 1f) * dirX.coerceIn(-1f, 1f)

/** Leading edge brightens a little, trailing edge calms. */
internal fun effectLeanAlphaFactor(lean: Float, dirX: Float): Float =
    1f + 0.30f * lean.coerceIn(-1f, 1f) * dirX.coerceIn(-1f, 1f)

/**
 * Sideways reach while a page is off-centre: full approved
 * spread when settled, pulled in during the swipe so the
 * two visible pages never wash each other / the gap.
 */
internal fun effectSwipeReachFactor(pageDistance: Float): Float =
    1f - 0.35f * pageDistance.coerceIn(0f, 1f)

/** Touch coordinate as a clamped 0..1 fraction. */
internal fun effectTouchFraction(value: Float, size: Float): Float =
    if (size <= 0f) 0.5f else (value / size).coerceIn(0f, 1f)

/** Pink->cyan touch shift, mirrored in Arabic/RTL. */
internal fun effectTouchShift(touchFraction: Float, rtl: Boolean): Float {
    val fraction = touchFraction.coerceIn(0f, 1f)
    return if (rtl) 1f - fraction else fraction
}

/**
 * Signed distance to a rounded rect spanning (0,0)-(w,h):
 * negative inside, zero on the edge, positive outside. This
 * is what shapes the light to the card including corners.
 */
internal fun roundedRectSdf(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    radius: Float,
): Float {
    val r = min(radius, min(width, height) / 2f)
    val qx = abs(x - width / 2f) - (width / 2f - r)
    val qy = abs(y - height / 2f) - (height / 2f - r)
    val ax = max(qx, 0f)
    val ay = max(qy, 0f)
    return sqrt(ax * ax + ay * ay) + min(max(qx, qy), 0f) - r
}

/**
 * Smooth light falloff: 1 at the card edge, exactly 0 at and
 * beyond [reach]. Because reach < layer padding by spec, the
 * layer edge alpha is zero by construction.
 */
internal fun effectFalloff(
    distance: Float,
    reach: Float,
    sharpness: Float = 2.2f,
): Float {
    if (reach <= 0f || distance >= reach) return 0f
    if (distance <= 0f) return 1f
    // Preview-exact (soft wide beams, 2026-12-25): gaussian
    // exp(-2.2u^2) times a smoothstep window to exactly zero
    // at u = 1, where u = distance / reach.
    val u = distance / reach
    val window = 1f - u * u * (3f - 2f * u)
    return kotlin.math.exp(-sharpness * u * u) * window
}

/**
 * Direction-aware reach: sideways rays travel [spreadDp],
 * vertical light is neighbour-capped. [dirX] is the x part of
 * the normalised direction from the card edge to the point.
 */
internal fun effectReachDp(spec: EffectSpec, bloom: Float, dirX: Float): Float {
    val horizontal = effectSpreadDp(spec, bloom)
    val vertical = effectVerticalReachDp(spec, bloom)
    return vertical + (horizontal - vertical) * abs(dirX).coerceIn(0f, 1f)
}

/**
 * Soft wide beam, preview-exact formula shared by shader and
 * fallback: only 3 soft lobes around the card, gentle warp,
 * no sharpening. v1.2.257 used 28 rays + pow(.,2) + huge
 * modulation = spiky cartoon sun; this cannot spike because
 * reach/alpha modulation below is capped tiny and a constant
 * base halo keeps every edge/corner evenly lit.
 */
internal fun effectBeam(angle: Float, timeSeconds: Float): Float {
    val wave = 0.5f + 0.5f * sin(
        angle * 3f + timeSeconds * 0.55f +
            0.6f * sin(angle * 2f - timeSeconds * 0.35f),
    )
    return wave.pow(1.2f)
}

/** Beam reach modulation: 0.92..1.05, never sticks out. */
internal fun effectBeamReachFactor(beam: Float): Float =
    0.92f + 0.13f * beam.coerceIn(0f, 1f)

/** Beam alpha modulation: 0.86..1.06, base halo always on. */
internal fun effectBeamAlphaFactor(beam: Float): Float =
    0.86f + 0.20f * beam.coerceIn(0f, 1f)

/** Cyclic palette travel: pink -> violet -> cyan -> violet. */
internal fun effectPaletteColor(
    colors: List<Color>,
    t: Float,
    rtl: Boolean,
): Color {
    val safe = normalizedEffectColors(colors)
    val stops = listOf(safe[0], safe[1], safe[2], safe[1])
    var f = t % 1f
    if (f < 0f) f += 1f
    if (rtl) f = 1f - f
    val scaled = f * stops.size
    val index = scaled.toInt() % stops.size
    val next = (index + 1) % stops.size
    return lerp(stops[index], stops[next], scaled - scaled.toInt())
}

/**
 * Two-pass halo falloff composited as alpha-over: outer
 * soft pass plus tighter inner pass (B: 0.8x alpha, half
 * spread, quarter blur = default sharpness). One draw,
 * no extra layer; result stays 0..1 and exactly 0 at the
 * outer reach on every side.
 */
internal fun effectCombinedFalloff(
    spec: EffectSpec,
    distance: Float,
    reach: Float,
): Float {
    val outer = effectFalloff(distance, reach, spec.falloffSharpness)
    if (spec.innerPassAlphaFactor <= 0f) return outer
    val inner = effectFalloff(
        distance,
        reach * spec.innerPassSpreadFactor,
    ) * spec.innerPassAlphaFactor
    return 1f - (1f - outer) * (1f - inner)
}

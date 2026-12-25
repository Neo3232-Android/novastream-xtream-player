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
    val driftPeriodMs: Int = 5_200,
    val sheenPeriodMs: Int = 7_000,
)

/** Named presets: apply with one line, tune by copying. */
object EffectPresets {
    /** Featured card: shorter lively rays, touch bloom. */
    fun ambientRays(colors: List<Color>): EffectSpec = EffectSpec(colors = colors)

    /** Calmer halo for posters/buttons: shorter, softer. */
    fun nebulaGlow(colors: List<Color>): EffectSpec = EffectSpec(
        colors = colors,
        spreadDp = 14f,
        bloomSpreadDp = 20f,
        neighbourFadeDp = 10f,
        beamLobes = 3,
        idleAlphaMin = 0.22f,
        idleAlphaMax = 0.34f,
    )

    /** Touch-bloom emphasis variant of [ambientRays]. */
    fun touchBloom(colors: List<Color>): EffectSpec = EffectSpec(
        colors = colors,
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
internal fun effectFalloff(distance: Float, reach: Float): Float {
    if (reach <= 0f || distance >= reach) return 0f
    if (distance <= 0f) return 1f
    // Preview-exact (soft wide beams, 2026-12-25): gaussian
    // exp(-2.2u^2) times a smoothstep window to exactly zero
    // at u = 1, where u = distance / reach.
    val u = distance / reach
    val window = 1f - u * u * (3f - 2f * u)
    return kotlin.math.exp(-2.2f * u * u) * window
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
    require(colors.size >= 3) { "effect palette needs 3 colours" }
    val stops = listOf(colors[0], colors[1], colors[2], colors[1])
    var f = t % 1f
    if (f < 0f) f += 1f
    if (rtl) f = 1f - f
    val scaled = f * stops.size
    val index = scaled.toInt() % stops.size
    val next = (index + 1) % stops.size
    return lerp(stops[index], stops[next], scaled - scaled.toInt())
}

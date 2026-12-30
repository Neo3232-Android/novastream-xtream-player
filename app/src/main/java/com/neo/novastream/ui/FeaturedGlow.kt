package com.neo.novastream.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.neo.novastream.ui.effects.EffectPresets
import com.neo.novastream.ui.effects.ambientEffect
import com.neo.novastream.ui.effects.effectDimFactor
import com.neo.novastream.ui.effects.effectIdleAlpha
import com.neo.novastream.ui.effects.effectSpreadDp
import com.neo.novastream.ui.effects.effectTouchFraction
import com.neo.novastream.ui.effects.effectTouchShift

// Featured ambient rays, now on the effects engine
// (Mohammed, 2026-12-25). History: v1.2.255 perimeter strokes
// showed contour lines; v1.2.256 pre-blurred bitmap was still
// bright at its own edge and stretched into a clipped band
// over the neighbour rows. The engine fixes both by
// construction: AGSL shader light shaped to the rounded card
// with alpha exactly zero before the layer bounds on the
// GT 6, masked pre-blurred fallback elsewhere, neighbour-
// capped vertical reach, lively idle rays, touch bloom, and
// no scroll fade. Exact card design untouched.

// Baseline spec for idle/bloom maths only; real cards
// pass poster bleedColors. Fixed bright reference so
// accent changes never change glow geometry.
private fun featuredSpec() = EffectPresets.strongArtBleed(
    listOf(
        androidx.compose.ui.graphics.Color(0xFFE58BB4),
        androidx.compose.ui.graphics.Color(0xFF7E1E4F),
        androidx.compose.ui.graphics.Color(0xFFE58BB4),
    ),
)

/** Idle light strength: B Vivid alpha 1.00 peak, breathing band. */
internal fun featuredGlowIdleAlpha(breath: Float): Float =
    effectIdleAlpha(featuredSpec(), breath)

/** Touch bloom strength on top of the idle light. */
internal fun featuredGlowBloomAlpha(bloom: Float): Float =
    featuredSpec().bloomAlpha * bloom.coerceIn(0f, 1f)

/** Shorter rays than v1.2.255; bloom reaches further. */
internal fun featuredGlowSpreadDp(bloom: Float): Float =
    effectSpreadDp(featuredSpec(), bloom)

/** Off-centre softer; scrolling has no input, never dims. */
internal fun featuredGlowDimFactor(pageDistance: Float): Float =
    effectDimFactor(pageDistance)

internal fun featuredGlowTouchFraction(x: Float, width: Float): Float =
    effectTouchFraction(x, width)

internal fun featuredGlowTouchShift(touchFraction: Float, rtl: Boolean): Float =
    effectTouchShift(touchFraction, rtl)

/**
 * Ambient rays behind the Featured card via the effects
 * engine. Touch is observed, never consumed, so taps,
 * buttons and carousel swipe behave exactly as before.
 */
@Composable
internal fun Modifier.featuredAmbientGlow(
    // Art Bleed Seam: bleed colours come from this
    // title's poster, not the fixed brand trio.
    colors: List<androidx.compose.ui.graphics.Color> =
        listOf(
            NovaColors.Magenta,
            NovaColors.Violet,
            NovaColors.Cyan,
        ),
    pageOffset: () -> Float = { 0f },
): Modifier {
    // Home-perf batch 3: remember the spec per colour set
    // instead of allocating spec+list per page recomposition.
    val spec = androidx.compose.runtime.remember(colors) {
        EffectPresets.strongArtBleed(colors)
    }
    return ambientEffect(
        spec = spec,
        motion = AnimationPrefs.bouncy && !DataSaverPrefs.enabled,
        pageOffset = pageOffset,
    )
}

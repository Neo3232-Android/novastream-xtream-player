package com.neo.novastream.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import kotlinx.coroutines.launch

// Featured balanced ambient glow (Mohammed, 2026-12-25): smooth
// actual light from behind the exact current Featured card --
// balanced, not subtle and not overwhelming, graphically soft
// (layered falloff, no hard ring, no banding), breathing and
// colour-drifting in motion, and reacting to touch: press blooms
// from the finger, drag follows it with a pink->cyan shift,
// release settles back to breathing.
//
// Cheap by construction: ONE drawBehind layer behind the card.
// No blur render effect, no offscreen layer, no per-frame heavy
// work -- a few cached gradient brushes whose alpha/offset the
// animation drives, all read in the draw phase only, so neither
// recomposition nor Animation v2 / scroll smoothness is touched.
// While the page scrolls the glow dims and its breathing read is
// skipped entirely, so a fling never invalidates this layer.
// The card design, layout and neighbours are untouched: the
// light spills into the existing padding/gaps only, drawn behind
// the opaque card, and shifts nothing.

/** Idle light strength: balanced -- clearly visible, calm. */
internal fun featuredGlowIdleAlpha(breath: Float): Float =
    0.30f + 0.12f * breath.coerceIn(0f, 1f)

/** Touch bloom strength on top of the idle light. */
internal fun featuredGlowBloomAlpha(bloom: Float): Float =
    0.42f * bloom.coerceIn(0f, 1f)

/** How far the light spills past the card edge, in dp. */
internal fun featuredGlowSpreadDp(bloom: Float): Float =
    30f + 12f * bloom.coerceIn(0f, 1f)

/**
 * Dimming while scrolling (reduce, never fight the fling) and for
 * off-centre carousel pages (the peeking page glows softer, so
 * two pages never double the light at the screen edge).
 */
internal fun featuredGlowDimFactor(scrolling: Boolean, pageDistance: Float): Float =
    (if (scrolling) 0.45f else 1f) *
        (1f - 0.55f * pageDistance.coerceIn(0f, 1f))

/** Touch x as a 0..1 fraction, clamped inside the card. */
internal fun featuredGlowTouchFraction(x: Float, width: Float): Float =
    if (width <= 0f) 0.5f else (x / width).coerceIn(0f, 1f)

/**
 * Pink->cyan colour shift for the touch bloom. Arabic/RTL mirrors
 * it, matching the mirrored gradient direction.
 */
internal fun featuredGlowTouchShift(touchFraction: Float, rtl: Boolean): Float {
    val fraction = touchFraction.coerceIn(0f, 1f)
    return if (rtl) 1f - fraction else fraction
}

/** Cached static brushes, rebuilt only when size/colours change. */
private class FeaturedGlowBrushCache {
    var width = -1f
    var height = -1f
    var rtl = false
    var colors: List<Color> = emptyList()
    var perimeter: Brush? = null
    var pools: List<Brush> = emptyList()
    var poolCenters: List<Offset> = emptyList()
    var poolRadii: List<Float> = emptyList()
}

private fun featuredGlowPoolBrush(color: Color, center: Offset, radius: Float): Brush =
    Brush.radialGradient(
        colorStops = arrayOf(
            0f to color.copy(alpha = 0.85f),
            0.45f to color.copy(alpha = 0.38f),
            1f to color.copy(alpha = 0f),
        ),
        center = center,
        radius = radius,
    )

/**
 * Ambient light behind the Featured card. Touch is OBSERVED in
 * the initial pass and never consumed, so card taps, buttons and
 * the carousel swipe behave exactly as before.
 */
@Composable
internal fun Modifier.featuredAmbientGlow(
    pageDistance: () -> Float = { 0f },
): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val bloom = remember { Animatable(0f) }
    val touchX = remember { Animatable(0.5f) }
    val touchY = remember { Animatable(0.35f) }
    val cache = remember { FeaturedGlowBrushCache() }
    val motion = AnimationPrefs.bouncy && !DataSaverPrefs.enabled
    val transition = if (motion) {
        rememberInfiniteTransition(label = "featuredGlow")
    } else {
        null
    }
    val breath = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(4_200, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "featuredGlowBreath",
    )
    val drift = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(9_000, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "featuredGlowDrift",
    )
    val magenta = NovaColors.Magenta
    val violet = NovaColors.Violet
    val cyan = NovaColors.Cyan
    return this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                var wasPressed = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.pressed) {
                        val fractionX = featuredGlowTouchFraction(
                            change.position.x, size.width.toFloat(),
                        )
                        val fractionY = featuredGlowTouchFraction(
                            change.position.y, size.height.toFloat(),
                        )
                        if (!wasPressed) {
                            scope.launch {
                                bloom.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
                            }
                        }
                        scope.launch { touchX.animateTo(fractionX, tween(90)) }
                        scope.launch { touchY.animateTo(fractionY, tween(90)) }
                        wasPressed = true
                    } else if (wasPressed) {
                        wasPressed = false
                        scope.launch {
                            bloom.animateTo(0f, tween(560, easing = FastOutSlowInEasing))
                        }
                    }
                }
            }
        }
        .drawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawBehind
            // Draw-phase reads only. While scrolling, skip the
            // breathing/drift reads so this layer is not
            // invalidated during a fling at all.
            val scrolling = ScrollGate.scrolling
            val breathValue = if (scrolling) 0.5f else breath?.value ?: 0.5f
            val driftValue = if (scrolling) 0.5f else drift?.value ?: 0.5f
            val bloomValue = bloom.value
            val dim = featuredGlowDimFactor(scrolling, pageDistance())
            val idle = (featuredGlowIdleAlpha(breathValue) +
                0.16f * bloomValue) * dim
            val colors = listOf(magenta, violet, cyan)
            if (cache.width != w || cache.height != h ||
                cache.rtl != rtl || cache.colors != colors
            ) {
                cache.width = w
                cache.height = h
                cache.rtl = rtl
                cache.colors = colors
                val start = if (rtl) Offset(w, 0f) else Offset(0f, 0f)
                val end = if (rtl) Offset(0f, h) else Offset(w, h)
                cache.perimeter = Brush.linearGradient(colors, start, end)
                val left = if (rtl) 0.92f else 0.08f
                val right = if (rtl) 0.08f else 0.92f
                cache.poolCenters = listOf(
                    Offset(w * left, h * 0.16f),
                    Offset(w * 0.5f, -h * 0.04f),
                    Offset(w * right, h * 0.84f),
                )
                cache.poolRadii = listOf(w * 0.74f, w * 0.82f, w * 0.74f)
                cache.pools = colors.mapIndexed { index, color ->
                    featuredGlowPoolBrush(
                        color, cache.poolCenters[index], cache.poolRadii[index],
                    )
                }
            }
            // Colour pools: magenta/cyan trade strength as the
            // drift phase moves, so the light slowly breathes
            // pink<->cyan without any centre moving.
            val poolAlpha = listOf(
                idle * (0.80f + 0.40f * driftValue),
                idle * 0.90f,
                idle * (1.20f - 0.40f * driftValue),
            )
            cache.pools.forEachIndexed { index, brush ->
                drawCircle(
                    brush = brush,
                    radius = cache.poolRadii[index],
                    center = cache.poolCenters[index],
                    alpha = poolAlpha[index].coerceIn(0f, 1f),
                )
            }
            // Perimeter falloff: expanding rounded-rect strokes
            // with easing alpha approximate a gaussian blur --
            // smooth light spill all around, no hard ring.
            val spreadPx = featuredGlowSpreadDp(bloomValue).dp.toPx()
            val layers = 7
            val perimeter = cache.perimeter
            if (perimeter != null) {
                for (layer in 0 until layers) {
                    val t = layer.toFloat() / layers
                    val expand = spreadPx * (0.14f + 0.86f * t)
                    val alpha = idle * 0.85f * (1f - t).pow(1.6f)
                    drawRoundRect(
                        brush = perimeter,
                        topLeft = Offset(-expand, -expand),
                        size = Size(w + expand * 2f, h + expand * 2f),
                        cornerRadius = CornerRadius(28.dp.toPx() + expand),
                        style = Stroke(width = spreadPx * 0.30f),
                        alpha = alpha.coerceIn(0f, 1f),
                    )
                }
            }
            // Touch bloom: light blooms from the finger and
            // follows it, colour shifting pink->cyan across
            // the card (mirrored in Arabic).
            if (bloomValue > 0.01f) {
                val center = Offset(touchX.value * w, touchY.value * h)
                val radius = w * (0.42f + 0.30f * bloomValue)
                val shift = featuredGlowTouchShift(touchX.value, rtl)
                val touchColor = if (shift < 0.5f) {
                    lerp(magenta, violet, shift * 2f)
                } else {
                    lerp(violet, cyan, (shift - 0.5f) * 2f)
                }
                drawCircle(
                    brush = featuredGlowPoolBrush(touchColor, center, radius),
                    radius = radius,
                    center = center,
                    alpha = (featuredGlowBloomAlpha(bloomValue) * dim)
                        .coerceIn(0f, 1f),
                )
            }
        }
}

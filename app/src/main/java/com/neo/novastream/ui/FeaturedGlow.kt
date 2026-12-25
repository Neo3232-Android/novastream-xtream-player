package com.neo.novastream.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

// Featured refined ambient rays (Mohammed, 2026-12-25): real
// rays of ambient light from behind the exact current Featured
// card. v1.2.255 faked blur with expanding perimeter strokes and
// Mohammed saw contour lines in the light, and the light faded
// while scrolling. Both are gone: the light is now a PRE-BLURRED
// cached bitmap (rays + colour pools rendered once at low
// resolution, gaussian-approximated by repeated downscale /
// upscale, dithered), drawn behind the opaque card. There are
// no perimeter strokes anywhere, so there can be no contour
// lines, banding or hard ring.
//
// Shorter rays, more active idle: breathing, drift and colour
// movement (two cached colour phases crossfading) keep the
// light always present and alive even untouched, balanced --
// not so subtle, not overwhelming. Touch still reacts: press
// blooms from the finger, drag follows it with a pink->cyan
// shift, release settles back to the lively idle. Touch is only
// observed, never consumed.
//
// No scroll dimming: full intensity while scrolling. Cheap by
// construction -- one cached bitmap layer, animation reads in
// the draw phase only (alpha / offset / scale / crossfade), no
// per-frame blur, so Animation v2 and scroll smoothness are
// untouched. Static balanced rays when animations/data-saver
// are off; the pager only composes nearby pages, so off-screen
// pages do no work. Card design, buttons, dots and neighbours
// are untouched; the light spills into existing gaps only.

/** Idle light strength: balanced, lively breathing band. */
internal fun featuredGlowIdleAlpha(breath: Float): Float =
    0.34f + 0.16f * breath.coerceIn(0f, 1f)

/** Touch bloom strength on top of the idle light. */
internal fun featuredGlowBloomAlpha(bloom: Float): Float =
    0.42f * bloom.coerceIn(0f, 1f)

/**
 * How far the shorter rays reach past the card edge, in dp.
 * Shorter than v1.2.255 (30/42) on Mohammed's word.
 */
internal fun featuredGlowSpreadDp(bloom: Float): Float =
    22f + 8f * bloom.coerceIn(0f, 1f)

/**
 * Off-centre carousel pages glow softer so two pages never
 * double the light at the screen edge. Scrolling does NOT dim
 * the light (Mohammed, v1.2.255 complaint) -- there is no
 * scrolling input here at all.
 */
internal fun featuredGlowDimFactor(pageDistance: Float): Float =
    1f - 0.55f * pageDistance.coerceIn(0f, 1f)

/** Touch x as a 0..1 fraction, clamped inside the card. */
internal fun featuredGlowTouchFraction(x: Float, width: Float): Float =
    if (width <= 0f) 0.5f else (x / width).coerceIn(0f, 1f)

/**
 * Pink->cyan colour shift for the touch bloom. Arabic/RTL
 * mirrors it, matching the mirrored ray colours.
 */
internal fun featuredGlowTouchShift(touchFraction: Float, rtl: Boolean): Float {
    val fraction = touchFraction.coerceIn(0f, 1f)
    return if (rtl) 1f - fraction else fraction
}

/** Cached pre-blurred ray bitmaps, rebuilt only on size/colour change. */
private class FeaturedRaysCache {
    var width = -1f
    var height = -1f
    var rtl = false
    var colors: List<Color> = emptyList()
    var phaseA: ImageBitmap? = null
    var phaseB: ImageBitmap? = null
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

/** Colour travelling around the card: pink -> violet -> cyan -> blue. */
private fun featuredRayColor(
    colors: List<Color>,
    t: Float,
    phase: Float,
    rtl: Boolean,
): Color {
    val stops = listOf(colors[0], colors[1], colors[2], colors[1])
    var f = (t + phase) % 1f
    if (f < 0f) f += 1f
    if (rtl) f = 1f - f
    val scaled = f * stops.size
    val index = scaled.toInt() % stops.size
    val next = (index + 1) % stops.size
    return lerp(stops[index], stops[next], scaled - scaled.toInt())
}

/**
 * Render the rays + pools once at low resolution, then blur by
 * repeated downscale/upscale (gaussian approximation). The
 * result is genuinely smooth light: no strokes survive as
 * visible lines, and dithering prevents banding.
 */
private fun featuredRaysBitmap(
    cardWidth: Float,
    cardHeight: Float,
    colors: List<Color>,
    phase: Float,
    rtl: Boolean,
): ImageBitmap {
    val bw = 240
    val marginX = 44f
    val marginY = 40f
    val bh = ((bw - marginX * 2f) * cardHeight / cardWidth + marginY * 2f)
        .roundToInt().coerceIn(160, 340)
    val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isDither = true
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    val left = marginX
    val top = marginY
    val right = bw - marginX
    val bottom = bh - marginY
    val cx = bw / 2f
    val cy = bh / 2f

    // Colour pools behind the edges/corners.
    val poolPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isDither = true }
    val pools = listOf(
        Triple(left, top + (bottom - top) * 0.18f, 0f),
        Triple(cx, top, 0.25f),
        Triple(right, top + (bottom - top) * 0.30f, 0.5f),
        Triple(right, bottom, 0.68f),
        Triple(cx, bottom, 0.82f),
        Triple(left, bottom, 0.94f),
    )
    pools.forEach { (px, py, t) ->
        val color = featuredRayColor(colors, t, phase, rtl)
        val radius = bw * 0.42f
        poolPaint.shader = RadialGradient(
            px, py, radius,
            intArrayOf(
                color.copy(alpha = 0.80f).toArgb(),
                color.copy(alpha = 0.34f).toArgb(),
                color.copy(alpha = 0f).toArgb(),
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(px, py, radius, poolPaint)
    }

    // Short soft rays emanating from behind the card edges.
    // Varying length/width/alpha so the light feels alive; the
    // blur below melts every ray into smooth volumetric light.
    val rayCount = 44
    for (i in 0 until rayCount) {
        val t = i.toFloat() / rayCount
        val angle = t * 2f * PI.toFloat()
        // Point on the card rectangle in this direction.
        val dirX = cos(angle)
        val dirY = sin(angle)
        val scaleX = if (dirX != 0f) (right - left) / 2f / kotlin.math.abs(dirX) else Float.MAX_VALUE
        val scaleY = if (dirY != 0f) (bottom - top) / 2f / kotlin.math.abs(dirY) else Float.MAX_VALUE
        val edgeScale = minOf(scaleX, scaleY)
        val originX = cx + dirX * edgeScale * 0.94f
        val originY = cy + dirY * edgeScale * 0.94f
        val wobble = 0.55f + 0.45f * sin(i * 2.399963f + phase * 6.283185f)
        val length = (18f + 22f * wobble)
        val color = featuredRayColor(colors, t, phase, rtl)
        paint.color = color.copy(alpha = 0.38f + 0.34f * wobble).toArgb()
        paint.strokeWidth = 7f + 9f * wobble
        canvas.drawLine(
            originX, originY,
            originX + dirX * length, originY + dirY * length,
            paint,
        )
    }

    // Real blur: downscale/upscale twice. Low-res source +
    // bilinear filtering on draw keeps it buttery at any size.
    var blurred = bitmap
    repeat(2) {
        val small = Bitmap.createScaledBitmap(
            blurred, maxOf(8, bw / 4), maxOf(8, bh / 4), true,
        )
        blurred = Bitmap.createScaledBitmap(small, bw, bh, true)
    }
    return blurred.asImageBitmap()
}

/**
 * Ambient rays behind the Featured card. Touch is OBSERVED in
 * the initial pass and never consumed, so card taps, buttons
 * and the carousel swipe behave exactly as before.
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
    val cache = remember { FeaturedRaysCache() }
    val motion = AnimationPrefs.bouncy && !DataSaverPrefs.enabled
    val transition = if (motion) {
        rememberInfiniteTransition(label = "featuredRays")
    } else {
        null
    }
    // More active idle than v1.2.255: faster breathing and
    // colour drift, always present even untouched.
    val breath = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(2_600, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "featuredRaysBreath",
    )
    val drift = transition?.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(5_200, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "featuredRaysDrift",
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
            // Draw-phase reads only, and NO scroll dimming: the
            // light stays at full intensity while scrolling.
            val breathValue = breath?.value ?: 0.5f
            val driftValue = drift?.value ?: 0.5f
            val bloomValue = bloom.value
            val dim = featuredGlowDimFactor(pageDistance())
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
                cache.phaseA = featuredRaysBitmap(w, h, colors, 0f, rtl)
                cache.phaseB = featuredRaysBitmap(w, h, colors, 0.22f, rtl)
            }
            val phaseA = cache.phaseA
            val phaseB = cache.phaseB
            if (phaseA != null && phaseB != null) {
                // Bitmap margins (44/240, 40/bh) map to the ray
                // spread past the card edge; scale breathes a
                // touch and the whole light drifts a few px, so
                // the rays feel alive without moving neighbours.
                val spreadPx = featuredGlowSpreadDp(bloomValue).dp.toPx()
                val scale = 1f + 0.025f * breathValue + 0.05f * bloomValue
                val dstW = (w + spreadPx * 2f * (240f / 152f)) * scale
                val dstH = (h + spreadPx * 2f * 2.2f) * scale
                val driftPx = (driftValue - 0.5f) * 10.dp.toPx() *
                    if (rtl) -1f else 1f
                val offset = IntOffset(
                    ((w - dstW) / 2f + driftPx).roundToInt(),
                    ((h - dstH) / 2f).roundToInt(),
                )
                val dstSize = IntSize(dstW.roundToInt(), dstH.roundToInt())
                // Colour movement: crossfade the two cached
                // colour phases as drift moves.
                drawImage(
                    image = phaseA,
                    dstOffset = offset,
                    dstSize = dstSize,
                    alpha = (idle * (1f - driftValue * 0.55f)).coerceIn(0f, 1f),
                    filterQuality = FilterQuality.High,
                )
                drawImage(
                    image = phaseB,
                    dstOffset = offset,
                    dstSize = dstSize,
                    alpha = (idle * driftValue * 0.85f).coerceIn(0f, 1f),
                    filterQuality = FilterQuality.High,
                )
            }
            // Touch bloom: smooth radial light from the finger,
            // following it, colour shifting pink->cyan across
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

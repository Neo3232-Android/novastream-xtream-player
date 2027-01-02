package com.neo.novastream.ui.effects

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.launch

// Ambient light renderer for the effects engine.
//
// Primary path (API 33+, Mohammed's GT 6): an AGSL shader
// computes rounded-rect signed distance per pixel, so rays,
// falloff and colour are mathematical, shaped to the card
// including corners, and alpha reaches exactly zero before
// the layer bounds by construction -- there is no bitmap edge
// that could clip into a band (v1.2.256) and no strokes that
// could contour (v1.2.255).
//
// Fallback (API < 33 or shader failure): a cached pre-blurred
// bitmap rendered with the same maths, margins larger than
// spread + blur, and an alpha mask re-applied after blur so
// every bitmap edge is exactly zero. Unit tests assert the
// edge-zero / neighbour / corner rules on the shared maths.
//
// The layer is oversized by spec.layerPadDp on every side and
// drawn behind the opaque card only; vertical reach is
// neighbour-capped so rows above/below are never washed.
// Touch is observed, never consumed. No scroll fade, ever.

private val AMBIENT_AGSL = """
    uniform float2 uSize;
    uniform float uPad;
    uniform float uRadius;
    uniform float uTime;
    uniform float uAlpha;
    uniform float uReachX;
    uniform float uReachY;
    uniform float uBloom;
    uniform float2 uTouch;
    uniform float uSheen;
    uniform float uLean;
    uniform float uRtl;
    uniform float uInnerFactor;
    uniform float uSharpness;
    uniform float3 uColor0;
    uniform float3 uColor1;
    uniform float3 uColor2;

    float3 palette(float t) {
        float f = fract(t);
        if (uRtl > 0.5) { f = 1.0 - f; }
        float s = f * 4.0;
        float i = floor(s);
        float m = fract(s);
        float3 a = uColor0;
        float3 b = uColor1;
        if (i > 0.5 && i < 1.5) { a = uColor1; b = uColor2; }
        if (i > 1.5 && i < 2.5) { a = uColor2; b = uColor1; }
        if (i > 2.5) { a = uColor1; b = uColor0; }
        return mix(a, b, smoothstep(0.0, 1.0, m));
    }

    half4 main(float2 fragCoord) {
        float2 p = fragCoord;
        float r = min(uRadius, min(uSize.x, uSize.y) * 0.5);
        float2 coreMin = float2(r, r);
        float2 coreMax = uSize - float2(r, r);
        float2 closestCore = clamp(p, coreMin, coreMax);
        float2 v = p - closestCore;
        float vLen = length(v);
        float dist = vLen - r;
        float2 dir = vLen > 0.001 ? v / vLen : float2(0.0, -1.0);
        float angle = atan(dir.y, dir.x);

        // Soft wide beams, preview-exact: 3 soft lobes, gentle
        // warp, no sharpening, capped modulation, base halo.
        float beam = pow(0.5 + 0.5 * sin(
            angle * 3.0 + uTime * 0.55
            + 0.6 * sin(angle * 2.0 - uTime * 0.35)), 1.2);
        float reach = mix(uReachY, uReachX, abs(dir.x));
        reach *= 0.92 + 0.13 * beam;
        // Swipe lean: leading edge stretches toward the
        // direction of travel, trailing edge pulls back.
        // Capped inside the layer pad so alpha still reaches
        // exactly zero before the bounds (no clipped band).
        float leanSide = uLean * dir.x;
        reach *= 1.0 + 0.45 * leanSide;
        reach = min(reach, uPad * 0.92);
        float u = clamp(max(dist, 0.0) / max(reach, 1.0), 0.0, 1.0);
        float fallOuter = exp(-uSharpness * u * u)
            * (1.0 - smoothstep(0.0, 1.0, u));
        // Strong Art Bleed inner pass: 0.8x alpha, half
        // spread, quarter blur, composited alpha-over in
        // this same draw (no second layer, no hard frame).
        float uIn = clamp(max(dist, 0.0) / max(reach * 0.5, 1.0), 0.0, 1.0);
        float fallInner = uInnerFactor * exp(-2.2 * uIn * uIn)
            * (1.0 - smoothstep(0.0, 1.0, uIn));
        float fall = 1.0 - (1.0 - fallOuter) * (1.0 - fallInner);
        if (dist <= 0.0) { fall = 1.0; }
        // Beyond reach alpha is exactly zero (dither <1/255):
        // skip palette/bloom/sheen maths there. Same pixels.
        if (fall <= 0.0) { return half4(0.0); }

        // Even all around (B): no dimming inside the
        // reach on any side; mask only guards beyond it,
        // bounds fade guarantees zero at the layer edge.
        float neighbour = 1.0;
        if (p.y < -uReachY) {
            neighbour = smoothstep(-uReachY * 1.6, -uReachY, p.y);
        }
        if (p.y > uSize.y + uReachY) {
            neighbour = smoothstep(
                uSize.y + uReachY * 1.6, uSize.y + uReachY, p.y);
        }
        float edgeDist = min(
            min(p.x + uPad, uSize.x + uPad - p.x),
            min(p.y + uPad, uSize.y + uPad - p.y));
        float bounds = smoothstep(0.0, uPad * 0.6, edgeDist);

        float travel = angle / 6.2831853 + uTime * 0.045;
        float3 color = palette(travel);

        // Touch bloom: smooth light from the finger, colour
        // shifting pink -> cyan across the card. Under swipe
        // lean the bloom centre drifts toward the direction
        // of travel, so the light blooms that way too.
        float2 bloomCentre = uTouch
            + float2(uLean * uSize.x * 0.18, 0.0);
        float2 touchDelta = p - bloomCentre;
        float sigma = uSize.x * 0.40;
        float bloomLight = uBloom * 0.85 *
            exp(-dot(touchDelta, touchDelta) / (2.0 * sigma * sigma));
        float shift = clamp(uTouch.x / max(uSize.x, 1.0), 0.0, 1.0);
        if (uRtl > 0.5) { shift = 1.0 - shift; }
        float3 touchColor = shift < 0.5
            ? mix(uColor0, uColor1, shift * 2.0)
            : mix(uColor1, uColor2, (shift - 0.5) * 2.0);
        color = mix(color, touchColor, clamp(bloomLight, 0.0, 0.75));

        // Occasional soft sheen sweep through the light.
        float diag = (p.x + p.y) / max(uSize.x + uSize.y, 1.0);
        float sheenBand = exp(-pow((diag - uSheen * 1.5 + 0.25) * 5.0, 2.0));
        float sheen = sheenBand * 0.10 * fall;

        float alpha = uAlpha * fall * (0.86 + 0.20 * beam)
            * (1.0 + 0.30 * leanSide)
            + bloomLight * fall + sheen;
        alpha *= neighbour * bounds;
        alpha = clamp(alpha, 0.0, 1.0);

        // Dither against banding in the soft falloff.
        float noise = fract(sin(dot(p, float2(12.9898, 78.233))) * 43758.5453);
        alpha += (noise - 0.5) / 255.0;
        alpha = clamp(alpha, 0.0, 1.0);
        return half4(color * alpha, alpha);
    }
""".trimIndent()

/** Cached fallback bitmaps, rebuilt only on size/spec change. */
private class AmbientFallbackCache {
    var key: String = ""
    var phaseA: ImageBitmap? = null
    var phaseB: ImageBitmap? = null
    var blob: ImageBitmap? = null
}

/**
 * Render the fallback light with the same maths as the
 * shader, blur it, then re-apply the edge mask AFTER blur so
 * every bitmap edge is exactly zero alpha.
 */
private fun ambientFallbackBitmap(
    spec: EffectSpec,
    cardWidthDp: Float,
    cardHeightDp: Float,
    phase: Float,
    rtl: Boolean,
    bitmapWidth: Int = 300,
): ImageBitmap {
    val pad = spec.layerPadDp
    val totalW = cardWidthDp + pad * 2f
    val totalH = cardHeightDp + pad * 2f
    val bw = bitmapWidth
    val bh = (bw * totalH / totalW).roundToInt().coerceIn(200, 460)
    val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(bw * bh)
    for (y in 0 until bh) {
        val cardY = (y.toFloat() / bh) * totalH - pad
        for (x in 0 until bw) {
            val cardX = (x.toFloat() / bw) * totalW - pad
            val dist = roundedRectSdf(
                cardX, cardY, cardWidthDp, cardHeightDp, spec.cornerRadiusDp,
            )
            // Direction from card edge for anisotropic reach.
            val cx = cardX.coerceIn(
                spec.cornerRadiusDp, cardWidthDp - spec.cornerRadiusDp,
            )
            val cy = cardY.coerceIn(
                spec.cornerRadiusDp, cardHeightDp - spec.cornerRadiusDp,
            )
            val vx = cardX - cx
            val vy = cardY - cy
            val vLen = sqrt(vx * vx + vy * vy)
            val dirX = if (vLen > 0.001f) vx / vLen else 0f
            val dirY = if (vLen > 0.001f) vy / vLen else -1f
            val angle = atan2(dirY, dirX)
            // Same preview-exact beam maths as the shader;
            // phase maps to beam time (period 2pi/0.55 s).
            val beam = effectBeam(angle, phase * 11.416f)
            val reach = effectReachDp(spec, 0f, dirX) *
                effectBeamReachFactor(beam)
            var alpha = effectCombinedFalloff(
                spec, maxOf(dist, 0f), reach,
            ) * effectBeamAlphaFactor(beam)
            // Neighbour + bounds masks: zero before any edge.
            if (cardY < -spec.neighbourFadeDp) {
                alpha *= ((cardY + spec.neighbourFadeDp * 1.6f) /
                    (spec.neighbourFadeDp * 0.6f)).coerceIn(0f, 1f)
            }
            if (cardY > cardHeightDp + spec.neighbourFadeDp) {
                alpha *= ((cardHeightDp + spec.neighbourFadeDp * 1.6f - cardY) /
                    (spec.neighbourFadeDp * 0.6f)).coerceIn(0f, 1f)
            }
            val edgeDist = minOf(
                cardX + pad, cardWidthDp + pad - cardX,
                cardY + pad, cardHeightDp + pad - cardY,
            )
            alpha *= (edgeDist / (pad * 0.6f)).coerceIn(0f, 1f)
            val travel = angle / (2f * PI.toFloat()) + phase
            val color = effectPaletteColor(spec.safeColors, travel, rtl)
            val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
            pixels[y * bw + x] = color.copy(alpha = a / 255f).toArgb()
        }
    }
    bitmap.setPixels(pixels, 0, bw, 0, 0, bw, bh)
    var blurred = bitmap
    repeat(2) {
        val small = Bitmap.createScaledBitmap(
            blurred, maxOf(8, bw / 4), maxOf(8, bh / 4), true,
        )
        blurred = Bitmap.createScaledBitmap(small, bw, bh, true)
    }
    // Re-apply edge mask after blur: edges exactly zero.
    val out = IntArray(bw * bh)
    blurred.getPixels(out, 0, bw, 0, 0, bw, bh)
    val fadePx = bw * (pad * 0.6f) / totalW
    for (y in 0 until bh) {
        for (x in 0 until bw) {
            val edge = minOf(x, bw - 1 - x, y, bh - 1 - y).toFloat()
            val mask = (edge / fadePx).coerceIn(0f, 1f)
            if (mask < 1f) {
                val px = out[y * bw + x]
                val a = ((px ushr 24) and 0xFF) * mask
                out[y * bw + x] = (a.roundToInt() shl 24) or (px and 0x00FFFFFF)
            }
        }
    }
    val result = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    result.setPixels(out, 0, bw, 0, 0, bw, bh)
    return result.asImageBitmap()
}

/** Masked radial blob for fallback touch bloom. */
private fun ambientBlobBitmap(color: Color): ImageBitmap {
    val size = 160
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        for (x in 0 until size) {
            val dx = (x - size / 2f) / (size / 2f)
            val dy = (y - size / 2f) / (size / 2f)
            val d2 = dx * dx + dy * dy
            val alpha = if (d2 >= 1f) 0f else exp(-d2 * 2.6f) * (1f - d2)
            pixels[y * size + x] =
                color.copy(alpha = alpha.coerceIn(0f, 1f)).toArgb()
        }
    }
    bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
    return bitmap.asImageBitmap()
}


/** One axis-aligned draw rect in element coordinates. */
internal data class AmbientRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val area: Float get() = (right - left) * (bottom - top)
}

/**
 * Home-perf batch 1: the visible glow lives only OUTSIDE the
 * opaque card (plus the rounded-corner cutouts inside its
 * bounding box). Shading the whole card+pad rect every frame
 * wasted ~60% of the shader's pixels under the card, times
 * every composed pager page. These rects cover exactly the
 * visible region -- top/bottom/left/right strips plus the
 * four corner squares -- in the same fragCoord space, so
 * every visible pixel is identical and Animation v2 / the
 * approved soft-beam look are untouched.
 */
internal fun ambientRingRects(
    width: Float,
    height: Float,
    pad: Float,
    radius: Float,
    reach: Float = pad,
): List<AmbientRect> {
    val r = radius.coerceIn(0f, minOf(width, height) / 2f)
    // 120Hz: shade only where falloff can be non-zero.
    // Reach already includes beam/lean headroom at call site;
    // beyond it alpha is zero, so pixels are identical while
    // shaded area drops ~half at idle (pad 52dp, reach ~28dp).
    val e = reach.coerceIn(0f, pad)
    return listOf(
        AmbientRect(-e, -e, width + e, 0f),
        AmbientRect(-e, height, width + e, height + e),
        AmbientRect(-e, 0f, 0f, height),
        AmbientRect(width, 0f, width + e, height),
        // Corner squares: glow showing through the rounded
        // corner cutouts; the card paints over the rest.
        AmbientRect(0f, 0f, r, r),
        AmbientRect(width - r, 0f, width, r),
        AmbientRect(0f, height - r, r, height),
        AmbientRect(width - r, height - r, width, height),
    ).filter { it.right > it.left && it.bottom > it.top }
}

/**
 * Per-page shader caches (v1.2.388): the exact approved
 * AGSL light, without per-draw allocation or redundant
 * uniform writes. Static uniforms (size, pad, radius,
 * colours, RTL, falloff) are set only when they change;
 * the ShaderBrush and ring rects are built once per
 * size/spec. Dynamic uniforms (time, alpha, reach, lean,
 * bloom, touch, sheen) still update every draw, so the
 * rendered light is pixel-identical to the uncached path.
 */
private class AmbientShaderCache {
    var spec: EffectSpec? = null
    var rtl: Boolean = false
    var density: Float = 0f
    var width: Float = 0f
    var height: Float = 0f
    var padPx: Float = 0f
    var rects: List<AmbientRect> = emptyList()
    var reachPx: Float = -1f
}

/**
 * Shader draw, API 33+ only. Extracted with @RequiresApi so
 * lint can prove the guard; callers check SDK_INT first and
 * fall back to the masked bitmap below API 33.
 */
/** Cached brush factory; API 33+ only (lint guard). */
@RequiresApi(33)
private fun ambientShaderBrush(shader: RuntimeShader): ShaderBrush =
    ShaderBrush(shader)

@RequiresApi(33)
private fun DrawScope.drawAmbientShader(
    shader: RuntimeShader,
    brush: ShaderBrush,
    cache: AmbientShaderCache,
    spec: EffectSpec,
    anim: EffectAnimationState,
    motion: Boolean,
    rtl: Boolean,
    density: Float,
    alpha: Float,
    bloom: Float,
    dim: Float,
    padPx: Float,
    lean: Float,
    pageDistance: Float,
) {
    val w = size.width
    val h = size.height
    val staticChanged = cache.spec != spec ||
        cache.rtl != rtl || cache.density != density ||
        cache.width != w || cache.height != h ||
        cache.padPx != padPx
    if (staticChanged) {
        val colors = spec.safeColors
        shader.setFloatUniform("uSize", w, h)
        shader.setFloatUniform("uPad", padPx)
        shader.setFloatUniform(
            "uRadius", spec.cornerRadiusDp * density,
        )
        shader.setFloatUniform(
            "uInnerFactor", spec.innerPassAlphaFactor,
        )
        shader.setFloatUniform("uSharpness", spec.falloffSharpness)
        shader.setFloatUniform("uRtl", if (rtl) 1f else 0f)
        // Explicit calls (not a lambda): lint's API-33
        // guard analysis loses the check inside lambdas.
        shader.setFloatUniform(
            "uColor0",
            colors[0].red, colors[0].green, colors[0].blue,
        )
        shader.setFloatUniform(
            "uColor1",
            colors[1].red, colors[1].green, colors[1].blue,
        )
        shader.setFloatUniform(
            "uColor2",
            colors[2].red, colors[2].green, colors[2].blue,
        )
        cache.spec = spec
        cache.rtl = rtl
        cache.density = density
        cache.width = w
        cache.height = h
        cache.padPx = padPx
    }
    shader.setFloatUniform(
        "uTime", if (motion) anim.timeSeconds else 1.7f,
    )
    shader.setFloatUniform("uAlpha", alpha)
    shader.setFloatUniform(
        "uReachX",
        effectSpreadDp(spec, bloom) *
            effectSwipeReachFactor(pageDistance) * density,
    )
    shader.setFloatUniform("uLean", lean)
    shader.setFloatUniform(
        "uReachY", effectVerticalReachDp(spec, bloom) * density,
    )
    shader.setFloatUniform("uBloom", bloom * dim)
    shader.setFloatUniform(
        "uTouch", anim.touchX.value * w, anim.touchY.value * h,
    )
    // Far ghost pages pass motion=false and must not read
    // the shared clock (that read is what redraws them on
    // every idle tick); sheen parks off-card for them.
    shader.setFloatUniform(
        "uSheen", if (motion) anim.sheenPhase else 2f,
    )
    // Reach-limited ring: max shader reach incl. beam
    // (x1.05) and lean (x1+0.45|lean|), +2px guard, capped
    // at pad. Quantized cache avoids per-draw list allocs.
    val reachPx = minOf(
        padPx,
        maxOf(
            effectSpreadDp(spec, bloom) *
                effectSwipeReachFactor(pageDistance),
            effectVerticalReachDp(spec, bloom),
        ) * density * 1.05f *
            (1f + 0.45f * kotlin.math.abs(lean)) + 2f,
    )
    val quantized = (reachPx / 8f).toInt() * 8f + 8f
    if (cache.reachPx != quantized || staticChanged) {
        cache.reachPx = quantized
        cache.rects = ambientRingRects(
            w, h, padPx, spec.cornerRadiusDp * density,
            reach = quantized,
        )
    }
    for (rect in cache.rects) {
        drawRect(
            brush = brush,
            topLeft = Offset(rect.left, rect.top),
            size = Size(
                rect.right - rect.left,
                rect.bottom - rect.top,
            ),
        )
    }
}

/**
 * Swipe-lean tracker: plain fields mutated in the draw
 * phase only (never snapshot state), so tracking pager
 * velocity invalidates nothing and recomposes nothing.
 */
private class AmbientLeanTracker {
    var lastOffset: Float = Float.NaN
    var lastTimeSeconds: Float = -1f
    var lean: Float = 0f

    fun update(offset: Float, timeSeconds: Float, rtl: Boolean): Float {
        if (lastOffset.isNaN() || lastTimeSeconds < 0f) {
            lastOffset = offset
            lastTimeSeconds = timeSeconds
            return lean
        }
        val dt = timeSeconds - lastTimeSeconds
        val delta = offset - lastOffset
        lastOffset = offset
        lastTimeSeconds = timeSeconds
        // A jump over half a page in one frame is a wrap /
        // page-set teleport, not a swipe: never lean on it.
        if (dt <= 0f || dt > 0.1f || kotlin.math.abs(delta) > 0.5f) {
            lean = effectLeanStep(lean, 0f, maxOf(dt, 0.016f))
            return lean
        }
        val target = effectLeanTarget(delta / dt, rtl)
        lean = effectLeanStep(lean, target, dt)
        return lean
    }
}

/**
 * Apply an ambient-light [spec] behind this element.
 *
 * [pageOffset] is signed carousel offset (0 centred):
 * off-centre pages glow softer, scrolling never dims, and
 * the offset velocity drives the swipe-direction lean.
 * [motion] false = static balanced light (animations /
 * data-saver off), lean stays even.
 */
@Composable
fun Modifier.ambientEffect(
    spec: EffectSpec,
    motion: Boolean,
    pageOffset: () -> Float = { 0f },
): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val anim = rememberEffectAnimation(spec, motion)
    val cache = remember { AmbientFallbackCache() }
    val leanTracker = remember { AmbientLeanTracker() }
    val shader = remember {
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { RuntimeShader(AMBIENT_AGSL) }.getOrNull()
        } else {
            null
        }
    }
    // Cached brush + static-uniform/ring cache: built once
    // per page, never per draw (v1.2.388).
    val shaderBrush = remember(shader) {
        if (Build.VERSION.SDK_INT >= 33) {
            shader?.let { ambientShaderBrush(it) }
        } else {
            null
        }
    }
    val shaderCache = remember { AmbientShaderCache() }
    // Performance Engine kill switch (v1.2.381): flag off
    // removes the ambient layer entirely. Default on =
    // exact current design; scrolling never dims either
    // way. Checked after every remember above so the
    // composition slot layout can never change.
    if (!com.neo.novastream.data.PerformanceEngine
            .Flags.effectsAmbient
    ) {
        return this
    }
    return this
        .pointerInput(Unit) {
            awaitPointerEventScope {
                var wasPressed = false
                // Home-perf batch 1: a swipe fires a move event
                // per frame; launching two Animatable coroutines
                // per event was churn during the Featured swipe.
                // Only retarget when the finger actually moved
                // (~1% of the card); the 90ms tween still smooths.
                var lastFx = -1f
                var lastFy = -1f
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue
                    if (change.pressed) {
                        val fx = effectTouchFraction(
                            change.position.x, size.width.toFloat(),
                        )
                        val fy = effectTouchFraction(
                            change.position.y, size.height.toFloat(),
                        )
                        if (!wasPressed) {
                            scope.launch {
                                anim.bloom.animateTo(1f, EffectSprings.touch())
                            }
                            lastFx = -1f
                            lastFy = -1f
                        }
                        if (kotlin.math.abs(fx - lastFx) > 0.01f) {
                            lastFx = fx
                            scope.launch {
                                anim.touchX.animateTo(fx, tween(90))
                            }
                        }
                        if (kotlin.math.abs(fy - lastFy) > 0.01f) {
                            lastFy = fy
                            scope.launch {
                                anim.touchY.animateTo(fy, tween(90))
                            }
                        }
                        wasPressed = true
                    } else if (wasPressed) {
                        wasPressed = false
                        scope.launch {
                            anim.bloom.animateTo(0f, EffectSprings.settle())
                        }
                    }
                }
            }
        }
        .drawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawBehind
            // Draw-phase reads only. No scroll input exists:
            // the light cannot fade while scrolling.
            val bloom = anim.bloom.value
            val offset = pageOffset()
            val pageDistance = kotlin.math.abs(offset)
            val dim = effectDimFactor(pageDistance)
            // Swipe lean from real pager velocity (manual
            // swipe and auto-advance alike); settles even
            // when the page lands. Static when motion off.
            // Far ghost pages (distance ~1, dimmed peek only)
            // freeze their light: they do not read the shared
            // clock, so idle ticks redraw only the centred
            // page instead of all three composed pages. The
            // exact shader resumes the moment a swipe brings
            // the page near centre; settled look unchanged.
            val animateGlow = motion && pageDistance < 0.85f
            val lean = if (motion && pageDistance < 0.98f) {
                // Lean uses its own monotonic clock: glow
                // time writes are quantized to ~60Hz, which
                // halved lean velocity + pulsed decay at
                // 120Hz (v1.2.278 regression).
                leanTracker.update(
                    offset,
                    System.nanoTime() / 1_000_000_000f,
                    rtl,
                )
            } else {
                0f
            }
            val breath = if (animateGlow) anim.breath else 0.5f
            val alpha = (effectIdleAlpha(spec, breath) +
                0.14f * bloom) * dim * anim.entrance.value
            val padPx = spec.layerPadDp * density
            // Exact approved AGSL shader glow (restored
            // v1.2.388: the v1.2.387 baked 224px bitmap did
            // not look as good as the shader on Mohammed's
            // GT 6, so it is gone; frame cost is cut by
            // ring-only draw, cached brush/uniforms/rects,
            // a ~20Hz idle clock, and far ghost pages not
            // redrawing on clock ticks -- never by changing
            // the light itself).
            if (shader != null && shaderBrush != null &&
                Build.VERSION.SDK_INT >= 33
            ) {
                drawAmbientShader(
                    shader, shaderBrush, shaderCache, spec, anim,
                    animateGlow, rtl, density,
                    alpha, bloom, dim, padPx, lean, pageDistance,
                )
            } else {
                val cardWDp = w / density
                val cardHDp = h / density
                val key = "${cardWDp.roundToInt()}x${cardHDp.roundToInt()}" +
                    "-$rtl-${spec.safeColors.map { it.toArgb() }}"
                if (cache.key != key) {
                    // Effects lane lease (v1.2.381, engine
                    // routing batch): the expensive fallback
                    // bitmap generation is the only gated
                    // part, bounded by an EFFECTS lease; the
                    // shader path (GT 6) and the painted
                    // design never change, and the lease
                    // ignores scroll so the glow can never
                    // dim mid-fling. A refused generation
                    // retries next draw (key stays unset)
                    // once the breaker closes.
                    val engine =
                        com.neo.novastream.data.PerformanceEngine
                    val lease = engine.tryAcquireLease(
                        com.neo.novastream.data.PerformanceEngine.Lane.EFFECTS,
                        ignoreScroll = true,
                        label = "ambient-fallback",
                    )
                    if (lease != null) {
                        val generated = runCatching {
                            cache.phaseA = ambientFallbackBitmap(
                                spec, cardWDp, cardHDp, 0f, rtl,
                            )
                            cache.phaseB = ambientFallbackBitmap(
                                spec, cardWDp, cardHDp, 0.22f, rtl,
                            )
                            cache.blob =
                                ambientBlobBitmap(spec.safeColors[1])
                        }
                        lease.close(
                            success = generated.isSuccess,
                        )
                        if (generated.isSuccess) cache.key = key
                    }
                }
                val dstOffset = IntOffset(-padPx.roundToInt(), -padPx.roundToInt())
                val dstSize = IntSize(
                    (w + padPx * 2f).roundToInt(),
                    (h + padPx * 2f).roundToInt(),
                )
                val drift = if (animateGlow) anim.driftPhase else 0f
                cache.phaseA?.let {
                    drawImage(
                        image = it,
                        dstOffset = dstOffset,
                        dstSize = dstSize,
                        alpha = (alpha * (1f - drift * 0.55f)).coerceIn(0f, 1f),
                        filterQuality = FilterQuality.High,
                    )
                }
                cache.phaseB?.let {
                    drawImage(
                        image = it,
                        dstOffset = dstOffset,
                        dstSize = dstSize,
                        alpha = (alpha * drift * 0.85f).coerceIn(0f, 1f),
                        filterQuality = FilterQuality.High,
                    )
                }
                if (bloom > 0.01f) {
                    val shift = effectTouchShift(anim.touchX.value, rtl)
                    val touchColor = if (shift < 0.5f) {
                        lerp(spec.safeColors[0], spec.safeColors[1], shift * 2f)
                    } else {
                        lerp(spec.safeColors[1], spec.safeColors[2], (shift - 0.5f) * 2f)
                    }
                    val blobSize = (w * (0.85f + 0.45f * bloom)).roundToInt()
                    cache.blob?.let {
                        drawImage(
                            image = it,
                            dstOffset = IntOffset(
                                (anim.touchX.value * w - blobSize / 2f).roundToInt(),
                                (anim.touchY.value * h - blobSize / 2f).roundToInt(),
                            ),
                            dstSize = IntSize(blobSize, blobSize),
                            alpha = (spec.bloomAlpha * bloom * dim *
                                anim.entrance.value).coerceIn(0f, 1f),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter
                                .tint(touchColor),
                            filterQuality = FilterQuality.High,
                        )
                    }
                }
            }
        }
}

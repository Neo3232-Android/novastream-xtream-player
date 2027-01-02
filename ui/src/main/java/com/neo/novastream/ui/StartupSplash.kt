package com.neo.novastream.ui

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * M "Liquid Silk Current" splash (Mohammed 2027-01-02,
 * preview option-m-liquid-silk-current.mp4 / render_river.py):
 * a volumetric current of flowing light — domain-warped fBm
 * field advected downstream, irregular breathing width,
 * brightness pools/gaps, depth motes — over dimmed exact
 * Nebula Silk graded Deep Ocean. NO drawn lines / core stroke /
 * uniform tube (that was why the L river looked fake).
 *
 * Mohammed's logic exact: if Home is ready, NO splash at all.
 * The splash shows only when Home is not ready, and then the
 * FULL sting completes (wordmark lands ~1.45s, brief hold)
 * before a gentle dissolve to Home — never cut mid-sting,
 * never a mini-second flash. [SplashGate] is that logic;
 * Screens.kt drives it, this file only renders.
 */
object StreamRiverSplash {
    /** Wordmark fully landed. */
    const val STING_MS = 1_450L

    /** Sting + brief hold; dissolve may start here. */
    const val HOLD_END_MS = 1_700L

    /** Gentle reveal dissolve to Home. */
    const val DISSOLVE_MS = 500L

    private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
    private fun seg(t: Float, a: Float, b: Float) =
        clamp01((t - a) / (b - a))
    private fun smooth(x: Float): Float {
        val c = clamp01(x); return c * c * (3f - 2f * c)
    }
    private fun easeInOut(x: Float): Float {
        val c = clamp01(x)
        return if (c < 0.5f) 2f * c * c
        else 1f - ((-2f * c + 2f) * (-2f * c + 2f)) / 2f
    }
    fun easeOut(x: Float): Float {
        val c = clamp01(x); val inv = 1f - c
        return 1f - inv * inv * inv
    }
    fun easeBack(x: Float): Float {
        val c = clamp01(x); val s = 1.15f; val m = c - 1f
        return 1f + (s + 1f) * m * m * m + s * m * m
    }

    /** Light front pouring down, u 0..1 (preview: complete
     *  ~1.08s, soft head). Seconds in, front position out. */
    fun flowAt(tSec: Float): Float =
        -0.12f + 1.30f * easeInOut(seg(tSec, 0.02f, 1.08f))

    /** Logo ignite 0..1 (preview 0.42s..1.12s); alpha uses
     *  the earlier smooth ramp, scale the full ignite. */
    fun igniteAt(tSec: Float): Float = seg(tSec, 0.42f, 1.12f)
    fun logoAlphaAt(tSec: Float): Float =
        smooth(seg(tSec, 0.42f, 0.95f))

    /** Wordmark rise 0..1 (preview 1.02s..1.45s). */
    fun textAt(tSec: Float): Float =
        easeOut(seg(tSec, 1.02f, 1.45f))

    /** S-curve centre x at depth u: crosses screen centre
     *  exactly at the logo (u=0.40), preview amplitude
     *  118/466 of width, slow sway. */
    fun centreXAt(u: Float, tSec: Float, width: Float): Float =
        width / 2f + (118f / 466f) * width *
            sin(
                2f * PI.toFloat() * 0.75f * (u - 0.40f) +
                    0.10f * sin(tSec * 0.7f),
            )

    /** Logo centre/size as fractions of the screen (preview:
     *  centre 233,410 size 272 on 466x1024). */
    const val LOGO_CY = 410f / 1024f
    const val LOGO_SIZE_W = 272f / 466f

    /** Wordmark centre as a fraction of height (812/1024). */
    const val WORDMARK_CY = 812f / 1024f
}

/**
 * Startup splash decision (Mohammed exact): Home ready
 * inside the decide grace -> no splash ever. Not ready ->
 * splash, and once shown the full sting + hold completes
 * before the dissolve, even if Home becomes ready mid-sting.
 * The Featured gate timeout is gate-aware: it starts only
 * when Home has actually composed and runs past the 2.5s
 * proper-art wait, so proper Featured is never revealed
 * early by a blind startup timer; it also never cuts the
 * sting (both conditions must hold).
 */
object SplashGate {
    enum class Phase { DECIDING, NO_SPLASH, SPLASH, DISSOLVING, DONE }

    /** Plain Deep Ocean cover while Home proves ready. */
    const val DECIDE_GRACE_MS = 300L

    /** After Home composes: proper-art wait is 2.5s, plus
     *  decode/palette margin. Reveal by timeout only here. */
    const val FEATURED_GATE_TIMEOUT_MS = 2_800L

    fun nextPhase(
        phase: Phase,
        sinceStartMs: Long,
        splashElapsedMs: Long?,
        dissolveElapsedMs: Long?,
        destinationReady: Boolean,
        gateDeadlineMs: Long?,
        superseded: Boolean,
        reduceMotion: Boolean,
    ): Phase {
        if (superseded) return Phase.DONE
        return when (phase) {
            Phase.DECIDING -> when {
                destinationReady -> Phase.NO_SPLASH
                sinceStartMs >= DECIDE_GRACE_MS -> Phase.SPLASH
                else -> Phase.DECIDING
            }
            Phase.SPLASH -> {
                val holdEnd = if (reduceMotion) {
                    0L
                } else {
                    StreamRiverSplash.HOLD_END_MS
                }
                val readyOrGateTimeout = destinationReady ||
                    (gateDeadlineMs != null &&
                        sinceStartMs >= gateDeadlineMs)
                if ((splashElapsedMs ?: 0L) >= holdEnd &&
                    readyOrGateTimeout
                ) {
                    Phase.DISSOLVING
                } else {
                    Phase.SPLASH
                }
            }
            Phase.DISSOLVING ->
                if ((dissolveElapsedMs ?: 0L) >=
                    StreamRiverSplash.DISSOLVE_MS
                ) {
                    Phase.DONE
                } else {
                    Phase.DISSOLVING
                }
            Phase.NO_SPLASH, Phase.DONE -> phase
        }
    }
}

/**
 * AGSL port of render_river.py light_field(), silk config:
 * width 86, amp 118, falloff 1.55, halo .30, speed .62,
 * stretch 2.3, across .62, warp .30, gain .92, Deep Ocean
 * ramp. Cheap at 120Hz: pixels far from the current return
 * before any noise; near pixels run 3 small fBm fields with
 * a sin-free hash. One full-screen rect, additive (Plus),
 * no strokes anywhere.
 */
private val LIQUID_SILK_AGSL = """
    uniform float2 uSize;
    uniform float uTime;

    float hash(float2 p) {
        float3 p3 = fract(float3(p.xyx) * 0.1031);
        p3 += dot(p3, p3.yzx + 33.33);
        return fract((p3.x + p3.y) * p3.z);
    }
    float noise(float2 p) {
        float2 i = floor(p);
        float2 f = fract(p);
        float2 u = f * f * (3.0 - 2.0 * f);
        return mix(
            mix(hash(i), hash(i + float2(1.0, 0.0)), u.x),
            mix(hash(i + float2(0.0, 1.0)),
                hash(i + float2(1.0, 1.0)), u.x),
            u.y);
    }
    float fbm(float2 p) {
        float v = 0.34 * noise(p);
        v += 0.26 * noise(p * 2.0);
        v += 0.19 * noise(p * 4.0);
        v += 0.13 * noise(p * 8.0);
        return v / 0.92;
    }
    float fbm2(float2 p) {
        return (0.55 * noise(p) + 0.45 * noise(p * 2.0));
    }
    float seg(float t, float a, float b) {
        return clamp((t - a) / (b - a), 0.0, 1.0);
    }
    float smooth1(float x) {
        float c = clamp(x, 0.0, 1.0);
        return c * c * (3.0 - 2.0 * c);
    }
    float easeInOut(float x) {
        float c = clamp(x, 0.0, 1.0);
        float m = -2.0 * c + 2.0;
        return c < 0.5 ? 2.0 * c * c : 1.0 - m * m / 2.0;
    }
    float3 ramp(float v) {
        float3 c0 = float3(3.0, 26.0, 52.0) / 255.0;
        float3 c1 = float3(7.0, 89.0, 133.0) / 255.0;
        float3 c2 = float3(3.0, 105.0, 161.0) / 255.0;
        float3 c3 = float3(14.0, 116.0, 144.0) / 255.0;
        float3 c4 = float3(14.0, 165.0, 233.0) / 255.0;
        float3 c5 = float3(56.0, 189.0, 248.0) / 255.0;
        float3 c6 = float3(186.0, 238.0, 255.0) / 255.0;
        float3 col = mix(c0, c1, smoothstep(0.0, 0.18, v));
        col = mix(col, c2, smoothstep(0.18, 0.36, v));
        col = mix(col, c3, smoothstep(0.36, 0.5, v));
        col = mix(col, c4, smoothstep(0.5, 0.68, v));
        col = mix(col, c5, smoothstep(0.68, 0.85, v));
        col = mix(col, c6, smoothstep(0.85, 1.0, v));
        return col;
    }

    half4 main(float2 fragCoord) {
        float t = uTime;
        float u = fragCoord.y / uSize.y;
        float x = fragCoord.x / uSize.x;
        // S-curve centre, crossing centre at the logo.
        float cx = 0.5 + (118.0 / 466.0) * sin(
            6.28318 * 0.75 * (u - 0.40) + 0.10 * sin(t * 0.7));
        // Irregular breathing width (never a tube).
        float wob = fbm2(float2(1.11, (u * 2.6 - t * 0.10) * 3.0));
        float width = (86.0 / 466.0) * (0.74 + 0.62 * wob);
        float d = (x - cx) / width;
        float mask = exp(-d * d * 1.55)
            + 0.30 * exp(-d * d * 0.32);
        // Far from the current: no noise work at all.
        if (mask < 0.004) { return half4(0.0); }

        // Domain-warped advected turbulence: filaments bend,
        // merge and dissolve like real current.
        float warp = fbm(float2(
            (d * 0.34 + 0.5) * 4.0,
            (u * 1.7 - t * 0.62 * 0.55) * 4.0)) - 0.5;
        float s = u * 2.3 - t * 0.62 + warp * 0.30;
        float a = d * 0.62 + 0.5 + warp * 0.22;
        float streak = fbm(float2(a * 4.0, s * 4.0));
        float pool = fbm2(float2(
            (d * 0.22 + 0.5) * 3.0,
            (u * 1.35 - t * 0.62 * 0.8) * 3.0));
        float body = (0.16 + 1.05 * pow(streak, 1.9))
            * (0.38 + 1.05 * pow(pool, 1.6));

        // Light front pours down, soft head, done ~1.08s.
        float front = -0.12 + 1.30 * easeInOut(seg(t, 0.02, 1.08));
        float reveal = smooth1((front - u) / 0.30);
        float hd = (u - front) / 0.075;
        float head = exp(-hd * hd)
            * 0.85 * (1.0 - seg(t, 1.0, 1.35));
        float settle = 1.0 - 0.20 * smooth1(seg(t, 1.25, 1.7));
        // Calm the current behind logo + wordmark.
        float cd1 = (u - 0.40) / 0.16;
        float cd2 = (u - 0.79) / 0.11;
        float calm = 1.0 - smooth1(seg(t, 0.9, 1.45)) * (
            0.34 * exp(-cd1 * cd1)
            + 0.52 * exp(-cd2 * cd2));
        float inten = (mask * body * reveal * settle
            + mask * head * body) * calm;
        float g = inten * 0.92;
        float3 col = ramp(clamp(g, 0.0, 1.0))
            * clamp(g, 0.0, 1.35);
        return half4(col, 1.0);
    }
""".trimIndent()

private data class SplashMote(
    val u0: Float, val off: Float, val depth: Float,
    val sizeRef: Float, val alpha: Float, val phase: Float,
)
private data class SplashStar(
    val x: Float, val y: Float, val r: Float, val a: Float,
    val phase: Float,
)

/** Soft round sprite for motes / fallback puffs, built once. */
private fun softSprite(): ImageBitmap {
    val s = 64
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint(
        android.graphics.Paint.ANTI_ALIAS_FLAG,
    )
    paint.shader = android.graphics.RadialGradient(
        s / 2f, s / 2f, s / 2f,
        intArrayOf(0xFFBEEAFF.toInt(), 0x00BEEAFF),
        floatArrayOf(0f, 1f),
        android.graphics.Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(s / 2f, s / 2f, s / 2f, paint)
    return bmp.asImageBitmap()
}

/**
 * The splash itself. [dissolving] starts the gentle reveal
 * fade (caller removes it after DISSOLVE_MS). Clock reads
 * happen only in draw / graphicsLayer, so 120Hz frames
 * never recompose this tree.
 */
@Composable
fun StartupSplash(dissolving: Boolean = false) {
    val reduceMotion = AnimationPrefs.reduceMotion
    // Seconds since the splash first showed; runs past the
    // sting so the current keeps flowing during the hold.
    val clock = remember { Animatable(0f) }
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) {
            clock.snapTo(StreamRiverSplash.STING_MS / 1000f)
        } else {
            clock.animateTo(
                120f,
                tween(120_000, easing = LinearEasing),
            )
        }
    }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(dissolving) {
        if (dissolving) {
            fade.animateTo(
                1f,
                tween(
                    StreamRiverSplash.DISSOLVE_MS.toInt(),
                    easing = FastOutSlowInEasing,
                ),
            )
        }
    }
    val shader = remember {
        if (Build.VERSION.SDK_INT >= 33) {
            runCatching { RuntimeShader(LIQUID_SILK_AGSL) }
                .getOrNull()
        } else {
            null
        }
    }
    val shaderBrush = remember(shader) {
        if (Build.VERSION.SDK_INT >= 33) {
            shader?.let { ShaderBrush(it) }
        } else {
            null
        }
    }
    val sprite = remember { softSprite() }
    val motes = remember {
        val rnd = kotlin.random.Random(50)
        List(110) {
            val depth = rnd.nextFloat()
            SplashMote(
                u0 = rnd.nextFloat(),
                off = (rnd.nextFloat() * 2f - 1f) * 0.9f,
                depth = depth,
                sizeRef = 3f + depth * 10f,
                alpha = 0.85f * (0.35f + 0.65f * depth),
                phase = rnd.nextFloat() * (2f * PI).toFloat(),
            )
        }
    }
    val stars = remember {
        val rnd = kotlin.random.Random(23)
        List(90) {
            SplashStar(
                x = rnd.nextFloat(),
                y = rnd.nextFloat() * 0.9f,
                r = 0.5f + rnd.nextFloat() * 0.9f,
                a = 0.10f + rnd.nextFloat() * 0.32f,
                phase = rnd.nextFloat() * (2f * PI).toFloat(),
            )
        }
    }
    // Fallback puffs (API < 33 / shader failure): soft
    // volumetric blobs along the current, still no lines.
    val puffs = remember {
        val rnd = kotlin.random.Random(7)
        List(80) {
            SplashMote(
                u0 = rnd.nextFloat(),
                off = (rnd.nextFloat() * 2f - 1f) * 0.8f,
                depth = rnd.nextFloat(),
                sizeRef = 90f + rnd.nextFloat() * 150f,
                alpha = 0.05f + rnd.nextFloat() * 0.10f,
                phase = rnd.nextFloat() * (2f * PI).toFloat(),
            )
        }
    }

    Box(
        Modifier.fillMaxSize()
            .preferredFrameRate(FrameRateCategory.High)
            .graphicsLayer {
                alpha = 1f - fade.value
                val s = 1f + 0.03f * fade.value
                scaleX = s; scaleY = s
            }
            // Deep Ocean abyss floor (#061E3A family).
            .background(Color(0xFF04182E)),
    ) {
        // Exact Nebula Silk artwork, dimmed + ocean-graded
        // like the preview (brightness ~0.30).
        Image(
            painter = painterResource(R.drawable.nebula_silk),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.34f,
            colorFilter = ColorFilter.tint(
                Color(0xFF8FCBEE),
                BlendMode.Multiply,
            ),
            modifier = Modifier.fillMaxSize(),
        )
        // Vignette into the abyss.
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    listOf(
                        Color.Transparent,
                        Color(0x8C020A18),
                    ),
                ),
            ),
        )
        Canvas(Modifier.fillMaxSize()) {
            val t = clock.value
            val w = size.width; val h = size.height
            val scale = w / 466f
            val front = StreamRiverSplash.flowAt(t)

            // Stars fade in first, gentle twinkle.
            val starIn = (t / 0.4f).coerceIn(0f, 1f)
            if (starIn > 0f) {
                for (s in stars) {
                    val tw = if (reduceMotion) {
                        0.8f
                    } else {
                        0.6f + 0.4f * sin(t * 1.7f + s.phase)
                    }
                    drawCircle(
                        Color(0xFFB9E4FF)
                            .copy(alpha = s.a * starIn * tw),
                        radius = s.r * scale,
                        center = Offset(s.x * w, s.y * h),
                    )
                }
            }

            // The volumetric current itself.
            if (shader != null && shaderBrush != null &&
                Build.VERSION.SDK_INT >= 33
            ) {
                shader.setFloatUniform("uSize", w, h)
                shader.setFloatUniform("uTime", t)
                drawRect(
                    brush = shaderBrush,
                    size = Size(w, h),
                    blendMode = BlendMode.Plus,
                )
            } else {
                // Soft puffs advected downstream, revealed
                // by the same front; tinted Deep Ocean cyan.
                for (p in puffs) {
                    val u = ((p.u0 +
                        t * (0.03f + 0.05f * p.depth)) % 1.08f) -
                        0.04f
                    if (u > front || u < -0.02f) continue
                    val widthRef = 86f *
                        (0.85f + 0.3f * sin(u * 9f - t * 0.8f))
                    val cx = StreamRiverSplash
                        .centreXAt(u, t, w) +
                        p.off * widthRef * scale
                    val d = p.sizeRef * scale
                    drawImage(
                        image = sprite,
                        dstOffset = IntOffset(
                            (cx - d / 2f).roundToInt(),
                            (u * h - d / 2f).roundToInt(),
                        ),
                        dstSize = IntSize(
                            d.roundToInt(), d.roundToInt(),
                        ),
                        alpha = p.alpha,
                        colorFilter = ColorFilter.tint(
                            Color(0xFF0E7FB8),
                        ),
                        blendMode = BlendMode.Plus,
                    )
                }
            }

            // Motes carried in the current, depth-sized.
            for (m in motes) {
                val speed = 0.055f + 0.11f * m.depth
                val u = ((m.u0 + t * speed) % 1.08f) - 0.04f
                if (u > front || u < -0.02f) continue
                val widthRef = 86f *
                    (0.85f + 0.3f * sin(u * 9f - t * 0.8f))
                val cx = StreamRiverSplash.centreXAt(u, t, w) +
                    m.off * widthRef * scale +
                    7f * scale * sin(t * 1.1f + m.phase)
                val edge = ((u + 0.02f) / 0.12f).coerceIn(0f, 1f) *
                    (1f - ((u - 0.94f) / 0.09f).coerceIn(0f, 1f))
                val tw = if (reduceMotion) {
                    0.8f
                } else {
                    0.55f + 0.45f * sin(t * 2.1f + m.phase)
                }
                val a = m.alpha * tw * edge
                if (a <= 0.02f) continue
                val d = m.sizeRef * scale
                drawImage(
                    image = sprite,
                    dstOffset = IntOffset(
                        (cx - d / 2f).roundToInt(),
                        (u * h - d / 2f).roundToInt(),
                    ),
                    dstSize = IntSize(
                        d.roundToInt(), d.roundToInt(),
                    ),
                    alpha = a.coerceIn(0f, 1f),
                    blendMode = BlendMode.Plus,
                )
            }

            // Logo halo as the current ignites it.
            val ignite = StreamRiverSplash.igniteAt(t)
            if (ignite > 0f) {
                val centre = Offset(
                    w / 2f, h * StreamRiverSplash.LOGO_CY,
                )
                val r = 310f * scale
                drawCircle(
                    Brush.radialGradient(
                        listOf(
                            Color(0xFF188CD7).copy(
                                alpha = 0.42f *
                                    StreamRiverSplash
                                        .easeOut(ignite),
                            ),
                            Color.Transparent,
                        ),
                        center = centre, radius = r,
                    ),
                    radius = r, center = centre,
                    blendMode = BlendMode.Plus,
                )
            }
        }

        // Exact logo, transparent — no black box, no panel.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val logoSize = maxWidth * StreamRiverSplash.LOGO_SIZE_W
            val top = maxHeight * StreamRiverSplash.LOGO_CY -
                logoSize / 2
            Image(
                painter = painterResource(
                    R.drawable.splash_logo_transparent,
                ),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .offset(y = top)
                    .align(Alignment.TopCenter)
                    .size(logoSize)
                    .graphicsLayer {
                        val t = clock.value
                        alpha = StreamRiverSplash.logoAlphaAt(t)
                        val s = 0.86f + 0.14f *
                            StreamRiverSplash.easeBack(
                                StreamRiverSplash.igniteAt(t),
                            )
                        scaleX = s; scaleY = s
                    },
            )
            // Wordmark lands ~1.45s at preview height.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .offset(
                        y = maxHeight *
                            StreamRiverSplash.WORDMARK_CY - 34.dp,
                    )
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        val ta = StreamRiverSplash
                            .textAt(clock.value)
                        alpha = ta
                        translationY = (1f - ta) * 15f *
                            (size.width / 466f).coerceAtLeast(1f)
                    },
            ) {
                Text(
                    L10n.t("Streamora"),
                    style = TextStyle(
                        fontSize = 36.sp,
                        fontWeight = FontWeight.ExtraBold,
                    ),
                    color = Color(0xFFF2F9FF),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "FLOW INTO THE STORY",
                    style = TextStyle(
                        fontSize = 11.sp,
                        letterSpacing = 4.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = Color(0xFFA5DCF8),
                )
            }
        }
    }
}

/** Plain Deep Ocean cover for the decide grace: Home is
 *  composing underneath; if it proves ready in time this is
 *  all that ever showed — no splash at all. */
@Composable
fun StartupDecideCover() {
    Box(
        Modifier.fillMaxSize()
            .background(Color(0xFF05050A)),
    )
}

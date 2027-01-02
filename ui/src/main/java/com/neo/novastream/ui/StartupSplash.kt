package com.neo.novastream.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.preferredFrameRate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

/**
 * L "Stream River" splash (Mohammed chose 2027-01-02, premium
 * pass): a river of light flows down an S-curve through the
 * Nebula Silk night, sparkles wake as it passes, the exact
 * transparent logo ignites at the bend, then the wordmark
 * rises. Geometry/timing mirror the approved motion preview
 * (466x1024 reference), compressed so the sting lands in
 * ~1.25s. Reveal is NEVER gated on this animation: Home
 * shows the moment it is ready (startup gate in Screens.kt),
 * even mid-flow. If loading runs longer, the finished frame
 * holds with a gentle sparkle twinkle only.
 */
object StreamRiverSplash {
    const val DURATION_MS = 1_250

    private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
    private fun seg(t: Float, a: Float, b: Float) =
        clamp01((t - a) / (b - a))
    private fun easeInOut(x: Float): Float {
        val c = clamp01(x)
        return if (c < 0.5f) 2f * c * c
        else 1f - ((-2f * c + 2f) * (-2f * c + 2f)) / 2f
    }
    private fun easeOut(x: Float): Float {
        val c = clamp01(x); val inv = 1f - c
        return 1f - inv * inv * inv
    }
    fun easeBack(x: Float): Float {
        val c = clamp01(x); val s = 1.4f; val m = c - 1f
        return 1f + (s + 1f) * m * m * m + s * m * m
    }

    /** River head position 0..1 along the S-curve. */
    fun flowAt(t: Float): Float = easeInOut(seg(t, 0.04f, 0.92f))

    /** Logo ignite 0..1; starts only once the light head has
     *  reached the bend beside the logo (flow >= ~0.4). */
    fun igniteAt(t: Float): Float = seg(t, 0.42f, 0.78f)

    /** Wordmark rise 0..1, after the logo has ignited. */
    fun textAt(t: Float): Float = easeOut(seg(t, 0.70f, 1f))

    /** S-curve point for u in 0..1, preview-exact proportions:
     *  x = W/2 + 168/466*W*sin(u*pi*1.7 - 0.6),
     *  y = -40/1024*H + u*1120/1024*H. */
    fun riverPoint(u: Float, width: Float, height: Float): Offset {
        val x = width / 2f +
            (168f / 466f) * width *
            sin(u * PI.toFloat() * 1.7f - 0.6f)
        val y = (-40f / 1024f) * height +
            u * (1120f / 1024f) * height
        return Offset(x, y)
    }

    /** Logo centre/size as fractions of the screen (preview:
     *  centre 233,410 size 270 on 466x1024). */
    const val LOGO_CY = 410f / 1024f
    const val LOGO_SIZE_W = 270f / 466f
}

private data class SplashSparkle(
    val u: Float, val off: Float, val r: Float, val phase: Float,
)
private data class SplashStar(
    val x: Float, val y: Float, val r: Float, val a: Float,
)

@Composable
fun StartupSplash() {
    val reduceMotion = AnimationPrefs.reduceMotion
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (reduceMotion) {
            progress.snapTo(1f)
        } else {
            progress.animateTo(
                1f,
                tween(
                    StreamRiverSplash.DURATION_MS,
                    easing = LinearEasing,
                ),
            )
        }
    }
    // Gentle twinkle clock for the hold frame while Home
    // finishes loading; read only in draw phase.
    val transition = rememberInfiniteTransition(label = "river")
    val twinkleAnim by transition.animateFloat(
        0f, (2f * PI).toFloat(),
        infiniteRepeatable(tween(2_600, easing = LinearEasing)),
        label = "twinkle",
    )
    val sparkles = remember {
        val rnd = kotlin.random.Random(11)
        List(70) {
            SplashSparkle(
                u = 0.03f + rnd.nextFloat() * 0.94f,
                off = (rnd.nextFloat() * 2f - 1f) * 38f / 466f,
                r = 1f + rnd.nextFloat() * 2f,
                phase = rnd.nextFloat() * (2f * PI).toFloat(),
            )
        }
    }
    val stars = remember {
        val rnd = kotlin.random.Random(23)
        List(90) {
            SplashStar(
                x = rnd.nextFloat(),
                y = rnd.nextFloat() * 0.85f,
                r = 0.5f + rnd.nextFloat() * 0.9f,
                a = 0.12f + rnd.nextFloat() * 0.4f,
            )
        }
    }

    Box(
        Modifier.fillMaxSize()
            .preferredFrameRate(FrameRateCategory.High)
            .background(Color(0xFF04060D)),
    ) {
        // Exact Nebula Silk artwork, dimmed like the preview.
        Image(
            painter = painterResource(R.drawable.nebula_silk),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.5f,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        Color(0x6604060D),
                        Color(0x3304060D),
                        Color(0xB304060D),
                    ),
                ),
            ),
        )
        Canvas(Modifier.fillMaxSize()) {
            val t = progress.value
            val flow = StreamRiverSplash.flowAt(t)
            val ignite = StreamRiverSplash.igniteAt(t)
            val w = size.width; val h = size.height
            val scale = w / 466f

            // Stars fade in first.
            val starA = (t / 0.18f).coerceIn(0f, 1f)
            if (starA > 0f) {
                for (s in stars) {
                    drawCircle(
                        Color(0xFFBEE1FF).copy(alpha = s.a * starA),
                        radius = s.r * scale,
                        center = Offset(s.x * w, s.y * h),
                    )
                }
            }

            // River body: three offset luminous bands revealed
            // up to the travelling head, layered strokes instead
            // of a full-screen blur (120Hz-cheap, same look).
            if (flow > 0.001f) {
                val steps = 140
                val bands = listOf(
                    Triple(-36f, Color(0xFF783Cdc), 46f),
                    Triple(0f, Color(0xFF28BEE6), 34f),
                    Triple(36f, Color(0xFF50FFD2), 42f),
                )
                for ((off, color, widthRef) in bands) {
                    val path = Path()
                    val n = (steps * flow).toInt().coerceAtLeast(2)
                    for (i in 0..n) {
                        val u = flow * i / n
                        val p = StreamRiverSplash.riverPoint(u, w, h)
                        val px = p.x + off * scale
                        if (i == 0) path.moveTo(px, p.y)
                        else path.lineTo(px, p.y)
                    }
                    // Soft outer pass + denser inner pass.
                    drawPath(
                        path, color.copy(alpha = 0.10f),
                        style = Stroke(
                            width = widthRef * 2.1f * scale,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                    drawPath(
                        path, color.copy(alpha = 0.30f),
                        style = Stroke(
                            width = widthRef * scale,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }
                // Bright core line.
                val core = Path()
                val n = (steps * flow).toInt().coerceAtLeast(2)
                for (i in 0..n) {
                    val u = flow * i / n
                    val p = StreamRiverSplash.riverPoint(u, w, h)
                    if (i == 0) core.moveTo(p.x, p.y)
                    else core.lineTo(p.x, p.y)
                }
                drawPath(
                    core, Color(0xFFD7F8FF).copy(alpha = 0.75f),
                    style = Stroke(
                        width = 3f * scale,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }

            // Sparkles wake as the light passes, then twinkle.
            val clock = if (reduceMotion) 0f else twinkleAnim
            for (s in sparkles) {
                if (s.u > flow) continue
                val p = StreamRiverSplash.riverPoint(s.u, w, h)
                val a = 0.35f + 0.45f *
                    (0.5f + 0.5f * sin(clock + s.phase))
                drawCircle(
                    Color(0xFFEBFAFF).copy(alpha = a),
                    radius = s.r * scale,
                    center = Offset(p.x + s.off * w, p.y),
                )
            }

            // Travelling head glow, fading as the river completes.
            val headA = ((t - 0.04f) / 0.14f).coerceIn(0f, 1f) *
                (1f - ((t - 0.86f) / 0.14f).coerceIn(0f, 1f))
            if (headA > 0f && flow > 0.001f) {
                val head = StreamRiverSplash.riverPoint(
                    flow.coerceAtMost(1f), w, h,
                )
                val r = 150f * scale
                drawCircle(
                    Brush.radialGradient(
                        listOf(
                            Color(0xFFDCF5FF).copy(alpha = 0.85f * headA),
                            Color.Transparent,
                        ),
                        center = head, radius = r,
                    ),
                    radius = r, center = head,
                )
            }

            // Logo ignite glow at the bend.
            if (ignite > 0f) {
                val centre = Offset(w / 2f, h * StreamRiverSplash.LOGO_CY)
                val r = 280f * scale
                drawCircle(
                    Brush.radialGradient(
                        listOf(
                            Color(0xFF1E96DC).copy(alpha = 0.55f * ignite),
                            Color.Transparent,
                        ),
                        center = centre, radius = r,
                    ),
                    radius = r, center = centre,
                )
            }
        }

        // Exact logo, transparent — no black box, no panel,
        // centred on the preview bend by screen fraction.
        LogoLayer(progress)
        WordmarkLayer(progress)
    }
}

@Composable
private fun LogoLayer(progress: Animatable<Float, *>) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxSize(),
    ) {
        val logoSize = maxWidth * StreamRiverSplash.LOGO_SIZE_W
        val top = maxHeight * StreamRiverSplash.LOGO_CY - logoSize / 2
        Image(
            painter = painterResource(R.drawable.splash_logo_transparent),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .offset(y = top)
                .align(Alignment.TopCenter)
                .size(logoSize)
                .graphicsLayer {
                    val ignite = StreamRiverSplash.igniteAt(progress.value)
                    alpha = ignite
                    val s = 0.85f + 0.15f *
                        StreamRiverSplash.easeBack(ignite)
                    scaleX = s; scaleY = s
                },
        )
    }
}

@Composable
private fun WordmarkLayer(progress: Animatable<Float, *>) {
    Box(
        Modifier.fillMaxSize().padding(bottom = 72.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer {
                val ta = StreamRiverSplash.textAt(progress.value)
                alpha = ta
                translationY = (1f - ta) * 36f
            },
        ) {
            Text(
                L10n.t("Streamora"),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFFF2F9FF),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "FLOW INTO THE STORY",
                fontSize = 11.sp,
                letterSpacing = 4.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFFBEE6FA).copy(alpha = 0.85f),
            )
        }
    }
}

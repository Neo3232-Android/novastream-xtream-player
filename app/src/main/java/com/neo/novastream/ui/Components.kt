package com.neo.novastream.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.neo.novastream.R
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ChannelLogos
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------ animation

/**
 * Fancy bouncy entrance for EVERY card, kept scroll-cheap (v1.2.30):
 * one Animatable read ONLY in graphicsLayer (draw phase — zero
 * recomposition per frame), and NO alpha fade: alpha < 1 forces an
 * offscreen compositing layer per card, which was a real scroll-jank
 * source. Rise + scale overshoot + slight tilt gives the bounce with
 * a plain hardware layer. Stagger delay only for the first screenful
 * (index 0..8); cards scrolled into view bounce immediately.
 */
@Composable
fun Modifier.bouncyEntrance(index: Int): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (AnimationPrefs.bouncy) {
            if (index in 1..8) kotlinx.coroutines.delay(index * 34L)
            progress.animateTo(
                1f,
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.48f,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                ),
            )
        } else {
            progress.snapTo(1f)
        }
    }
    return this.graphicsLayer {
        // t overshoots past 1 (spring), so every term below naturally
        // swings past rest and settles — the fancy bounce. All reads
        // are draw-phase only; no alpha (offscreen layer per card).
        val t = progress.value
        val rest = 1f - t
        translationY = rest * 84f
        // Squash-and-stretch: rises slightly stretched, lands squashed.
        scaleX = 1f - rest * 0.16f
        scaleY = 1f - rest * 0.10f
        rotationZ = rest * -3.2f
        // Subtle 3D tilt as it rises, flat at rest.
        rotationX = rest * 7f
        cameraDistance = 14f * density
        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.85f)
    }
}

/**
 * Whole-screen entrance (v1.2.31): the incoming screen springs in
 * with a rise + gentle scale (detail/actor slide from the right).
 * Entrance-only — the outgoing screen is NOT kept composed, so no
 * double-composition jank like AnimatedContent on huge sections.
 * One graphicsLayer, draw-phase reads, no alpha.
 */
@Composable
fun Modifier.screenEntrance(fromRight: Boolean = false): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (AnimationPrefs.bouncy) {
            progress.animateTo(1f, AnimationPrefs.screenSpec())
        } else {
            progress.snapTo(1f)
        }
    }
    return this.graphicsLayer {
        val rest = 1f - progress.value
        if (fromRight) {
            translationX = rest * size.width * 0.16f
            translationY = rest * 26f
        } else {
            translationY = rest * 64f
        }
        val scale = 1f - rest * 0.035f
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Hero pop entrance for a single focal element (detail poster):
 * springs up from 0.78 scale with a slight tilt, overshoots, settles.
 */
@Composable
fun Modifier.popEntrance(delayMillis: Long = 0L): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (AnimationPrefs.bouncy) {
            if (delayMillis > 0) kotlinx.coroutines.delay(delayMillis)
            progress.animateTo(1f, AnimationPrefs.popSpec())
        } else {
            progress.snapTo(1f)
        }
    }
    return this.graphicsLayer {
        val rest = 1f - progress.value
        translationY = rest * 56f
        val scale = 1f - rest * 0.22f
        scaleX = scale
        scaleY = scale
        rotationZ = rest * -2.4f
        rotationX = rest * 6f
        cameraDistance = 16f * density
    }
}

/** Press scale with spring bounce-back. */
@Composable
fun Modifier.pressBounce(interaction: MutableInteractionSource, pressedScale: Float = 0.94f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    // Deferred read: reading the animated value in composition
    // recomposed every card on every press-animation frame (v1.2.9
    // lag hunt). graphicsLayer reads it in the draw phase instead.
    val scale = animateFloatAsState(
        targetValue = if (pressed && AnimationPrefs.bouncy) pressedScale else 1f,
        animationSpec = AnimationPrefs.pressSpec(),
        label = "pressScale",
    )
    return this.graphicsLayer {
        // Squash-and-stretch: pressed = shorter + wider, release
        // overshoots taller + narrower, then settles. Draw-phase only.
        val s = scale.value
        scaleY = s
        scaleX = 1f - (1f - s) * 0.55f
        translationY = (1f - s) * 14f
    }
}

/** Heart icon that pops with spring overshoot when toggled. */
@Composable
fun FavoriteHeart(isFavorite: Boolean, modifier: Modifier = Modifier, onDark: Boolean = true) {
    val scale = remember { Animatable(1f) }
    val wiggle = remember { Animatable(0f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(isFavorite) {
        if (first) {
            first = false
        } else if (AnimationPrefs.bouncy) {
            scale.snapTo(0.45f)
            wiggle.snapTo(-16f)
            // Pop big with overshoot while the tilt swings back to 0.
            kotlinx.coroutines.coroutineScope {
                launch { wiggle.animateTo(0f, AnimationPrefs.popSpec()) }
                scale.animateTo(1f, AnimationPrefs.popSpec())
            }
        }
    }
    Icon(
        imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
        contentDescription = if (isFavorite) "Remove from My List" else "Add to My List",
        tint = when {
            isFavorite -> NovaColors.HeartPink
            onDark -> Color.White
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
            rotationZ = wiggle.value
        },
    )
}

/**
 * Coloured card glow WITHOUT Modifier.shadow (v1.2.38): a 20dp
 * coloured shadow forces a blur pass for every card entering the
 * viewport — the small scroll lag Mohammed still felt. One radial
 * gradient drawn behind the card reads as the same glow for a
 * fraction of the GPU cost. Animations unchanged.
 */
fun Modifier.auroraGlow(color: Color, cornerRadius: Dp = 20.dp): Modifier =
    this.drawBehind {
        val spread = 22.dp.toPx()
        drawRoundRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to color.copy(alpha = 0.55f),
                    0.72f to color.copy(alpha = 0.28f),
                    1f to Color.Transparent,
                ),
                center = center,
                radius = maxOf(size.width, size.height) * 0.72f + spread,
            ),
            topLeft = Offset(-spread, -spread),
            size = Size(size.width + spread * 2, size.height + spread * 2),
            cornerRadius = CornerRadius(cornerRadius.toPx() + spread),
        )
    }

/**
 * Dynamic aurora background (v1.2.37, exact approved reference):
 * deep near-black navy with SOFT nebula clouds — teal aurora glow
 * top-left, blue/violet glow top-right, faint magenta/teal pools —
 * plus bokeh orbs and tiny stars. No hard ribbons/arcs (v1.2.36's
 * solid bands were rejected). Two oversized hardware layers drift
 * in opposite directions; transforms are read in graphicsLayer
 * (draw phase, GPU compositor only — canvas drawn once, zero
 * recomposition/redraw per frame, scrolling stays zero-lag).
 * Classic: static soft pools. Data-saver/bouncy-off: still.
 */
@Composable
fun AmbientBackdrop(modifier: Modifier = Modifier, animated: Boolean = true) {
    val dark = LocalNovaDark.current
    val aurora = dark && DesignPrefs.aurora
    // Nebula Silk (v1.2.44): REAL premium silk-aurora bitmap
    // artwork embedded in the app (not Compose-drawn shapes —
    // v1.2.43's stroked ribbons rendered as dark wavy bands on
    // Mohammed's phone, nothing like the approved design).
    val flow = dark && DesignPrefs.nebulaSilk
    val moving = animated && aurora && AnimationPrefs.bouncy
    Box(
        modifier = modifier.background(
            when {
                aurora -> Brush.verticalGradient(
                    listOf(Color(0xFF04061A), Color(0xFF03040D), Color(0xFF010208))
                )
                dark -> NovaColors.backdropGradient
                else -> Brush.verticalGradient(listOf(Color(0xFFECE9FF), Color(0xFFF6F6FB)))
            }
        )
    ) {
        if (dark) {
            val phase = if (moving) {
                val transition = rememberInfiniteTransition(label = "auroraLights")
                transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        tween(durationMillis = if (flow) 12000 else 9000, easing = androidx.compose.animation.core.LinearEasing),
                        RepeatMode.Restart,
                    ),
                    label = "auroraPhase",
                )
            } else null
            // Layer 1: Nebula Silk bitmap / nebula clouds.
            Box(
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    // Nebula Silk: slight overscan so the slow
                    // pan/zoom never reveals an edge. Aurora/Classic
                    // keep their larger blob-layer overscan.
                    val baseScale = if (flow) 1.22f else 1.34f
                    scaleX = baseScale; scaleY = baseScale
                    if (phase != null) {
                        val a = phase.value * 2f * Math.PI.toFloat()
                        if (flow) {
                            // Premium dynamic, transform ONLY (GPU
                            // compositor, bitmap decoded once, zero
                            // redraw/recomposition = lag-free): slow
                            // pan + breathing zoom + faint tilt over
                            // the 16s cycle, calm amplitudes.
                            // v1.2.46: bitmap layers only, visibly flowing, still calm.
                            // Larger pan/tilt + differential breathing
                            // (X/Y scale out of phase) makes the silk
                            // ribbons appear to stream and swell rather
                            // than merely drift. Overscan covers edges.
                            translationX = kotlin.math.sin(a) * 72f
                            translationY = kotlin.math.cos(a) * 92f
                            rotationZ = kotlin.math.sin(a) * 1.6f
                            scaleX = baseScale + kotlin.math.sin(a) * 0.055f
                            scaleY = baseScale + kotlin.math.cos(a) * 0.070f
                        } else {
                            translationX = kotlin.math.sin(a) * 195f
                            translationY = kotlin.math.cos(a) * 150f
                            rotationZ = kotlin.math.sin(a) * 5f
                        }
                    }
                }
            ) {
                if (flow) {
                    // The actual approved artwork, full-bleed behind
                    // the UI (cards stay opaque above it).
                    Image(
                        painter = painterResource(R.drawable.nebula_silk),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Second copy of the SAME premium artwork only
                    // (v1.2.46): mirrored, slightly rotated, low-alpha
                    // SCREEN blend, counter-moving against the base.
                    // No drawn ray/ribbon strokes anywhere in Nebula
                    // Silk — the silk rays in the bitmap themselves
                    // flow alive through opposite pan/zoom/tilt.
                    val silkBitmap = ImageBitmap.imageResource(R.drawable.nebula_silk)
                    Canvas(
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            // Draw into the backdrop destination (no
                            // isolated layer) so Screen truly blends
                            // with the base silk artwork beneath.
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                            alpha = 0.34f
                            scaleX = -1.34f
                            scaleY = 1.34f
                            rotationZ = 180f
                            if (phase != null) {
                                val a = phase.value * 2f * Math.PI.toFloat()
                                translationX = kotlin.math.cos(a) * -82f
                                translationY = kotlin.math.sin(a) * 96f
                                rotationZ = 180f + kotlin.math.cos(a) * 2.0f
                                scaleX = -(1.34f + kotlin.math.cos(a) * 0.060f)
                                scaleY = 1.34f + kotlin.math.sin(a) * 0.075f
                            }
                        }
                    ) {
                        // Manual Crop: fill the layer, preserve the
                        // artwork aspect (never stretched).
                        val srcRatio = silkBitmap.width.toFloat() / silkBitmap.height.toFloat()
                        val dstRatio = size.width / size.height
                        val srcW: Int
                        val srcH: Int
                        if (srcRatio > dstRatio) {
                            srcH = silkBitmap.height
                            srcW = (srcH * dstRatio).toInt()
                        } else {
                            srcW = silkBitmap.width
                            srcH = (srcW / dstRatio).toInt()
                        }
                        drawImage(
                            image = silkBitmap,
                            srcOffset = IntOffset(
                                (silkBitmap.width - srcW) / 2,
                                (silkBitmap.height - srcH) / 2,
                            ),
                            srcSize = IntSize(srcW, srcH),
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                            blendMode = BlendMode.Screen,
                        )
                    }
                    // Calm dim overlay: artwork stays premium and
                    // visible but never fights text/posters.
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.30f),
                                    Color(0xFF02040D).copy(alpha = 0.44f),
                                    Color.Black.copy(alpha = 0.52f),
                                )
                            )
                        )
                    )
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width; val h = size.height
                    fun blob(cx: Float, cy: Float, r: Float, color: Color, alpha: Float) {
                        val center = Offset(w * cx, h * cy)
                        val radius = w * r
                        drawCircle(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0f to color.copy(alpha = alpha),
                                    0.45f to color.copy(alpha = alpha * 0.42f),
                                    1f to Color.Transparent,
                                ),
                                center = center, radius = radius,
                            ),
                            radius = radius, center = center,
                        )
                    }
                    if (flow) {
                        // Nebula Silk artwork is the embedded bitmap
                        // above; no Compose-drawn ribbons (v1.2.43's
                        // stroked bands looked nothing like the design).
                    } else if (aurora) {
                        // Reference layout: teal top-left, blue centre-top,
                        // violet top-right, deep space elsewhere.
                        blob(0.02f, 0.04f, 0.80f, NovaColors.Cyan, 0.30f)
                        blob(0.14f, 0.12f, 0.55f, NovaColors.Cyan, 0.14f)
                        blob(0.55f, -0.10f, 0.70f, NovaColors.Violet, 0.26f)
                        blob(0.98f, 0.02f, 0.80f, NovaColors.Violet, 0.30f)
                        blob(1.05f, 0.24f, 0.50f, NovaColors.Magenta, 0.12f)
                        blob(0.92f, 0.66f, 0.55f, NovaColors.Violet, 0.08f)
                        blob(0.02f, 0.78f, 0.55f, NovaColors.Cyan, 0.09f)
                        blob(0.45f, 1.08f, 0.70f, NovaColors.Magenta, 0.10f)
                        // Soft diagonal aurora curtains: overlapping blobs
                        // along a diagonal, never a stroked band.
                        for (i in 0..6) {
                            val t = i / 6f
                            blob(-0.05f + t * 0.45f, 0.02f + t * 0.30f, 0.34f, NovaColors.Cyan, 0.06f)
                            blob(1.05f - t * 0.40f, -0.02f + t * 0.34f, 0.34f, NovaColors.Violet, 0.06f)
                        }
                    } else {
                        blob(0.85f, -0.05f, 0.85f, Color(0xFF7C3AED), 0.30f)
                        blob(-0.05f, 0.45f, 0.70f, Color(0xFF06B6D4), 0.18f)
                    }
                }
            }
            // Layer 1.5 (v1.2.47): REAL aurora borealis — AGSL
            // RuntimeShader curtains with many individual vertical
            // rays shimmering/moving independently (fbm-warped),
            // over the dimmed silk bitmap. Android 13+; older
            // devices keep the bitmap silk fallback above.
            if (flow && android.os.Build.VERSION.SDK_INT >= 33) {
                AuroraBorealisLayer(animated = moving)
            }
            // Layer 2: bokeh orbs + stars, counter-drifting (parallax).
            if (aurora) Box(
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val particleScale = if (flow) 1.38f else 1.28f
                    scaleX = particleScale; scaleY = particleScale
                    if (phase != null) {
                        val a = phase.value * 2f * Math.PI.toFloat()
                        // Nebula Silk: stronger counter-drift against
                        // both bitmap layers = clear parallax depth.
                        translationX = kotlin.math.cos(a) * if (flow) -64f else -155f
                        translationY = kotlin.math.sin(a) * if (flow) 78f else 125f
                        rotationZ = kotlin.math.cos(a) * if (flow) -1.2f else -2.8f
                    }
                }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width; val h = size.height
                    // Particles (v1.2.42): moderate glowy dust, not
                    // confetti. Each mote = soft colored halo fading
                    // to transparent + tiny bright core (cyan/violet/
                    // pink/white from the pack trio). No solid disc,
                    // no gray ring/donut (v1.2.40's failure), no hard
                    // edge. Drawn ONCE into this hardware layer; only
                    // the layer transform animates = lag-free.
                    val particleColors = listOf(
                        NovaColors.Cyan, NovaColors.Violet,
                        NovaColors.Magenta, Color.White,
                    )
                    for (i in 0 until if (flow) 64 else 72) {
                        val fx = ((i * 173 + 41) % 997) / 997f
                        val fy = ((i * 311 + 97) % 997) / 997f
                        val center = Offset(w * fx, h * fy)
                        val color = particleColors[(i * 7) % particleColors.size]
                        val haloAlpha = (0.16f + ((i * 19) % 10) / 10f * 0.22f) * if (flow) 0.80f else 1f
                        val haloR = 9f + ((i * 11) % 5) * 2.4f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colorStops = arrayOf(
                                    0f to color.copy(alpha = haloAlpha),
                                    0.4f to color.copy(alpha = haloAlpha * 0.4f),
                                    1f to Color.Transparent,
                                ),
                                center = center, radius = haloR,
                            ),
                            radius = haloR, center = center,
                        )
                        drawCircle(
                            color = color.copy(alpha = 0.5f + ((i * 13) % 10) / 10f * 0.45f),
                            radius = 1.5f + ((i * 7) % 3) * 0.7f,
                            center = center,
                        )
                    }
                    // Tiny stars, slightly brighter than v1.2.41.
                    for (i in 0 until if (flow) 90 else 110) {
                        val fx = ((i * 197 + 13) % 997) / 997f
                        val fy = ((i * 337 + 53) % 997) / 997f
                        drawCircle(
                            color = Color.White.copy(alpha = 0.14f + ((i * 13) % 10) / 10f * 0.4f),
                            radius = 0.8f + ((i * 7) % 3) * 0.6f,
                            center = Offset(w * fx, h * fy),
                        )
                    }
                    // Gentle vignette so edges fall to black like reference.
                    drawRect(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0f to Color.Transparent,
                                0.72f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.42f),
                            ),
                            center = Offset(w * 0.5f, h * 0.42f),
                            radius = w * 0.95f,
                        )
                    )
                }
            }
        }
    }
}


/**
 * Real aurora borealis (v1.2.47): AGSL RuntimeShader (Android 13+).
 * Mohammed: individual rays moving like real aurora — bitmap layers
 * panning never gave that. Three fbm-warped curtains; each ray is a
 * high-frequency noise streak along x, warped by y/time, so hundreds
 * of vertical rays shimmer, brighten, fade and drift independently,
 * with teal->green->violet vertical colour falloff like real aurora.
 * No drawn straight bands anywhere.
 *
 * Performance: rendered at HALF resolution (layer scaled 2x by the
 * GPU compositor — aurora is soft, upscaling is invisible), time
 * uniform updated at ~30fps max, state read only in the draw phase
 * (zero recomposition). Scrolling stays lag-free at 60/90/120Hz.
 */
private const val AURORA_AGSL = """
uniform float2 iResolution;
uniform float iTime;

float hash(float2 p) {
    return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
}
float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1.0, 0.0)), u.x),
               mix(hash(i + float2(0.0, 1.0)), hash(i + float2(1.0, 1.0)), u.x), u.y);
}
float fbm(float2 p) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = p * 2.03 + float2(17.3, 9.1);
        a *= 0.5;
    }
    return v;
}
// One aurora curtain: wavy top edge, rays hanging below it.
float3 curtain(float2 uv, float t, float seed, float baseY, float amp,
               float3 colLow, float3 colHigh) {
    // Wavy, slowly travelling top edge of the curtain.
    float edge = baseY + (fbm(float2(uv.x * 2.1 + seed + t * 0.035, seed * 3.7)) - 0.5) * amp
               + sin(uv.x * 5.0 + seed * 9.0 + t * 0.22) * 0.012;
    float d = uv.y - edge; // >0 below the top edge (y grows downward)
    // Curtain body: soft top, long downward falloff.
    float body = smoothstep(-0.03, 0.05, d) * exp(-max(d, 0.0) * 3.4);
    // Individual rays: high-frequency streaks along x, warped by
    // fbm + y so each ray bends and shimmers on its own clock.
    float warp = fbm(float2(uv.x * 3.0 + seed * 5.0, uv.y * 1.6 - t * 0.06));
    float rx = uv.x * 150.0 + warp * 22.0 + sin(uv.y * 7.0 + seed * 4.0 - t * 0.35) * 2.5;
    float ray = noise(float2(rx, seed * 11.0 + t * 0.30));
    ray = pow(ray, 2.4) * 1.9;
    float rayFine = noise(float2(rx * 2.7 + 40.0, seed * 7.0 - t * 0.45));
    ray += pow(rayFine, 3.0) * 0.9;
    // Large-scale patches: curtain brightens/fades along its length.
    float patch = smoothstep(0.32, 0.78,
        fbm(float2(uv.x * 1.5 + seed * 8.0 - t * 0.025, seed * 2.3)));
    // Slow breathing of the whole curtain.
    float pulse = 0.75 + 0.25 * sin(t * 0.35 + seed * 6.28);
    float intensity = body * (0.22 + ray) * patch * pulse;
    // Colour: bright teal-green near the lower border, violet above.
    float grad = clamp(d * 2.6, 0.0, 1.0);
    float3 col = mix(colHigh, colLow, grad);
    // Bright lower border line where rays end, like real aurora.
    float border = exp(-abs(d - 0.30) * 10.0) * (0.25 + ray * 0.6) * patch;
    col += colLow * border * 0.7;
    return col * intensity;
}
half4 main(float2 fragCoord) {
    float2 uv = fragCoord / iResolution;
    float t = iTime;
    float3 col = float3(0.0);
    col += curtain(uv, t, 1.0, 0.02, 0.34,
        float3(0.10, 0.95, 0.72), float3(0.42, 0.30, 1.00));
    col += curtain(uv, t * 0.85, 2.7, 0.30, 0.30,
        float3(0.15, 0.90, 0.80), float3(0.55, 0.32, 0.98));
    col += curtain(uv, t * 0.7, 4.9, 0.58, 0.26,
        float3(0.20, 0.85, 0.85), float3(0.62, 0.35, 0.95));
    // Twinkling stars behind the curtains.
    float2 g = floor(fragCoord / 3.0);
    float star = step(0.9985, hash(g)) *
        (0.35 + 0.65 * abs(sin(t * 1.7 + hash(g + 7.0) * 40.0)));
    col += float3(star) * 0.5;
    // Calm premium: overall dimmed so UI/text stay readable.
    col *= 0.62;
    float alpha = clamp(max(col.r, max(col.g, col.b)), 0.0, 1.0);
    return half4(half3(col), half(alpha));
}
"""

@androidx.annotation.RequiresApi(33)
@Composable
private fun AuroraBorealisLayer(animated: Boolean) {
    val shader = remember { android.graphics.RuntimeShader(AURORA_AGSL) }
    val time = remember { mutableFloatStateOf(12f) }
    if (animated) {
        LaunchedEffect(Unit) {
            var start = -1L
            var lastUpdate = 0L
            while (true) {
                withFrameMillis { frame ->
                    if (start < 0L) start = frame
                    // Cap uniform updates at ~30fps: aurora motion is
                    // slow, this halves GPU work vs 60/90/120Hz.
                    if (frame - lastUpdate >= 33L) {
                        lastUpdate = frame
                        time.floatValue = 12f + (frame - start) / 1000f
                    }
                }
            }
        }
    }
    Box(
        modifier = Modifier.fillMaxSize().graphicsLayer {
            // Half-resolution render, GPU-upscaled (soft aurora,
            // invisible) = quarter of the fragment cost.
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = 2f; scaleY = 2f
        }
    ) {
        Canvas(modifier = Modifier.fillMaxWidth(0.5f).fillMaxHeight(0.5f)) {
            shader.setFloatUniform("iResolution", size.width, size.height)
            shader.setFloatUniform("iTime", time.floatValue)
            drawRect(brush = ShaderBrush(shader))
        }
    }
}

/**
 * Streamora logo: the Aurora Orb icon (Icon 9), same artwork as the
 * launcher icon. Used in the Home header, loading screen, About,
 * error/empty states and the player — one place, everywhere (v1.2.9;
 * previously a canvas-drawn pink play squircle that no longer matched
 * the app icon).
 */
@Composable
fun NovaLogo(size: Dp = 40.dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.aurora_orb),
        contentDescription = "Streamora",
        // Transparent-corner orb (circle-masked artwork): blends
        // with the app background, no black square (v1.2.10).
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}

// ------------------------------------------------------------ glass surfaces

/** Glass panel: translucent gradient fill + hairline border. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    val dark = LocalNovaDark.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .then(if (onClick != null) Modifier.pressBounce(interaction, 0.98f) else Modifier)
            .clip(shape)
            .background(
                when {
                    dark && DesignPrefs.aurora -> NovaColors.auroraGlassFill
                    dark -> NovaColors.glassFill
                    else -> Brush.verticalGradient(listOf(Color.White, Color(0xFFF1F1FA)))
                }
            )
            .then(
                if (dark && DesignPrefs.aurora) {
                    Modifier.border(1.5.dp, NovaColors.auroraRim, shape)
                } else {
                    Modifier.border(1.dp, if (dark) NovaColors.glassBorder else Color(0xFFE2E2F2), shape)
                }
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = interaction, indication = null) {
                        onClick()
                    }
                } else Modifier
            )
            .padding(contentPadding)
    ) {
        content()
    }
}

/**
 * Classic button surface (v1.2.16, restored at Mohammed's request):
 * the pre-liquid colors — primary violet -> magenta -> cyan gradient,
 * secondary dark navy glass pill, dark icon circles — NO outlines
 * at all (Mohammed, v1.2.16). Static:
 * no constant animation; motion is only the bouncy press scale.
 */
@Composable
fun Modifier.classicButton(
    shape: RoundedCornerShape,
    dark: Boolean = true,
    primary: Boolean = false,
    neonGlow: Boolean = false,
): Modifier {
    return this
        .then(
            if (neonGlow) Modifier.shadow(
                8.dp, shape, clip = false,
                ambientColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
                spotColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
            ) else Modifier.shadow(if (primary) 4.dp else 0.dp, shape, clip = false)
        )
        .clip(shape)
        .background(
            when {
                // Primary = theme-pack accent gradient in BOTH
                // designs (v1.2.40: Aurora previously hardcoded
                // violet/blue/teal, so theme packs did nothing).
                primary -> NovaColors.accentGradient
                // Aurora glass: pack-tinted translucent fill.
                dark && DesignPrefs.aurora -> NovaColors.auroraButtonFill
                dark -> Brush.horizontalGradient(
                    listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.05f))
                )
                else -> Brush.horizontalGradient(listOf(Color.White, Color.White))
            }
        )
        .then(
            if (dark && DesignPrefs.aurora && !primary) Modifier.border(
                1.dp,
                NovaColors.auroraButtonBorder,
                shape,
            )
            else if (neonGlow) Modifier.border(0.75.dp, Brush.horizontalGradient(listOf(Color(0xFFBFF3FF).copy(alpha = 0.75f), Color(0xFF7DEBFF).copy(alpha = 0.45f), Color(0xFFBFF3FF).copy(alpha = 0.75f))), shape)
            else Modifier
        )
}

/** Dark circle, no outline (heart/download). */
@Composable
fun Modifier.classicCircle(neonGlow: Boolean = false): Modifier {
    return this
        .then(
            if (neonGlow) Modifier.shadow(
                8.dp, CircleShape, clip = false,
                ambientColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
                spotColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
            ) else Modifier
        )
        .clip(CircleShape)
        .background(
            if (DesignPrefs.aurora) NovaColors.auroraButtonFill
            else Brush.horizontalGradient(
                listOf(Color.Black.copy(alpha = 0.38f), Color.Black.copy(alpha = 0.38f))
            )
        )
        .then(
            if (DesignPrefs.aurora) Modifier.border(
                1.dp,
                NovaColors.auroraButtonBorder,
                CircleShape,
            )
            else if (neonGlow) Modifier.border(0.75.dp, Brush.horizontalGradient(listOf(Color(0xFFBFF3FF).copy(alpha = 0.75f), Color(0xFF7DEBFF).copy(alpha = 0.45f), Color(0xFFBFF3FF).copy(alpha = 0.75f))), CircleShape)
            else Modifier
        )
}

/** Primary call-to-action with the signature accent gradient. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
    fitText: Boolean = false,
    // Approved Play design (v1.2.42): rounded glowing white play
    // triangle matching the approved reference proportion,
    // button shape/size unchanged.
    glowingIcon: Boolean = false,
    // Featured hero uses a smaller balanced glowing icon (v1.2.45);
    // detail Play keeps the full approved size (scale 1).
    glowingIconScale: Float = 1f,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .then(
                if (enabled) Modifier.classicButton(shape, primary = true)
                else Modifier.clip(shape).background(Color.DarkGray)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
            ) { onClick() }
            .heightIn(min = 50.dp)
            .padding(
                horizontal = when {
                    compact -> 6.dp
                    fitText -> 10.dp
                    else -> 20.dp
                },
                vertical = 8.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // NOTE: no fillMaxWidth here — inside a Row (title details) it would
        // expand Play to the full row and push heart/download/Trailer off-screen.
        // The Box contentAlignment=Center keeps icon+word centered at natural size
        // (and centered within weighted width in the Featured hero).
        val baseStyle = MaterialTheme.typography.labelLarge.copy(
            fontWeight = FontWeight.Bold,
            fontSize = MaterialTheme.typography.labelLarge.fontSize *
                if (glowingIcon) 1.14f else 1f,
        )
        @Composable
        fun Content(fontSize: androidx.compose.ui.unit.TextUnit) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                if (icon != null) {
                    if (glowingIcon) {
                        // Approved reference, redone v1.2.42:
                        // v1.2.41's flat sharp triangle + faint
                        // circular halo washed out on the bright
                        // gradient (plain, no visible glow on
                        // device). Now: rounded-corner triangle
                        // with layered blurred glow strokes around
                        // the triangle shape itself (cyan outer,
                        // white inner), inner white->ice gradient
                        // + top shine, balanced 22dp height.
                        // Box 40x34dp + 16dp vertical padding =
                        // existing 50dp button; shape/size unchanged.
                        Box(
                            modifier = Modifier.size(width = 40.dp * glowingIconScale, height = 34.dp * glowingIconScale),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                // Strong soft halo behind triangle.
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colorStops = arrayOf(
                                            0f to Color.White.copy(alpha = 0.85f),
                                            0.35f to Color(0xFF7DD3FC).copy(alpha = 0.55f),
                                            0.7f to NovaColors.auroraGlowColor.copy(alpha = 0.25f),
                                            1f to Color.Transparent,
                                        ),
                                        center = Offset(cx, cy),
                                        radius = size.height * 0.62f,
                                    ),
                                    radius = size.height * 0.62f,
                                    center = Offset(cx, cy),
                                )
                                val th = 22.dp.toPx() * glowingIconScale
                                val tw = 18.dp.toPx() * glowingIconScale
                                val left = cx - tw * 0.40f
                                val r = 4.dp.toPx() * glowingIconScale // corner rounding
                                val path = Path().apply {
                                    moveTo(left + r * 0.4f, cy - th / 2f + r * 0.2f)
                                    quadraticTo(
                                        left, cy - th / 2f,
                                        left + r, cy - th / 2f + r * 0.55f,
                                    )
                                    lineTo(left + tw - r * 0.9f, cy - r * 0.45f)
                                    quadraticTo(
                                        left + tw, cy,
                                        left + tw - r * 0.9f, cy + r * 0.45f,
                                    )
                                    lineTo(left + r, cy + th / 2f - r * 0.55f)
                                    quadraticTo(
                                        left, cy + th / 2f,
                                        left + r * 0.4f, cy + th / 2f - r * 0.2f,
                                    )
                                    close()
                                }
                                // Layered glow: wide faint cyan,
                                // then tighter white — visibly
                                // blurred around the triangle.
                                drawPath(
                                    path,
                                    color = Color(0xFF38BDF8).copy(alpha = 0.38f),
                                    style = Stroke(
                                        width = 11.dp.toPx() * glowingIconScale,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                                drawPath(
                                    path,
                                    color = Color.White.copy(alpha = 0.55f),
                                    style = Stroke(
                                        width = 6.dp.toPx() * glowingIconScale,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                                // Inner gradient fill + shine.
                                drawPath(
                                    path,
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.White,
                                            Color(0xFFE0F2FE),
                                            Color(0xFFBAE6FD),
                                        ),
                                        start = Offset(left, cy - th / 2f),
                                        end = Offset(left + tw, cy + th / 2f),
                                    ),
                                )
                                drawPath(
                                    path,
                                    color = Color.White.copy(alpha = 0.9f),
                                    style = Stroke(
                                        width = 1.6.dp.toPx() * glowingIconScale,
                                        join = StrokeJoin.Round,
                                    ),
                                )
                            }
                        }
                    } else {
                        Icon(icon, contentDescription = null, tint = Color.White,
                            modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(if (compact) 4.dp else 8.dp))
                }
                Text(
                    text,
                    color = Color.White,
                    style = baseStyle.copy(fontSize = fontSize),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 1,
                    overflow = if (compact || fitText) TextOverflow.Visible else TextOverflow.Ellipsis,
                    softWrap = false,
                )
            }
        }
        if (fitText) {
            // Long labels (e.g. "Resume S1 E2 · 24:10") shrink to fit the
            // width the Row allocated — full label, never an ellipsis,
            // and heart/Trailer beside it keep their space.
            BoxWithConstraints(contentAlignment = Alignment.Center) {
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val iconSpace = if (icon != null) (if (glowingIcon) 48.dp * glowingIconScale else 26.dp) else 0.dp
                val availablePx = with(density) { (maxWidth - iconSpace).toPx() }
                val measuredPx = remember(text, baseStyle, density.fontScale) {
                    measurer.measure(text, baseStyle, maxLines = 1, softWrap = false).size.width
                }
                // v1.2.39: old 0.65 floor was the cutoff — a long
                // Resume label in a narrow pill needs ~0.55 and was
                // clipped at the pill edge instead of shrinking.
                val scale = if (measuredPx > 0 && availablePx > 0) {
                    (availablePx * 0.98f / measuredPx).coerceIn(0.50f, 1f)
                } else 1f
                Content(baseStyle.fontSize * scale)
            }
        } else {
            Content(baseStyle.fontSize)
        }
    }
}

/** Secondary glass button. */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    compact: Boolean = false,
    neonGlow: Boolean = false,
    small: Boolean = false,
    horizontalPadding: Dp? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val dark = LocalNovaDark.current
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .classicButton(shape, dark, neonGlow = neonGlow)
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .heightIn(min = if (small) 40.dp else 50.dp)
            .padding(
                horizontal = horizontalPadding ?: when { compact -> 6.dp; small -> 14.dp; else -> 18.dp },
                vertical = if (small) 6.dp else 8.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(if (small) 17.dp else 20.dp))
                Spacer(Modifier.width(if (compact) 4.dp else if (small) 6.dp else 8.dp))
            }
            Text(
                text,
                color = MaterialTheme.colorScheme.onSurface,
                style = if (small) MaterialTheme.typography.labelMedium
                    else MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1,
                overflow = if (compact) TextOverflow.Visible else TextOverflow.Ellipsis,
                softWrap = false,
            )
        }
    }
}

/** Circular glass icon button (top bars, card overlays). */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    size: Dp = 44.dp,
    iconSize: Dp = 20.dp,
    neonGlow: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(size)
            .pressBounce(interaction, 0.88f)
            .classicCircle(neonGlow)
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint,
            modifier = Modifier.size(iconSize))
    }
}

/** Gradient icon tile used in settings rows / count cards. */
@Composable
fun IconTile(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.32f))
            .background(NovaColors.accentGradientDiagonal),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color.White,
            modifier = Modifier.size(size * 0.52f))
    }
}

// ------------------------------------------------------------ badges & chips

/**
 * Rating badge for movie/series cards: gold "IMDb 8.0" when Cinemeta
 * resolves; otherwise "TMDB 6.8" (TMDB brand navy/cyan) once the TMDB
 * rating resolves. Server rating is never shown (v1.2.23).
 */
@Composable
fun ImdbRatingBadge(item: StreamItem, modifier: Modifier = Modifier) {
    if (item.type == ContentType.LIVE) return
    LaunchedEffect(item.type, item.name) {
        // Scroll perf (v1.2.29): resolving on first composition fired
        // two network lookups for every card flung past. Wait until the
        // card has actually settled on screen; scrolling away cancels.
        kotlinx.coroutines.delay(400)
        ImdbRatings.resolve(item)
        if (ImdbRatings.ratingFor(item) == null) TmdbRatings.resolve(item)
    }
    // derivedStateOf: cache-key building + parse only when the cached
    // value actually changes, not on every card recomposition.
    val imdb by remember(item.type, item.name) {
        androidx.compose.runtime.derivedStateOf {
            ImdbRatings.ratingFor(item)
        }
    }
    val tmdb by remember(item.type, item.name) {
        androidx.compose.runtime.derivedStateOf {
            TmdbRatings.ratingFor(item)
        }
    }
    if (imdb != null) {
        Row(
            modifier = modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xFFF5C518))
                .padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "IMDb",
                color = Color.Black,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.width(3.dp))
            Text(
                "%.1f".format(java.util.Locale.US, imdb),
                color = Color.Black,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
            )
        }
    } else if (tmdb != null) {
        Row(
            modifier = modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF0D253F))
                .border(1.dp, Color(0xFF01B4E4), RoundedCornerShape(50))
                .padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "TMDB",
                color = Color(0xFF01B4E4),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.width(3.dp))
            Text(
                "%.1f".format(java.util.Locale.US, tmdb),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}

@Composable
fun LiveBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(NovaColors.LiveRed)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            "LIVE",
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** Category / filter chip: gradient when selected, glass otherwise. */
@Composable
fun WatchedBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xFF059669).copy(alpha = 0.9f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "WATCHED",
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
fun NovaChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    neonGlow: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(50)
    // Selected pop: chip springs up when it becomes the chosen one.
    val pop = remember { Animatable(1f) }
    var chipFirst by remember { mutableStateOf(true) }
    LaunchedEffect(selected) {
        if (chipFirst) {
            chipFirst = false
        } else if (selected && AnimationPrefs.bouncy) {
            pop.snapTo(0.86f)
            pop.animateTo(1f, AnimationPrefs.popSpec())
        }
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .pressBounce(interaction, 0.92f)
            .classicButton(shape, dark, primary = selected, neonGlow = neonGlow)
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .heightIn(min = 48.dp)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        // Without this the Box top-aligns the label and the min-height
        // slack collects below it ("Mark watched" sat above center).
        contentAlignment = Alignment.Center,
    ) {
        // Fit-to-width (v1.2.39): "Mark watched" was clipped in its
        // weighted share. Shrink the label, never cut it off.
        val chipStyle = MaterialTheme.typography.labelLarge
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val availablePx = with(density) { maxWidth.toPx() }
            val measuredPx = remember(label, chipStyle, density.fontScale) {
                measurer.measure(label, chipStyle, maxLines = 1, softWrap = false).size.width
            }
            val scale = if (measuredPx > 0 && availablePx > 0) {
                (availablePx * 0.98f / measuredPx).coerceIn(0.55f, 1f)
            } else 1f
        Text(
            label,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = chipStyle.copy(fontSize = chipStyle.fontSize * scale),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = when {
                selected -> Color.White
                dark -> NovaColors.TextPrimary.copy(alpha = 0.88f)
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        }
    }
}

/** Glass search field with rounded pill shape. */
@Composable
fun NovaSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val dark = LocalNovaDark.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                placeholder,
                color = if (dark) NovaColors.TextSecondary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        leadingIcon = {
            Icon(
                Icons.Filled.Search, contentDescription = null,
                tint = if (dark) NovaColors.TextSecondary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        singleLine = true,
        shape = RoundedCornerShape(50),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = if (dark) Color.White.copy(alpha = 0.08f) else Color.White,
            unfocusedContainerColor = if (dark) Color.White.copy(alpha = 0.05f) else Color.White,
            focusedBorderColor = NovaColors.Violet,
            unfocusedBorderColor = if (dark) NovaColors.glassBorderSoft else Color(0xFFDEDEEE),
            focusedTextColor = if (dark) Color.White else MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = if (dark) Color.White else MaterialTheme.colorScheme.onSurface,
            cursorColor = NovaColors.Magenta,
        ),
        modifier = modifier,
    )
}

// ------------------------------------------------------------ poster art

/** Shimmering skeleton placeholder while the catalog loads. */
@Composable
fun ShimmerBox(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = -400f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1200)),
        label = "shimmerShift",
    )
    val dark = LocalNovaDark.current
    val base = if (dark) MaterialTheme.colorScheme.surfaceContainer else Color(0xFFE4E4F2)
    val highlight = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else Color.White
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    colors = listOf(base, highlight, base),
                    startX = shift,
                    endX = shift + 500f,
                )
            )
    )
}

/**
 * Poster / channel-logo art. Falls back to a cinematic gradient with the
 * title initial when the server gives no (or a broken) image.
 * Live logos are fitted (never cropped); posters fill the frame.
 */
/** Reserved poster aspects by URL so masonry cards don't jump on load. */
object PosterAspects {
    // Plain map on purpose: a snapshot-state map write on every poster
    // load invalidated composing cards while scrolling.
    val byUrl = java.util.concurrent.ConcurrentHashMap<String, Float>()
}

@Composable
fun PosterImage(
    url: String,
    type: ContentType,
    modifier: Modifier = Modifier,
    title: String = "",
    fitLogo: Boolean = false,
    naturalAspect: Boolean = false,
) {
    val isLive = type == ContentType.LIVE || fitLogo
    var serverFailed by remember(url, title) { mutableStateOf(false) }
    // Channel logo resolver: server icon first; on missing/error, the
    // iptv-org/Wikidata logo; monogram art as the final fallback.
    LaunchedEffect(title, url, serverFailed) {
        if (isLive && title.isNotBlank() && (url.isBlank() || serverFailed)) {
            ChannelLogos.resolve(title)
        }
    }
    val resolvedLogo = if (isLive && title.isNotBlank()) {
        ChannelLogos.logoFor(title)
    } else ""
    val effectiveUrl = when {
        url.isNotBlank() && !serverFailed -> url
        resolvedLogo.isNotBlank() -> resolvedLogo
        else -> ""
    }
    val reservedAspect = PosterAspects.byUrl[effectiveUrl] ?: (2f / 3f)
    Box(
        modifier = modifier
            .then(
                if (naturalAspect) Modifier.aspectRatio(reservedAspect)
                else Modifier
            )
            .background(Color(0xFF14142B)),
        contentAlignment = Alignment.Center,
    ) {
        if (effectiveUrl.isBlank()) {
            MonogramArt(title = title, type = type)
        } else {
            val context = LocalContext.current
            val request = remember(effectiveUrl, fitLogo, DataSaverPrefs.enabled) {
                ImageRequest.Builder(context)
                    .data(effectiveUrl)
                    .size(
                        if (fitLogo) 320 else if (DataSaverPrefs.enabled) 180 else 300,
                        if (fitLogo) 200 else if (DataSaverPrefs.enabled) 270 else 450,
                    )
                    .crossfade(false)
                    // Hardware bitmaps: GPU-resident posters, smooth
                    // 120Hz scrolling (v1.2.9 lag hunt).
                    .allowHardware(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                // Full poster, never cropped or distorted.
                contentScale = ContentScale.Fit,
                placeholder = ColorPainter(Color.Transparent),
                error = ColorPainter(Color.Transparent),
                onError = {
                    if (effectiveUrl == url && url.isNotBlank()) serverFailed = true
                },
                onSuccess = { result ->
                    val size = result.painter.intrinsicSize
                    if (size.width > 0 && size.height > 0 &&
                        size.width.isFinite() && size.height.isFinite()
                    ) {
                        val aspect = CatalogQuery.posterAspect(
                            size.width.toInt(), size.height.toInt(),
                        )
                        if (PosterAspects.byUrl[effectiveUrl] != aspect) {
                            PosterAspects.byUrl[effectiveUrl] = aspect
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (fitLogo) Modifier.padding(14.dp) else Modifier),
            )
        }
    }
}

/**
 * Hero art with NO cropping and NO bars: the container is sized to
 * the art's own aspect ratio and the full image is Fit inside it.
 *
 * Candidates in order: server backdrop -> fetched TMDB backdrop ->
 * fetched poster -> server poster; a broken URL advances instead of
 * a black hero (Insidious). Aspect defaults by candidate kind
 * (backdrop 16:9, poster 2:3), then corrects to the loaded image's
 * intrinsic aspect. Monogram only when every candidate fails.
 */
@Composable
fun WideArtImage(
    item: StreamItem,
    modifier: Modifier = Modifier,
    posterFirst: Boolean = false,
) {
    // Only fetch TMDB art when the primary art is actually missing.
    // v1.2.25 resolved unconditionally: every Featured page + detail
    // fired a network search, persisted the whole cache, then swapped
    // candidates and relaid out the hero mid-scroll (lag, v1.2.28).
    val needFetch = if (posterFirst) item.icon.isBlank()
        else item.backdrop.isBlank()
    LaunchedEffect(item.id, item.type, needFetch) {
        if (needFetch) com.neo.novastream.data.BackdropArt.resolve(item)
    }
    val fetched = com.neo.novastream.data.BackdropArt.artFor(item)
    // (url, defaultAspect) — backdrops wide, posters portrait.
    // Detail page (v1.2.26) is poster-first: small centered poster;
    // Featured keeps backdrop-first.
    val candidates = remember(item.backdrop, item.icon, fetched, posterFirst) {
        val ordered = if (posterFirst) {
            listOf(
                item.icon to (2f / 3f),
                fetched.poster to (2f / 3f),
                item.backdrop to (16f / 9f),
                fetched.backdrop to (16f / 9f),
            )
        } else {
            listOf(
                item.backdrop to (16f / 9f),
                fetched.backdrop to (16f / 9f),
                fetched.poster to (2f / 3f),
                item.icon to (2f / 3f),
            )
        }
        ordered.map { (url, aspect) -> url.trim() to aspect }
            .filter { it.first.isNotBlank() }
            .distinctBy { it.first }
    }
    // Keyed by item, not candidates: a fetched-art arrival must not
    // reset the index and reload/flash the image already showing.
    var index by remember(item.id, item.type, posterFirst) {
        mutableStateOf(0)
    }
    val current = candidates.getOrNull(index)
    var aspect by remember(current?.first) {
        mutableStateOf(
            current?.let { PosterAspects.byUrl[it.first] } ?: current?.second
                ?: (16f / 9f)
        )
    }
    Box(
        modifier = modifier
            .aspectRatio(aspect.coerceIn(0.5f, 2.4f))
            .background(NovaColors.posterGradient(item.name.ifBlank { item.icon })),
        contentAlignment = Alignment.Center,
    ) {
        if (current == null) {
            MonogramArt(title = item.name, type = item.type)
        } else {
            val context = LocalContext.current
            // Decode at display size, not 1280x1280: detail poster is
            // ~52% of screen width, hero backdrop ~full width 16:9.
            val wide = current.second >= 1f
            val request = remember(current.first, wide) {
                ImageRequest.Builder(context)
                    .data(current.first)
                    .size(if (wide) 1152 else 720, if (wide) 648 else 1080)
                    .crossfade(false)
                    .allowHardware(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                // Full art, never cropped; container matches its
                // aspect, so no bars either.
                contentScale = ContentScale.Fit,
                placeholder = ColorPainter(Color.Transparent),
                error = ColorPainter(Color.Transparent),
                onError = { index += 1 },
                onSuccess = { result ->
                    val size = result.painter.intrinsicSize
                    if (size.width > 0 && size.height > 0 &&
                        size.width.isFinite() && size.height.isFinite()
                    ) {
                        val real = size.width / size.height
                        PosterAspects.byUrl[current.first] = real
                        if (kotlin.math.abs(real - aspect) > 0.02f) aspect = real
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Premium monogram fallback art — never an empty gradient card. */
private val monogramBracketRegex = Regex("""[\[\(][^\]\)]*[\]\)]""")
private val monogramQualityRegex = Regex("""(?i)\b(FHD|HD|4K|HEVC|UHD|SD)\b""")
private val whitespaceRegex = Regex("""\s+""")

@Composable
private fun MonogramArt(title: String, type: ContentType) {
    // Regexes precompiled + result remembered: compiling 3 Regexes per
    // card composition was pure scroll jank (v1.2.9 lag hunt).
    val (initials, lower) = remember(title) {
        val clean = title.replace(monogramBracketRegex, " ")
            .replace(monogramQualityRegex, " ")
            .trim()
        val initials = clean.split(whitespaceRegex)
            .filter { it.isNotBlank() && it.first().isLetterOrDigit() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "?" }
        initials to clean.lowercase()
    }
    val icon = when {
        type == ContentType.VOD -> Icons.Filled.Movie
        type == ContentType.SERIES -> Icons.Filled.Tv
        listOf("sport", "bein", "football", "soccer", "tennis", "f1", "nba")
            .any { it in lower } -> Icons.Filled.SportsSoccer
        listOf("movie", "cinema", "film", "hbo", "osn").any { it in lower } ->
            Icons.Filled.Movie
        else -> Icons.Filled.LiveTv
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.55f),
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            initials,
            color = Color.White.copy(alpha = 0.92f),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** Circular actor/director photo with a stylish initial fallback (never a broken image). */
@Composable
fun PersonAvatar(
    name: String,
    photoUrl: String,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .shadow(2.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(NovaColors.posterGradient(name.ifBlank { "?" }))
            .border(1.5.dp, Color.White.copy(alpha = 0.28f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val initials = remember(name) {
            name.trim().split(whitespaceRegex)
                .filter { it.isNotBlank() }.take(2)
                .joinToString("") { it.first().uppercase() }
                .ifBlank { "?" }
        }
        Text(
            initials,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            style = if (size >= 96.dp) MaterialTheme.typography.headlineMedium
            else MaterialTheme.typography.titleMedium,
        )
        if (photoUrl.isNotBlank()) {
            val context = LocalContext.current
            val request = remember(photoUrl) {
                ImageRequest.Builder(context)
                    .data(photoUrl)
                    .size(320, 320)
                    .crossfade(250)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                placeholder = ColorPainter(Color.Transparent),
                error = ColorPainter(Color.Transparent),
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Set by NovaApp; cards prefetch detail (plot) on press / when
 *  they stay visible, so the description is instant on open. */
object DetailPrefetcher {
    @Volatile var handler: ((StreamItem) -> Unit)? = null
}

@Composable
private fun PrefetchDetailEffect(item: StreamItem, interaction: MutableInteractionSource) {
    val pressed by interaction.collectIsPressedAsState()
    LaunchedEffect(pressed, item.id) {
        if (pressed) DetailPrefetcher.handler?.invoke(item)
    }
    LaunchedEffect(item.id, item.type) {
        // Only titles that stay on screen get prefetched; scrolling
        // past cancels this before it fires.
        kotlinx.coroutines.delay(900)
        DetailPrefetcher.handler?.invoke(item)
    }
}

// ------------------------------------------------------------ item cards

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemGridCard(
    item: StreamItem,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int = -1,
    watched: Boolean = false,
    onRemove: (() -> Unit)? = null,
    removeLabel: String = "Remove",
    naturalAspect: Boolean = false,
) {
    var showRemoveMenu by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    PrefetchDetailEffect(item, interaction)
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(20.dp)
    val isLive = item.type == ContentType.LIVE
    Box(
        modifier = modifier
            .bouncyEntrance(index)
            .pressBounce(interaction, 0.94f)
            .clip(shape)
            .background(
                when {
                    dark && DesignPrefs.aurora -> NovaColors.auroraCardBrush(item.name)
                    dark -> Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surfaceContainer,
                            MaterialTheme.colorScheme.surfaceContainer,
                        )
                    )
                    else -> Brush.verticalGradient(listOf(Color.White, Color.White))
                }
            )
            .then(
                if (dark && DesignPrefs.aurora) {
                    Modifier.border(1.dp, NovaColors.auroraRimBrush(item.name), shape)
                } else {
                    Modifier.border(1.dp, if (dark) NovaColors.glassBorderSoft else Color(0xFFE6E6F4), shape)
                }
            )
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
                onLongClick = { if (onRemove != null) showRemoveMenu = true },
            )
    ) {
        Column {
            Box {
                PosterImage(
                    url = item.icon,
                    type = item.type,
                    title = item.name,
                    fitLogo = isLive,
                    naturalAspect = naturalAspect && !isLive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (naturalAspect && !isLive) Modifier
                            else Modifier.aspectRatio(if (isLive) 16f / 10f else 2f / 3f)
                        ),
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isLive) LiveBadge()
                    if (watched) WatchedBadge()
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                        .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                        .clickable { onToggleFavorite() },
                    contentAlignment = Alignment.Center,
                ) {
                    FavoriteHeart(isFavorite, modifier = Modifier.size(18.dp))
                }
                if (onRemove != null) {
                    // Bottom-START, opposite the heart (TopEnd): on short
                    // live cards (130dp wide, 16:10 art = ~81dp tall) a
                    // BottomEnd X overlapped the 42dp heart circle.
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                            .clickable { onRemove() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = removeLabel,
                            tint = Color.White,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showRemoveMenu,
                        onDismissRequest = { showRemoveMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(removeLabel) },
                            onClick = {
                                showRemoveMenu = false
                                onRemove()
                            },
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .padding(horizontal = 10.dp, vertical = 9.dp)
                    .height(62.dp),
            ) {
                Text(
                    item.name,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.height(40.dp),
                )
                val meta = remember(item.releaseDate, item.genre) {
                    listOf(item.releaseDate.take(4), item.genre.substringBefore(",").trim())
                        .filter { it.isNotBlank() }.joinToString(" · ")
                }
                Spacer(Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.height(18.dp),
                ) {
                    // IMDb chip lives in the meta row — never covering art.
                    ImdbRatingBadge(item)
                    Text(
                        meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun ItemListRow(
    item: StreamItem,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int = -1,
    watched: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    PrefetchDetailEffect(item, interaction)
    val isLive = item.type == ContentType.LIVE
    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .bouncyEntrance(index),
        cornerRadius = 18.dp,
        onClick = onClick,
        contentPadding = PaddingValues(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            PosterImage(
                url = item.icon,
                type = item.type,
                title = item.name,
                fitLogo = isLive,
                modifier = Modifier
                    .size(width = 84.dp, height = 56.dp)
                    .clip(RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    item.name,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isLive) LiveBadge()
                    ImdbRatingBadge(item)
                    if (watched) WatchedBadge()
                    val meta = remember(item.releaseDate, item.genre) {
                        listOf(item.releaseDate.take(4), item.genre.substringBefore(",").trim())
                            .filter { it.isNotBlank() }.joinToString(" · ")
                    }
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onToggleFavorite() },
                contentAlignment = Alignment.Center,
            ) {
                FavoriteHeart(isFavorite, modifier = Modifier.size(20.dp), onDark = false)
            }
        }
    }
}

// ------------------------------------------------------------ headers & states

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(50))
                .background(NovaColors.accentGradient)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Premium animated startup splash: breathing orb, rotating aurora ring,
 *  shimmering wordmark and a flowing gradient bar. All motion is read in
 *  draw/graphicsLayer phase so it stays smooth and never looks frozen. */
@Composable
fun StartupSplash() {
    val transition = rememberInfiniteTransition(label = "splash")
    val rotation by transition.animateFloat(0f, 360f,
        infiniteRepeatable(tween(1400, easing = androidx.compose.animation.core.LinearEasing)), label = "ring")
    val pulse by transition.animateFloat(0.94f, 1.05f,
        infiniteRepeatable(tween(900), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse), label = "pulse")
    val flow by transition.animateFloat(0f, 1f,
        infiniteRepeatable(tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "flow")
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(450)) }
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(
        listOf(Color(0xFF1B1238), Color(0xFF05050A)), radius = 900f)),
        contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.graphicsLayer { alpha = entrance.value; translationY = (1f-entrance.value)*36f }) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(168.dp).graphicsLayer { rotationZ = rotation }) {
                    val sw = 5.dp.toPx()
                    drawArc(Brush.sweepGradient(listOf(NovaColors.Violet, NovaColors.Magenta, NovaColors.Cyan, NovaColors.Violet)),
                        startAngle = -90f, sweepAngle = 270f, useCenter = false,
                        style = Stroke(width = sw, cap = StrokeCap.Round))
                }
                NovaLogo(size = 128.dp, modifier = Modifier.graphicsLayer { scaleX = pulse; scaleY = pulse })
            }
            Spacer(Modifier.height(26.dp))
            Text("Streamora", style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text("Your cinema, instantly", style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.65f))
            Spacer(Modifier.height(30.dp))
            Canvas(Modifier.width(150.dp).height(5.dp)) {
                val r = CornerRadius(size.height/2, size.height/2)
                drawRoundRect(Color.White.copy(alpha = 0.14f), cornerRadius = r)
                val w = size.width * 0.42f
                val x = -w + (size.width + w) * flow
                drawRoundRect(Brush.horizontalGradient(listOf(NovaColors.Violet, NovaColors.Magenta, NovaColors.Cyan)),
                    topLeft = Offset(x, 0f), size = Size(w, size.height), cornerRadius = r)
            }
        }
    }
}

@Composable
fun LoadingState(message: String = "Loading…") {
    val transition = rememberInfiniteTransition(label = "logoPulse")
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = 700),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            NovaLogo(
                size = 72.dp,
                modifier = Modifier.graphicsLayer {
                    scaleX = pulse
                    scaleY = pulse
                },
            )
            Spacer(Modifier.height(20.dp))
            CircularProgressIndicator(color = NovaColors.Magenta)
            Spacer(Modifier.height(14.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun EmptyState(message: String, icon: ImageVector = Icons.Filled.Movie) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .clip(CircleShape)
                        .background(NovaColors.accentGradientDiagonal)
                        .graphicsLayer { alpha = 0.18f }
                )
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        icon, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
fun ErrorState(message: String, onRetry: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            NovaLogo(size = 64.dp)
            Spacer(Modifier.height(18.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            GradientButton("Retry", onClick = onRetry, icon = Icons.Filled.Refresh)
        }
    }
}

// ------------------------------------------------------------ formatting

fun formatCatalogTimestamp(epochMs: Long): String =
    SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(epochMs))

fun formatEpochDate(epochSec: Long): String {
    if (epochSec <= 0) return "—"
    return SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(epochSec * 1000))
}

fun formatEpochTime(epochSec: Long): String {
    if (epochSec <= 0) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochSec * 1000))
}

fun formatDuration(secs: Long): String {
    if (secs <= 0) return ""
    val h = secs / 3600
    val m = (secs % 3600) / 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m"
        else -> "${secs}s"
    }
}

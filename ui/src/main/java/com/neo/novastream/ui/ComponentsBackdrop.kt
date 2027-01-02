package com.neo.novastream.ui

import kotlinx.coroutines.flow.first
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import com.neo.novastream.data.BoundedLruCache
import com.neo.novastream.data.UiData

// Backdrop bitmaps, toast host, scroll gate and logo,
// extracted verbatim from Components.kt (audit J). Same package.
/**
 * Backdrop bitmap cache (v1.2.55): Aurora/Nebula backdrops are
 * pre-rendered ONCE into a single shared bitmap. Before, Aurora
 * composited four full-screen alpha layers every frame (base
 * gradient + two oversized rotated animated canvas layers +
 * vignette) and Nebula stacked bitmap + dim gradient + empty
 * canvas — at 120Hz on a 1264x2780 panel that fill-rate cost is
 * exactly why fast scrolling lagged in Aurora/Nebula while
 * Classic (static, fewer layers) stayed smooth. Now each theme
 * is ONE full-screen image layer, like Classic.
 */
private object BackdropCache {
    // One slot PER theme (v1.2.56). The old single slot plus
    // produceState retaining its previous value across a key change
    // meant switching Aurora -> Nebula Silk kept Aurora's bitmap:
    // the producer saw value != null and never loaded Nebula.
    // Bounded (backlog D): keys include the pack mood, so the old
    // unbounded map kept a ~2.5 MB bitmap per pack ever tried for
    // the whole session. LRU: at most 4 bitmaps / 12 MB; evicted
    // bitmaps are unreferenced, never recycled (may be on screen).
    private val bitmaps = BoundedLruCache<String, android.graphics.Bitmap>(
        maxEntries = 4,
        maxBytes = 12L * 1024 * 1024,
        sizeOf = { it.byteCount.toLong() },
    )

    fun get(key: String): android.graphics.Bitmap? = bitmaps.get(key)

    fun put(key: String, bitmap: android.graphics.Bitmap?) {
        if (bitmap != null) bitmaps.put(key, bitmap)
    }
}

private fun argb(color: Color, alpha: Float): Int =
    android.graphics.Color.argb(
        (alpha.coerceIn(0f, 1f) * 255).toInt(),
        (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt(),
    )

/** Aurora nebula + particles + stars + vignette, baked at half
 *  resolution (soft glows upscale invisibly) into one bitmap. */
private fun renderAuroraBitmap(): android.graphics.Bitmap {
    val w = 540; val h = 1188
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    // Base gradient (was a separate full-screen layer).
    paint.shader = android.graphics.LinearGradient(
        0f, 0f, 0f, h.toFloat(),
        intArrayOf(0xFF04061A.toInt(), 0xFF03040D.toInt(), 0xFF010208.toInt()),
        null, android.graphics.Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    paint.shader = null
    fun blob(cx: Float, cy: Float, r: Float, color: Color, alpha: Float) {
        val centerX = w * cx; val centerY = h * cy; val radius = w * r
        paint.shader = android.graphics.RadialGradient(
            centerX, centerY, radius,
            intArrayOf(argb(color, alpha), argb(color, alpha * 0.42f), android.graphics.Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f), android.graphics.Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(centerX, centerY, radius, paint)
        paint.shader = null
    }
    // Backdrop pools are the fixed signature trio in every pack:
    // theme packs must not tint/wash the background artwork.
    val mood = listOf(Color(0xFF8B5CF6), Color(0xFF22D3EE), Color(0xFFEC4899))
    blob(0.02f, 0.04f, 0.80f, mood[1], 0.30f)
    blob(0.14f, 0.12f, 0.55f, mood[1], 0.14f)
    blob(0.55f, -0.10f, 0.70f, mood[0], 0.26f)
    blob(0.98f, 0.02f, 0.80f, mood[0], 0.30f)
    blob(1.05f, 0.24f, 0.50f, mood[2], 0.12f)
    blob(0.92f, 0.66f, 0.55f, mood[0], 0.08f)
    blob(0.02f, 0.78f, 0.55f, mood[1], 0.09f)
    blob(0.45f, 1.08f, 0.70f, mood[2], 0.10f)
    for (i in 0..6) {
        val t = i / 6f
        blob(-0.05f + t * 0.45f, 0.02f + t * 0.30f, 0.34f, mood[1], 0.06f)
        blob(1.05f - t * 0.40f, -0.02f + t * 0.34f, 0.34f, mood[0], 0.06f)
    }
    // Glowy dust motes + stars (was the second animated layer).
    val particleColors = listOf(mood[1], mood[0], mood[2], Color.White)
    for (i in 0 until 72) {
        val cx = w * (((i * 173 + 41) % 997) / 997f)
        val cy = h * (((i * 311 + 97) % 997) / 997f)
        val color = particleColors[(i * 7) % particleColors.size]
        val haloAlpha = 0.16f + ((i * 19) % 10) / 10f * 0.22f
        val haloR = (9f + ((i * 11) % 5) * 2.4f) * 0.57f
        paint.shader = android.graphics.RadialGradient(
            cx, cy, haloR,
            intArrayOf(argb(color, haloAlpha), argb(color, haloAlpha * 0.4f), android.graphics.Color.TRANSPARENT),
            floatArrayOf(0f, 0.4f, 1f), android.graphics.Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, haloR, paint)
        paint.shader = null
        paint.color = argb(color, 0.5f + ((i * 13) % 10) / 10f * 0.45f)
        canvas.drawCircle(cx, cy, (1.5f + ((i * 7) % 3) * 0.7f) * 0.57f, paint)
    }
    for (i in 0 until 110) {
        paint.color = argb(Color.White, 0.14f + ((i * 13) % 10) / 10f * 0.4f)
        canvas.drawCircle(
            w * (((i * 197 + 13) % 997) / 997f),
            h * (((i * 337 + 53) % 997) / 997f),
            (0.8f + ((i * 7) % 3) * 0.6f) * 0.57f, paint,
        )
    }
    // Vignette baked in (was drawn full-screen every frame).
    paint.shader = android.graphics.RadialGradient(
        w * 0.5f, h * 0.42f, w * 0.95f,
        intArrayOf(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT, argb(Color.Black, 0.42f)),
        floatArrayOf(0f, 0.72f, 1f), android.graphics.Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    paint.shader = null
    bmp.setHasAlpha(false) // fully opaque base; skip blend
    return bmp
}

/** Nebula Silk artwork with the calm dim gradient baked in —
 *  one layer instead of bitmap + overlay + empty canvas. */
private fun renderNebulaBitmap(context: android.content.Context): android.graphics.Bitmap? {
    val src = android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.nebula_silk)
        ?: return null
    val bmp = src.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
    if (bmp !== src) src.recycle()
    val canvas = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint()
    paint.shader = android.graphics.LinearGradient(
        0f, 0f, 0f, bmp.height.toFloat(),
        intArrayOf(argb(Color.Black, 0.34f), argb(Color(0xFF02040D), 0.48f), argb(Color.Black, 0.56f)),
        null, android.graphics.Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat(), paint)
    // No theme-pack wash over the artwork (Mohammed): Nebula Silk
    // stays true in every pack; packs only recolor subtle card/
    // surface/border tokens. The neutral dim above is readability,
    // not tint, and is identical in every pack.
    bmp.setHasAlpha(false) // opaque artwork + dim; skip blend
    return bmp
}


/**
 * Premium toast system (v1.2.106 audit): replaces every stock grey
 * Android Toast — the last plain-UI class — with one Nebula pill.
 * Call sites keep the familiar makeText(...).show() shape; the host
 * (MainActivity overlay) renders it above every screen, including
 * detail/settings, with a premium entrance (350ms decelerate +
 * rise, motion-design rules) and a shorter exit. Animation v2 is
 * untouched; this is feedback chrome only.
 */
object NovaToast {
    const val LENGTH_SHORT = 0
    const val LENGTH_LONG = 1
    var message by mutableStateOf<String?>(null)
        private set
    var long by mutableStateOf(false)
        private set
    var seq by mutableIntStateOf(0)
        private set

    class Handle { fun show() { /* already queued by makeText */ } }

    fun makeText(
        @Suppress("UNUSED_PARAMETER") context: android.content.Context?,
        text: CharSequence?,
        duration: Int,
    ): Handle {
        show(text?.toString().orEmpty(), duration == LENGTH_LONG)
        return Handle()
    }

    fun show(text: String, long: Boolean = false) {
        // Central toast localization (audit D): every call
        // site, including screens outside this subset, gets
        // Arabic exact/template translation here.
        message = L10n.t(text)
        this.long = long
        seq++
    }

    /**
     * Error toasts must not wear a check mark (audit2 #45).
     * Conservative wording match, English + Arabic; anything
     * else keeps the success check.
     */
    fun isErrorMessage(text: String): Boolean {
        val lower = text.lowercase()
        return listOf(
            "failed", "failure", "error", "couldn't",
            "could not", "unable", "no connection",
            "not found", "invalid", "wrong", "expired",
            "فشل", "خطأ", "تعذّر", "تعذر", "غير صالح",
            "لا يوجد اتصال", "انتهت",
        ).any { it in lower }
    }

    fun clearIfCurrent(forSeq: Int) {
        if (seq == forSeq) message = null
    }
}

@Composable
fun NovaToastHost(modifier: Modifier = Modifier) {
    val msg = NovaToast.message
    val seq = NovaToast.seq
    LaunchedEffect(seq) {
        if (msg != null) {
            kotlinx.coroutines.delay(if (NovaToast.long) 3_600L else 2_400L)
            NovaToast.clearIfCurrent(seq)
        }
    }
    Box(
        modifier = modifier.fillMaxSize().padding(horizontal = 24.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = msg != null,
            enter = fadeIn(tween(350, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f))) +
                slideInVertically(tween(350, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f))) { it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { it / 2 },
            modifier = Modifier.padding(bottom = 104.dp),
        ) {
            val shape = RoundedCornerShape(50)
            Row(
                modifier = Modifier
                    .shadow(14.dp, shape, clip = false)
                    .clip(shape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(NovaTokens.ToastSurfaceStart, NovaColors.InkRaised, NovaTokens.ToastSurfaceEnd),
                        ),
                    )
                    .border(1.2.dp, NovaColors.auroraRim, shape)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                val isError = NovaToast.isErrorMessage(msg.orEmpty())
                Box(
                    modifier = Modifier.size(24.dp).clip(CircleShape)
                        .background(
                            if (isError) {
                                Brush.horizontalGradient(
                                    listOf(
                                        NovaColors.LiveRed,
                                        NovaColors.Magenta,
                                    ),
                                )
                            } else {
                                NovaColors
                                    .accentGradientDiagonalContrastSafe
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isError) {
                            Icons.Filled.Close
                        } else {
                            Icons.Filled.Check
                        },
                        contentDescription = null,
                        tint = Color.White, modifier = Modifier.size(14.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    msg.orEmpty(),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    // 160% font: third line instead of cutoff.
                    maxLines = if (
                        LocalEffectiveFontScale.current >= 1.3f
                    ) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Scroll gate (v1.2.106 audit): main lazy lists report scrolling
 * here; the Aurora backdrop drift pauses while scrolling so a
 * full-screen layer never invalidates during a fling. Set from
 * NovaApp via snapshotFlow — boolean flips only, no per-frame work.
 */
object ScrollGate {
    val settledFlow = kotlinx.coroutines.flow.MutableStateFlow(true)
    suspend fun awaitSettled(stillMs: Long = 500L) {
        while (true) {
            settledFlow.first { it }
            kotlinx.coroutines.delay(stillMs)
            if (!scrolling) return
        }
    }
    /** B2 colour gate: immediate when already
     *  settled (no artificial delay on a static
     *  screen); otherwise waits for settle + still. */
    suspend fun awaitScrollSettled(stillMs: Long = 350L) {
        if (!scrolling) return
        awaitSettled(stillMs)
    }
    // Multi-source (v1.2.217): Home/browse/search, detail,
    // Settings and Downloads each report under their own name;
    // one screen settling must not clear another's fling.
    private val sources = mutableSetOf<String>()
    private var state by mutableStateOf(false)
    var scrolling: Boolean
        get() = state
        private set(value) {
            if (state != value) {
                state = value
                settledFlow.value = !value
                UiData.bridge
                    .onScrollingChanged(value)
            }
        }
    fun setSource(source: String, value: Boolean) {
        synchronized(sources) {
            if (value) sources.add(source) else sources.remove(source)
            scrolling = sources.isNotEmpty()
        }
    }
    /** Legacy single-source setter (root/detail call sites). */
    fun setLegacy(value: Boolean) = setSource("legacy", value)
}

/**
 * Ambient backdrop. Classic: static soft pools (unchanged).
 * Aurora: one pre-rendered nebula bitmap drifting slowly
 * (translation only, no rotation — rotation forced full-layer
 * resampling every frame). Nebula Silk: one still baked bitmap.
 * Both are a single full-screen layer so fast scrolling costs
 * the same as Classic.
 */
@Composable
fun AmbientBackdrop(modifier: Modifier = Modifier, animated: Boolean = true) {
    val dark = LocalNovaDark.current
    // AMOLED pure black (backlog D): true-black backdrop, no
    // nebula bitmap, no gradient, no canvas blobs — OLED pixels
    // fully off behind the UI, and one less full-screen layer.
    if (dark && DesignPrefs.amoledBlack) {
        Box(modifier = modifier.background(Color.Black))
        return
    }
    val aurora = dark && DesignPrefs.aurora
    val flow = dark && DesignPrefs.nebulaSilk
    if (!aurora) {
        // Classic / light: original static path, untouched.
        Box(
            modifier = modifier.background(
                if (dark) NovaColors.backdropGradient
                else NovaColors.lightBackdropGradient
            )
        ) {
            if (dark) {
                Box(
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = 1.34f; scaleY = 1.34f
                    }
                ) {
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
                        blob(0.85f, -0.05f, 0.85f, Color(0xFF8B5CF6), 0.30f)
                        blob(-0.05f, 0.45f, 0.70f, Color(0xFF22D3EE), 0.18f)
                    }
                }
            }
        }
        return
    }
    val context = LocalContext.current
    val cacheKey = if (flow) "nebula" else "aurora" // pack-independent artwork
    val bitmapState = androidx.compose.runtime.produceState<android.graphics.Bitmap?>(
        initialValue = BackdropCache.get(cacheKey),
        cacheKey,
    ) {
        // produceState does NOT reset value when keys change, so on a
        // theme switch value still holds the PREVIOUS theme's bitmap.
        // Always resolve against this theme's own cache slot and clear
        // the stale bitmap first — Nebula Silk must show its still
        // glowy aurora borealis artwork, never Aurora's nebula.
        val cached = BackdropCache.get(cacheKey)
        if (cached != null) {
            value = cached
        } else {
            value = null
            val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                if (flow) renderNebulaBitmap(context) else renderAuroraBitmap()
            }
            BackdropCache.put(cacheKey, bmp)
            value = bmp
        }
    }
    val moving = animated && !flow && AnimationPrefs.bouncy
    // v1.2.106 audit: drift pauses while scrolling (ScrollGate) and
    // the translation itself is sine/cosine, so motion eases at the
    // extremes instead of linear constant movement. Phase advances
    // only on frames where no main list is scrolling; a full
    // 18s cycle keeps it ambient, never a constant-animation show.
    var phase by remember { mutableStateOf(0f) }
    if (moving) {
        LaunchedEffect(Unit) {
            var last = 0L
            while (true) {
                if (ScrollGate.scrolling) {
                    // Suspend entirely during flings (v1.2.217):
                    // no per-frame wakeups behind scrolling cards.
                    ScrollGate.settledFlow.first { it }
                    last = 0L
                    continue
                }
                withFrameMillis { frame ->
                    // Perf audit: ~30Hz phase writes; an 18s
                    // sine drift is identical, full-screen
                    // layer invalidates 1/4 as often.
                    if (last != 0L && frame - last >= 33L) {
                        phase = (phase + (frame - last) / 18_000f) % 1f
                        last = frame
                    } else if (last == 0L) {
                        last = frame
                    }
                }
            }
        }
    }
    // No full-screen colour fill under the bitmap (extra overdraw
    // every frame); solid only while the bitmap is still rendering.
    Box(
        modifier = if (bitmapState.value == null) {
            modifier.background(Color(0xFF03040D))
        } else modifier
    ) {
        bitmapState.value?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    // Static Nebula gets a cached layer too
                    // (v1.2.393): without graphicsLayer the
                    // full-screen bitmap redraws whenever a
                    // sibling invalidates; issue/gpu dominated
                    // Mohammed's steady-frame diagnostics.
                    if (!flow) {
                        // Overscan + slow translation drift only.
                        scaleX = 1.12f; scaleY = 1.12f
                        if (moving) {
                            val a = phase * 2f * Math.PI.toFloat()
                            translationX = kotlin.math.sin(a) * 42f
                            translationY = kotlin.math.cos(a) * 50f
                        }
                    }
                },
            )
        }
    }
}

/**
 * Opaque overlay backdrop aligned to the window origin.
 * Overlay screens inside Scaffold padding must paint this
 * over the content behind them; relying on the root
 * backdrop makes the overlay transparent. Measuring at
 * exact window size and offsetting by the overlay origin
 * keeps the Nebula crop aligned with the root, so there
 * is no horizontal seam at the Scaffold boundary.
 */
@Composable
fun WindowAlignedAmbientBackdrop(
    modifier: Modifier = Modifier,
) {
    var origin by remember { mutableStateOf(IntOffset.Zero) }
    val windowSize = LocalWindowInfo.current.containerSize
    Box(
        modifier = modifier.onGloballyPositioned {
            origin = IntOffset(
                it.positionInWindow().x.toInt(),
                it.positionInWindow().y.toInt(),
            )
        },
    ) {
        AmbientBackdrop(
            modifier = Modifier.layout { measurable, constraints ->
                val width = maxOf(windowSize.width, constraints.maxWidth)
                val height = maxOf(windowSize.height, constraints.maxHeight)
                val placeable = measurable.measure(
                    Constraints.fixed(width, height),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(-origin.x, -origin.y)
                }
            },
        )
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
        contentDescription = L10n.t("Streamora"),
        // Transparent-corner orb (circle-masked artwork): blends
        // with the app background, no black square (v1.2.10).
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}

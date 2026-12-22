package com.neo.novastream.ui

import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SliderState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.neo.novastream.data.BoundedLruCache
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ChannelLogos
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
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
/**
 * First-visible placement (v1.2.217): lazy prefetch places cards
 * beyond the viewport, so plain onGloballyPositioned started
 * Animation v2 off-screen. Fire once only when bounds intersect
 * the window; callers drop this modifier after it fires, so no
 * per-scroll-frame layout callback remains on settled cards.
 * Spring values/math are unchanged.
 */
private fun Modifier.onFirstVisible(onVisible: () -> Unit): Modifier =
    onGloballyPositioned { coords ->
        val pos = coords.positionInWindow()
        val root = coords.findRootCoordinates().size
        if (pos.y + coords.size.height > 0 && pos.y < root.height &&
            pos.x + coords.size.width > 0 && pos.x < root.width
        ) onVisible()
    }

@Composable
fun Modifier.bouncyEntrance(
    index: Int,
    stagger: Boolean = true,
    key: Any? = null,
): Modifier {
    val progress = remember(key, index, stagger) { Animatable(0f) }
    var finished by remember(key, index, stagger) {
        mutableStateOf(false)
    }
    var placed by remember(key, index, stagger) {
        mutableStateOf(false)
    }
    LaunchedEffect(placed, key, index, stagger) {
        if (!placed) return@LaunchedEffect
        if (AnimationPrefs.bouncy) {
            // Stagger only suits the first screenful. A lazy item far
            // down Home (Downloads/Surprise Me, index 7) is composed
            // mid-fling: waiting out the delay at progress 0 left it
            // visibly stuck offset, then it snapped in (v1.2.110).
            // stagger=false starts the same bounce immediately.
            if (stagger && index in 1..8) kotlinx.coroutines.delay(index * 22L)
            progress.animateTo(
                1f,
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.42f,
                    stiffness = 240f,
                ),
            )
        } else {
            progress.snapTo(1f)
        }
        finished = true
    }
    // Drop the hardware layer once settled: an identity
    // graphicsLayer around scrolling content still costs a
    // full compositing layer every frame (v1.2.58).
    val placedBase = if (placed) this else this.onFirstVisible {
        if (!placed) placed = true
    }
    if (finished) return placedBase
    return placedBase.graphicsLayer {
        // t overshoots past 1 (spring), so every term below naturally
        // swings past rest and settles — the fancy bounce. All reads
        // are draw-phase only; no alpha (offscreen layer per card).
        val t = progress.value
        val rest = 1f - t
        translationY = rest * 190f
        translationX = rest * if (index % 2 == 0) -72f else 72f
        scaleX = 1f - rest * 0.32f
        scaleY = 1f - rest * 0.22f
        rotationZ = rest * -8f
        rotationX = rest * 16f
        rotationY = rest * if (index % 2 == 0) 14f else -14f
        cameraDistance = 14f * density
        transformOrigin = CardTransformOrigin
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
    var finished by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (AnimationPrefs.bouncy) {
            progress.animateTo(1f, AnimationPrefs.screenSpec())
        } else {
            progress.snapTo(1f)
        }
        finished = true
    }
    if (finished) return this
    return this.graphicsLayer {
        val rest = 1f - progress.value
        if (fromRight) {
            translationX = rest * size.width * 0.58f
            translationY = rest * 72f
            rotationY = rest * -14f
            cameraDistance = 18f * density
        } else {
            translationY = rest * 170f
            rotationX = rest * 10f
            cameraDistance = 18f * density
        }
        val scale = 1f - rest * 0.12f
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
    var finished by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (AnimationPrefs.bouncy) {
            if (delayMillis > 0) kotlinx.coroutines.delay(delayMillis)
            progress.animateTo(1f, AnimationPrefs.popSpec())
        } else {
            progress.snapTo(1f)
        }
        finished = true
    }
    if (finished) return this
    return this.graphicsLayer {
        val rest = 1f - progress.value
        translationY = rest * 150f
        val scale = 1f - rest * 0.52f
        scaleX = scale
        scaleY = scale
        rotationZ = rest * -9f
        rotationX = rest * 14f
        rotationY = rest * 10f
        cameraDistance = 16f * density
    }
}

/**
 * Card motion in ONE graphicsLayer (v1.2.57 scroll audit): cards
 * previously stacked bouncyEntrance layer + pressBounce layer +
 * heart layer — three hardware layers per card, each re-composited
 * every frame of a fling. Same bounce math, one layer. Press also
 * drives detail prefetch (was a second collectIsPressedAsState +
 * LaunchedEffect per card).
 */
@Composable
fun Modifier.cardMotion(
    index: Int,
    interaction: MutableInteractionSource,
    item: StreamItem,
    pressedScale: Float = 0.94f,
    animateEntrance: Boolean = true,
): Modifier {
    // Keyed by item (v1.2.217): a pooled lazy slot reused for a
    // different card must start a fresh entrance, never inherit
    // entranceDone/progress from the previous card.
    val motionKey = "${item.type}_${item.id}"
    val progress = remember(motionKey) {
        Animatable(if (animateEntrance) 0f else 1f)
    }
    var entranceDone by remember(motionKey) {
        mutableStateOf(!animateEntrance)
    }
    // Start the bounce when the card is actually placed on
    // screen (v1.2.216), not when the lazy grid prefetches/
    // composes it beyond the viewport: prefetched cards used
    // to burn their whole Animation v2 entrance off-screen,
    // so while scrolling not every poster visibly bounced.
    // Spring values/design are identical; every card entering
    // the viewport now bounces once, in view.
    var placed by remember(motionKey) { mutableStateOf(false) }
    val parityIndex = remember(motionKey) { index }
    LaunchedEffect(placed, motionKey) {
        if (!placed) return@LaunchedEffect
        if (animateEntrance && AnimationPrefs.bouncy) {
            if (index in 1..8) kotlinx.coroutines.delay(index * 22L)
            progress.animateTo(
                1f,
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.42f,
                    stiffness = 240f,
                ),
            )
        } else {
            progress.snapTo(1f)
        }
        entranceDone = true
    }
    val pressed by interaction.collectIsPressedAsState()
    // Episode prefetch on dwell (v1.2.134): press-only gave the
    // panel ~100ms head start, so episodes still took seconds on
    // first open. A series card that stays composed for 500ms is
    // really on screen (fast-scroll cards dispose before this
    // fires); warm its episodes in the background queue so the
    // tap opens from cache. Animation untouched.
    LaunchedEffect(item.id, item.type) {
        if (item.type == com.neo.novastream.data.ContentType.SERIES) {
            // Dwell means ON SCREEN AND NOT SCROLLING (v1.2.135):
            // 500ms composed during a slow scroll fired episode
            // fetches for cards merely passing by, competing with
            // poster decode mid-fling. Wait for a still screen;
            // fast-scroll cards dispose before this ever fires.
            ScrollGate.awaitSettled(500L)
            DetailPrefetcher.handler?.invoke(item, false)
        }
    }
    val press = remember(motionKey) { Animatable(1f) }
    var pressSettled by remember(motionKey) { mutableStateOf(true) }
    var pressFirst by remember(motionKey) { mutableStateOf(true) }
    LaunchedEffect(pressed, motionKey) {
        if (pressed) DetailPrefetcher.handler?.invoke(item, true)
        // Mount is not a press: skipping the first run removes
        // two recompositions + a layer per entering card.
        // Animation v2 values/visuals are unchanged.
        if (pressFirst) { pressFirst = false; return@LaunchedEffect }
        pressSettled = false
        press.animateTo(
            if (pressed && AnimationPrefs.bouncy) pressedScale else 1f,
            AnimationPrefs.pressSpec(),
        )
        pressSettled = true
    }
    // Drop the placement callback once visible (v1.2.217):
    // it fired on every scroll frame for every settled card.
    val placedBase = if (placed) this else this.onFirstVisible {
        if (!placed) placed = true
    }
    // Perf: drop the hardware layer at rest (bounce identical).
    if (entranceDone && pressSettled && !pressed) return placedBase
    return placedBase.graphicsLayer {
        val t = progress.value
        val rest = 1f - t
        val s = press.value
        translationY = rest * 190f + (1f - s) * 26f
        translationX = rest * if (parityIndex % 2 == 0) -72f else 72f
        scaleX = (1f - rest * 0.32f) * (1f + (1f - s) * 0.85f)
        scaleY = (1f - rest * 0.22f) * s
        rotationZ = rest * -8f + (1f - s) * -2.5f
        rotationX = rest * 16f + (1f - s) * 12f
        rotationY = rest * if (parityIndex % 2 == 0) 14f else -14f
        cameraDistance = 14f * density
        transformOrigin = CardTransformOrigin
    }
}

/**
 * Motion-state isolation (v1.2.218): cardMotion state flips
 * (placed/entranceDone/pressSettled) were read in the card
 * body scope, so every entering card recomposed its whole
 * subtree twice during a fling. This wrapper owns those
 * reads; the card content lambda is remembered by the
 * compiler when its captures are stable, so it skips.
 * Same Animation v2 spring/transforms/design.
 */
@Composable
fun CardMotionBox(
    index: Int,
    interaction: MutableInteractionSource,
    item: StreamItem,
    pressedScale: Float = 0.94f,
    animateEntrance: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Modifier order is the animation (v1.2.220): cardMotion's
    // graphicsLayer must come FIRST, before the caller's clip /
    // background / border. v1.2.218 appended cardMotion after
    // those, so only the poster art/badges inside the Box moved
    // while the card border/background stayed static — Mohammed
    // saw the art sliding inside a fixed frame. Layer-first
    // moves the WHOLE card (border, background, badges, art)
    // as one, exactly like pre-v218, with the same spring.
    Box(
        modifier = Modifier
            .cardMotion(
                index, interaction, item, pressedScale, animateEntrance,
            )
            .then(modifier),
    ) { content() }
}

/**
 * Clipped-fraction expand (v1.2.217): same spring/fade look as
 * AnimatedVisibility(expandVertically+fade), but content is
 * measured once at full height and clipped in layout/draw —
 * no per-frame re-measure of every child inside a scrolling
 * LazyColumn (Facts/season picker/catalog frequency).
 */
@Composable
fun ClippedExpand(
    visible: Boolean,
    enterDamping: Float = 0.85f,
    enterStiffness: Float = 380f,
    exitDamping: Float = 0.9f,
    exitStiffness: Float = 420f,
    content: @Composable () -> Unit,
) {
    val fraction = remember {
        Animatable(if (visible) 1f else 0f)
    }
    var composed by remember { mutableStateOf(visible) }
    LaunchedEffect(visible) {
        if (visible) composed = true
        fraction.animateTo(
            if (visible) 1f else 0f,
            androidx.compose.animation.core.spring(
                dampingRatio = if (visible) {
                    enterDamping
                } else {
                    exitDamping
                },
                stiffness = if (visible) {
                    enterStiffness
                } else {
                    exitStiffness
                },
            ),
        )
        if (!visible) composed = false
    }
    if (!composed) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = fraction.value.coerceIn(0f, 1f)
            }
            .drawWithContent {
                clipRect(0f, 0f, size.width, size.height) {
                    this@drawWithContent.drawContent()
                }
            }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(
                    constraints.copy(
                        minHeight = 0,
                        maxHeight = Constraints.Infinity,
                    )
                )
                val height = (placeable.height *
                    fraction.value.coerceIn(0f, 1f)).toInt()
                layout(placeable.width, height) {
                    placeable.placeRelative(0, 0)
                }
            },
    ) { content() }
}

/** Press scale with spring bounce-back. */
@Composable
fun Modifier.pressBounce(interaction: MutableInteractionSource, pressedScale: Float = 0.94f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale = remember { Animatable(1f) }
    var settled by remember { mutableStateOf(true) }
    var firstPress by remember { mutableStateOf(true) }
    LaunchedEffect(pressed) {
        if (firstPress) { firstPress = false; return@LaunchedEffect }
        settled = false
        scale.animateTo(
            if (pressed && AnimationPrefs.bouncy) pressedScale else 1f,
            AnimationPrefs.pressSpec(),
        )
        settled = true
    }
    if (settled && !pressed) return this
    return this.graphicsLayer {
        // Squash-and-stretch: pressed = shorter + wider, release
        // overshoots taller + narrower, then settles. Draw-phase only.
        val s = scale.value
        scaleY = s
        scaleX = 1f + (1f - s) * 0.9f
        translationY = (1f - s) * 26f
        rotationX = (1f - s) * 14f
        rotationZ = (1f - s) * -2.2f
        cameraDistance = 16f * density
    }
}

/** Heart icon that pops with spring overshoot when toggled. */
@Composable
fun FavoriteHeart(isFavorite: Boolean, modifier: Modifier = Modifier, onDark: Boolean = true) {
    // One Animatable (v1.2.57): tilt derives from pop progress.
    val scale = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    var popping by remember { mutableStateOf(false) }
    LaunchedEffect(isFavorite) {
        if (first) {
            first = false
        } else if (AnimationPrefs.bouncy) {
            popping = true
            scale.snapTo(0.18f)
            scale.animateTo(1f, AnimationPrefs.popSpec())
            popping = false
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
        modifier = if (popping) modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
            rotationZ = (scale.value - 1f) * 29f
        } else modifier,
    )
}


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
        message = text
        this.long = long
        seq++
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
                            listOf(Color(0xFF17142E), NovaColors.InkRaised, Color(0xFF0B1030)),
                        ),
                    )
                    .border(1.2.dp, NovaColors.auroraRim, shape)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier.size(24.dp).clip(CircleShape)
                        .background(NovaColors.accentGradientDiagonal),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Check, contentDescription = null,
                        tint = Color.White, modifier = Modifier.size(14.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    msg.orEmpty(),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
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
                com.neo.novastream.data.BackgroundWorkGate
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
                    if (last != 0L) {
                        phase = (phase + (frame - last) / 18_000f) % 1f
                    }
                    last = frame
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
    pressScale: Float = 0.98f,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable () -> Unit,
) {
    val dark = LocalNovaDark.current
    val interaction = remember { MutableInteractionSource() }
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    Box(
        modifier = modifier
            .then(if (onClick != null) Modifier.pressBounce(interaction, pressScale) else Modifier)
            .clip(shape)
            .background(
                when {
                    dark && DesignPrefs.aurora -> NovaColors.auroraGlassFill
                    dark -> NovaColors.glassFill
                    else -> Brush.verticalGradient(
                        listOf(NovaColors.lightSurface, NovaColors.lightSurfaceVariant)
                    )
                }
            )
            .then(
                if (dark && DesignPrefs.aurora) {
                    Modifier.border(1.5.dp, NovaColors.auroraRim, shape)
                } else {
                    Modifier.border(
                        1.dp,
                        if (dark) NovaColors.glassBorder else NovaColors.lightOutlineVariant,
                        shape,
                    )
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
 * Premium selectable row for dialogs/menus (v1.2.95): glass
 * surface, accent border + gradient check disc when selected.
 * Shared so every menu in the app matches the player sheets
 * instead of plain Material text buttons.
 */
@Composable
fun NovaOptionRow(
    label: String,
    selected: Boolean = false,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (dark) {
                    if (selected) NovaColors.InkHighest
                    else NovaColors.InkCardSoft
                } else {
                    if (selected) NovaColors.lightSurfaceVariant
                    else NovaColors.lightSurface
                },
            )
            .border(
                1.dp,
                if (selected) {
                    NovaColors.Magenta.copy(alpha = 0.65f)
                } else if (dark) {
                    NovaColors.glassBorderSoft
                } else {
                    NovaColors.lightOutlineVariant
                },
                shape,
            )
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                fontWeight = if (selected) {
                    FontWeight.ExtraBold
                } else {
                    FontWeight.SemiBold
                },
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(NovaColors.accentGradient),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Check, contentDescription = stringResource(R.string.a11y_selected),
                    tint = Color.White, modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}


/**
 * Premium dialog system (v1.2.101, Mohammed: no plain UI anywhere):
 * ONE shell for every dialog in the app — opaque Nebula ink gradient
 * surface, aurora rim, gradient icon tile (never a bare plain icon),
 * extra-bold title + subtitle, gradient hairline, fitted pill buttons.
 * Replaces every stock Material AlertDialog, whose flat surface and
 * naked square Stop icon read plain next to the rest of Streamora.
 */
@Composable
fun NovaDialog(
    onDismissRequest: () -> Unit,
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    danger: Boolean = false,
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(30.dp)
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .popEntrance()
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .shadow(20.dp, shape, clip = false)
                .clip(shape)
                .background(
                    if (dark) Brush.verticalGradient(
                        listOf(Color(0xFF17142E), NovaColors.InkRaised, Color(0xFF070A18)),
                    ) else Brush.verticalGradient(
                        listOf(NovaColors.lightSurface, NovaColors.lightSurfaceVariant),
                    ),
                )
                .border(1.2.dp, NovaColors.auroraRim, shape)
                .padding(22.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .shadow(10.dp, RoundedCornerShape(17.dp), clip = false)
                            .clip(RoundedCornerShape(17.dp))
                            .background(
                                if (danger) Brush.linearGradient(
                                    listOf(Color(0xFF8E2DE2), Color(0xFFFF416C)),
                                ) else NovaColors.accentGradientDiagonal,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            icon, contentDescription = null,
                            tint = Color.White, modifier = Modifier.size(27.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                        )
                        if (subtitle.isNotBlank()) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = NovaColors.Magenta,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient),
                )
                Spacer(Modifier.height(14.dp))
                content()
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { buttons() }
            }
        }
    }
}

/** Body text inside [NovaDialog]: readable, never plain-grey. */
@Composable
fun NovaDialogText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.15f,
    )
}

/** Destructive gradient pill (delete/clear) matching GradientButton. */
@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    // Downloads approved low pill (v1.2.169): 36dp there,
    // default 50dp everywhere else unchanged.
    minHeight: Dp = 50.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .shadow(6.dp, shape, clip = false)
            .clip(shape)
            .background(
                if (enabled) Brush.horizontalGradient(
                    listOf(Color(0xFF8E2DE2), Color(0xFFFF416C)),
                ) else Brush.horizontalGradient(
                    listOf(Color.DarkGray, Color.DarkGray),
                ),
            )
            .clickable(
                interactionSource = interaction, indication = null,
                enabled = enabled,
            ) { onClick() }
            .heightIn(min = minHeight)
            .padding(
                horizontal = 12.dp,
                vertical = if (minHeight < 50.dp) 4.dp else 8.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(
                    icon, contentDescription = null, tint = Color.White,
                    modifier = Modifier.size(
                        if (minHeight < 50.dp) 17.dp else 19.dp,
                    ),
                )
                Spacer(Modifier.width(7.dp))
            }
            Text(
                text, color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1, softWrap = false,
            )
        }
    }
}

/** Styled glass text-field colors for dialog fields (no plain fields). */
@Composable
fun novaFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NovaColors.Magenta,
    unfocusedBorderColor = NovaColors.glassBorder,
    focusedLabelColor = NovaColors.Magenta,
    cursorColor = NovaColors.Magenta,
    focusedContainerColor = NovaColors.InkCardSoft.copy(alpha = 0.55f),
    unfocusedContainerColor = NovaColors.InkCardSoft.copy(alpha = 0.35f),
)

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
    // Play upgrade option 2 (Mohammed picked 2026-12-19):
    // deeper, richer accent gradient + soft lifted shadow.
    // Static only — no constant/pulsing animation.
    deepPrimary: Boolean = false,
): Modifier {
    val deepBrush = if (deepPrimary) {
        // Deepen + saturate each accent colour: push the
        // strongest channel up, pull the weakest down, then
        // darken overall so violet/pink/cyan read richer.
        fun Color.deepen(): Color {
            val mx = maxOf(red, green, blue)
            val mn = minOf(red, green, blue)
            fun ch(v: Float): Float {
                val sat = when {
                    v == mx -> (v * 1.08f).coerceAtMost(1f)
                    v == mn -> v * 0.55f
                    else -> v * 0.85f
                }
                return (sat * 0.88f).coerceIn(0f, 1f)
            }
            return Color(ch(red), ch(green), ch(blue), alpha)
        }
        Brush.horizontalGradient(NovaColors.accentColors.map { it.deepen() })
    } else {
        null
    }
    return this
        .then(
            // Approved subtle neon glow (restored v1.2.59):
            // soft coloured shadow blur. The v1.2.58 hard-edged
            // translucent halo rect read as a bad glow ring
            // around every button on device.
            when {
                deepPrimary -> Modifier.shadow(
                    16.dp, shape, clip = false,
                    ambientColor = NovaColors.Magenta.copy(alpha = 0.45f),
                    spotColor = NovaColors.Magenta.copy(alpha = 0.45f),
                )
                neonGlow -> Modifier.shadow(
                    8.dp, shape, clip = false,
                    ambientColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
                    spotColor = NovaColors.auroraGlowColor.copy(alpha = 0.32f),
                )
                else -> if (primary) Modifier.shadow(4.dp, shape, clip = false) else Modifier
            }
        )
        .clip(shape)
        .background(
            when {
                // Primary = theme-pack accent gradient in BOTH
                // designs (v1.2.40: Aurora previously hardcoded
                // violet/blue/teal, so theme packs did nothing).
                deepPrimary && deepBrush != null -> deepBrush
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
    // Detail Play/Resume only: deeper gradient + soft shadow
    // (option 2). Other gradient buttons keep current colours.
    deepGradient: Boolean = false,
    // Downloads approved low pill (v1.2.169): 36dp there,
    // default 50dp everywhere else unchanged.
    minHeight: Dp = 50.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .then(
                if (enabled) Modifier.classicButton(shape, primary = true, deepPrimary = deepGradient)
                else Modifier.clip(shape).background(Color.DarkGray)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
            ) { onClick() }
            .heightIn(min = minHeight)
            .padding(
                horizontal = when {
                    compact -> 6.dp
                    fitText -> 10.dp
                    else -> 20.dp
                },
                vertical = if (minHeight < 50.dp) 4.dp else 8.dp,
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
                            modifier = Modifier.size(
                                if (minHeight < 50.dp) 17.dp else 20.dp,
                            ))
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
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    val dark = LocalNovaDark.current
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .classicButton(shape, dark, neonGlow = neonGlow)
            .clickable(
                interactionSource = interaction, indication = null,
                enabled = enabled,
            ) { onClick() }
            .heightIn(min = if (small) 48.dp else 50.dp) // >=48dp touch target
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
                color = MaterialTheme.colorScheme.onSurface.copy(
                    alpha = if (enabled) 1f else 0.45f,
                ),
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

/**
 * See-all pill (v1.2.139): small stylish shape hugging the word —
 * the old GlassButton was a tall 48dp pill dwarfing the section
 * title. Visual pill wraps the label tightly (12dp sides, 6dp
 * top/bottom) with a subtle aurora rim; the touch target stays
 * 48dp tall around it. Existing pressBounce only.
 */
@Composable
fun SeeAllButton(onClick: () -> Unit, modifier: Modifier = Modifier) =
    SectionPillButton("See all ›", "See all", onClick, modifier)

/**
 * Clear-all pill: identical small stylish shape to See all
 * (Mohammed: Clear all like See all, minimal, all rows) --
 * the old GlassButton circle dwarfed the section title.
 */
@Composable
fun ClearAllButton(onClick: () -> Unit, modifier: Modifier = Modifier) =
    SectionPillButton("Clear all", "Clear all", onClick, modifier)

@Composable
private fun SectionPillButton(
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressBounce(interaction, 0.94f)
            .semantics {
                role = Role.Button
                contentDescription = description
            }
            .clickable(interactionSource = interaction, indication = null) {
                onClick()
            }
            .padding(end = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(Color(0xFF1C1E3E).copy(alpha = 0.72f))
                .border(1.dp, NovaColors.auroraRim, shape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Quality picker shape (replaces the old Versions chip text):
 * clear "Quality" label + copy count on the left, the CURRENT
 * selected quality in gradient + chevron on the right, so it
 * reads as a picker at a glance. Same glass/aurora-rim family
 * as See all / Clear all. Opens the existing Versions picker.
 */
@Composable
fun QualityPickerButton(
    currentQuality: String,
    copies: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .pressBounce(interaction, 0.97f)
            .semantics {
                role = Role.Button
                contentDescription =
                    "Quality, currently $currentQuality, " +
                        "$copies copies. Tap to change"
            }
            .clip(shape)
            .background(Color(0xFF1C1E3E).copy(alpha = 0.72f))
            .border(1.dp, NovaColors.auroraRim, shape)
            .clickable(
                interactionSource = interaction, indication = null,
            ) { onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Quality",
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "$copies copies",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.weight(1f))
        Text(
            currentQuality,
            style = MaterialTheme.typography.labelLarge.copy(
                brush = NovaColors.accentGradient,
            ),
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            "›",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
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
    // Accessibility (backlog D): touch target is at least 48dp
    // even when the visual circle is smaller (44dp default); the
    // label + button role live on the target, not the icon, so
    // TalkBack announces one button instead of an unlabelled tap.
    Box(
        modifier = modifier
            .size(maxOf(size, 48.dp))
            .pressBounce(interaction, 0.88f)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.size(size).classicCircle(neonGlow),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint,
                modifier = Modifier.size(iconSize))
        }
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
 * Meta text (year · genres · duration) on ONE row only: the font
 * shrinks to fit the allocated width, never wraps to a second row
 * and never ellipsizes the genre away (Mohammed, v1.2.121).
 */
@Composable
fun OneRowShrinkText(
    text: String,
    color: Color,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val availablePx = with(density) { maxWidth.toPx() }
        val measuredPx = remember(text, style, density.fontScale) {
            measurer.measure(text, style, maxLines = 1, softWrap = false)
                .size.width
        }
        val scale = if (measuredPx > 0 && availablePx > 0) {
            (availablePx * 0.99f / measuredPx).coerceIn(0.55f, 1f)
        } else 1f
        Text(
            text,
            color = color,
            style = style.copy(fontSize = style.fontSize * scale),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
        )
    }
}


/**
 * Rating badge for movie/series cards: gold "IMDb 8.0" when Cinemeta
 * resolves; otherwise "TMDB 6.8" (TMDB brand navy/cyan) once the TMDB
 * rating resolves. Server rating is never shown (v1.2.23).
 */
@Composable
fun ImdbRatingBadge(item: StreamItem, modifier: Modifier = Modifier) {
    if (item.type == ContentType.LIVE) return
    // Keys built once per card (v1.2.57): cacheKey() normalizes the
    // title; derivedStateOf x2 + an unconditional delay coroutine
    // per card was scroll churn. Direct snapshot-map reads below
    // recompose only this badge when ITS entry lands.
    // TMDB key is defined as the IMDb key; compute once.
    val imdbKey = remember(item.type, item.name) { ImdbRatings.cacheKey(item) }
    val tmdbKey = imdbKey
    val imdbRaw = ImdbRatings.resolved[imdbKey]
    val tmdbRaw = TmdbRatings.resolved[tmdbKey]
    // Low-vote guard: > 9.5 averages are a handful of votes (Fight
    // for My Way 2026 showed TMDB 10.0 from 1 vote); exactly 9.5
    // is real (Breaking Bad) and shows (v1.2.119).
    val imdb = remember(imdbRaw) {
        imdbRaw?.takeUnless { it.startsWith("!") }
            ?.substringBefore('|')?.toDoubleOrNull()
            ?.takeIf { TmdbRatings.plausible(it) }
    }
    val tmdb = remember(tmdbRaw) {
        tmdbRaw?.takeUnless { it.startsWith("!") }
            ?.substringBefore('|')?.toDoubleOrNull()
            ?.takeIf { TmdbRatings.plausible(it) }
    }
    // Only cards with no cached answer get a resolve effect;
    // known hits/misses compose with zero effects.
    // Also resolve when the TMDB hit is old-format (rating only,
    // no genre segment) and IMDb gave no rating: that refetch
    // backfills TMDB genres so Featured/detail meta can show
    // them (Bad Day 2026, v1.2.121).
    if (imdbRaw == null || (imdb != null && imdbRaw.count { it == '|' } < 2) ||
        (imdb == null && (tmdbRaw == null ||
            (!tmdbRaw.startsWith("!") && '|' !in tmdbRaw)))) {
        LaunchedEffect(imdbKey) {
            // Chips instant (v1.2.122), posters first (v1.2.123):
            // prefetch covers most titles before they scroll into
            // view; anything still unknown resolves as soon as
            // poster loading settles (capped, so a slow poster
            // never blocks its chip for long). Scrolling away
            // cancels before any network fires.
            // No forcing cap (v1.2.135): the old 800ms cap fired
            // rating requests DURING poster loading/scrolling
            // anyway. Prefetch-ahead covers most chips; a still-
            // unknown chip resolves the moment the screen settles
            // (effect cancels if the card scrolls away first).
            com.neo.novastream.data.BackgroundWorkGate.awaitIdle()
            ImdbRatings.resolve(item)
            if (ImdbRatings.ratingFor(item) == null) TmdbRatings.resolve(item)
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
                // Never wrap/squeeze: in a tight row the badge
                // must keep its full pill width (Search cards
                // squeezed it into a yellow blob, v1.2.146).
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.width(3.dp))
            Text(
                remember(imdb) { "%.1f".format(java.util.Locale.US, imdb) },
                color = Color.Black,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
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
                maxLines = 1,
                softWrap = false,
            )
            Spacer(Modifier.width(3.dp))
            Text(
                remember(tmdb) { "%.1f".format(java.util.Locale.US, tmdb) },
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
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
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            "LIVE",
            color = Color.White,
            // One line always (v1.2.215): on 3-column Live
            // cards the heart reserve left too little width
            // and "LIVE" wrapped to "LIV / E".
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = MaterialTheme.typography.labelSmall.fontSize * 0.8f,
                letterSpacing = 0.sp,
            ),
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Poster badge ("NEW" / "NEW EP"): same pill shape as
 * WatchedBadge, accent gradient so it reads as fresh, not watched.
 * Static — no animation added.
 */
@Composable
fun NewBadge(label: String, modifier: Modifier = Modifier) {
    val longLabel = label.length > 3
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(NovaColors.accentGradient)
            .padding(
                horizontal = if (longLabel) 6.dp else 8.dp,
                vertical = 3.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Fixed two sizes (perf pass): no BoxWithConstraints or
        // text measurer on every poster card. Only two labels
        // exist — "NEW" at full labelSmall and "NEW EP"
        // (Mohammed's approved Option A, v1.2.167) smaller.
        // v1.2.181: 0.8x still clipped to "NEW E" on his
        // 3-column GT 6 cards — the heart reserve left less
        // width than the text + 16dp padding needed. 0.72x
        // font, no letter-spacing and 6dp side padding fit
        // the full label inside that reserve with a clear
        // heart gap. Line height stays labelSmall's, so pill
        // height is identical for both labels.
        val badgeStyle = MaterialTheme.typography.labelSmall
        Text(
            label,
            color = Color.White,
            style = if (longLabel) {
                badgeStyle.copy(
                    fontSize = badgeStyle.fontSize * 0.72f,
                    letterSpacing = 0.sp,
                )
            } else {
                badgeStyle
            },
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            softWrap = false,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** Category / filter chip: gradient when selected, glass otherwise. */
@Composable
fun WatchedBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xFF047857)) // white text 5.48:1 (was 059669 @0.9, ~3.4:1)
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

private val chipMeasureCache: MutableMap<String, Int> =
    java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Int>(128, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, Int>,
            ) = size > 600
        }
    )

@Composable
fun NovaChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    neonGlow: Boolean = false,
    // Weighted detail-action chips fill their share; ordinary
    // chips wrap their label. Explicit because a wrap chip must
    // never fillMaxWidth inside a horizontal-scroll row.
    fillWidth: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(50)
    // Selected pop: chip springs up when it becomes the chosen one.
    val pop = remember { Animatable(1f) }
    var chipFirst by remember { mutableStateOf(true) }
    var chipPopping by remember { mutableStateOf(false) }
    LaunchedEffect(selected) {
        if (chipFirst) {
            chipFirst = false
        } else if (selected && AnimationPrefs.bouncy) {
            chipPopping = true
            pop.snapTo(0.62f)
            pop.animateTo(1f, AnimationPrefs.popSpec())
            chipPopping = false
        }
    }
    // Fitting (screenshots 2026-12-14): short labels ("Dark",
    // "Nova", "Live") rendered as near-circles — 48dp tall with
    // only 10dp side padding. Now a proper pill: 48dp touch
    // target, 42dp visual height, 18dp side padding, label
    // optically centered. Animation unchanged.
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .then(if (chipPopping) Modifier.graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                translationY = (1f - pop.value) * 42f
                rotationZ = (pop.value - 1f) * 24f
            } else Modifier)
            .pressBounce(interaction, 0.92f)
            .semantics {
                role = Role.Tab
                this.selected = selected
            }
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = 42.dp)
                .classicButton(shape, dark, primary = selected, neonGlow = neonGlow)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Fit-to-width (v1.2.39): "Mark watched" was clipped in
            // its weighted share. Shrink the label, never cut it.
            val chipStyle = MaterialTheme.typography.labelLarge
            BoxWithConstraints(contentAlignment = Alignment.Center) {
                val measurer = rememberTextMeasurer()
                val density = LocalDensity.current
                val availablePx = with(density) { maxWidth.toPx() }
                val measuredPx = remember(label, chipStyle, density.fontScale) {
                    val cacheKey = "$label|${chipStyle.fontSize.value}|${density.fontScale}"
                    chipMeasureCache[cacheKey] ?: measurer.measure(
                        label, chipStyle, maxLines = 1, softWrap = false,
                    ).size.width.also { chipMeasureCache[cacheKey] = it }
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
}

/** Glass search field with rounded pill shape. */
@Composable
fun NovaSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailingContent: (@Composable () -> Unit)? = null,
    onSearch: (() -> Unit)? = null,
    gradientBorder: Boolean = false,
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
                // Approved Search fitting: placeholder is always one
                // line, never wraps inside the pill.
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            Icon(
                Icons.Filled.Search, contentDescription = null,
                tint = when {
                    gradientBorder && dark -> NovaColors.Cyan
                    dark -> NovaColors.TextSecondary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
        trailingIcon = trailingContent,
        singleLine = true,
        shape = RoundedCornerShape(50),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
            onSearch = { onSearch?.invoke() },
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = if (dark) Color.White.copy(alpha = 0.08f) else NovaColors.lightSurface,
            unfocusedContainerColor = if (dark) Color.White.copy(alpha = 0.05f) else NovaColors.lightSurface,
            focusedBorderColor = if (gradientBorder) Color.Transparent else NovaColors.Violet,
            unfocusedBorderColor = when {
                gradientBorder -> Color.Transparent
                dark -> NovaColors.glassBorderSoft
                else -> NovaColors.lightOutlineVariant
            },
            focusedTextColor = if (dark) Color.White else MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = if (dark) Color.White else MaterialTheme.colorScheme.onSurface,
            cursorColor = NovaColors.Magenta,
        ),
        modifier = modifier.then(
            if (gradientBorder) {
                Modifier.border(
                    1.5.dp,
                    Brush.horizontalGradient(
                        listOf(NovaColors.Cyan, NovaColors.Violet, NovaColors.Magenta),
                    ),
                    RoundedCornerShape(50),
                )
            } else Modifier
        ),
    )
}

// ------------------------------------------------------------ poster art

/** Shimmering skeleton placeholder while the catalog loads. */
/**
 * One shared shimmer clock (v1.2.106 audit): every ShimmerBox reads
 * the same phase instead of running its own infinite transition, so
 * concurrent placeholder animations are capped at one no matter how
 * many cards are loading. Refcounted; stops when none are composed.
 */
object ShimmerClock {
    var shift by androidx.compose.runtime.mutableFloatStateOf(-400f)
    var refs by mutableIntStateOf(0)
}

/** Single root clock: a per-box `refs == 1` effect cancelled itself
 *  as soon as a second placeholder mounted, freezing all shimmer. */
@Composable
fun ShimmerClockHost() {
    val active = ShimmerClock.refs > 0
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val anim = Animatable(-400f)
        while (true) {
            anim.snapTo(-400f)
            anim.animateTo(900f, tween(durationMillis = 1200)) {
                ShimmerClock.shift = value
            }
        }
    }
}

@Composable
fun ShimmerBox(modifier: Modifier = Modifier) {
    androidx.compose.runtime.DisposableEffect(Unit) {
        ShimmerClock.refs++
        onDispose { ShimmerClock.refs-- }
    }
    val dark = LocalNovaDark.current
    val base = if (dark) MaterialTheme.colorScheme.surfaceContainer else NovaColors.lightSurfaceVariant
    val highlight = if (dark) MaterialTheme.colorScheme.surfaceContainerHigh else Color.White
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            // Read phase in draw, not composition: no per-frame
            // recomposition of every placeholder.
            .drawBehind {
                val shift = ShimmerClock.shift
                drawRect(
                    Brush.horizontalGradient(
                        colors = listOf(base, highlight, base),
                        startX = shift,
                        endX = shift + 500f,
                    )
                )
            }
    )
}

/**
 * Poster / channel-logo art. Falls back to a cinematic gradient with the
 * title initial when the server gives no (or a broken) image.
 * Live logos are fitted (never cropped); posters fill the frame.
 */
/** Reserved poster aspects by URL so masonry cards don't jump on load. */
object PosterAspects {
    // Plain bounded LRU: snapshot-state writes invalidated cards,
    // but an unbounded map retained an entry per poster seen.
    val byUrl: MutableMap<String, Float> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Float>(256, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, Float>,
            ) = size > 500
        }
    )
}

@Composable
fun PosterImage(
    url: String,
    type: ContentType,
    modifier: Modifier = Modifier,
    title: String = "",
    fitLogo: Boolean = false,
    naturalAspect: Boolean = false,
    thumb: Boolean = false,
    // Poster cards: blank/dead server art resolves fetched
    // metadata art instead of initials ("TL") placeholder.
    // fallbackItem carries the real title/type/release year so
    // the exact-title + year guard and detail cache key match.
    fallbackArt: Boolean = false,
    fallbackItem: StreamItem? = null,
) {
    val isLive = type == ContentType.LIVE || fitLogo
    var serverFailed by remember(url, title) { mutableStateOf(false) }
    var failedFallbackUrls by remember(url, title, fallbackItem) {
        mutableStateOf<Set<String>>(emptySet())
    }
    // Channel logo resolver: server icon first; on missing/error, the
    // iptv-org/Wikidata logo; monogram art as the final fallback.
    if (isLive && title.isNotBlank() && (url.isBlank() || serverFailed)) {
        LaunchedEffect(title) {
            // Logo lookup is background work: never compete
            // with a Live fling (cached logos paint instantly).
            com.neo.novastream.data.BackgroundWorkGate
                .awaitNotScrolling()
            ChannelLogos.resolve(title)
        }
    }
    // Direct snapshot read (v1.2.219): remember(title) cached
    // the empty pre-resolve logo forever for that slot.
    val resolvedLogo = if (isLive && title.isNotBlank()) {
        ChannelLogos.logoFor(title)
    } else ""
    val fallbackProbe = if (fallbackArt && !isLive &&
        title.isNotBlank()
    ) {
        remember(title, type, fallbackItem) {
            fallbackItem ?: StreamItem(id = "", name = title, type = type)
        }
    } else null
    val probe = fallbackProbe
    val fallbackNeeded = probe != null &&
        (url.isBlank() || serverFailed)
    // Cache-first: art fetched on the detail page (or an earlier
    // grid visit) paints immediately with no network. Only a
    // visible card whose server poster is blank/dead and whose
    // cache has no usable art/fresh miss schedules a resolve.
    // Remembered (v1.2.218): artFor scans year variants for
    // year-less titles; recomputing it on every recompose of
    // a blank-poster card was main-thread scroll work. Size
    // key re-runs it when a new art entry lands.
    val fetchedArt = if (fallbackNeeded) {
        val artCacheSize =
            com.neo.novastream.data.BackdropArt.resolved.size
        remember(probe, artCacheSize) {
            com.neo.novastream.data.BackdropArt.artFor(probe!!)
        }
    } else com.neo.novastream.data.BackdropArt.Art()
    if (fallbackNeeded &&
        com.neo.novastream.data.BackdropArt.needsResolve(probe!!, fetchedArt)
    ) {
        LaunchedEffect(probe, serverFailed) {
            // Posters win: metadata fallback waits for scrolling
            // and visible poster downloads to settle. Leaving the
            // lazy window cancels before network fires; BackdropArt
            // dedupes repeats and caps concurrency at four.
            com.neo.novastream.data.BackgroundWorkGate.awaitIdle()
            com.neo.novastream.data.BackdropArt.resolve(probe)
        }
    }
    val fallbackUrl = if (fallbackNeeded) {
        com.neo.novastream.data.BackdropArt.fallbackUrl(
            art = fetchedArt,
            serverBackdrop = probe!!.backdrop,
            failedUrls = failedFallbackUrls +
                if (serverFailed) setOf(url) else emptySet(),
        )
    } else ""
    val effectiveUrl = when {
        url.isNotBlank() && !serverFailed -> url
        resolvedLogo.isNotBlank() -> resolvedLogo
        else -> fallbackUrl
    }
    val wideFallback = effectiveUrl.isNotBlank() &&
        effectiveUrl != fetchedArt.poster &&
        (effectiveUrl == fetchedArt.backdrop ||
            effectiveUrl == probe?.backdrop)
    // Locked for this composition (v1.2.218): applying the
    // loaded aspect on a later recompose changed masonry
    // item height mid-scroll and re-balanced lanes (small
    // stutter). First-frame aspect wins; poster stays full
    // Fit, never cropped. Corrections apply on re-entry.
    val reservedAspect = remember(effectiveUrl, wideFallback) {
        PosterAspects.byUrl[effectiveUrl]
            ?: if (wideFallback) 16f / 9f else 2f / 3f
    }
    // Smoothness-first fallback (v1.2.210): v1.2.198 composed
    // full title art (icon + up to 4 text lines) under EVERY
    // loading poster and kept the gradient under loaded art —
    // per-card composition/layout/overdraw during scroll.
    // Cached art paints with no fallback at all; uncached art
    // shows only the cheap gradient first, title art after
    // 450ms if still loading (blank/broken: immediately), and
    // no gradient remains under a loaded poster.
    val posterContext = LocalContext.current
    val posterDensity = LocalDensity.current.density
    // Explicit memory-cache key (v1.2.217): the bare-URL probe
    // never matched Coil's size-extras storage key, so even
    // memory-cached posters composed gradient + 450ms timer +
    // onSuccess recomposition on every entering card.
    val posterDecode = remember(
        effectiveUrl, fitLogo, thumb, DataSaverPrefs.enabled,
        posterDensity,
    ) {
        com.neo.novastream.data.PosterDecodeSize.grid(
            posterDensity, thumb, fitLogo, DataSaverPrefs.enabled,
        )
    }
    val posterCacheKey =
        "$effectiveUrl|${posterDecode.first}x${posterDecode.second}"
    var artLoaded by remember(posterCacheKey) {
        mutableStateOf(
            effectiveUrl.isNotBlank() && runCatching {
                coil3.SingletonImageLoader.get(posterContext)
                    .memoryCache?.get(
                        coil3.memory.MemoryCache.Key(posterCacheKey),
                    ) != null
            }.getOrDefault(false),
        )
    }
    var showTitleArt by remember(effectiveUrl) {
        mutableStateOf(effectiveUrl.isBlank())
    }
    LaunchedEffect(effectiveUrl, artLoaded, serverFailed) {
        if (!artLoaded && effectiveUrl.isNotBlank() && !showTitleArt) {
            kotlinx.coroutines.delay(450)
            if (!artLoaded) showTitleArt = true
        }
    }
    Box(
        modifier = modifier
            .then(
                if (naturalAspect) Modifier.aspectRatio(reservedAspect)
                else Modifier
            )
            .then(
                if (artLoaded) Modifier
                else Modifier.background(
                    NovaColors.posterGradient(title.ifBlank { url }),
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!artLoaded && (showTitleArt || effectiveUrl.isBlank())) {
            MonogramArt(title = title, type = type)
        }
        if (effectiveUrl.isNotBlank()) {
            val context = LocalContext.current
            val request = remember(posterCacheKey) {
                ImageRequest.Builder(context)
                    .data(effectiveUrl)
                    .size(posterDecode.first, posterDecode.second)
                    .crossfade(false)
                    .memoryCacheKey(posterCacheKey)
                    .placeholderMemoryCacheKey(posterCacheKey)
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
                placeholder = TransparentPainter,
                error = TransparentPainter,
                onError = {
                    if (effectiveUrl == url && url.isNotBlank() &&
                        !serverFailed
                    ) {
                        serverFailed = true
                    } else if (effectiveUrl.isNotBlank()) {
                        // Dead fetched poster advances to wide art;
                        // dead wide art then falls to initials.
                        failedFallbackUrls =
                            failedFallbackUrls + effectiveUrl
                    }
                },
                onSuccess = { result ->
                    artLoaded = true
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
 * Detail-hero layout prediction (v1.2.172, Mohammed-approved
 * preview): wide-only art — a landscape backdrop fallback with
 * no portrait poster (True Love in Disguise) — gets a
 * full-width banner below the back button instead of the small
 * 52% poster box. Predicted from the same poster-first
 * candidate order [WideArtImage] uses, so the banner aspect is
 * reserved on the first frame: a known loaded aspect wins,
 * then the first candidate's kind (backdrop = wide, poster =
 * portrait). No candidate yet while a metadata fetch is
 * pending reserves the wide banner, so a backdrop landing
 * does not expand/jump the header; a definitive miss with no
 * art predicts portrait, keeping the monogram as before.
 * The actual loaded/broken candidate still reports back via
 * [WideArtImage]'s onWideArtChanged, which overrides this.
 */
fun detailHeroPredictedWideBanner(
    icon: String,
    backdrop: String,
    fetchedPoster: String,
    fetchedBackdrop: String,
    fetchPending: Boolean,
    knownAspects: Map<String, Float>,
): Boolean {
    val candidates = listOf(
        icon to (2f / 3f),
        fetchedPoster to (2f / 3f),
        backdrop to (16f / 9f),
        fetchedBackdrop to (16f / 9f),
    ).map { (url, aspect) -> url.trim() to aspect }
        .filter { it.first.isNotBlank() }
        .distinctBy { it.first }
    val first = candidates.firstOrNull() ?: return fetchPending
    knownAspects[first.first]?.let { return it > 1.2f }
    return first.second > 1.2f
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
 *
 * [stableWideAspect] (Featured hero, v1.2.93): the container is
 * locked to 16:9 from the FIRST frame. Without it, a title whose
 * server art is only a portrait poster opened as a huge 2:3 card,
 * then shrank to the small wide card when the fetched TMDB backdrop
 * arrived and swapped the candidate (Mohammed's Street Fighter
 * screenshots). With it, the poster is Fit inside the wide box
 * (full art, no crop) until the backdrop lands in the same box —
 * the card size never jumps. Detail page keeps natural aspect.
 */
@Composable
fun WideArtImage(
    item: StreamItem,
    modifier: Modifier = Modifier,
    posterFirst: Boolean = false,
    stableWideAspect: Boolean = false,
    // Detail hero only: reports whether the art actually
    // showing is wide (>1.2 aspect), or null when no candidate
    // exists yet (fetch pending / monogram), so the header can
    // size the banner vs the small poster box. Featured passes
    // nothing and is unchanged.
    onWideArtChanged: ((Boolean?) -> Unit)? = null,
) {
    // Only fetch TMDB art when the primary art is actually missing.
    // v1.2.25 resolved unconditionally: every Featured page + detail
    // fired a network search, persisted the whole cache, then swapped
    // candidates and relaid out the hero mid-scroll (lag, v1.2.28).
    val needFetch = if (posterFirst) item.icon.isBlank()
        else item.backdrop.isBlank()
    LaunchedEffect(item.id, item.type, needFetch) {
        if (needFetch) {
            com.neo.novastream.data.BackgroundWorkGate
                .awaitNotScrolling()
            com.neo.novastream.data.BackdropArt.resolve(item)
        }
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
    // Broken provider art: once every candidate failed, resolve
    // fetched art even though icon was non-blank.
    LaunchedEffect(index, candidates.size) {
        if (candidates.isNotEmpty() && index >= candidates.size) {
            com.neo.novastream.data.BackgroundWorkGate
                .awaitNotScrolling()
            com.neo.novastream.data.BackdropArt.resolve(item)
        }
    }
    var aspect by remember(current?.first) {
        mutableStateOf(
            current?.let { PosterAspects.byUrl[it.first] } ?: current?.second
                ?: (16f / 9f)
        )
    }
    // Report the showing art's shape to the detail header:
    // candidate kind first (backdrop reserves wide on frame
    // one), corrected by the loaded intrinsic aspect, and
    // advanced when a broken poster falls through to a
    // backdrop. Null = no candidate yet, header keeps its
    // prediction instead of collapsing the reserved banner.
    LaunchedEffect(current?.first, aspect, stableWideAspect) {
        onWideArtChanged?.invoke(
            current?.let {
                (if (stableWideAspect) 16f / 9f else aspect) > 1.2f
            }
        )
    }
    val heroContext = LocalContext.current
    val heroWide = current != null &&
        (current.second >= 1f || aspect > 1.2f)
    val heroDensity = LocalDensity.current.density
    val heroDecode = remember(current?.first, heroWide, heroDensity) {
        com.neo.novastream.data.PosterDecodeSize.hero(
            heroDensity, heroWide,
        )
    }
    val heroCacheKey = current?.let {
        "${it.first}|${heroDecode.first}x${heroDecode.second}"
    }.orEmpty()
    var heroLoaded by remember(heroCacheKey) {
        mutableStateOf(
            current != null && runCatching {
                coil3.SingletonImageLoader.get(heroContext)
                    .memoryCache?.get(
                        coil3.memory.MemoryCache.Key(heroCacheKey),
                    ) != null
            }.getOrDefault(false),
        )
    }
    var showHeroTitleArt by remember(current?.first) {
        mutableStateOf(current == null)
    }
    LaunchedEffect(current?.first, heroLoaded) {
        if (!heroLoaded && current != null && !showHeroTitleArt) {
            kotlinx.coroutines.delay(450)
            if (!heroLoaded) showHeroTitleArt = true
        }
    }
    Box(
        modifier = modifier
            .aspectRatio(
                if (stableWideAspect) 16f / 9f
                else aspect.coerceIn(0.5f, 2.4f)
            )
            .then(
                if (heroLoaded) Modifier
                else Modifier.background(
                    NovaColors.posterGradient(
                        item.name.ifBlank { item.icon },
                    ),
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!heroLoaded && (showHeroTitleArt || current == null)) {
            MonogramArt(title = item.name, type = item.type)
        }
        if (current != null) {
            val context = LocalContext.current
            // Decode at display size, not 1280x1280: detail poster is
            // ~52% of screen width, hero backdrop ~full width 16:9.
            // A server "poster" that is actually wide art also
            // decodes at banner size once its aspect is known.
            val request = remember(heroCacheKey) {
                ImageRequest.Builder(context)
                    .data(current.first)
                    .size(heroDecode.first, heroDecode.second)
                    .crossfade(false)
                    .memoryCacheKey(heroCacheKey)
                    .placeholderMemoryCacheKey(heroCacheKey)
                    .allowHardware(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                // Full art, never cropped; container matches its
                // aspect, so no bars either.
                contentScale = ContentScale.Fit,
                placeholder = TransparentPainter,
                error = TransparentPainter,
                onError = { index += 1 },
                onSuccess = { result ->
                    heroLoaded = true
                    val size = result.painter.intrinsicSize
                    if (size.width > 0 && size.height > 0 &&
                        size.width.isFinite() && size.height.isFinite()
                    ) {
                        val real = size.width / size.height
                        PosterAspects.byUrl[current.first] = real
                        // Stable-wide hero: never relayout to the
                        // intrinsic aspect — size is fixed 16:9.
                        if (!stableWideAspect &&
                            kotlin.math.abs(real - aspect) > 0.02f
                        ) aspect = real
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
    val isLiveArt = type == ContentType.LIVE
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxSize().padding(
            start = 12.dp, end = 12.dp,
            top = if (isLiveArt) 40.dp else 12.dp,
            bottom = if (isLiveArt) 8.dp else 12.dp,
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.75f),
            modifier = Modifier.size(if (isLiveArt) 22.dp else 28.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            (if (isLiveArt) cleanLiveChannelName(title) else title.trim())
                .ifBlank { initials },
            color = Color.White,
            style = if (isLiveArt) {
                MaterialTheme.typography.titleSmall
            } else {
                MaterialTheme.typography.titleMedium
            },
            fontWeight = FontWeight.ExtraBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = if (isLiveArt) 2 else 4,
            overflow = TextOverflow.Ellipsis,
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
            .clip(CircleShape)
            // Gradient + initials ALWAYS under the photo
            // (restored v1.2.59): v1.2.58 dropped them when a
            // photo URL existed, so a slow/failed director
            // photo rendered as an empty circle.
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
        var photoLoaded by remember(photoUrl) {
            mutableStateOf(false)
        }
        if (!photoLoaded) Text(
            initials,
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            style = if (size >= 96.dp) MaterialTheme.typography.headlineMedium
            else MaterialTheme.typography.titleMedium,
        )
        if (photoUrl.isNotBlank()) {
            val context = LocalContext.current
            val density = LocalDensity.current.density
            val request = remember(photoUrl, density, size) {
                val decode = com.neo.novastream.data.PosterDecodeSize.castPhoto(density, size.value)
                ImageRequest.Builder(context)
                    .data(photoUrl)
                    .size(decode, decode)
                    .crossfade(250)
                    .memoryCacheKey("$photoUrl|${decode}x$decode")
                    .placeholderMemoryCacheKey(
                        "$photoUrl|${decode}x$decode"
                    )
                    .allowHardware(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                placeholder = TransparentPainter,
                error = TransparentPainter,
                onSuccess = { photoLoaded = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Set by NovaApp; cards prefetch detail (plot) on press, and
 *  series episodes after a 500ms dwell (v1.2.134, bounded queue
 *  in the ViewModel so scrolling never storms the panel). */
object DetailPrefetcher {
    @Volatile var handler: ((StreamItem, Boolean) -> Unit)? = null
}

// ------------------------------------------------------------ item cards

private val CardShape20 = RoundedCornerShape(20.dp)
private val PillShape = RoundedCornerShape(50)
private val CardTransformOrigin =
    androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.85f)
private val TransparentPainter = ColorPainter(Color.Transparent)

/**
 * Shared card dismiss (X) button (v1.2.64): one consistent look for
 * Recently Watched and Continue Watching — 36dp dark circle, white
 * border, X centered, placed inside the poster's top-start corner
 * by the caller (opposite the heart), never clipped by the card.
 */
@Composable
fun DismissXButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 48dp touch target around the unchanged 36dp visual circle.
    Box(
        modifier = modifier
            .size(48.dp)
            .semantics {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

/**
 * Readable Live channel name (v1.2.215): providers prefix
 * channels with decoration ("---\u2022\u2605| NFL...") that ate
 * the whole card width and truncated the real name. Strip
 * leading/trailing separator decoration for display only;
 * the full server name stays in semantics/detail/search.
 */
fun cleanLiveChannelName(name: String): String {
    val cleaned = name.trim()
        .trimStart('-', '\u2022', '\u2605', '|', '_', '=', '~', ' ', '\t')
        .trimEnd('-', '\u2022', '\u2605', '|', '_', '=', '~', ' ', '\t')
        .trim()
    return cleaned.ifBlank { name.trim() }
}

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
    animateEntrance: Boolean = true,
    // "NEW" / "NEW EP" pill + Versions count pill.
    // Defaults keep every existing card pixel-identical.
    badgeLabel: String? = null,
    versionsCount: Int = 0,
    onVersionsClick: (() -> Unit)? = null,
    // Top 10 rank (1-10): rendered beside the title in the text
    // area below the poster, so it never covers poster art or the
    // rating chip in the meta row.
    rank: Int? = null,
    showFavorite: Boolean = true,
) {
    var showRemoveMenu by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val dark = LocalNovaDark.current
    val shape = CardShape20
    val isLive = item.type == ContentType.LIVE
    val displayName = remember(item.name, isLive) {
        if (isLive) cleanLiveChannelName(item.name) else item.name
    }
    CardMotionBox(
        index = index,
        interaction = interaction,
        item = item,
        pressedScale = 0.94f,
        animateEntrance = animateEntrance,
        modifier = modifier
            .clip(shape)
            .then(
                when {
                    dark && DesignPrefs.aurora ->
                        Modifier.background(NovaColors.auroraCardBrush(item.name))
                    dark -> Modifier.background(
                        MaterialTheme.colorScheme.surfaceContainer
                    )
                    else -> Modifier.background(NovaColors.lightSurface)
                }
            )
            .then(
                if (dark && DesignPrefs.aurora) {
                    Modifier.border(1.dp, NovaColors.auroraRimBrush(item.name), shape)
                } else {
                    Modifier.border(
                        1.dp,
                        if (dark) NovaColors.glassBorderSoft else NovaColors.lightOutlineVariant,
                        shape,
                    )
                }
            )
            .semantics {
                contentDescription = buildString {
                    append(item.name)
                    append(", ")
                    append(
                        when (item.type) {
                            ContentType.LIVE -> "Live channel"
                            ContentType.VOD -> "Movie"
                            ContentType.SERIES -> "Series"
                        },
                    )
                    if (badgeLabel != null) {
                        append(", "); append(badgeLabel)
                    }
                    if (watched) append(", Watched")
                    if (isFavorite) append(", Favorite")
                }
                role = Role.Button
                if (onRemove != null) {
                    onLongClick(label = removeLabel) {
                        showRemoveMenu = true
                        true
                    }
                }
            }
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
                    title = displayName,
                    fitLogo = isLive,
                    naturalAspect = naturalAspect && !isLive,
                    fallbackArt = !isLive,
                    fallbackItem = item,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (naturalAspect && !isLive) Modifier
                            else Modifier.aspectRatio(if (isLive) 4f / 3f else 2f / 3f)
                        ),
                )
                // Approved Option A (v1.2.167): "NEW" and the
                // short "NEW EP" both sit top-start at the same
                // 8dp offset and pill height. The heart's corner
                // is reserved on the end side (50dp: the 42dp
                // visual circle starts 45dp from the edge, so
                // the pill keeps a 5dp gap), and the pill is
                // measured clear of it on 3-column cards.
                // Live/Watched badges stack below in this same
                // column; the remove-X case still drops the
                // column to 50dp exactly as before. Static
                // layout only — animation v2 untouched.
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .padding(
                            start = 8.dp,
                            end = if (isLive) 42.dp else 50.dp,
                            // Clear the dismiss X / heart corner.
                            top = if (onRemove != null) 50.dp else 8.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isLive) LiveBadge()
                    if (badgeLabel != null) NewBadge(badgeLabel)
                    if (watched) WatchedBadge()
                }
                if (versionsCount > 1) {
                    // Versions pill (approved A): anchored tight to
                    // the poster's bottom-start corner.
                    // v1.2.181: the visual pill must sit at the
                    // BOTTOM of its 48dp touch box — centring it
                    // lifted it ~20dp into mid-poster, which is
                    // not the approved preview.
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .wrapContentWidth(Alignment.Start)
                            .padding(
                                start = 2.dp,
                                bottom = 4.dp,
                            )
                            .heightIn(min = 48.dp)
                            .semantics {
                                contentDescription =
                                    "$versionsCount versions of ${item.name}"
                                role = Role.Button
                            }
                            .then(
                                if (onVersionsClick != null) {
                                    Modifier.clickable { onVersionsClick() }
                                } else Modifier
                            ),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(PillShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .border(
                                    1.dp,
                                    Color.White.copy(alpha = 0.22f),
                                    RoundedCornerShape(50),
                                )
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "$versionsCount versions",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                // 48dp labelled touch target; 42dp visual circle.
                if (showFavorite) {
                val favoriteLabel = stringResource(
                    if (isFavorite) R.string.a11y_remove_favorite
                    else R.string.a11y_add_favorite,
                    item.name,
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(48.dp)
                        .semantics {
                            contentDescription = favoriteLabel
                            role = Role.Button
                            selected = isFavorite
                        }
                        .clickable { onToggleFavorite() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isLive) 32.dp else 42.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.42f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        FavoriteHeart(
                            isFavorite,
                            modifier = Modifier.size(if (isLive) 16.dp else 18.dp),
                        )
                    }
                }
                }
                if (onRemove != null) {
                    // Top-start corner, opposite the heart (top-end),
                    // fully inside the card; badges shift below it.
                    DismissXButton(
                        contentDescription = removeLabel,
                        onClick = onRemove,
                        modifier = Modifier.align(Alignment.TopStart),
                    )
                    DropdownMenu(
                        shape = RoundedCornerShape(20.dp),
                        containerColor = NovaColors.InkCard,
                        shadowElevation = 14.dp,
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
                Row(
                    modifier = Modifier.height(if (isLive) 58.dp else 40.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (rank != null) {
                        Box(
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(NovaColors.accentGradient)
                                .border(
                                    1.dp,
                                    Color.White.copy(alpha = 0.35f),
                                    CircleShape,
                                )
                                .semantics {
                                    contentDescription =
                                        "Rank $rank in Top 10 today"
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "$rank",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    Text(
                        displayName,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = if (isLive) {
                            MaterialTheme.typography.titleSmall.copy(
                                lineHeight = 17.sp,
                            )
                        } else {
                            MaterialTheme.typography.titleSmall
                        },
                        fontWeight = FontWeight.Bold,
                        maxLines = if (isLive) 3 else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                val meta = remember(item.releaseDate, item.genre) {
                    listOf(item.releaseDate.take(4), item.genre.substringBefore(",").trim())
                        .filter { it.isNotBlank() }.joinToString(" · ")
                }
                if (!isLive) {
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
    badgeLabel: String? = null,
    versionsCount: Int = 0,
    onVersionsClick: (() -> Unit)? = null,
    animateEntrance: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val isLive = item.type == ContentType.LIVE
    val displayName = remember(item.name, isLive) {
        if (isLive) cleanLiveChannelName(item.name) else item.name
    }
    CardMotionBox(
        index = index,
        interaction = interaction,
        item = item,
        pressedScale = 0.98f,
        animateEntrance = animateEntrance,
        modifier = modifier.fillMaxWidth(),
    ) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        onClick = onClick,
        contentPadding = PaddingValues(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            PosterImage(
                url = item.icon,
                type = item.type,
                title = displayName,
                fitLogo = isLive,
                fallbackArt = !isLive,
                fallbackItem = item,
                modifier = Modifier
                    .size(width = 84.dp, height = 56.dp)
                    .clip(RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    displayName,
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
                    if (badgeLabel != null) NewBadge(badgeLabel)
                    ImdbRatingBadge(item)
                    if (watched) WatchedBadge()
                    if (versionsCount > 1) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .semantics {
                                    contentDescription =
                                        "$versionsCount versions of ${item.name}"
                                    role = Role.Button
                                }
                                .then(
                                    if (onVersionsClick != null) {
                                        Modifier.clickable {
                                            onVersionsClick()
                                        }
                                    } else Modifier
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                    )
                                    .padding(
                                        horizontal = 9.dp, vertical = 4.dp,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$versionsCount versions",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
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
            val favoriteLabel = stringResource(
                if (isFavorite) R.string.a11y_remove_favorite
                else R.string.a11y_add_favorite,
                item.name,
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        contentDescription = favoriteLabel
                        role = Role.Button
                        selected = isFavorite
                    }
                    .clickable { onToggleFavorite() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    FavoriteHeart(isFavorite, modifier = Modifier.size(20.dp), onDark = false)
                }
            }
        }
    }
    }
}

// ------------------------------------------------------------ headers & states

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    topPadding: Dp = 18.dp,
) {
    Row(
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = topPadding, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(50))
                // Same vertical gradient as the Facts tick.
                .background(NovaColors.accentGradientVertical)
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
        initialValue = 0.84f,
        targetValue = 1.14f,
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
                    rotationZ = (pulse - 1f) * 55f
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
            GradientButton(stringResource(R.string.action_retry), onClick = onRetry, icon = Icons.Filled.Refresh)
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

/**
 * Fitted slider (screenshots 2026-12-14): the stock Material3
 * expressive slider rendered a ~45dp vertical-bar thumb and a
 * thick split track that looked distorted in Settings. Same
 * gesture/semantics, premium proportions: 22dp round thumb,
 * 6dp pill track, accent-gradient active portion, step ticks.
 * 48dp touch height preserved by the Slider itself.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NovaSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val inactive = MaterialTheme.colorScheme.surfaceContainerHighest
    // thumb/track slots exist only on the SliderState overload in
    // this Material3; keep state synced with the hoisted value.
    val sliderState = remember(steps, valueRange) {
        SliderState(
            value = value,
            steps = steps,
            trackRange = valueRange,
        )
    }
    LaunchedEffect(value) {
        if (sliderState.value != value) sliderState.value = value
    }
    Slider(
        state = sliderState,
        onValueChange = onValueChange,
        modifier = modifier,
        onValueChangeFinished = onValueChangeFinished,
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = Color.Transparent,
            inactiveTrackColor = Color.Transparent,
            activeTickColor = Color.White.copy(alpha = 0.7f),
            inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant
                .copy(alpha = 0.55f),
        ),
        thumb = {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .shadow(4.dp, CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(2.dp, NovaColors.Magenta, CircleShape),
            )
        },
        track = { state ->
            val fraction = if (state.trackRange.endInclusive > state.trackRange.start) {
                ((state.value - state.trackRange.start) /
                    (state.trackRange.endInclusive - state.trackRange.start))
                    .coerceIn(0f, 1f)
            } else 0f
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(inactive),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient),
                )
                if (state.steps > 0) {
                    for (i in 0..state.steps + 1) {
                        val tickFraction = i.toFloat() / (state.steps + 1)
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .offset(x = (maxWidth - 5.dp) * tickFraction)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (tickFraction <= fraction) {
                                        Color.White.copy(alpha = 0.75f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                            .copy(alpha = 0.55f)
                                    }
                                ),
                        )
                    }
                }
            }
        },
    )
}

/** Compose colour for a stored subtitle colour name. */
fun subtitleComposeColor(name: String): Color = when (name) {
    "Yellow" -> Color.Yellow
    "Cyan" -> Color.Cyan
    "Green" -> Color.Green
    "Pink" -> Color(0xFFFF7AC6)
    else -> Color.White
}

/**
 * Live subtitle-look preview (v1.2.156): a mini cinema stage that
 * re-renders instantly as size/colour/background/bold/outline
 * change, using exactly the same rendering choices as the player
 * overlay. Shown in the player subtitle sheet and in Settings.
 */
@Composable
fun SubtitleStylePreview(
    sizeSp: Int,
    colorName: String,
    background: Boolean,
    bold: Boolean,
    outline: Boolean,
    previewText: String = "هذه ترجمة تجريبية · Subtitle preview",
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(0xFF1B1035),
                        Color(0xFF3B1154),
                        Color(0xFF062A3A),
                    ),
                ),
            )
            .border(
                1.dp, Color.White.copy(alpha = 0.16f),
                RoundedCornerShape(20.dp),
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Text(
            "LIVE PREVIEW",
            color = Color.White.copy(alpha = 0.55f),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.align(Alignment.TopStart),
        )
        Text(
            previewText.ifBlank {
                "هذه ترجمة تجريبية · Subtitle preview"
            },
            color = subtitleComposeColor(colorName),
            fontSize = sizeSp.coerceIn(12, 32).sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge.copy(
                shadow = if (outline) {
                    androidx.compose.ui.graphics.Shadow(
                        color = Color.Black,
                        offset = Offset(1.5f, 1.5f),
                        blurRadius = 3f,
                    )
                } else {
                    null
                },
            ),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (background) {
                        Color.Black.copy(alpha = 0.63f)
                    } else {
                        Color.Transparent
                    },
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

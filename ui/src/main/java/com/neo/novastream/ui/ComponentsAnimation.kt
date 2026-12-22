package com.neo.novastream.ui

import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Constraints
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem

// Animation v2 + press/heart motion, extracted verbatim from
// Components.kt (audit J). Same package; behaviour/design exact.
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
private fun Modifier.onFirstVisible(
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    onVisible: () -> Unit,
): Modifier =
    onGloballyPositioned { coords ->
        // v1.2.221: no root parent-chain walk
        // on every layout frame for every prefetched card;
        // the caller captures the window size once.
        val pos = coords.positionInWindow()
        if (pos.y + coords.size.height > 0 &&
            pos.y < viewportHeightPx &&
            pos.x + coords.size.width > 0 &&
            pos.x < viewportWidthPx
        ) onVisible()
    }

@Composable
private fun rememberViewportPx(): Pair<Int, Int> {
    val config = LocalConfiguration.current
    val density = LocalDensity.current.density
    return remember(
        config.screenWidthDp, config.screenHeightDp, density,
    ) {
        (config.screenWidthDp * density).toInt() to
            (config.screenHeightDp * density).toInt()
    }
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
    val viewport = rememberViewportPx()
    val placedBase = if (placed) this else this.onFirstVisible(
        viewport.first, viewport.second,
    ) {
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
    val motionKey = remember(item.type, item.id) {
        "${item.type}_${item.id}"
    }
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
    val viewport = rememberViewportPx()
    val placedBase = if (placed) this else this.onFirstVisible(
        viewport.first, viewport.second,
    ) {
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

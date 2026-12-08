package com.neo.novastream.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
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
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------ animation

/** Staggered fade+rise entrance with spring overshoot (graphicsLayer only). */
@Composable
fun Modifier.bouncyEntrance(index: Int): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (AnimationPrefs.bouncy) {
            kotlinx.coroutines.delay((index.coerceAtMost(8) * 26).toLong())
            progress.animateTo(1f, AnimationPrefs.springSpec())
        } else {
            progress.snapTo(1f)
        }
    }
    return this.graphicsLayer {
        val t = progress.value
        alpha = t.coerceIn(0f, 1f)
        translationY = (1f - t) * 44f
        val scale = 0.92f + 0.08f * t
        scaleX = scale
        scaleY = scale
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
        animationSpec = AnimationPrefs.springSpec(),
        label = "pressScale",
    )
    return this.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Heart icon that pops with spring overshoot when toggled. */
@Composable
fun FavoriteHeart(isFavorite: Boolean, modifier: Modifier = Modifier, auroraGradient: Boolean = false) {
    val scale = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(isFavorite) {
        if (first) {
            first = false
        } else if (AnimationPrefs.bouncy) {
            scale.snapTo(0.55f)
            scale.animateTo(1.15f, AnimationPrefs.springSpec())
            scale.animateTo(1f, AnimationPrefs.springSpec())
        }
    }
    Icon(
        imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
        contentDescription = if (isFavorite) "Remove from My List" else "Add to My List",
        tint = if (auroraGradient || !isFavorite) Color.White else NovaColors.HeartPink,
        modifier = modifier.then(if (auroraGradient) Modifier.auroraIconGradient() else Modifier).graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
    )
}

/** Paint an icon with the aurora gradient (SrcIn over white icon). */
fun Modifier.auroraIconGradient(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.horizontalGradient(
                listOf(Color(0xFFFF3DD8), Color(0xFF8B5CFF), Color(0xFF22E6FF))
            ),
            blendMode = BlendMode.SrcIn,
        )
    }

// ------------------------------------------------------------ backdrop & logo

/** Cinematic ambient backdrop: ink gradient + soft violet/cyan glows. */
@Composable
fun AmbientBackdrop(modifier: Modifier = Modifier, animated: Boolean = false) {
    val dark = LocalNovaDark.current
    // Gentle breathing glow for Home; alpha-only, no relayout. Static
    // everywhere else and when data-saver / reduced motion is on.
    // Static glow: animating alpha forced a full-screen Canvas redraw
    // of three radial gradients every frame — a real jank source.
    val glowAlpha = 1f
    Box(
        modifier = modifier.background(
            if (dark) NovaColors.backdropGradient
            else Brush.verticalGradient(listOf(Color(0xFFECE9FF), Color(0xFFF6F6FB)))
        )
    ) {
        if (dark) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    // Cache the static glow in its own layer: three
                    // full-screen radial gradients must not redraw on
                    // every state-driven recomposition (v1.2.9).
                    .graphicsLayer {
                        alpha = glowAlpha
                        compositingStrategy =
                            androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                    }
            ) {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(NovaColors.Violet.copy(alpha = 0.28f), Color.Transparent)
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.95f, -size.height * 0.05f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(NovaColors.Cyan.copy(alpha = 0.14f), Color.Transparent)
                    ),
                    radius = size.width * 0.7f,
                    center = Offset(-size.width * 0.15f, size.height * 0.55f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(NovaColors.Magenta.copy(alpha = 0.12f), Color.Transparent)
                    ),
                    radius = size.width * 0.6f,
                    center = Offset(size.width * 1.05f, size.height * 0.95f),
                )
            }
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
            .shadow(if (dark) 2.dp else 1.dp, shape, clip = false) // v1.2.9: shadow cost per row
            .clip(shape)
            .background(
                if (dark) NovaColors.glassFill
                else Brush.verticalGradient(listOf(Color.White, Color(0xFFF1F1FA)))
            )
            .border(1.dp, if (dark) NovaColors.glassBorder else Color(0xFFE2E2F2), shape)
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
 * Wild aurora energy (v1.2.14, matched to Mohammed's chosen reference
 * after v1.2.13 missed it): buttons FILLED with soft violet/magenta/
 * cyan aurora curtains hanging from the top, a dark centre, a glowing
 * wave ribbon across the lower third, and a THIN 1.3dp gradient rim —
 * no thick outline, no striped curtain lines, no layered rings.
 * Rendered comparison vs the reference was iterated before shipping.
 * Animation phase is read only inside drawWithContent (draw phase,
 * vsync-driven at display refresh — 120Hz on GT 6), so it never
 * recomposes; no blur/backdrop. Static (still filled) when
 * bouncy/data-saver off.
 */
private val LiquidCyan = Color(0xFF22E6FF)
private val LiquidViolet = Color(0xFF8B5CFF)
private val LiquidMagenta = Color(0xFFFF3DD8)

@Composable
fun Modifier.liquidGlass(shape: RoundedCornerShape, dark: Boolean = true): Modifier {
    val transition = rememberInfiniteTransition(label = "auroraEnergy")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart,
        ),
        label = "auroraPhase",
    )
    return this
        .shadow(
            10.dp, shape, clip = false,
            ambientColor = LiquidCyan.copy(alpha = 0.45f),
            spotColor = LiquidMagenta.copy(alpha = 0.50f),
        )
        .clip(shape)
        .background(
            Brush.verticalGradient(
                listOf(
                    Color(0xFF0D0826),
                    Color(0xFF030511),
                    Color(0xFF12052A),
                )
            )
        )
        .drawWithContent {
            val radius = shape.topStart.toPx(size, this)
                .coerceAtMost(size.height / 2f)
            val t = if (AnimationPrefs.bouncy) phase else 0.18f
            val drift = kotlin.math.sin(t * 6.2831855f)
            // Filled aurora wash: saturated edges, dark centre.
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(
                        LiquidCyan.copy(alpha = 0.24f),
                        LiquidViolet.copy(alpha = 0.05f),
                        LiquidMagenta.copy(alpha = 0.26f),
                    )
                ),
                cornerRadius = CornerRadius(radius, radius),
            )
            // Aurora curtains: broad soft light fields hanging from
            // the top (soft ovals, never hard striped lines), gently
            // swaying. Edge curtains strongest, centre calmer.
            val curtains = listOf(
                Triple(0.06f, LiquidCyan, 0.78f),
                Triple(0.18f, LiquidViolet, 0.48f),
                Triple(0.32f, Color(0xFFBE50FF), 0.36f),
                Triple(0.48f, LiquidViolet, 0.27f),
                Triple(0.64f, LiquidMagenta, 0.36f),
                Triple(0.80f, LiquidMagenta, 0.52f),
                Triple(0.94f, LiquidMagenta, 0.82f),
            )
            curtains.forEachIndexed { i, (fx, col, amp) ->
                val sway = kotlin.math.sin(t * 6.2831855f + i * 1.1f) * size.width * 0.012f
                val cw = size.width * 0.24f
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(col.copy(alpha = amp), Color.Transparent),
                        center = Offset(size.width * fx + sway, size.height * 0.05f),
                        radius = cw * 0.62f,
                    ),
                    topLeft = Offset(size.width * fx + sway - cw / 2f, -size.height * 0.55f),
                    size = Size(cw, size.height * 1.45f),
                )
                // Bright soft core near the top of each curtain.
                val coreW = size.width * 0.07f
                drawOval(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = amp * 0.42f), Color.Transparent),
                        center = Offset(size.width * fx + sway, 0f),
                        radius = coreW * 0.8f,
                    ),
                    topLeft = Offset(size.width * fx + sway - coreW / 2f, -size.height * 0.42f),
                    size = Size(coreW, size.height * 1.05f),
                )
            }
            // Dark centre so white text stays readable over the fill.
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF040512).copy(alpha = 0.42f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.42f),
                    radius = size.width * 0.42f,
                ),
                topLeft = Offset(size.width * 0.08f, -size.height * 0.35f),
                size = Size(size.width * 0.84f, size.height * 1.5f),
            )
            // Glowing wave ribbon across the lower third: filled
            // ribbon surface plus bright flowing crest lines.
            val waveBrush = Brush.horizontalGradient(
                listOf(LiquidCyan, Color.White, LiquidViolet, LiquidMagenta)
            )
            fun wavePath(baseY: Float, amp: Float, lift: Float): Path = Path().apply {
                moveTo(-size.width * 0.05f, baseY + amp * 0.4f)
                cubicTo(
                    size.width * 0.22f, baseY - amp + lift,
                    size.width * 0.38f, baseY + amp - lift,
                    size.width * 0.58f, baseY - amp * 0.35f,
                )
                cubicTo(
                    size.width * 0.78f, baseY - amp * 1.1f - lift,
                    size.width * 0.92f, baseY + amp * 0.5f,
                    size.width * 1.05f, baseY - amp * 0.2f,
                )
            }
            val lift = drift * size.height * 0.045f
            val ribbon = wavePath(size.height * 0.72f, size.height * 0.15f, lift).apply {
                lineTo(size.width * 1.05f, size.height * 1.05f)
                lineTo(-size.width * 0.05f, size.height * 1.05f)
                close()
            }
            drawPath(ribbon, brush = waveBrush, alpha = 0.26f)
            val layers = listOf(
                Triple(0.70f, 0.95f, 2.4f),
                Triple(0.81f, 0.70f, 1.6f),
                Triple(0.90f, 0.45f, 1.1f),
            )
            layers.forEachIndexed { layer, (fy, alpha, widthDp) ->
                drawPath(
                    wavePath(
                        size.height * fy,
                        size.height * (0.15f - layer * 0.025f),
                        if (layer % 2 == 0) lift else -lift,
                    ),
                    brush = waveBrush,
                    alpha = alpha,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = widthDp.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    ),
                )
            }
            // Bottom aurora pooling.
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(
                        LiquidCyan.copy(alpha = 0.24f),
                        Color.Transparent,
                        LiquidMagenta.copy(alpha = 0.34f),
                    )
                ),
                topLeft = Offset(0f, size.height * 0.72f),
                size = Size(size.width, size.height * 0.28f),
                cornerRadius = CornerRadius(radius, radius),
            )
            drawContent()
            // THIN gradient rim only — no glow ring, no inner edge.
            val shift = if (AnimationPrefs.bouncy) t * size.width * 2f else 0f
            val rimBrush = Brush.linearGradient(
                colors = listOf(
                    LiquidCyan, LiquidViolet, LiquidMagenta,
                    LiquidCyan, LiquidViolet, LiquidMagenta,
                ),
                start = Offset(-size.width + shift, size.height),
                end = Offset(shift, 0f),
            )
            val rimWidth = 1.3.dp.toPx()
            val rimInset = rimWidth / 2f
            drawRoundRect(
                brush = rimBrush,
                topLeft = Offset(rimInset, rimInset),
                size = Size(size.width - rimWidth, size.height - rimWidth),
                cornerRadius = CornerRadius(
                    (radius - rimInset).coerceAtLeast(0f),
                    (radius - rimInset).coerceAtLeast(0f),
                ),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = rimWidth),
            )
        }
}

/**
 * Dark circle with a thin aurora rim and NO wave/curtains — the
 * reference's heart/download buttons. Icon gets the gradient via
 * [auroraIconGradient] where wanted.
 */
@Composable
fun Modifier.auroraCircle(): Modifier {
    val shape = RoundedCornerShape(50)
    return this
        .shadow(
            8.dp, shape, clip = false,
            ambientColor = LiquidCyan.copy(alpha = 0.40f),
            spotColor = LiquidMagenta.copy(alpha = 0.45f),
        )
        .clip(shape)
        .background(Color(0xFF05060F))
        .drawWithContent {
            drawContent()
            val rimWidth = 1.3.dp.toPx()
            val inset = rimWidth / 2f
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(LiquidMagenta, LiquidViolet, LiquidCyan),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height),
                ),
                topLeft = Offset(inset, inset),
                size = Size(size.width - rimWidth, size.height - rimWidth),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = rimWidth),
            )
        }
}

/** Primary call-to-action with the signature accent gradient. */
@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .then(
                if (enabled) Modifier.liquidGlass(shape)
                else Modifier.clip(shape).background(Color.DarkGray)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
            ) { onClick() }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = Color.White,
                    modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(24.dp)
    val dark = LocalNovaDark.current
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.96f)
            .liquidGlass(shape, dark)
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(horizontal = 18.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
    gradientIcon: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(size)
            .pressBounce(interaction, 0.88f)
            .auroraCircle()
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint,
            modifier = Modifier.size(iconSize)
                .then(if (gradientIcon) Modifier.auroraIconGradient() else Modifier))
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

@Composable
fun RatingBadge(rating: Double, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Star, contentDescription = null, tint = NovaColors.Gold,
            modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(3.dp))
        Text(
            "%.1f".format(java.util.Locale.US, CatalogQuery.normalizeRating(rating)),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * IMDb rating badge for movie/series cards: gold "IMDb 8.0" once the
 * Cinemeta rating resolves; muted server rating while resolving; server
 * rating (unlabelled) when IMDb has no match.
 */
@Composable
fun ImdbRatingBadge(item: StreamItem, modifier: Modifier = Modifier) {
    if (item.type == ContentType.LIVE) return
    LaunchedEffect(item.type, item.name) { ImdbRatings.resolve(item) }
    // derivedStateOf: cache-key building + parse only when the cached
    // value actually changes, not on every card recomposition.
    val imdb by remember(item.type, item.name) {
        androidx.compose.runtime.derivedStateOf {
            ImdbRatings.ratingFor(item)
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
    } else if (item.rating > 0) {
        RatingBadge(item.rating, modifier)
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
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(50)
    Box(
        modifier = modifier
            .pressBounce(interaction, 0.92f)
            .liquidGlass(shape, dark)
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .heightIn(min = 42.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        // Without this the Box top-aligns the label and the min-height
        // slack collects below it ("Mark watched" sat above center).
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = Color.White,
        )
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
    val base = if (dark) NovaColors.InkCard else Color(0xFFE4E4F2)
    val highlight = if (dark) NovaColors.InkCardSoft else Color.White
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
            .background(NovaColors.posterGradient(title.ifBlank { url })),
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

// ------------------------------------------------------------ item cards

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ItemGridCard(
    item: StreamItem,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int = 0,
    watched: Boolean = false,
    onRemove: (() -> Unit)? = null,
    removeLabel: String = "Remove",
    naturalAspect: Boolean = false,
) {
    var showRemoveMenu by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(20.dp)
    val isLive = item.type == ContentType.LIVE
    Box(
        modifier = modifier
            .then(if (index < 12) Modifier.bouncyEntrance(index) else Modifier)
            .pressBounce(interaction, 0.94f)
            .clip(shape)
            .background(if (dark) NovaColors.InkCard else Color.White)
            .border(1.dp, if (dark) NovaColors.glassBorderSoft else Color(0xFFE6E6F4), shape)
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
                // Bottom scrim for legibility
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                            )
                        )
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
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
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
                val meta = listOf(
                    item.releaseDate.take(4),
                    item.genre.substringBefore(",").trim(),
                ).filter { it.isNotBlank() }.joinToString(" · ")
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
    index: Int = 0,
    watched: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val isLive = item.type == ContentType.LIVE
    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .then(if (index < 12) Modifier.bouncyEntrance(index) else Modifier),
        cornerRadius = 18.dp,
        onClick = onClick,
        contentPadding = PaddingValues(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
                    val meta = listOf(
                        item.releaseDate.take(4),
                        item.genre.substringBefore(",").trim(),
                    ).filter { it.isNotBlank() }.joinToString(" · ")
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
                    .background(Color.White.copy(alpha = 0.06f))
                    .clickable { onToggleFavorite() },
                contentAlignment = Alignment.Center,
            ) {
                FavoriteHeart(isFavorite, modifier = Modifier.size(20.dp))
            }
        }
    }
}

// ------------------------------------------------------------ headers & states

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp),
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
                        .background(Color.White.copy(alpha = 0.07f))
                        .border(1.dp, NovaColors.glassBorderSoft, CircleShape),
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

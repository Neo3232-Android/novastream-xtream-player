package com.neo.novastream.ui

import com.neo.novastream.ui.colour.ColourEngine
import com.neo.novastream.ui.colour.CuratedPalette

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem

// Item cards, headers and loading/empty/error states,
// extracted verbatim from Components.kt (audit J). Same package.
/** Set by NovaApp; cards prefetch detail (plot) on press, and
 *  series episodes after a 500ms dwell (v1.2.134, bounded queue
 *  in the ViewModel so scrolling never storms the panel). */
object DetailPrefetcher {
    @Volatile var handler: ((StreamItem, Boolean) -> Unit)? = null
}

// ------------------------------------------------------------ item cards

private val CardShape20 = NovaTokens.CardShape
private val PillShape = NovaTokens.PillShape
// internal: shared with ComponentsAnimation (audit J split).
internal val CardTransformOrigin =
    androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.85f)
// internal: shared with ComponentsPoster (audit J split).
internal val TransparentPainter = ColorPainter(Color.Transparent)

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
            .novaFocusRing(CircleShape)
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
/**
 * Year (+ first genre unless hidden). Pure for tests.
 * Compound genres show their first half ("Action &
 * Adventure" -> "Action", "Sci-Fi & Fantasy" ->
 * "Sci-Fi") so the meta row never truncates to "A…"
 * beside the rating pill in narrow grids.
 */
/** First short genre label for a card meta line. Pure. */
fun cardGenreText(genre: String): String =
    genre.substringBefore(",")
        .substringBefore(" & ")
        .substringBefore("/")
        .trim()

fun cardMetaText(releaseDate: String, genre: String, showGenre: Boolean): String =
    listOf(
        releaseDate.take(4),
        if (showGenre) cardGenreText(genre) else "",
    ).filter { it.isNotBlank() }.joinToString(" · ")

/**
 * Trace v1.2.407 (Mohammed GT 6): steady Home scroll
 * issue+gpu averaged 5+5ms/frame. The card panel gradient
 * was filled over the WHOLE card, then the opaque poster
 * covered ~70% of it -- pure overdraw per entering card.
 * Painting the same gradient only below the poster, with
 * startY offset by the exact 2:3 poster height, keeps
 * every visible pixel identical. Pure for tests.
 */
fun cardPanelBelowPoster(
    hasPanelColors: Boolean,
    isLive: Boolean,
    naturalAspect: Boolean,
    // Trace v1.2.408: Browse Movies/Series pass
    // naturalAspect=true BUT useArtRecord=true, whose
    // ArtImage reserves the exact 2:3 POSTER_GRID slot --
    // so the v1.2.408 overdraw fix never applied on
    // Browse (306/492 frames >16ms) while Home improved.
    // A reserved-slot card is safe regardless of the
    // naturalAspect flag.
    useArtRecord: Boolean = false,
): Boolean = hasPanelColors && !isLive &&
    (!naturalAspect || useArtRecord)

/** Gradient start (px) in text-column coordinates that
 *  reproduces the full-card vertical gradient exactly:
 *  poster height = 1.5 x card width (2:3 slot). */
fun cardPanelGradientStartY(cardWidthPx: Float): Float =
    -1.5f * cardWidthPx

@Composable
fun ItemGridCard(
    item: StreamItem,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    index: Int = -1,
    // Real list/grid position for Colour Engine only.
    // Animation v2 keeps [index] (-1 sentinel on
    // Movies/Series masonry); colour must never use it.
    colorIndex: Int = -1,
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
    // Canonical Art Record: Home (batch 2), Browse/
    // My List/Downloads grids (batch 3) and detail
    // Franchise/More Like This (batch 4) pass true
    // (single-URL ArtImage, reserved 2:3 slot);
    // Actor/Kids keep PosterImage for now.
    useArtRecord: Boolean = false,
    gridColumns: Int = 3,
    // v5 list-scoped colour session:
    // screen+category+sort+columns.
    colorSession: String = "grid",
    // Mohammed 2026-12-29: Movies/Series tabs hide
    // genre text; every other surface unchanged.
    showGenre: Boolean = true,
) {
    var showRemoveMenu by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val dark = LocalNovaDark.current
    val shape = CardShape20
    val isLive = item.type == ContentType.LIVE
    val displayName = remember(item.name, isLive) {
        if (isLive) cleanLiveChannelName(item.name) else item.name
    }
    // Title-card Art Colour (Mohammed 2026-12-29):
    // assigned once per title+poster, persisted,
    // instant on scroll/back/tab from process cache;
    // brand-new unseen starts neutral charcoal and
    // crossfades once when sampling lands. No glow.
    val artColour = DesignPrefs.titleCardArtColour && !isLive
    // Accent Cards default: shared accent tokens only,
    // zero Colour Engine work (Mohammed 2026-12-29).
    val accentColour = DesignPrefs.titleCardAccent && !isLive
    // B3 single delivery: identity remembered (no
    // string build per recomposition), solved flow
    // remembered (no key string alloc per
    // recomposition), and the flow is the ONLY
    // delivery path — no callback state write, no
    // LaunchedEffect copy. Warm card (already solved)
    // passes no art callbacks at all: zero colour
    // effects, no sampling, no pool load.
    val identity = remember(item.type, item.id) {
        "${item.type}|${item.id}"
    }
    val effectiveColorIndex =
        if (colorIndex >= 0) colorIndex else index
    val solvedAtEntry = remember(
        identity, artColour, colorSession,
        effectiveColorIndex, gridColumns,
    ) {
        if (!artColour) {
            null
        } else {
            val solved = ColourEngine.peekSolved(
                identity, colorSession,
                effectiveColorIndex,
            )
            if (solved == null) {
                // Unsolved: schedule scroll-gated
                // background work once for this
                // identity/index/session; curated
                // fallback paints instantly meanwhile.
                ColourEngine.requestColour(
                    identity, colorSession,
                    effectiveColorIndex, gridColumns,
                )
            }
            solved
        }
    }
    val fallbackPalette = remember(
        identity, artColour, effectiveColorIndex,
        gridColumns, item.type,
    ) {
        if (!artColour) {
            null
        } else if (effectiveColorIndex >= 0) {
            CuratedPalette.fallbackPalette(
                effectiveColorIndex, gridColumns,
                item.type == ContentType.SERIES,
            )
        } else {
            CuratedPalette
                .fallbackPaletteForIdentity(identity)
        }
    }
    // Solved-flow collection exists only in Art Colour
    // mode: Accent/Classic default path creates no flow,
    // no registration, no sampling, no geometry work.
    var solvedPalette by remember(identity, colorSession) {
        mutableStateOf<FeaturedPalette?>(null)
    }
    if (artColour) {
        LaunchedEffect(identity, colorSession) {
            ColourEngine.solvedFlow(identity, colorSession)
                .collect { solvedPalette = it }
        }
    }
    // Always coloured for Art Colour (solved,
    // assignment cache, or curated palette-v2
    // fallback): never charcoal.
    val artPalette = if (artColour) {
        solvedPalette ?: solvedAtEntry ?: fallbackPalette
    } else {
        null
    }
    val primary = artPalette?.primary
        ?: CuratedFallbackPrimary
    val panel = artPalette?.panel
    val artColors = if (artColour) {
        remember(primary, panel) {
            if (panel != null) {
                FeaturedColorTool
                    .titleCardColorsForPanel(panel)
            } else {
                FeaturedColorTool.titleCardColors(primary)
            }
        }
    } else {
        null
    }
    val artBrush = remember(artColors) {
        artColors?.let {
            Brush.verticalGradient(it.panel)
        }
    }
    // Remembered brushes: no per-recomposition
    // gradient allocation on scroll (no stutter).
    val panelColors = artColors?.panel
        ?: if (accentColour) {
            NovaColors.accentCardColors.panel
        } else {
            null
        }
    val panelBelowPoster = cardPanelBelowPoster(
        hasPanelColors = panelColors != null,
        isLive = isLive,
        naturalAspect = naturalAspect,
        useArtRecord = useArtRecord,
    )
    // Classic solid panel below poster only (120Hz):
    // poster/placeholder is opaque in reserved 2:3 slot;
    // Live excluded (transparent logos need the fill).
    val classicBelowPoster = panelColors == null && !isLive &&
        (!naturalAspect || useArtRecord) &&
        !(dark && DesignPrefs.aurora)
    val titleFillBrush = remember(artColors) {
        artColors?.let { Brush.linearGradient(it.titleFill) }
    }
    val titleOutlineBrush = remember(artColors) {
        artColors?.let {
            Brush.linearGradient(it.titleOutline)
        }
    }
    // Warm = already solved at entry: no sampling
    // callbacks, zero colour effects (B3). Unsolved
    // cards get remembered lambdas (stable across
    // recompositions) that submit pools to the
    // engine; delivery returns via the solved flow
    // only.
    val warm = solvedAtEntry != null
    val onArtColor: ((FeaturedPalette, String) -> Unit)? =
        remember(
            identity, artColour, warm, colorSession,
            effectiveColorIndex, gridColumns,
        ) {
            if (artColour && !warm) {
                { sampled, key ->
                    ColourEngine.submit(
                        key, sampled, effectiveColorIndex,
                        gridColumns, colorSession,
                    )
                }
            } else {
                null
            }
        }
    // Grey/banned-only art: curated fallback freezes,
    // neighbours never block, never charcoal.
    val onArtNoColour: ((String) -> Unit)? =
        remember(
            identity, artColour, warm, colorSession,
            effectiveColorIndex, gridColumns,
        ) {
            if (artColour && !warm) {
                { key ->
                    ColourEngine.submitUnknown(
                        key, effectiveColorIndex,
                        gridColumns, colorSession,
                    )
                }
            } else {
                null
            }
        }
    val cardDescription = remember(
        item.name, item.type, badgeLabel, watched, isFavorite,
        L10n.arabic,
    ) {
        buildString {
            append(item.name); append(", ")
            append(
                L10n.t(
                    when (item.type) {
                        ContentType.LIVE -> "Live channel"
                        ContentType.VOD -> "Movie"
                        ContentType.SERIES -> "Series"
                    },
                ),
            )
            if (badgeLabel != null) {
                append(", "); append(L10n.t(badgeLabel))
            }
            if (watched) append(", " + L10n.t("Watched"))
            if (isFavorite) append(", " + L10n.t("Favorite"))
        }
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
                    // Trace fix: panel paints below the
                    // poster only (see cardPanelBelowPoster).
                    panelBelowPoster || classicBelowPoster -> Modifier
                    artBrush != null -> Modifier.background(
                        artBrush,
                    )
                    accentColour -> Modifier.background(
                        NovaColors.accentCardPanelBrush,
                    )
                    dark && DesignPrefs.aurora ->
                        Modifier.background(NovaColors.auroraCardBrush(item.name))
                    dark -> Modifier.background(
                        MaterialTheme.colorScheme.surfaceContainer
                    )
                    else -> Modifier.background(NovaColors.lightSurface)
                }
            )
            .then(
                when {
                    artColors != null -> Modifier.border(
                        2.dp, artColors.outline, shape,
                    )
                    accentColour -> Modifier.border(
                        1.5.dp,
                        NovaColors.accentCardOutlineBrush,
                        shape,
                    )
                    dark && DesignPrefs.aurora -> {
                        Modifier.border(1.dp, NovaColors.auroraRimBrush(item.name), shape)
                    }
                    else -> {
                        Modifier.border(
                            1.dp,
                            if (dark) NovaColors.glassBorderSoft else NovaColors.lightOutlineVariant,
                            shape,
                        )
                    }
                }
            )
            .novaFocusRing(shape)
            .semantics {
                contentDescription = cardDescription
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
                if (useArtRecord && !isLive) {
                    ArtImage(
                        item = item,
                        slot = ArtSlot.POSTER_GRID,
                        title = displayName,
                        modifier = Modifier.fillMaxWidth(),
                        onArtColor = onArtColor,
                        onArtNoColour = onArtNoColour,
                        titleCardColour = artColour && !warm,
                    )
                } else {
                    PosterImage(
                        url = item.icon,
                        type = item.type,
                        title = displayName,
                        fitLogo = isLive,
                        naturalAspect = naturalAspect && !isLive,
                        fallbackArt = !isLive,
                        fallbackItem = item,
                        onArtColor = onArtColor,
                        onArtNoColour = onArtNoColour,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (naturalAspect && !isLive) Modifier
                                else Modifier.aspectRatio(if (isLive) 4f / 3f else 2f / 3f)
                            ),
                    )
                }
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
                if (isLive || badgeLabel != null || watched) Column(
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
                                    L10n.t("$versionsCount versions of ${item.name}")
                                role = Role.Button
                            }
                            .novaFocusRing(PillShape)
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
                                L10n.t("$versionsCount versions"),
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
                        .novaFocusRing(CircleShape)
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
                        shape = NovaTokens.CardShape,
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
                    .then(
                        if (panelBelowPoster &&
                            panelColors != null
                        ) {
                            // Trace v1.2.409 steady issue
                            // avg 5ms: the panel gradient
                            // brush was rebuilt on EVERY
                            // card redraw. drawWithCache
                            // builds it once per size;
                            // same gradient, same pixels.
                            Modifier.drawWithCache {
                                val brush = Brush
                                    .verticalGradient(
                                        panelColors,
                                        startY =
                                            cardPanelGradientStartY(
                                                size.width,
                                            ),
                                        endY = size.height,
                                    )
                                onDrawBehind {
                                    drawRect(brush = brush)
                                }
                            }
                        } else if (classicBelowPoster) {
                            Modifier.background(
                                if (dark) {
                                    MaterialTheme.colorScheme
                                        .surfaceContainer
                                } else {
                                    NovaColors.lightSurface
                                }
                            )
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = 10.dp, vertical = 9.dp)
                    // heightIn(min): pixel-identical at 100%,
                    // large/Arabic text grows instead of
                    // clipping (audit #6).
                    .heightIn(min = 62.dp),
            ) {
                Row(
                    modifier = Modifier.heightIn(
                        min = if (isLive) 58.dp else 40.dp,
                    ),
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
                                        L10n.t("Rank $rank in Top 10 today")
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
                    if (artColors != null) {
                        TitleGradientText(
                            text = displayName,
                            fillBrush = titleFillBrush!!,
                            outlineBrush = titleOutlineBrush!!,
                            style = MaterialTheme.typography
                                .titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Text(
                            displayName,
                            color = if (accentColour) {
                                NovaColors.accentCardColors.title
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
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
                }
                val year = remember(item.releaseDate) {
                    item.releaseDate.take(4)
                }
                val genre = remember(item.genre, showGenre) {
                    if (showGenre) cardGenreText(item.genre) else ""
                }
                if (!isLive) {
                Spacer(Modifier.height(3.dp))
                // Mohammed order: genre above, rating pill
                // is the latest/bottom thing in the card.
                // Genre keeps its own full-width reserved
                // line (no "A…" cutoff); pill/year row sits
                // below it, reserved so late ratings never
                // shift cards.
                if (showGenre) {
                    Text(
                        genre,
                        style = MaterialTheme.typography.bodySmall,
                        color = artColors?.meta
                            ?: if (accentColour) {
                                NovaColors.accentCardColors.meta
                            } else {
                                MaterialTheme.colorScheme
                                    .onSurfaceVariant
                            },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 18.dp),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.heightIn(min = 18.dp),
                ) {
                    // IMDb chip lives in the meta row — never covering art.
                    ImdbRatingBadge(item)
                    if (year.isNotBlank()) {
                        Text(
                            year,
                            style = MaterialTheme.typography.bodySmall,
                            color = artColors?.meta
                                ?: if (accentColour) {
                                    NovaColors.accentCardColors.meta
                                } else {
                                    MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                },
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                }
            }
        }
    }
}

/** Readable Featured-mechanic title: near-white art
 *  gradient fill, thin darker gradient outline,
 *  Arabic letter-spacing 0. Two lines, ellipsis. */
@Composable
fun TitleGradientText(
    text: String,
    fillBrush: Brush,
    outlineBrush: Brush,
    style: androidx.compose.ui.text.TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
) {
    val safeStyle = style.arabicTrackingSafe(text)
    Box(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = text
        },
    ) {
        Text(
            text,
            color = Color.Unspecified,
            style = safeStyle.copy(
                brush = outlineBrush,
                drawStyle = Stroke(
                    width = 1.6f,
                    join = StrokeJoin.Round,
                ),
            ),
            fontWeight = FontWeight.Bold,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text,
            color = Color.Unspecified,
            style = safeStyle.copy(brush = fillBrush),
            fontWeight = FontWeight.Bold,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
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
    // Batch 3/6: Browse list rows pass true (single-URL
    // ArtImage wide thumb in the exact 84x56 box).
    useArtRecord: Boolean = false,
    showGenre: Boolean = true,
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
            if (useArtRecord && !isLive) {
                ArtImage(
                    item = item,
                    slot = ArtSlot.BACKDROP_THUMB,
                    title = displayName,
                    reserveAspect = false,
                    compact = true,
                    modifier = Modifier
                        .size(width = 84.dp, height = 56.dp)
                        .clip(
                            RoundedCornerShape(
                                NovaTokens.CardInnerRadius,
                            ),
                        ),
                )
            } else {
                PosterImage(
                    url = item.icon,
                    type = item.type,
                    title = displayName,
                    fitLogo = isLive,
                    fallbackArt = !isLive,
                    fallbackItem = item,
                    modifier = Modifier
                        .size(width = 84.dp, height = 56.dp)
                        .clip(
                            RoundedCornerShape(
                                NovaTokens.CardInnerRadius,
                            ),
                        ),
                )
            }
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
                                        L10n.t("$versionsCount versions of ${item.name}")
                                    role = Role.Button
                                }
                                .novaFocusRing(PillShape)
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
                                    L10n.t("$versionsCount versions"),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                    val meta = remember(item.releaseDate, item.genre, showGenre) {
                        cardMetaText(item.releaseDate, item.genre, showGenre)
                    }
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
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
                    .novaFocusRing(CircleShape)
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
    horizontalPadding: Dp = 20.dp,
) {
    Row(
        modifier = modifier.padding(start = horizontalPadding, end = horizontalPadding, top = topPadding, bottom = 10.dp),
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
            L10n.t(title),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            // Heading navigation for TalkBack (audit2 #45).
            modifier = Modifier.semantics { heading() },
        )
    }
}

/** Premium animated startup splash: breathing orb, rotating aurora ring,
 *  shimmering wordmark and a flowing gradient bar. All motion is read in
 *  draw/graphicsLayer phase so it stays smooth and never looks frozen. */
@Composable
fun StartupSplash() {
    // Reduce motion: static splash frame, no infinite
    // ring/pulse/flow (audit2 #45).
    val reduceMotion = AnimationPrefs.reduceMotion
    val transition = rememberInfiniteTransition(label = "splash")
    val rotationAnim by transition.animateFloat(0f, 360f,
        infiniteRepeatable(tween(1400, easing = androidx.compose.animation.core.LinearEasing)), label = "ring")
    val pulseAnim by transition.animateFloat(0.94f, 1.05f,
        infiniteRepeatable(tween(900), repeatMode = androidx.compose.animation.core.RepeatMode.Reverse), label = "pulse")
    val flowAnim by transition.animateFloat(0f, 1f,
        infiniteRepeatable(tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "flow")
    val rotation = if (reduceMotion) 0f else rotationAnim
    val pulse = if (reduceMotion) 1f else pulseAnim
    val flow = if (reduceMotion) 0.5f else flowAnim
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
            Text(L10n.t("Streamora"), style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text(L10n.t("Your cinema, instantly"), style = MaterialTheme.typography.bodyMedium,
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
    val pulseAnim by transition.animateFloat(
        initialValue = 0.84f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = 700),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    // Reduce motion: still logo (the progress indicator
    // remains as status feedback).
    val pulse = if (AnimationPrefs.reduceMotion) 1f else pulseAnim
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
                L10n.t(message),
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
                // Central localization (v229 slice 8): empty
                // and error states share one look + language.
                L10n.t(message),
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
                L10n.t(message),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            GradientButton(stringResource(R.string.action_retry), onClick = onRetry, icon = Icons.Filled.Refresh)
        }
    }
}

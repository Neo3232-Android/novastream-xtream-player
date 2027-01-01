package com.neo.novastream.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.neo.novastream.data.UiData
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.DegradationTiers
import com.neo.novastream.data.StreamItem
import java.util.Locale

// Badges, chips and search field, extracted verbatim from
// Components.kt (audit J). Same package. ImdbRatingBadge is one
// of the few data-bound components (rating singletons); see the
// ui->data note in Components.kt.
// ------------------------------------------------------------ badges & chips

/** Shrink-to-fit floor (audit #7): the old 0.55 floor left
 *  Arabic/large text wider than its box, spilling with
 *  Visible overflow. 0.40 fits far more; below that the
 *  caller ellipsizes as the last resort instead of
 *  spilling over neighbours. */
const val SHRINK_FLOOR = 0.40f

fun shrinkToFitScale(
    availablePx: Float,
    measuredPx: Int,
    fitRatio: Float = 0.99f,
): Float = if (measuredPx > 0 && availablePx > 0f) {
    (availablePx * fitRatio / measuredPx)
        .coerceIn(SHRINK_FLOOR, 1f)
} else {
    1f
}

/** True when even the floor size cannot fit: ellipsis. */
fun shrinkNeedsEllipsis(
    availablePx: Float,
    measuredPx: Int,
    fitRatio: Float = 0.99f,
): Boolean = measuredPx > 0 && availablePx > 0f &&
    availablePx * fitRatio / measuredPx < SHRINK_FLOOR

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
    brush: Brush? = null,
    outlineBrush: Brush? = null,
    outlineWidth: Float = 3f,
) {
    BoxWithConstraints(modifier = modifier) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val availablePx = with(density) { maxWidth.toPx() }
        val measuredPx = remember(text, style, density.fontScale) {
            measurer.measure(text, style, maxLines = 1, softWrap = false)
                .size.width
        }
        val scale = shrinkToFitScale(availablePx, measuredPx)
        val overflow = if (
            shrinkNeedsEllipsis(availablePx, measuredPx)
        ) {
            TextOverflow.Ellipsis
        } else {
            TextOverflow.Visible
        }
        // Arabic tracking breaks joining (audit #38).
        val safeStyle = style.arabicTrackingSafe(text)
        // Outline + fill are the same words twice: one
        // TalkBack read (audit1 #41), pixels unchanged.
        Box(
            modifier = Modifier.clearAndSetSemantics {
                contentDescription = text
            },
        ) {
            // Gradient outline layer (Featured info text):
            // same shrink-fit size, stroked gradient behind
            // the gradient fill, no layout change.
            if (outlineBrush != null) {
                Text(
                    text,
                    color = Color.Unspecified,
                    style = safeStyle.copy(
                        fontSize = safeStyle.fontSize * scale,
                        brush = outlineBrush,
                        drawStyle = Stroke(
                            width = outlineWidth,
                            join = StrokeJoin.Round,
                        ),
                    ),
                    maxLines = 1,
                    softWrap = false,
                    overflow = overflow,
                )
            }
            Text(
                text,
                color = if (brush == null) color else Color.Unspecified,
                style = safeStyle.copy(
                    fontSize = safeStyle.fontSize * scale,
                    brush = brush,
                ),
                maxLines = 1,
                softWrap = false,
                overflow = overflow,
            )
        }
    }
}


/**
 * Rating badge for movie/series cards: gold "IMDb 8.0" when Cinemeta
 * resolves; otherwise "TMDB 6.8" (TMDB brand navy/cyan) once the TMDB
 * rating resolves. Server rating is never shown (v1.2.23).
 */
@Composable
fun ImdbRatingBadge(
    item: StreamItem,
    modifier: Modifier = Modifier,
    // Rating pills always standard brand colours,
    // never art-coloured (Mohammed 2026-12-29).
) {
    if (item.type == ContentType.LIVE) return
    // Keys built once per card (v1.2.57): cacheKey() normalizes the
    // title; derivedStateOf x2 + an unconditional delay coroutine
    // per card was scroll churn. Direct snapshot-map reads below
    // recompose only this badge when ITS entry lands.
    // TMDB key is defined as the IMDb key; compute once.
    val imdbKey = remember(item.type, item.name, item.canonicalId) {
        UiData.bridge.ratingCacheKey(item)
    }
    val tmdbKey = imdbKey
    val imdbRaw = UiData.bridge.imdbRaw(imdbKey)
    // Low-vote guard: > 9.5 averages are a handful of votes (Fight
    // for My Way 2026 showed TMDB 10.0 from 1 vote); exactly 9.5
    // is real (Breaking Bad) and shows (v1.2.119).
    val imdb = remember(imdbRaw) {
        imdbRaw?.takeUnless { it.startsWith("!") }
            ?.substringBefore('|')?.toDoubleOrNull()
            ?.takeIf { UiData.bridge.plausibleRating(it) }
    }
    // One shard subscription when IMDb already shows
    // (v1.2.309): reading the TMDB shard too recomposed
    // every badge on unrelated TMDB landings in its shard.
    val tmdbRaw = if (imdb == null) {
        UiData.bridge.tmdbRaw(tmdbKey)
    } else {
        null
    }
    val tmdb = remember(tmdbRaw) {
        tmdbRaw?.takeUnless { it.startsWith("!") }
            ?.substringBefore('|')?.toDoubleOrNull()
            ?.takeIf { UiData.bridge.plausibleRating(it) }
    }
    // Only cards with no cached answer get a resolve effect;
    // known hits/misses compose with zero effects.
    // Also resolve when the TMDB hit is old-format (rating only,
    // no genre segment) and IMDb gave no rating: that refetch
    // backfills TMDB genres so Featured/detail meta can show
    // them (Bad Day 2026, v1.2.121).
    // IMDb priority: TMDB pill is backup while IMDb fails
    // to show; when an IMDb retry is due (miss aged out /
    // hit stale) resolve in background and IMDb replaces
    // TMDB on landing. Fresh miss = zero effects, no herd.
    if (UiData.bridge.imdbRetryDue(imdbRaw, tmdbRaw) ||
        tmdbRaw?.startsWith("?") == true ||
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
            // Smoothness: do not herd on poster-idle.
            // Wait only for scroll stop, stagger by key,
            // one unified resolve fills both caches.
            UiData.bridge.awaitNotScrolling()
            kotlinx.coroutines.delay(
                (imdbKey.hashCode() and 0x3FF).toLong(),
            )
            UiData.bridge.awaitNotScrolling()
            UiData.bridge.resolveImdb(item)
        }
    }
    // Explicit degradation tier (v1.2.381): IMDb always
    // priority, TMDB backup only, unresolved shows nothing
    // while the background resolve above continues.
    val ratingTier = DegradationTiers.ratingTier(
        hasImdb = imdb != null,
        hasTmdb = tmdb != null,
    )
    if (ratingTier == DegradationTiers.RatingTier.IMDB &&
        imdb != null
    ) {
        Row(
            modifier = modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xFFF5C518))
                .padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(L10n.t("IMDb"),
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
    } else if (
        ratingTier == DegradationTiers.RatingTier.TMDB_BACKUP &&
        tmdb != null
    ) {
        Row(
            modifier = modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF0D253F))
                .border(
                    1.dp,
                    Color(0xFF01B4E4),
                    RoundedCornerShape(50),
                )
                .padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(L10n.t("TMDB"),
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
        Text(L10n.t("LIVE"),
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
        Text(L10n.t("WATCHED"),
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
    // TalkBack label when the visible label is a code/short
    // form (e.g. language chips "AR" -> "Arabic").
    description: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(50)
    val text = L10n.t(label)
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
            .heightIn(min = NovaTokens.TouchTarget)
            .then(if (chipPopping) Modifier.graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                translationY = (1f - pop.value) * 42f
                rotationZ = (pop.value - 1f) * 24f
            } else Modifier)
            .pressBounce(interaction, 0.92f)
            .novaFocusRing(shape)
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.selected = selected
                if (description != null) {
                    contentDescription = L10n.t(description)
                }
            }
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .heightIn(min = NovaTokens.ChipVisualHeight)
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
                val measuredPx = remember(text, chipStyle, density.fontScale) {
                    val cacheKey = "$text|${chipStyle.fontSize.value}|${density.fontScale}"
                    chipMeasureCache[cacheKey] ?: measurer.measure(
                        text, chipStyle, maxLines = 1, softWrap = false,
                    ).size.width.also { chipMeasureCache[cacheKey] = it }
                }
                val scale = shrinkToFitScale(
                    availablePx, measuredPx, fitRatio = 0.98f,
                )
                Text(
                    text,
                    maxLines = 1,
                    softWrap = false,
                    overflow = if (
                        shrinkNeedsEllipsis(
                            availablePx, measuredPx, 0.98f,
                        )
                    ) {
                        TextOverflow.Ellipsis
                    } else {
                        TextOverflow.Visible
                    },
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = chipStyle.arabicTrackingSafe(text)
                        .copy(fontSize = chipStyle.fontSize * scale),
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
                L10n.t(placeholder),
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
        // Placeholder is not a label (audit2 #45): name the
        // field for TalkBack even after text is entered.
        modifier = modifier
            .semantics { contentDescription = L10n.t(placeholder) }
            .then(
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

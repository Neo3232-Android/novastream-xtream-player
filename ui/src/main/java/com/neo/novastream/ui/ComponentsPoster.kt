package com.neo.novastream.ui

import android.os.Handler
import android.os.Looper


import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import com.neo.novastream.data.PosterMath
import com.neo.novastream.data.UiBackdropArt
import com.neo.novastream.data.UiData
import com.neo.novastream.data.ArtSlot
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.freezeArtDecision
import com.neo.novastream.data.UiArtDecision
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope

val PrefetchExtraKey = coil3.Extras.Key(default = false)

// Shimmer + poster/art/avatar art, extracted verbatim
// from Components.kt (audit J). Same package. PosterImage
// (live logos + remaining legacy surfaces) and ArtImage
// (Canonical Art Record) are data-bound via the bridge; see
// the ui->data note in Components.kt.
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
    // Reduce motion: placeholders stay static (audit2 #45).
    val active = ShimmerClock.refs > 0 &&
        !AnimationPrefs.reduceMotion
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
    // Batch 4 (audit #19): one remembered brush; the sweep
    // is the same clamped gradient drawn as a translated
    // 500px rect over the base colour (identical pixels,
    // no brush/list allocation per draw).
    val shimmerBrush = remember(base, highlight) {
        Brush.horizontalGradient(
            colors = listOf(base, highlight, base),
            startX = 0f,
            endX = 500f,
        )
    }
    Box(
        modifier = modifier
            .clip(NovaTokens.PosterShape)
            // Read phase in draw, not composition: no per-frame
            // recomposition of every placeholder.
            .drawBehind {
                val shift = ShimmerClock.shift
                drawRect(base)
                drawRect(
                    brush = shimmerBrush,
                    topLeft = androidx.compose.ui.geometry.Offset(
                        shift, 0f,
                    ),
                    size = androidx.compose.ui.geometry.Size(
                        500f, size.height,
                    ),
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


/**
 * Legacy identity art candidates for the surfaces still on
 * [PosterImage] (live logos, player, Actor/Kids, trailer,
 * multi-view). Home/Featured/Browse/Search/My List/
 * Downloads/detail/episodes paint the Canonical Art Record
 * via [ArtImage] instead (batches 2-4/6); identity rules
 * for the remaining candidate surfaces live here once:
 *  - canonical identity known: fetched identity art first;
 *    provider art is excluded while identity art resolves
 *    (never paint a franchise movie poster, then swap), and
 *    only returns after a definitive fetched-art miss;
 *  - canonical type mismatch: provider art never trusted;
 *  - no canonical identity: provider art first (stable),
 *    fetched art is the blank/dead fallback.
 * Displayed art never swaps in-view except placeholder ->
 * first art or a failed URL advancing (see stableArtCandidate).
 */
private val identityArtRegex =
    Regex("""imdb:tt\d{7,10}|tmdb:(movie|tv):[1-9]\d*|tmdb:[1-9]\d*""")

fun identityArtKnown(canonicalId: String, type: ContentType): Boolean =
    canonicalTypeMismatch(canonicalId, type) ||
        identityArtRegex
            .matches(canonicalId.trim().lowercase())

fun identityArtCandidates(
    providerUrl: String,
    providerBackdrop: String = "",
    fetchedPoster: String = "",
    fetchedBackdrop: String = "",
    identityKnown: Boolean = false,
    providerTrusted: Boolean = true,
    identityPending: Boolean = false,
    preferWide: Boolean = false,
): List<Pair<String, Float>> {
    val providerAllowed = providerTrusted && !identityPending
    val providerPoster = (if (providerAllowed) providerUrl else "") to (2f / 3f)
    val providerWide = (if (providerAllowed) providerBackdrop else "") to (16f / 9f)
    val fetchedP = fetchedPoster to (2f / 3f)
    val fetchedW = fetchedBackdrop to (16f / 9f)
    val ordered = when {
        identityKnown && preferWide -> listOf(
            fetchedW, fetchedP, providerWide, providerPoster,
        )
        identityKnown -> listOf(
            fetchedP, fetchedW, providerWide, providerPoster,
        )
        preferWide -> listOf(
            providerWide, fetchedW, fetchedP, providerPoster,
        )
        else -> listOf(
            providerPoster, fetchedP, providerWide, fetchedW,
        )
    }
    return ordered
        .map { (url, aspect) -> url.trim() to aspect }
        .filter { it.first.isNotBlank() }
        .distinctBy { it.first }
}

/**
 * Stable displayed art: keep what is showing; placeholder ->
 * first art and failed-URL advance are the only in-view
 * changes. A provider poster already painted never swaps to
 * fetched art mid-view (the flash Mohammed saw); fetched art
 * is cached and paints first on the next entry. Identity-
 * known surfaces never paint provider art while pending, so
 * they never need that swap.
 */
fun stableArtCandidate(
    displayed: Pair<String, Float>?,
    candidates: List<Pair<String, Float>>,
    failedUrls: Set<String>,
): Pair<String, Float>? {
    val usable = candidates.filter { it.first !in failedUrls }
    val first = usable.firstOrNull() ?: return null
    if (displayed == null) return first
    if (displayed.first in failedUrls) return first
    return usable.firstOrNull { it.first == displayed.first }
        ?: displayed
}

fun artIdentityKey(item: StreamItem?, title: String, type: ContentType): String =
    if (item != null && identityArtKnown(item.canonicalId, item.type)) {
        "${item.type}|cid|${item.canonicalId.trim().lowercase()}"
    } else {
        "$type|${title.trim().lowercase()}"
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
    // Identity art (app-wide): fallbackItem carries the real
    // title/type/year/canonical id. Canonical fetched art
    // beats provider art on every surface; blank/dead server
    // art resolves fetched art instead of initials.
    fallbackArt: Boolean = false,
    fallbackItem: StreamItem? = null,
    providerArtTrusted: Boolean = true,
    onArtColor: ((FeaturedPalette, String) -> Unit)? = null,
) {
    val isLive = type == ContentType.LIVE || fitLogo
    var failedUrls by remember(url, title, fallbackItem) {
        mutableStateOf<Set<String>>(emptySet())
    }
    if (isLive && title.isNotBlank() &&
        (url.isBlank() || url in failedUrls)
    ) {
        LaunchedEffect(title) {
            UiData.bridge.awaitNotScrolling()
            UiData.bridge.resolveChannelLogo(title)
        }
    }
    val resolvedLogo = if (isLive && title.isNotBlank()) {
        UiData.bridge.channelLogoFor(title)
    } else ""
    val probe = if (fallbackArt && !isLive) {
        remember(title, type, fallbackItem) {
            fallbackItem
                ?: StreamItem(id = "", name = title, type = type)
        }
    } else null
    val identityKnown = probe != null &&
        identityArtKnown(probe.canonicalId, probe.type)
    val providerTrusted = providerArtTrusted &&
        (probe == null ||
            !canonicalTypeMismatch(probe.canonicalId, probe.type))
    // Cache-first identity art on every surface: art fetched
    // on detail (or an earlier card) paints first here too —
    // Top 10 Harry Potter must not keep the Deathly Hallows
    // provider poster while detail shows HBO art.
    // Batch 5/6: fetched art is the Canonical Art Record,
    // read per identity (no global cache-size invalidation:
    // a record landing recomposes only its own cards).
    val fetchedArt = if (probe != null) {
        UiData.bridge.fetchedArtFor(probe)
    } else UiBackdropArt()
    val needsResolve = probe != null &&
        UiData.bridge.fetchedArtNeedsResolve(probe)
    val identityPending = identityKnown &&
        needsResolve &&
        fetchedArt.poster.isBlank() && fetchedArt.backdrop.isBlank()
    val providerMissing = url.isBlank() || url in failedUrls
    if (probe != null && needsResolve &&
        (identityKnown || providerMissing)
    ) {
        LaunchedEffect(probe, providerMissing) {
            // Visible cards only; posters win over background
            // metadata, dedupe + concurrency cap in the
            // ArtRecord resolver / IdentityMetadata fetch.
            UiData.bridge.awaitBackgroundIdle()
            UiData.bridge.requestFetchedArt(probe)
        }
    }
    val candidates = remember(
        url, probe, fetchedArt, identityKnown, providerTrusted,
        identityPending, resolvedLogo, isLive,
    ) {
        if (isLive) {
            listOf(url to (16f / 9f), resolvedLogo to (16f / 9f))
                .map { (u, a) -> u.trim() to a }
                .filter { it.first.isNotBlank() }
                .distinctBy { it.first }
        } else {
            identityArtCandidates(
                providerUrl = url,
                providerBackdrop = probe?.backdrop.orEmpty(),
                fetchedPoster = fetchedArt.poster,
                fetchedBackdrop = fetchedArt.backdrop,
                identityKnown = identityKnown,
                providerTrusted = providerTrusted,
                identityPending = identityPending,
            )
        }
    }
    // Stable first paint: displayed art never swaps in-view
    // (placeholder -> art / failed advance only), keyed by
    // identity so quality-copy switches cannot flip it.
    val identityKey = artIdentityKey(probe, title, type)
    var displayed by remember(identityKey) {
        mutableStateOf<Pair<String, Float>?>(null)
    }
    var previousUrl by remember(identityKey) {
        mutableStateOf("")
    }
    LaunchedEffect(candidates, failedUrls) {
        val next = stableArtCandidate(
            displayed, candidates, failedUrls,
        )
        if (next?.first != displayed?.first) {
            if (displayed != null) previousUrl = displayed!!.first
            displayed = next
        }
    }
    val current = displayed
        ?: candidates.firstOrNull { it.first !in failedUrls }
    val effectiveUrl = current?.first.orEmpty()
    val wideFallback = current != null && current.second > 1.2f
    val reservedAspect = remember(identityKey) {
        PosterAspects.byUrl[effectiveUrl]
            ?: if (wideFallback) 16f / 9f else 2f / 3f
    }
    val posterDensity = LocalDensity.current.density
    val posterDecode = remember(
        effectiveUrl, fitLogo, thumb, DataSaverPrefs.enabled,
        posterDensity,
    ) {
        com.neo.novastream.data.PosterDecodeSize.grid(
            posterDensity, thumb, fitLogo, DataSaverPrefs.enabled,
        )
    }
    val displayUrl = remember(effectiveUrl) {
        com.neo.novastream.data.TmdbImageUrl.gridUrl(effectiveUrl)
    }
    val posterCacheKey = remember(displayUrl, posterDecode) {
        "$displayUrl|${posterDecode.first}x${posterDecode.second}"
    }
    var loadedCover by remember(identityKey) {
        mutableStateOf(false)
    }
    val colorScope = rememberCoroutineScope()
    val sampledColorKey = remember(identityKey) {
        arrayOfNulls<String>(1)
    }
    // Persisted title-card colour first (instant).
    if (onArtColor != null && !isLive && fallbackItem != null) {
        LaunchedEffect(effectiveUrl) {
            if (effectiveUrl.isNotBlank()) {
                val key = titleCardColorKey(
                    fallbackItem, effectiveUrl,
                )
                val raw = UiData.bridge.titleCardColor(key)
                val decoded = FeaturedColorTool
                    .decodePalette(raw)
                if (decoded != null) {
                    sampledColorKey[0] = effectiveUrl
                    val pool = FeaturedColorTool
                        .decodeCandidates(raw)
                    onArtColor(
                        FeaturedPalette(
                            decoded.first, decoded.second,
                            pool.ifEmpty {
                                listOf(
                                    FeaturedColorCandidate(
                                        decoded.first, 1f,
                                    ),
                                )
                            },
                        ),
                        key,
                    )
                }
            }
        }
    }
    Box(
        modifier = modifier
            .then(
                if (naturalAspect) Modifier.aspectRatio(reservedAspect)
                else Modifier
            )
            .then(
                if (loadedCover && !isLive) Modifier
                else Modifier.background(
                    NovaColors.posterGradient(
                        title.ifBlank { url },
                    ),
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        // Monogram under loading art too: never an empty
        // card while a legacy poster downloads. Dropped
        // once opaque non-live art covers (live logos may
        // be transparent, monogram stays there).
        if (isLive || !loadedCover) {
            MonogramArt(title = title, type = type, compact = thumb)
        }
        if (effectiveUrl.isNotBlank()) {
            val context = LocalContext.current
            val previousDisplay = remember(previousUrl) {
                com.neo.novastream.data.TmdbImageUrl
                    .gridUrl(previousUrl)
            }
            val previousCacheKey = if (
                previousDisplay.isNotBlank() &&
                previousDisplay != displayUrl
            ) {
                "$previousDisplay|" +
                    "${posterDecode.first}x${posterDecode.second}"
            } else posterCacheKey
            val request = remember(posterCacheKey, previousCacheKey) {
                ImageRequest.Builder(context)
                    .data(displayUrl)
                    .size(posterDecode.first, posterDecode.second)
                    .scale(Scale.FIT)
                    .precision(Precision.INEXACT)
                    .crossfade(
                        if (previousCacheKey != posterCacheKey) 280
                        else 0
                    )
                    .memoryCacheKey(posterCacheKey)
                    .placeholderMemoryCacheKey(previousCacheKey)
                    .allowHardware(true)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                placeholder = TransparentPainter,
                error = TransparentPainter,
                onError = {
                    if (effectiveUrl.isNotBlank()) {
                        failedUrls = failedUrls + effectiveUrl
                    }
                },
                onSuccess = { result ->
                    // Sample the already-loaded small poster;
                    // no extra download. Off Main, bounded
                    // inside featuredArtColor.
                    if (onArtColor != null && !isLive &&
                        fallbackItem != null &&
                        sampledColorKey[0] != effectiveUrl
                    ) {
                        val bitmap = (result.result.image as?
                            coil3.BitmapImage)?.bitmap
                        if (bitmap != null) {
                            val item = fallbackItem
                            val urlKey = effectiveUrl
                            colorScope.launch {
                                val outcome = withContext(
                                    Dispatchers.Default,
                                ) {
                                    featuredArtColorResult(
                                        urlKey, bitmap,
                                    )
                                }
                                // v6: failure leaves no sampled
                                // mark, so recomposition/scroll
                                // retries; genuine grey is final.
                                if (outcome.palette != null ||
                                    outcome.genuineNoColour
                                ) {
                                    sampledColorKey[0] = urlKey
                                }
                                outcome.palette?.let { color ->
                                    onArtColor(
                                        color,
                                        titleCardColorKey(
                                            item, urlKey,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    val size = result.painter.intrinsicSize
                    if (!isLive && size.width > 0 &&
                        size.height > 0 && size.width.isFinite() &&
                        size.height.isFinite() &&
                        kotlin.math.abs(
                            size.width / size.height -
                                reservedAspect,
                        ) < 0.05f
                    ) {
                        loadedCover = true
                    }
                    if (size.width > 0 && size.height > 0 &&
                        size.width.isFinite() && size.height.isFinite()
                    ) {
                        val aspect = PosterMath.posterAspect(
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
 * True when a TMDB canonical id names the opposite kind
 * (tmdb:movie:* on a series, tmdb:tv:* on a movie): provider
 * art for such an entry is identity-suspect (franchise
 * grouping, Harry Potter) and must never be shown.
 */
fun canonicalTypeMismatch(
    canonicalId: String,
    type: ContentType,
): Boolean =
    (type == ContentType.SERIES &&
        canonicalId.startsWith("tmdb:movie:")) ||
        (type == ContentType.VOD &&
            canonicalId.startsWith("tmdb:tv:"))

/**
 * Canonical Art Record art (batch 2/6 Home rows + Featured,
 * 3/6 Browse/Search/My List/Continue/Downloads, 4/6 detail
 * hero + episode stills + Franchise/More Like This):
 * exactly one immutable URL per identity + slot + record
 * version, decided in :data from the persisted record. No
 * candidate list, no failed-URL advance, no aspect
 * * correction state machine:
 *  - reserved slot aspect from the first frame (detail
 *    backdrop-only art reserves the 16:9 banner aspect);
 *  - gradient + monogram placeholder ALWAYS under the art,
 *    so loading/fade/error never reveals a transparent hole
 *    during Animation v2's whole-card bounce;
 *  - 120ms crossfade over the monogram (Coil skips crossfade
 *    on memory-cache hits, so cached art paints instantly);
 *  - memory + disk cache keys are identity|slot|version,
 *    placeholderMemoryCacheKey is the same identity's
 *    smaller slot (detail reuses the grid bitmap: same
 *    picture, sharper; Featured likewise);
 *  - a showing URL is frozen for the entry
 *    (freezeArtDecision): a newer record applies next
 *    entry, never mid-view. [freezeKey] lets the detail
 *    hero stay frozen across a quality-copy switch (same
 *    canonical identity/title, different provider id), so
 *    switching copies cannot flip the art;
 *  - error -> monogram stays; record art is marked suspect
 *    and a re-resolve queued in :data for the next entry
 *    (an episode's own still erroring never deletes the
 *    series record).
 * Live logos keep [PosterImage]. Surfaces with an exact-size
 * box (Search 2:3 card, Browse 84x56 row, Downloads row,
 * episode 104x64 thumb) pass reserveAspect=false so the
 * caller's box is kept pixel-identical and only the art
 * source changes. [cropWideArt] fills that exact box when
 * the decided art is landscape (episode still); a portrait
 * poster fallback stays Fit, never centre-cropped.
 * [onWideArtChanged] reports the frozen decision's shape
 * to the detail header (banner vs small poster).
 */
@Composable
fun ArtImage(
    item: StreamItem,
    slot: ArtSlot,
    modifier: Modifier = Modifier,
    title: String = item.name,
    reserveAspect: Boolean = true,
    compact: Boolean = false,
    providerArtTrusted: Boolean = true,
    freezeKey: String? = null,
    // Featured hero: art must fill its box edge-to-edge
    // (Crop), never Fit — Fit left black bars left/right
    // whenever the decided art (portrait poster fallback,
    // or 16:9 backdrop in a wider box) did not match the
    // box aspect (Mohammed screenshot 2026-12-27).
    cropArt: Boolean = false,
    onWideArtChanged: ((wideArt: Boolean, pending: Boolean) -> Unit)? = null,
    onArtColor: ((FeaturedPalette, String) -> Unit)? = null,
    // Title cards: deliver persisted assigned colour
    // before bitmap sampling (instant/stable).
    artColorPersisted: Boolean = false,
) {
    if (item.type == ContentType.LIVE) {
        PosterImage(
            url = item.icon,
            type = item.type,
            title = title,
            fitLogo = true,
            modifier = if (reserveAspect) {
                modifier.aspectRatio(slot.aspect)
            } else modifier,
        )
        return
    }
    val live = UiData.bridge.artDecision(
        item, slot, providerArtTrusted,
    )
    ArtDecisionImage(
        item = item,
        live = live,
        title = title,
        modifier = modifier,
        reserveAspect = reserveAspect,
        compact = compact,
        // Default freeze key must not carry canonicalId: it
        // can be stamped onto the catalog copy after the card
        // painted, and a changing key reset the frozen art to
        // the new identity's pending monogram (poster ->
        // placeholder -> poster). Type+id is stable per card.
        freezeKey = freezeKey
            ?: "${item.type}|${item.id}",
        cropWideArt = false,
        cropAllArt = cropArt,
        onWideArtChanged = onWideArtChanged,
        onArtColor = onArtColor,
        artColorPersisted = artColorPersisted,
    )
}

/**
 * Batch 4/6 episode still: one URL decided in :data
 * (own still w300, else series-record backdrop/poster).
 * Exact 104x64 thumb box kept; landscape art fills it,
 * portrait poster fallback stays Fit over the monogram.
 */
@Composable
fun EpisodeStillImage(
    seriesItem: StreamItem,
    episodeIcon: String,
    season: Int,
    episodeNum: Int,
    title: String,
    modifier: Modifier = Modifier,
    providerArtTrusted: Boolean = true,
) {
    val live = UiData.bridge.episodeStillDecision(
        seriesItem, episodeIcon, season, episodeNum,
        providerArtTrusted,
    )
    ArtDecisionImage(
        item = seriesItem,
        live = live,
        title = title,
        modifier = modifier,
        reserveAspect = false,
        compact = true,
        freezeKey = "episode|${seriesItem.type}|" +
            "${seriesItem.id}|s${season}e$episodeNum",
        cropWideArt = true,
        cropAllArt = false,
        onWideArtChanged = null,
        onArtColor = null,
    )
}

@Composable
private fun ArtDecisionImage(
    item: StreamItem,
    live: com.neo.novastream.data.UiArtDecision,
    title: String,
    modifier: Modifier,
    reserveAspect: Boolean,
    compact: Boolean,
    freezeKey: String,
    cropWideArt: Boolean,
    cropAllArt: Boolean,
    onWideArtChanged: ((wideArt: Boolean, pending: Boolean) -> Unit)?,
    onArtColor: ((FeaturedPalette, String) -> Unit)?,
    artColorPersisted: Boolean = false,
) {
    val slot = live.slot
    // Frozen per entry + slot; quality/Arabic copies of one
    // identity decide the same URL, so they cannot flip art.
    var frozen by remember(freezeKey, slot) {
        mutableStateOf(live)
    }
    // Home-perf batch 3: a landed (non-pending) decision is
    // frozen for the entry by design, so most Home cards need
    // no freeze effect at all. Only pending art watches for
    // its record to land (placeholder -> first art, once).
    if (frozen.pending) {
        LaunchedEffect(live) {
            frozen = freezeArtDecision(frozen, live)
        }
    }
    val decision = frozen
    // Audit #3: load state is keyed by the DECISION, not
    // just the entry. A provider-art error must not block
    // the landed record art, and loaded-cover from the old
    // picture must not hide the monogram before its
    // replacement paints (transparent flash).
    var failed by remember(freezeKey, slot, decision.cacheKey) {
        mutableStateOf(false)
    }
    // Perf audit: monogram under opaque loaded art is pure
    // overdraw/text layout per entering card. Drop it only
    // once loaded art actually covers the slot (intrinsic
    // aspect matches, or crop-wide still); Fit bars keep it.
    var loadedCover by remember(
        freezeKey, slot, decision.cacheKey,
    ) {
        mutableStateOf(false)
    }
    if (decision.requestResolve) {
        LaunchedEffect(decision.identityKey) {
            UiData.bridge.requestArtRecord(
                item, decision.urgentResolve,
            )
        }
    }
    if (onWideArtChanged != null) {
        LaunchedEffect(decision.wideArt, decision.pending) {
            onWideArtChanged(decision.wideArt, decision.pending)
        }
    }
    val density = LocalDensity.current.density
    val decode = remember(
        slot, decision.wideArt, density, DataSaverPrefs.enabled,
    ) {
        artDecodeSize(
            slot, decision.wideArt, density,
            DataSaverPrefs.enabled,
        )
    }
    val context = LocalContext.current
    val colorScope = rememberCoroutineScope()
    // Home-stutter fix: Coil can re-fire onSuccess on
    // recomposition; sampling launch per fire churned
    // Default + a state write attempt per page. Sample
    // each art key once per entry.
    val sampledColorKey = remember(freezeKey, slot) {
        arrayOfNulls<String>(1)
    }
    val sampledColorInFlight = remember(freezeKey, slot) {
        arrayOfNulls<String>(1)
    }
    // Accurate+instant: persisted assigned colour for
    // this title+poster identity paints before any
    // sampling; sampling then never recolours it.
    if (onArtColor != null && artColorPersisted) {
        LaunchedEffect(decision.cacheKey) {
            val key = titleCardColorKey(item, decision.cacheKey)
            val raw = UiData.bridge.titleCardColor(key)
            val decoded = FeaturedColorTool
                .decodePalette(raw)
            if (decoded != null) {
                sampledColorKey[0] = decision.cacheKey
                val pool = FeaturedColorTool
                    .decodeCandidates(raw)
                onArtColor(
                    FeaturedPalette(
                        decoded.first, decoded.second,
                        pool.ifEmpty {
                            listOf(
                                FeaturedColorCandidate(
                                    decoded.first, 1f,
                                ),
                            )
                        },
                    ),
                    key,
                )
            }
        }
    }
    val request = remember(decision.cacheKey, decode) {
        if (decision.url.isBlank()) null else artImageRequest(
            context, decision, density,
            DataSaverPrefs.enabled,
        )
    }
    // Slow-scroll: memory-warm covering art skips monogram
    // text layout + gradient from frame one (pixels
    // identical, opaque art covered them) and avoids the
    // onSuccess state-flip recomposition per entering card.
    val predictedCover = cropAllArt || cropWideArt ||
        slot == ArtSlot.POSTER_DETAIL ||
        slot.wide == decision.wideArt
    val memoryWarmCover = remember(request) {
        predictedCover && request?.memoryCacheKey?.let { key ->
            coil3.SingletonImageLoader.get(context)
                .memoryCache?.get(
                    coil3.memory.MemoryCache.Key(key),
                ) != null
        } == true
    }
    val showCover = loadedCover || memoryWarmCover
    Box(
        modifier = modifier
            .then(
                if (reserveAspect) {
                    Modifier.aspectRatio(decision.aspect)
                } else Modifier
            )
            .then(
                if (showCover) Modifier else Modifier.background(
                    NovaColors.posterGradient(
                        title.ifBlank { item.icon },
                    ),
                )
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!showCover) {
            MonogramArt(
                title = title, type = item.type, compact = compact,
            )
        }
        if (request != null && !failed) {
            AsyncImage(
                model = request,
                contentDescription = null,
                // Full art, never cropped, except landscape
                // still art filling its exact thumb box.
                contentScale = if (
                    cropAllArt ||
                    (cropWideArt && decision.wideArt)
                ) {
                    ContentScale.Crop
                } else {
                    ContentScale.Fit
                },
                placeholder = TransparentPainter,
                error = TransparentPainter,
                onSuccess = { state ->
                    if (onArtColor != null) {
                        val bitmap = (state.result.image as?
                            coil3.BitmapImage)?.bitmap
                        val key = decision.cacheKey
                        if (bitmap != null &&
                            sampledColorKey[0] != key &&
                            sampledColorInFlight[0] != key
                        ) {
                            sampledColorInFlight[0] = key
                            colorScope.launch {
                                try {
                                    var color: FeaturedPalette? = null
                                    var genuineNoColour = false
                                    // Sequential retry: Coil re-fires
                                    // cannot burn the budget, and a
                                    // settled page still retries.
                                    for (attempt in 0 until 3) {
                                        val outcome = withContext(
                                            Dispatchers.Default,
                                        ) {
                                            featuredArtColorResult(
                                                key, bitmap,
                                            )
                                        }
                                        color = outcome.palette
                                        genuineNoColour =
                                            outcome.genuineNoColour
                                        if (color != null ||
                                            genuineNoColour
                                        ) break
                                        if (attempt < 2) delay(250)
                                    }
                                    // v6: grey/banned-only art is
                                    // final; sampling FAILURE sets
                                    // no mark and retries on next
                                    // composition/scroll.
                                    if (color != null ||
                                        genuineNoColour
                                    ) {
                                        sampledColorKey[0] = key
                                    }
                                    if (color != null) {
                                        onArtColor(
                                            color,
                                            titleCardColorKey(
                                                item, key,
                                            ),
                                        )
                                    }
                                } finally {
                                    if (sampledColorInFlight[0] == key) {
                                        sampledColorInFlight[0] = null
                                    }
                                }
                            }
                        }
                    }
                    val intrinsic = state.painter.intrinsicSize
                    // Polish v1.2.320: memory-warm cover already
                    // shows; writing loadedCover only recomposed
                    // every entering warm card once.
                    if (!memoryWarmCover) loadedCover =
                        cropAllArt || cropWideArt ||
                        (intrinsic.width > 0f &&
                            intrinsic.height > 0f &&
                            kotlin.math.abs(
                                intrinsic.width / intrinsic.height -
                                    decision.aspect,
                            ) < 0.05f)
                },
                onError = {
                    failed = true
                    if (decision.fromRecord) {
                        UiData.bridge.markArtSuspect(item)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}


/** One ranked, poster-appropriate Featured colour. */
data class FeaturedColorCandidate(
    val color: Color,
    /** Cluster score relative to the primary (1 = primary). */
    val weight: Float,
)

/**
 * Smart Featured palette: primary + harmonious secondary
 * + ranked alternatives from the same artwork, so the
 * sequence-aware picker can avoid neighbour repeats
 * without inventing a colour the poster does not have.
 */
data class FeaturedPalette(
    val primary: Color,
    val secondary: Color?,
    val candidates: List<FeaturedColorCandidate> = listOf(
        FeaturedColorCandidate(primary, 1f),
    ),
)

/** Persisted title-card colour key: title identity +
 *  poster identity. Art identity change = new key =
 *  re-sample; same poster never recolours. */
fun titleCardColorKey(item: StreamItem, artKey: String): String =
    "${item.type}|${item.id}|${artKey.hashCode()}|c6"

/**
 * Title-card colour assignment v6 (Mohammed
 * 2026-12-29, Series screenshot: Only Murders green
 * above Esref green, Whispers teal beside American
 * Dad teal). v4 failed because assignment ran in
 * sampling-completion order checking only scan-order
 * neighbours, restored colours were single-primary
 * pins, pins were global/neighbour-blind, and
 * placed/recent were global maps keyed only by index
 * (cross-list collisions).
 *
 * v5: list-scoped sessions (screen+category+sort+
 * columns); candidate pool (top 8, weights) is
 * persisted under |c6 and a restored colour enters
 * as a candidate, never a pin; neighbour check
 * covers ALL 8 directions against cards already
 * solved in this session, so a below/right card
 * solved first still forces the later above/left
 * card to spend a different family; shown cards
 * never recolour, insertion resolves unshown only;
 * same session+title+poster paints identically on
 * scroll/back/tab/reopen. Never same perceptual
 * family touching when a candidate allows it,
 * >=75 degrees preferred, max-distance + lightness
 * fallback. Neutral -> one 350ms fade (card side).
 */
object TitleCardColorAssignment {
    private const val MAX = 512
    private const val WINDOW = 12
    private const val MAX_SESSIONS = 24

    private class Session {
        val placed = LinkedHashMap<Int, FeaturedPalette>()
        val recent = ArrayDeque<FeaturedPalette>()
        val solvedByKey =
            LinkedHashMap<String, FeaturedPalette>()
        val solvedByIdentity =
            LinkedHashMap<String, FeaturedPalette>()
        val pending = mutableListOf<Pending>()
        var flushScheduled = false
        var flushGeneration = 0
    }

    private class Pending(
        val key: String,
        val sampled: FeaturedPalette,
        val index: Int,
        val columns: Int,
        val callbacks: MutableList<(FeaturedPalette) -> Unit>,
    )

    // Observable solved state (v6), PER CARD: a solve
    // recomposes only its own card, never the grid
    // (no-stutter gate). Disposal/session change
    // cannot lose a colour delivered only by callback.
    private val solvedFlows =
        java.util.concurrent.ConcurrentHashMap<
            String, MutableStateFlow<FeaturedPalette?>,
            >()

    fun solvedFlow(
        identity: String,
        session: String,
    ): StateFlow<FeaturedPalette?> =
        solvedFlows.getOrPut("$session|$identity") {
            MutableStateFlow(peek(identity, session))
        }

    // Test/diagnostic counter only; cards never
    // collect this (that would recompose the grid).
    private val _solvedVersion = MutableStateFlow(0)
    val solvedVersion: StateFlow<Int> =
        _solvedVersion.asStateFlow()

    private val handler: Handler? by lazy {
        runCatching {
            Handler(Looper.getMainLooper())
        }.getOrNull()
    }

    private val sessions =
        object : LinkedHashMap<String, Session>(
            16, 0.75f, true,
        ) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, Session>,
            ) = size > MAX_SESSIONS
        }

    private fun session(name: String): Session =
        sessions.getOrPut(name) { Session() }

    @Synchronized
    fun peek(
        identity: String,
        session: String = "default",
    ): FeaturedPalette? =
        sessions[session]?.solvedByIdentity?.get(identity)

    /**
     * Instant first paint (Mohammed hard requirement
     * 2026-12-29): synchronous peek of the persisted
     * candidate pool BEFORE composition, solved
     * against this session's neighbours immediately.
     * Known/cached/prefetched cards paint exact colour
     * on frame one — no neutral panel, no fade, no
     * colour pop in front of the user.
     */
    fun peekPersisted(
        identity: String,
        session: String = "default",
        index: Int = -1,
        columns: Int = 3,
    ): FeaturedPalette? {
        peek(identity, session)?.let { return it }
        val (key, raw) = UiData.bridge
            .titleCardColorForIdentity(identity)
            ?: return null
        val decoded = FeaturedColorTool.decodePalette(raw)
            ?: return null
        val pool = FeaturedColorTool.decodeCandidates(raw)
        return assign(
            key,
            FeaturedPalette(
                decoded.first, decoded.second,
                pool.ifEmpty {
                    listOf(
                        FeaturedColorCandidate(
                            decoded.first, 1f,
                        ),
                    )
                },
            ),
            index, columns, session,
        )
    }

    @Synchronized
    fun assign(
        key: String,
        sampled: FeaturedPalette,
        index: Int = -1,
        columns: Int = 3,
        session: String = "default",
    ): FeaturedPalette {
        val s = session(session)
        s.solvedByKey[key]?.let { solved ->
            place(s, index, solved)
            return solved
        }
        val options = optionsFor(sampled)
        val neighbours = neighbourPalettes(s, index, columns)
        val chosen = choose(s, options, neighbours)
        return commit(
            s, session, key, sampled, options, chosen,
            index,
        )
    }

    private fun optionsFor(
        sampled: FeaturedPalette,
    ): List<FeaturedColorCandidate> {
        val sanitized = FeaturedColorTool.sanitize(
            sampled.candidates,
        )
        val nonYellow = sanitized.filter {
            val hsl = FeaturedColorTool.hslOf(it.color)
            hsl.hue !in 40f..58f || hsl.saturation < 0.07f
        }
        val clean = nonYellow.ifEmpty { sanitized }
        // v6: NO charcoal candidate. Charcoal could win
        // (never neighbour-penalised) and pin forever,
        // turning the Series grid grey (Mohammed
        // 2026-12-29). A colourful poster always spends
        // a real max-distance colour, even if it must
        // clash; charcoal only for genuine grey art
        // (sampler returns no palette).
        return clean.ifEmpty {
            listOf(
                FeaturedColorCandidate(sampled.primary, 1f),
            )
        }.take(8)
    }

    @Synchronized
    private fun commit(
        s: Session,
        session: String,
        key: String,
        sampled: FeaturedPalette,
        options: List<FeaturedColorCandidate>,
        chosen: FeaturedColorCandidate,
        index: Int,
    ): FeaturedPalette {
        s.solvedByKey[key]?.let { solved ->
            place(s, index, solved)
            return solved
        }
        val identity = key.split('|').take(2)
            .joinToString("|")
        val secondary = sampled.secondary?.takeIf {
            FeaturedColorTool.isAllowedCandidate(it)
        } ?: options.firstOrNull {
            it.color != chosen.color
        }?.color
        val assigned = FeaturedPalette(
            primary = chosen.color,
            secondary = secondary,
            candidates = options,
        )
        s.solvedByKey[key] = assigned
        s.solvedByIdentity[identity] = assigned
        _solvedVersion.value += 1
        solvedFlows["$session|$identity"]?.value = assigned
        trim(s.solvedByKey); trim(s.solvedByIdentity)
        place(s, index, assigned)
        UiData.bridge.saveTitleCardColor(
            key,
            FeaturedColorTool.encodePaletteWithCandidates(
                assigned.primary, assigned.secondary,
                options,
            ),
        )
        return assigned
    }

    private fun trim(
        map: LinkedHashMap<String, FeaturedPalette>,
    ) {
        while (map.size > MAX) {
            map.remove(map.keys.first())
        }
    }

    private fun place(
        s: Session,
        index: Int,
        palette: FeaturedPalette,
    ) {
        if (index >= 0) {
            s.placed[index] = palette
            while (s.placed.size > MAX) {
                s.placed.remove(s.placed.keys.first())
            }
        }
        s.recent.remove(palette)
        s.recent.addLast(palette)
        while (s.recent.size > WINDOW) s.recent.removeFirst()
    }

    /** All 8 directions: cards solved below/right
     *  first (async sampling) still constrain this
     *  card. This is the v4 hole. */
    private fun neighbourPalettes(
        s: Session,
        index: Int,
        columns: Int,
    ): List<FeaturedPalette> {
        if (index < 0) return s.recent.toList()
        val cols = columns.coerceIn(1, 64)
        val col = index % cols
        val positions = mutableListOf<Int>()
        for (dr in -1..1) {
            for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val c = col + dc
                if (c !in 0 until cols) continue
                val pos = index + dr * cols + dc
                if (pos >= 0) positions += pos
            }
        }
        return positions.mapNotNull { s.placed[it] }
            .distinct()
    }

    private fun choose(
        s: Session,
        options: List<FeaturedColorCandidate>,
        neighbours: List<FeaturedPalette>,
    ): FeaturedColorCandidate {
        if (neighbours.isEmpty()) {
            return options.first()
        }
        return options.maxByOrNull {
            scoreOf(it, neighbours)
        } ?: options.first()
    }

    private fun scoreOf(
        c: FeaturedColorCandidate,
        neighbours: List<FeaturedPalette>,
    ): Float {
        run {
            val hue = FeaturedColorTool
                .renderedHueOf(c.color)
            val family = FeaturedColorTool
                .perceptualFamilyOf(c.color)
            var value = c.weight
            for (n in neighbours) {
                val nFamily = FeaturedColorTool
                    .perceptualFamilyOf(n.primary)
                if (family >= 0 && family == nFamily) {
                    value -= 10f
                }
                val nHue = FeaturedColorTool
                    .renderedHueOf(n.primary)
                if (hue != null && nHue != null) {
                    val d = FeaturedColorTool
                        .hueDistance(hue, nHue)
                    if (d < 75f) {
                        value -= (75f - d) / 25f
                    }
                    val lightGap = kotlin.math.abs(
                        FeaturedColorTool.hslOf(c.color)
                            .lightness -
                            FeaturedColorTool.hslOf(n.primary)
                                .lightness,
                    )
                    if (d < 45f && lightGap < 0.10f) {
                        value -= 0.5f
                    }
                }
            }
            // v6: no recent/offscreen penalty; only
            // same-window touching neighbours score.
            return value
        }
    }

    /**
     * Buffered visible-window solve: candidates are
     * collected briefly (poster sampling is async and
     * out of order), then solved in deterministic
     * index order against all-8 neighbours, with
     * backtracking so no touching family remains
     * when a valid assignment exists.
     * Already-solved cards callback immediately
     * (scroll/back/tab instant, never recoloured).
     */
    fun submit(
        key: String,
        sampled: FeaturedPalette,
        index: Int,
        columns: Int,
        session: String,
        callback: (FeaturedPalette) -> Unit,
    ) {
        var immediate: FeaturedPalette? = null
        var flushNow = false
        synchronized(this) {
            val s = session(session)
            immediate = s.solvedByKey[key]
            if (immediate == null) {
                val existing = s.pending
                    .firstOrNull { it.key == key }
                if (existing != null) {
                    existing.callbacks += callback
                } else {
                    s.pending += Pending(
                        key, sampled, index, columns,
                        mutableListOf(callback),
                    )
                }
                // Visible window + next rows ready:
                // solve now instead of waiting.
                flushNow = s.pending.size >=
                    (columns.coerceIn(1, 6) * 4)
                if (!flushNow && !s.flushScheduled) {
                    s.flushScheduled = true
                    val generation = ++s.flushGeneration
                    handler?.postDelayed(
                        {
                            flushScheduled(
                                session, generation,
                            )
                        }, 150,
                    )
                }
            }
        }
        immediate?.let(callback)
        if (flushNow) flush(session)
    }

    private fun backtrackPlan(
        session: String,
        ready: List<Pending>,
    ): Map<String, FeaturedColorCandidate>? {
        if (ready.size < 2 || ready.size > 16) return null
        if (ready.any { it.index < 0 }) return null
        val s = synchronized(this) { session(session) }
        val placedSnapshot = synchronized(this) {
            HashMap(s.placed)
        }
        val options = ready.associate {
            it.key to optionsFor(it.sampled)
        }
        val chosen = LinkedHashMap<
            String, FeaturedColorCandidate,
            >()
        val chosenByIndex = HashMap<Int, Color>()
        var nodes = 0
        fun neighboursOf(p: Pending): List<Color> {
            val cols = p.columns.coerceIn(1, 64)
            val col = p.index % cols
            val out = mutableListOf<Color>()
            for (dr in -1..1) {
                for (dc in -1..1) {
                    if (dr == 0 && dc == 0) continue
                    val c = col + dc
                    if (c !in 0 until cols) continue
                    val pos = p.index + dr * cols + dc
                    if (pos < 0) continue
                    chosenByIndex[pos]?.let { out += it }
                        ?: placedSnapshot[pos]?.let {
                            out += it.primary
                        }
                }
            }
            return out
        }
        fun search(i: Int): Boolean {
            if (i >= ready.size) return true
            if (++nodes > 5000) return false
            val p = ready[i]
            val neighbours = neighboursOf(p)
            val ordered = options[p.key].orEmpty()
                .sortedByDescending { candidate ->
                    scoreOf(
                        candidate,
                        neighbours.map {
                            FeaturedPalette(it, null)
                        },
                    )
                }
            for (candidate in ordered) {
                val family = FeaturedColorTool
                    .perceptualFamilyOf(candidate.color)
                val clash = family >= 0 && neighbours.any {
                    FeaturedColorTool
                        .perceptualFamilyOf(it) == family
                }
                if (clash) continue
                chosen[p.key] = candidate
                chosenByIndex[p.index] = candidate.color
                if (search(i + 1)) return true
                chosen.remove(p.key)
                chosenByIndex.remove(p.index)
            }
            return false
        }
        return if (search(0)) HashMap(chosen) else null
    }

    private fun flushScheduled(
        session: String,
        generation: Int,
    ) {
        synchronized(this) {
            val s = sessions[session] ?: return
            // Stale timer (manual/immediate flush won):
            // never clear newer pending work.
            if (generation != s.flushGeneration) return
        }
        flush(session)
    }

    fun flush(session: String) {
        val ready: List<Pending>
        synchronized(this) {
            val s = sessions[session] ?: return
            s.flushScheduled = false
            s.flushGeneration += 1
            ready = s.pending.sortedWith(
                compareBy(
                    { if (it.index < 0) Int.MAX_VALUE
                        else it.index },
                    { it.key },
                ),
            )
            s.pending.clear()
        }
        // Backtracking window solve: greedy can paint
        // a centre card touching a family when every
        // candidate clashes an earlier choice, even
        // though a no-touch assignment exists. Search
        // (bounded) for one; fall back to greedy.
        val plan = backtrackPlan(session, ready)
        for (p in ready) {
            val chosen = plan?.get(p.key)
            val solved = if (chosen != null) {
                synchronized(this) {
                    commit(
                        session(session), session, p.key,
                        p.sampled, optionsFor(p.sampled),
                        chosen, p.index,
                    )
                }
            } else {
                assign(
                    p.key, p.sampled, p.index,
                    p.columns, session,
                )
            }
            p.callbacks.forEach { it(solved) }
        }
    }

    @Synchronized
    fun clearForTest() {
        sessions.clear()
        solvedFlows.clear()
        _solvedVersion.value = 0
    }
}

/** Bounded per-title cache of sampled Featured palettes. */
private val featuredArtColors =
    java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, FeaturedPalette>(64, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, FeaturedPalette>,
            ) = size > 96
        }
    )

/**
 * Smart poster colour picker (Mohammed 2026-12-27).
 * Off-main on a 48x27 sample, pixels are clustered into
 * 36 hue bands x 2 lightness bands and scored by
 * coverage x saturation x usable brightness, with hard
 * penalties so the picker ignores what he dislikes:
 * skin tones (faces), near-black, near-white, brown,
 * olive/yellow-green and muted/desaturated areas are
 * down-weighted to near zero, while a small neon logo
 * cannot beat a real vivid field (coverage counts).
 * The best cluster is the primary; the best cluster at
 * least 45 degrees of hue away (and at least 18% of the
 * primary score) is the harmonious secondary, so the
 * info gradient can travel primary -> secondary like
 * the artwork itself. Grey-only art returns a grey
 * primary (caller steers it to plum); all black/white
 * art returns null and the caller keeps its
 * deterministic title-hue fallback. Cached by art cache
 * key (per title), so swiping back never re-samples.
 */
/**
 * v6 sampling queue: bounded FIFO, 2 workers, visible
 * cards first. v5 tryAcquire(1500ms) dropped samples
 * under herd load and the caller marked them sampled,
 * leaving colourful cards charcoal. Nothing is
 * dropped here: every queued sample eventually runs.
 */
object ArtColorSamplingQueue {
    private class Job<T>(
        val priority: Int,
        val sequence: Long,
        val task: () -> T,
    ) : Comparable<Job<T>> {
        val future =
            java.util.concurrent.CompletableFuture<T>()
        override fun compareTo(other: Job<T>): Int =
            compareValuesBy(
                this, other,
                { it.priority }, { it.sequence },
            )
    }

    private val queue =
        java.util.concurrent.PriorityBlockingQueue<Job<*>>()
    private val sequence =
        java.util.concurrent.atomic.AtomicLong(0)
    @Volatile private var started = false

    private fun ensureWorkers() {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
            repeat(2) { worker ->
                Thread({
                    while (true) {
                        val job = queue.take()
                        @Suppress("UNCHECKED_CAST")
                        val typed = job as Job<Any?>
                        runCatching { typed.task() }
                            .onSuccess {
                                typed.future.complete(it)
                            }
                            .onFailure {
                                typed.future
                                    .completeExceptionally(it)
                            }
                    }
                }, "art-color-sample-$worker").apply {
                    isDaemon = true
                    start()
                }
            }
        }
    }

    fun <T> submit(
        visible: Boolean = true,
        task: () -> T,
    ): T {
        ensureWorkers()
        val job = Job(
            if (visible) 0 else 1,
            sequence.getAndIncrement(), task,
        )
        queue.put(job)
        return job.future.get()
    }

    /** Fire-and-forget on the same bounded 2 workers:
     *  prefetch never spawns a thread per poster. */
    fun submitAsync(
        visible: Boolean = false,
        task: () -> Unit,
    ) {
        ensureWorkers()
        queue.put(
            Job(
                if (visible) 0 else 1,
                sequence.getAndIncrement(), task,
            ),
        )
    }
}

/** palette null + genuineNoColour = grey/banned-only
 *  art (charcoal is correct). palette null + not
 *  genuine = sampling failure (retry, never mark). */
data class ArtColorOutcome(
    val palette: FeaturedPalette?,
    val genuineNoColour: Boolean,
)

internal fun featuredArtColorResult(
    key: String,
    bitmap: android.graphics.Bitmap,
    visible: Boolean = true,
): ArtColorOutcome {
    featuredArtColors[key + "|dom4"]?.let {
        return ArtColorOutcome(it, false)
    }
    return runCatching {
        ArtColorSamplingQueue.submit(visible) {
            featuredArtColorLocked(key, bitmap)
        }
    }.fold(
        onSuccess = { palette ->
            ArtColorOutcome(palette, palette == null)
        },
        onFailure = { ArtColorOutcome(null, false) },
    )
}

internal fun featuredArtColor(
    key: String,
    bitmap: android.graphics.Bitmap,
): FeaturedPalette? =
    featuredArtColorResult(key, bitmap).palette

private fun featuredArtColorLocked(
    key: String,
    bitmap: android.graphics.Bitmap,
): FeaturedPalette? {
    featuredArtColors[key + "|dom4"]?.let { return it }
    val sampled = runCatching {
        // Batch 4 (audit #14): scale-draw straight into the
        // 48x27 sample instead of copying the full hardware
        // bitmap first (up to ~3MB per title). The full copy
        // remains only as a fallback if a device refuses to
        // draw a hardware bitmap into a software canvas
        // (empty sample), so colours never regress.
        fun sampleFrom(source: android.graphics.Bitmap): IntArray {
            val small = android.graphics.Bitmap.createBitmap(
                48, 27, android.graphics.Bitmap.Config.ARGB_8888,
            )
            val canvas = android.graphics.Canvas(small)
            val paint = android.graphics.Paint(
                android.graphics.Paint.FILTER_BITMAP_FLAG,
            )
            canvas.drawBitmap(
                source, null,
                android.graphics.RectF(0f, 0f, 48f, 27f),
                paint,
            )
            val out = IntArray(48 * 27)
            small.getPixels(out, 0, 48, 0, 0, 48, 27)
            small.recycle()
            return out
        }
        // Hardware bitmaps cannot be drawn into a software
        // canvas on many devices (throws, swallowed by
        // runCatching -> null palette -> invented fallback
        // colour: Mohammed's red art / teal info). Copy to
        // software FIRST, once per title, off-main.
        var pixels: IntArray
        if (bitmap.config ==
            android.graphics.Bitmap.Config.HARDWARE
        ) {
            val software = bitmap.copy(
                android.graphics.Bitmap.Config.ARGB_8888,
                false,
            )
            if (software != null) {
                try {
                    pixels = sampleFrom(software)
                } finally {
                    software.recycle()
                }
            } else {
                pixels = sampleFrom(bitmap)
            }
        } else {
            pixels = sampleFrom(bitmap)
        }
        // 36 hue bands x 2 lightness bands: r,g,b,weight.
        val clusters = Array(72) { DoubleArray(4) }
        for (px in pixels) {
            if (android.graphics.Color.alpha(px) < 200) continue
            val r = android.graphics.Color.red(px) / 255.0
            val g = android.graphics.Color.green(px) / 255.0
            val b = android.graphics.Color.blue(px) / 255.0
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val delta = max - min
            val sat = if (max <= 0.0) 0.0 else delta / max
            // Ignore near-black and near-white outright.
            if (max < 0.07 || min > 0.90) continue
            if (sat < 0.18 || delta <= 0.001) continue
            val hue = when (max) {
                r -> ((g - b) / delta + 6.0) % 6.0
                g -> (b - r) / delta + 2.0
                else -> (r - g) / delta + 4.0
            } * 60.0
            // Banned tones never pick the colour: skin,
            // brown and olive/yellow-green are excluded,
            // not vividified. Desaturated slate (sat>=0.18)
            // is a real art colour and stays exact.
            val skin = hue in 5.0..48.0 && r > g && g > b &&
                sat in 0.12..0.68 && max in 0.25..0.98 &&
                (r - b) in 0.08..0.45
            if (skin) continue
            if (hue in 12.0..38.0 && max < 0.42) continue
            if (hue in 58.0..98.0) continue
            var factor = 1.0
            if (sat < 0.30) factor *= 0.70
            // Dominant means coverage first: the old
            // sat^2 x brightness-sin score let a small
            // vivid logo beat the art's real field and
            // punished bright red walls.
            val weight = (0.35 + 0.65 * sat) * factor
            val band = if (max < 0.5) 0 else 36
            val cluster = clusters[band + (hue / 10.0).toInt() % 36]
            cluster[0] += r * weight
            cluster[1] += g * weight
            cluster[2] += b * weight
            cluster[3] += weight
        }
        fun clusterColor(c: DoubleArray): Color =
            // Exact sampled average: never saturate it up
            // (approved v4 slate stays slate).
            Color(
                (c[0] / c[3]).toFloat(),
                (c[1] / c[3]).toFloat(),
                (c[2] / c[3]).toFloat(),
            )
        fun clusterHue(c: DoubleArray): Double {
            val r = c[0] / c[3]; val g = c[1] / c[3]
            val b = c[2] / c[3]
            val max = maxOf(r, g, b); val min = minOf(r, g, b)
            val delta = max - min
            if (delta <= 0.001) return 285.0
            return when (max) {
                r -> ((g - b) / delta + 6.0) % 6.0
                g -> (b - r) / delta + 2.0
                else -> (r - g) / delta + 4.0
            } * 60.0
        }
        val ranked = clusters.filter { it[3] > 0.0 }
            .sortedByDescending { it[3] }
        val best = ranked.firstOrNull()
            ?: return@runCatching null
        // Ranked real art colours, hue-distinct, then
        // FeaturedColorTool decides what may paint:
        // banned tones drop while an allowed real colour
        // exists; vivid same-hue only as last resort.
        val raw = mutableListOf(
            FeaturedColorCandidate(clusterColor(best), 1f),
        )
        val selectedHues = mutableListOf(clusterHue(best))
        for (c in ranked.drop(1)) {
            if (raw.size >= 8) break
            val ratio = (c[3] / best[3]).toFloat()
            if (ratio < 0.05f) break
            val hue = clusterHue(c)
            val tooClose = selectedHues.any { selected ->
                val d = kotlin.math.abs(hue - selected)
                minOf(d, 360.0 - d) < 28.0
            }
            if (tooClose) continue
            raw += FeaturedColorCandidate(clusterColor(c), ratio)
            selectedHues += hue
        }
        val candidates = FeaturedColorTool.sanitize(raw)
            .take(8)
        if (candidates.isEmpty()) return@runCatching null
        val primaryHue = clusterHue(
            doubleArrayOf(
                candidates[0].color.red.toDouble(),
                candidates[0].color.green.toDouble(),
                candidates[0].color.blue.toDouble(),
                1.0,
            ),
        )
        val secondary = candidates.drop(1).firstOrNull {
            val hue = FeaturedColorTool.hslOf(it.color).hue
            val d = kotlin.math.abs(hue - primaryHue)
            minOf(d, 360.0 - d) >= 45.0 && it.weight >= 0.18f
        }
        FeaturedPalette(
            candidates[0].color,
            secondary?.color,
            candidates,
        )
    }.getOrThrow()
    if (sampled != null) featuredArtColors[key + "|dom4"] = sampled
    return sampled
}

/**
 * Batch 6/6: THE exact Coil request for one art decision —
 * one builder shared by [ArtDecisionImage] (visible paint)
 * and every prefetch tier, so a prefetched bitmap is
 * byte-for-byte the memory/disk entry the card later asks
 * for: same record URL, same slot decode size, same
 * identity|slot|version memory+disk keys, same smaller-slot
 * placeholder key, hardware bitmaps, 120ms crossfade (Coil
 * skips it on memory hits, so warmed art paints instantly).
 */
fun artDecodeSize(
    slot: ArtSlot,
    wideArt: Boolean,
    density: Float,
    dataSaver: Boolean,
): Pair<Int, Int> = when (slot) {
    ArtSlot.BACKDROP_FEATURED ->
        // Portrait fallback must decode portrait (v1.2.317):
        // a wide target stored a bitmap narrower than the
        // FILL request, so Coil rejected it and re-decoded
        // on every Featured page re-entry.
        com.neo.novastream.data.PosterDecodeSize.hero(
            density, wide = wideArt,
        )
    ArtSlot.POSTER_DETAIL ->
        com.neo.novastream.data.PosterDecodeSize.hero(
            density, wide = wideArt,
        )
    ArtSlot.POSTER_THUMB, ArtSlot.BACKDROP_THUMB,
    ArtSlot.EPISODE_STILL ->
        if (wideArt) {
            com.neo.novastream.data.PosterDecodeSize.grid(
                density, thumb = true, fitLogo = false,
                dataSaver = dataSaver,
            )
        } else {
            // Portrait thumb art (Downloads poster, episode
            // poster fallback): landscape target upscaled
            // 1.7x and never cache-valid for FILL.
            val d = density.coerceIn(1f, 4f)
            (64f * d).toInt().coerceIn(128, 192) to
                (96f * d).toInt().coerceIn(192, 288)
        }
    ArtSlot.POSTER_GRID ->
        com.neo.novastream.data.PosterDecodeSize.grid(
            density, thumb = false, fitLogo = false,
            dataSaver = dataSaver,
        )
}

/**
 * Fetched TMDB size segment for the disk key (v1.2.317):
 * pictureKey strips it, so grid w342 and hero w1280 of
 * one picture shared ONE disk entry — grid re-decoded
 * hero bytes, hero could upscale thumb bytes forever.
 */
fun tmdbSizeSegment(url: String): String {
    val marker = "/t/p/"
    val start = url.indexOf(marker)
    if (start < 0) return "src"
    val segStart = start + marker.length
    val segEnd = url.indexOf('/', segStart)
    if (segEnd < 0) return "src"
    return url.substring(segStart, segEnd)
}

fun artImageRequest(
    context: android.content.Context,
    decision: UiArtDecision,
    density: Float,
    dataSaver: Boolean,
    prefetch: Boolean = false,
): ImageRequest {
    val decode = artDecodeSize(
        decision.slot, decision.wideArt, density, dataSaver,
    )
    // Placeholder decode bucket must match the smaller
    // slot's own request memory key exactly.
    val placeholderSlot = ArtSlot.entries.firstOrNull {
        it.key == decision.slot.placeholderKey
    } ?: decision.slot
    val placeholderDecode = artDecodeSize(
        placeholderSlot, placeholderSlot.wide, density, dataSaver,
    )
    // v1.2.317: explicit scale+precision. Coil defaults
    // (FIT+EXACT) differed from AsyncImage's fill-in
    // (contentScale + INEXACT), so prefetch stored a
    // bitmap the visible FILL request rejected ->
    // re-decode every entry; EXACT also added a scale
    // alloc per grid poster.
    val fill = decision.slot == ArtSlot.BACKDROP_FEATURED ||
        (decision.slot == ArtSlot.EPISODE_STILL && decision.wideArt)
    return ImageRequest.Builder(context)
        .data(decision.url)
        .size(decode.first, decode.second)
        .scale(if (fill) Scale.FILL else Scale.FIT)
        .precision(Precision.INEXACT)
        // Grid/thumb paint instantly; fade only hero slots.
        .crossfade(
            if (decision.slot == ArtSlot.POSTER_DETAIL ||
                decision.slot == ArtSlot.BACKDROP_FEATURED
            ) 120 else 0
        )
        .memoryCacheKey(
            decision.cacheKey +
                "|${decode.first}x${decode.second}"
        )
        .diskCacheKey(decision.pictureKey + "|" + tmdbSizeSegment(decision.url))
        .placeholderMemoryCacheKey(
            decision.placeholderCacheKey +
                "|${placeholderDecode.first}" +
                "x${placeholderDecode.second}"
        )
        .allowHardware(true)
        .apply { extras[PrefetchExtraKey] = prefetch }
        .build()
}

/** Prefetch outcome counts for the tier log line: how much
 *  was enqueued cold vs already memory-warm vs still
 *  waiting on a record resolve (no URL to warm yet). */
data class ArtPrefetchStats(
    val enqueued: Int = 0,
    val memoryHits: Int = 0,
    val pendingRecords: Int = 0,
    /** Skipped: prefetch already saturated (visible wins). */
    val deferred: Int = 0,
) {
    operator fun plus(other: ArtPrefetchStats) = ArtPrefetchStats(
        enqueued + other.enqueued,
        memoryHits + other.memoryHits,
        pendingRecords + other.pendingRecords,
        deferred + other.deferred,
    )
}

// Session seen-set: a tier re-firing (Home recomposition,
// browse window expansion) must never re-enqueue a request
// already in flight. Bounded; a failed prefetch simply
// stays unwarmed and the visible card load retries on
// compose through the normal path.
private val artPrefetchSeen =
    java.util.Collections.synchronizedSet(
        object : LinkedHashSet<String>() {
            override fun add(element: String): Boolean {
                val added = super.add(element)
                while (size > 768) {
                    val it = iterator()
                    if (it.hasNext()) {
                        it.next()
                        it.remove()
                    } else break
                }
                return added
            }
        }
    )

/**
 * Enqueue the exact request for each item+slot, skipping
 * LIVE, blank/pending decisions (their record resolve is
 * requested instead, gated in :data) and memory-cache hits.
 * No gating here — press-down/dwell/Featured callers want
 * it now; tier callers use [prefetchArtTier].
 */
/**
 * Precompute title-card colour during art prefetch
 * (visible + next rows, catalog tiers) so by scroll
 * arrival the pool is persisted and first paint is
 * exact. Background priority: visible sampling wins.
 * Only the candidate pool is persisted here; the
 * session solve happens synchronously at first paint.
 */
private fun precomputeTitleCardColor(
    item: StreamItem,
    decision: UiArtDecision,
    bitmap: android.graphics.Bitmap,
) {
    val key = titleCardColorKey(item, decision.cacheKey)
    if (UiData.bridge.titleCardColor(key) != null) return
    // Same bounded 2-worker queue, background
    // priority: prefetch never competes with scroll
    // or visible sampling, no thread per poster.
    ArtColorSamplingQueue.submitAsync(visible = false) {
        val palette = runCatching {
            featuredArtColorLocked(decision.cacheKey, bitmap)
        }.getOrNull() ?: return@submitAsync
        if (UiData.bridge.titleCardColor(key) == null) {
            UiData.bridge.saveTitleCardColor(
                key,
                FeaturedColorTool
                    .encodePaletteWithCandidates(
                        palette.primary, palette.secondary,
                        palette.candidates,
                    ),
            )
        }
    }
}

fun prefetchArt(
    context: android.content.Context,
    items: List<StreamItem>,
    slot: ArtSlot,
): ArtPrefetchStats {
    if (items.isEmpty()) return ArtPrefetchStats()
    val density = context.resources.displayMetrics.density
    val dataSaver = DataSaverPrefs.enabled
    val loader = coil3.SingletonImageLoader.get(context)
    var stats = ArtPrefetchStats()
    for (item in items) {
        if (item.type == ContentType.LIVE) continue
        val decision = UiData.bridge.artDecision(item, slot)
        if (decision.requestResolve) {
            UiData.bridge.requestArtRecord(
                item, decision.urgentResolve,
            )
        }
        if (decision.url.isBlank()) {
            stats += ArtPrefetchStats(pendingRecords = 1)
            continue
        }
        val decode0 = artDecodeSize(
            slot, decision.wideArt, density, dataSaver,
        )
        val memoryHit = loader.memoryCache?.get(
            coil3.memory.MemoryCache.Key(
                decision.cacheKey +
                    "|${decode0.first}x${decode0.second}"
            ),
        )
        if (memoryHit != null) {
            if (slot == ArtSlot.POSTER_GRID) {
                (memoryHit.image as? coil3.BitmapImage)
                    ?.bitmap?.let { bitmap ->
                        precomputeTitleCardColor(
                            item, decision, bitmap,
                        )
                    }
            }
            stats += ArtPrefetchStats(memoryHits = 1)
            continue
        }
        val decode = artDecodeSize(
            slot, decision.wideArt, density, dataSaver,
        )
        val seenKey = decision.cacheKey +
            "|${decode.first}x${decode.second}"
        if (!artPrefetchSeen.add(seenKey)) {
            stats += ArtPrefetchStats(memoryHits = 1)
            continue
        }
        // Visible priority (v1.2.316): never enqueue past
        // the prefetch in-flight cap. The seen-key is
        // released so a later tier can still warm it; the
        // visible card load is unaffected either way.
        // Synchronous reservation (v1.2.317): the old
        // check-then-enqueue raced Coil's async onStart
        // counter, so concurrent tiers all passed the cap.
        if (!UiData.bridge.tryReservePrefetch()) {
            artPrefetchSeen.remove(seenKey)
            stats += ArtPrefetchStats(deferred = 1)
            continue
        }
        try {
            val request = artImageRequest(
                context, decision, density, dataSaver,
                prefetch = true,
            )
            loader.enqueue(
                if (slot == ArtSlot.POSTER_GRID) {
                    ImageRequest.Builder(request)
                        .listener(
                            onSuccess = { _, result ->
                                (result.image as?
                                    coil3.BitmapImage)
                                    ?.bitmap?.let { bitmap ->
                                        precomputeTitleCardColor(
                                            item, decision,
                                            bitmap,
                                        )
                                    }
                            },
                        )
                        .build()
                } else {
                    request
                },
            )
        } catch (e: Exception) {
            UiData.bridge.releasePrefetch()
            artPrefetchSeen.remove(seenKey)
            throw e
        }
        stats += ArtPrefetchStats(enqueued = 1)
    }
    return stats
}

/**
 * Posters-first tier runner: chunked enqueue that waits
 * out scrolling and visible poster loads (PosterLoads
 * quiet window) before every chunk, so prefetch never
 * competes with what Mohammed is looking at; metadata
 * resolution yields behind the same gate in :data. Logs
 * one measurement line per tier (counts + elapsed) —
 * code/CI cannot prove GT 6 paint, the log + his verdict
 * are the proof.
 */
suspend fun prefetchArtTier(
    context: android.content.Context,
    tier: String,
    items: List<StreamItem>,
    slot: ArtSlot,
    chunk: Int = 3,
) {
    if (items.isEmpty()) return
    val started = System.currentTimeMillis()
    var stats = ArtPrefetchStats()
    for (batch in items.chunked(chunk.coerceAtLeast(1))) {
        UiData.bridge.awaitNotScrolling()
        // Pace against BOTH visible loads and the prefetch
        // burst itself (v1.2.316): chunk N+1 waits for
        // chunk N to drain below the cap instead of
        // stacking a second burst behind the first.
        while (UiData.bridge.posterLoadsYielding() ||
            UiData.bridge.prefetchSaturated()
        ) {
            delay(120)
            UiData.bridge.awaitNotScrolling()
        }
        stats += prefetchArt(context, batch, slot)
        // Yield between chunks so decode/composition of
        // what just landed never shares a frame burst
        // with the next enqueue wave.
        delay(90)
    }
    UiData.bridge.logArtPrefetch(
        "tier=$tier slot=${slot.key} items=${items.size} " +
            "enqueued=${stats.enqueued} " +
            "memoryHits=${stats.memoryHits} " +
            "pendingRecords=${stats.pendingRecords} " +
            "deferred=${stats.deferred} " +
            "ms=${System.currentTimeMillis() - started}",
    )
}

/** Premium monogram fallback art — never an empty gradient card. */
private val monogramBracketRegex = Regex("""[\[\(][^\]\)]*[\]\)]""")
private val monogramQualityRegex = Regex("""(?i)\b(FHD|HD|4K|HEVC|UHD|SD)\b""")
private val whitespaceRegex = Regex("""\s+""")

@Composable
private fun MonogramArt(
    title: String,
    type: ContentType,
    compact: Boolean = false,
) {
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
            start = if (compact) 6.dp else 12.dp,
            end = if (compact) 6.dp else 12.dp,
            top = if (compact) 4.dp else if (isLiveArt) 40.dp else 12.dp,
            bottom = if (compact) 4.dp else if (isLiveArt) 8.dp else 12.dp,
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.75f),
            modifier = Modifier.size(
                if (compact) 16.dp else if (isLiveArt) 22.dp else 28.dp,
            ),
        )
        Spacer(Modifier.height(if (compact) 2.dp else 6.dp))
        Text(
            (if (isLiveArt) cleanLiveChannelName(title) else title.trim())
                .ifBlank { initials },
            color = Color.White,
            style = if (compact || isLiveArt) {
                MaterialTheme.typography.labelMedium
            } else {
                MaterialTheme.typography.titleMedium
            },
            fontWeight = FontWeight.ExtraBold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = if (compact) 2 else if (isLiveArt) 2 else 4,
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
                    .scale(Scale.FILL)
                    .precision(Precision.INEXACT)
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

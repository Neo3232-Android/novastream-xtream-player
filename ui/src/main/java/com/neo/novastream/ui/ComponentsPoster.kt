package com.neo.novastream.ui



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
import androidx.compose.ui.BiasAlignment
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
import com.neo.novastream.ui.colour.ArtColorSamplingQueue
import com.neo.novastream.ui.colour.ColourEngine
import com.neo.novastream.ui.colour.ColourExtraction
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.rememberCoroutineScope

val PrefetchExtraKey = coil3.Extras.Key(default = false)

/** Featured proper-art wait: how long pending Featured
 *  holds provider art back for the proper record before
 *  the bounded provider fallback paints (offline safety).
 *  Recorded titles land from the local snapshot preload
 *  far inside this; only a first-ever network resolve or
 *  a transient failure ever reaches it. */
const val FEATURED_PROPER_ART_WAIT_MS = 2_500L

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
    // Grey/banned-only art is final: the engine
    // freezes the curated fallback instead of
    // waiting forever (charcoal chunk bug).
    onArtNoColour: ((String) -> Unit)? = null,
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
            displayed?.let { previousUrl = it.first }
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
    // B3: no persisted-pool LaunchedEffect here.
    // Pool loading happens in Colour Engine chunk
    // preparation (off Main, scroll-gated); this
    // card only samples its loaded bitmap, after
    // scroll settles, and only while unsolved.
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
                    // Live logos keep their whole mark; title
                    // art fills its box (landscape provider
                    // art in a portrait card must not shrink
                    // to a tiny centred strip with bars).
                    .scale(if (isLive) Scale.FIT else Scale.FILL)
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
                contentScale = if (isLive) {
                    ContentScale.Fit
                } else {
                    ContentScale.Crop
                },
                // Portrait art in a wide box crops toward
                // the upper third (faces/titles), never
                // leaves accent bars around a tiny image.
                alignment = if (isLive) {
                    Alignment.Center
                } else {
                    BiasAlignment(0f, -0.3f)
                },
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
                                // B2: title-card sampling
                                // waits for scroll settle;
                                // leaving composition
                                // cancels stale work.
                                ScrollGate.awaitScrollSettled(
                                    ColourEngine.SETTLE_MS,
                                )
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
                                if (outcome.palette == null &&
                                    outcome.genuineNoColour
                                ) {
                                    onArtNoColour?.invoke(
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
 * source changes. Art always fills that exact box
 * (smart Crop, no bars) whatever its intrinsic aspect.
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
    onArtNoColour: ((String) -> Unit)? = null,
    onArtLoaded: (() -> Unit)? = null,
    // Title cards (B2/B3): sampling is scroll-gated
    // and pool loading lives in chunk preparation
    // only. Featured/detail extraction passes false
    // and samples immediately, exactly as before.
    titleCardColour: Boolean = false,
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
        onArtNoColour = onArtNoColour,
        onArtLoaded = onArtLoaded,
        titleCardColour = titleCardColour,
    )
}

/**
 * Batch 4/6 episode still: one URL decided in :data
 * (own still w300, else series-record backdrop/poster).
 * Exact 104x64 thumb box kept; landscape art fills it,
 * portrait poster fallback smart-crops to fill it too.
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
    onArtNoColour: ((String) -> Unit)? = null,
    onArtLoaded: (() -> Unit)? = null,
    titleCardColour: Boolean = false,
) {
    val slot = live.slot
    // Frozen per entry + slot; quality/Arabic copies of one
    // identity decide the same URL, so they cannot flip art.
    var frozen by remember(freezeKey, slot) {
        mutableStateOf(live)
    }
    // Featured proper-art wait (Mohammed v1.2.416): pending
    // Featured holds provider art back until the proper
    // record lands. Bounded safety only: if no record
    // lands within the wait (offline / transient failure),
    // the provider fallback paints frozen for this entry —
    // and a record landing after that must NOT swap it
    // mid-view, so the freeze effect stops accepting.
    var fallbackAccepted by remember(freezeKey, slot) {
        mutableStateOf(false)
    }
    if (frozen.pending && frozen.fallbackUrl.isNotBlank() &&
        !fallbackAccepted
    ) {
        LaunchedEffect(frozen.identityKey) {
            delay(FEATURED_PROPER_ART_WAIT_MS)
            fallbackAccepted = true
        }
    }
    // Home-perf batch 3: a landed (non-pending) decision is
    // frozen for the entry by design, so most Home cards need
    // no freeze effect at all. Only pending art watches for
    // its record to land (placeholder -> first art, once).
    if (frozen.pending && !fallbackAccepted) {
        LaunchedEffect(live) {
            frozen = freezeArtDecision(frozen, live)
        }
    }
    val decision = if (fallbackAccepted && frozen.pending &&
        frozen.fallbackUrl.isNotBlank()
    ) {
        frozen.withFallback()
    } else {
        frozen
    }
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
    // B3: no persisted-pool LaunchedEffect decode
    // on Main per entering card. Persisted pools
    // load in Colour Engine chunk preparation only
    // (off Main, scroll-gated, whole chunk at once).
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
    // Art always fills its slot now (Crop below), so a
    // loaded picture always covers the monogram.
    val predictedCover = true
    val memoryWarmCover = remember(request) {
        predictedCover && request?.memoryCacheKey?.let { key ->
            coil3.SingletonImageLoader.get(context)
                .memoryCache?.get(
                    coil3.memory.MemoryCache.Key(key),
                ) != null
        } == true
    }
    val showCover = loadedCover || memoryWarmCover
    // First-frame gate counts PROPER art only (Mohammed
    // v1.2.416): provider fallback art loading must never
    // reveal Home as "final Featured". A definitive blank
    // record is final too — its monogram is the art, and
    // no Coil success will ever fire for it.
    if (onArtLoaded != null && decision.properArt &&
        (memoryWarmCover ||
            (decision.url.isBlank() && !decision.pending))
    ) {
        LaunchedEffect(decision.cacheKey) { onArtLoaded() }
    }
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
                // Art fills its exact slot, no bars:
                // landscape provider art (Arabic Shark
                // Tank Egypt) in a portrait Home card used
                // to Fit as a tiny centred strip between
                // huge accent bars. Matching-aspect art is
                // unchanged; mismatched art smart-crops —
                // portrait art in a wide slot toward the
                // upper third, landscape art centred.
                contentScale = ContentScale.Crop,
                alignment = if (slot.wide && !decision.wideArt) {
                    BiasAlignment(0f, -0.3f)
                } else {
                    Alignment.Center
                },
                placeholder = TransparentPainter,
                error = TransparentPainter,
                onSuccess = { state ->
                    // Proper art only for the first-frame
                    // gate (see memoryWarmCover above).
                    if (decision.properArt) {
                        onArtLoaded?.invoke()
                    }
                    // Featured palette/glow samples the
                    // PROPER picture only: sampling provider
                    // fallback art persisted wrong colours
                    // that painted first next launch, then
                    // swapped when proper art sampled.
                    // Title cards keep sampling their
                    // showing art exactly as before.
                    if (onArtColor != null &&
                        (slot != ArtSlot.BACKDROP_FEATURED ||
                            decision.properArt)
                    ) {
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
                                    // B2: title-card sampling
                                    // waits for scroll
                                    // settle (fallback
                                    // already paints);
                                    // Featured/detail
                                    // extraction is not
                                    // gated. Leaving
                                    // composition cancels.
                                    if (titleCardColour) {
                                        ScrollGate
                                            .awaitScrollSettled(
                                                ColourEngine
                                                    .SETTLE_MS,
                                            )
                                    }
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
                                    } else if (genuineNoColour) {
                                        onArtNoColour?.invoke(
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
                    // Crop fills the slot at any intrinsic
                    // aspect, so loaded art always covers.
                    if (!memoryWarmCover) loadedCover =
                        intrinsic.width > 0f &&
                            intrinsic.height > 0f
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
    /** Explicit rendered title-card panel colour
     *  (Colour Engine curated fallback / derived /
     *  lightness variant). Null = panel derives from
     *  [primary] exactly as before; Featured hero
     *  never sets it. */
    val panel: Color? = null,
)

/** Persisted title-card colour key: title identity +
 *  poster identity. Art identity change = new key =
 *  re-sample; same poster never recolours. */
fun titleCardColorKey(item: StreamItem, artKey: String): String =
    "${item.type}|${item.id}|${artKey.hashCode()}|c10"

/**
 * Title-card colour assignment lives in the Colour
 * Engine (ui/colour/, Mohammed approved 2026-12-29):
 * whole-window solver, mega-families, instant peek,
 * per-card observable. This file only samples poster
 * art and hands candidate pools to the engine.
 */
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
 * Smart poster colour picker: extraction lives in
 * ui/colour/ColourExtraction.kt (48x27 sample, top-12
 * real colour groups, banned tones dropped, charcoal
 * genuine only); sampling runs on the engine's
 * bounded FIFO 2-worker queue, visible cards first.
 */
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
    featuredArtColors[key + "|c10"]?.let {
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
    featuredArtColors[key + "|c10"]?.let { return it }
    val extraction = ColourExtraction
        .extractFromBitmap(bitmap, poolSize = 12)
    val candidates = extraction.candidates
    if (candidates.isEmpty()) return null
    val primaryHue = FeaturedColorTool
        .hslOf(candidates[0].color).hue
    val secondary = candidates.drop(1).firstOrNull {
        val hue = FeaturedColorTool.hslOf(it.color).hue
        val d = kotlin.math.abs(hue - primaryHue)
        minOf(d, 360f - d) >= 45.0f && it.weight >= 0.18f
    }
    val sampled = FeaturedPalette(
        candidates[0].color,
        secondary?.color,
        candidates,
    )
    featuredArtColors[key + "|c10"] = sampled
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
    // FILL decode: the bitmap is cropped to the slot
    // aspect at decode, so a landscape picture in a
    // portrait card stays sharp when Compose Crop fills
    // the box instead of upscaling a Fit strip.
    return ImageRequest.Builder(context)
        .data(decision.url)
        .size(decode.first, decode.second)
        .scale(Scale.FILL)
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
        // Featured never paints the low w300 backdrop-thumb
        // under the w1280 hero (Mohammed v1.2.416: pics
        // started low, then switched to proper art): the
        // first Featured picture is the proper hero decode
        // itself, over the monogram/gradient until it
        // lands. Detail keeps its same-picture grid
        // placeholder (navigated from that exact card).
        .placeholderMemoryCacheKey(
            if (decision.slot == ArtSlot.BACKDROP_FEATURED) {
                decision.cacheKey +
                    "|${decode.first}x${decode.second}"
            } else {
                decision.placeholderCacheKey +
                    "|${placeholderDecode.first}" +
                    "x${placeholderDecode.second}"
            }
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
 * window solve happens off Main before scroll arrival.
 */
private fun precomputeTitleCardColor(
    item: StreamItem,
    decision: UiArtDecision,
    bitmap: android.graphics.Bitmap,
) {
    // Accent/Classic default: zero Colour Engine work.
    // Diagnostics showed art tiers spending seconds while
    // this precompute ran for a style Mohammed was not using.
    if (!DesignPrefs.titleCardArtColour) return
    val key = titleCardColorKey(item, decision.cacheKey)
    if (UiData.bridge.titleCardColor(key) != null) return
    // Same bounded 2-worker queue, background
    // priority: prefetch never competes with scroll
    // or visible sampling, no thread per poster.
    ArtColorSamplingQueue.submitAsync(
        visible = false, dedupeKey = key,
    ) {
        val palette = runCatching {
            featuredArtColorLocked(decision.cacheKey, bitmap)
        }.getOrNull() ?: return@submitAsync
        ColourEngine.persistPool(key, palette)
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
    // Single-flight (v1.2.405): never two warmth tiers in
    // parallel after a refresh; deferred tier posters load
    // visibly on entry through the normal path.
    if (!UiData.bridge.tryBeginArtTier()) return
    try {
        prefetchArtTierLocked(context, tier, items, slot, chunk)
    } finally {
        UiData.bridge.endArtTier()
    }
}

private suspend fun prefetchArtTierLocked(
    context: android.content.Context,
    tier: String,
    items: List<StreamItem>,
    slot: ArtSlot,
    chunk: Int,
) {
    val started = System.currentTimeMillis()
    var stats = ArtPrefetchStats()
    var processed = 0
    for (batch in items.chunked(chunk.coerceAtLeast(1))) {
        // Tier budget (v1.2.383): warmth must never own the
        // startup/scroll window for ~6s. Remaining posters
        // load visibly on entry through the normal path.
        if (!UiData.bridge.artTierShouldContinue(
                System.currentTimeMillis() - started,
                items.size - processed,
            )
        ) {
            stats += ArtPrefetchStats(
                deferred = items.size - processed,
            )
            break
        }
        UiData.bridge.awaitNotScrolling()
        // Coordinator admission (v1.2.385): defer the chunk
        // while Home/refresh critical work runs or frames
        // are degraded; tier budget still bounds the wait.
        // Signal wait (engine routing batch): was a 150ms
        // poll; admission changes wake this immediately,
        // the bounded timeout only rechecks the tier
        // budget (a non-engine condition) and breaker
        // expiry, which no event announces.
        while (!UiData.bridge.artPrefetchAdmitted()) {
            if (!UiData.bridge.artTierShouldContinue(
                    System.currentTimeMillis() - started,
                    items.size - processed,
                )
            ) break
            val waitStartMs = System.currentTimeMillis()
            withTimeoutOrNull(500L) {
                UiData.bridge.awaitArtPrefetchAdmission()
            }
            if (!UiData.bridge.artPrefetchAdmitted() &&
                System.currentTimeMillis() - waitStartMs < 50L
            ) {
                // Breaker-open: admission wait returned at
                // once; bound the recheck, never spin.
                delay(150)
            }
        }
        // Pace against BOTH visible loads and the prefetch
        // burst itself (v1.2.316): chunk N+1 waits for
        // chunk N to drain below the cap instead of
        // stacking a second burst behind the first.
        while (UiData.bridge.posterLoadsYielding() ||
            UiData.bridge.prefetchSaturated()
        ) {
            if (!UiData.bridge.artTierShouldContinue(
                    System.currentTimeMillis() - started,
                    items.size - processed,
                )
            ) break
            delay(120)
            UiData.bridge.awaitNotScrolling()
        }
        if (!UiData.bridge.artTierShouldContinue(
                System.currentTimeMillis() - started,
                items.size - processed,
            )
        ) {
            stats += ArtPrefetchStats(
                deferred = items.size - processed,
            )
            break
        }
        // Engine routing: bounded PREFETCH lease around
        // the chunk's actual enqueue work (the admission
        // check above reserves nothing). Refused =
        // deferred chunk; visible poster loads unaffected
        // and a later tier can still warm these titles.
        val lease = UiData.bridge.tryAcquireArtPrefetchLease()
        if (lease == null) {
            stats += ArtPrefetchStats(deferred = batch.size)
        } else {
            try {
                stats += prefetchArt(context, batch, slot)
            } finally {
                lease.close()
            }
        }
        processed += batch.size
        // Yield between chunks so decode/composition of
        // what just landed never shares a frame burst
        // with the next enqueue wave.
        delay(140)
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

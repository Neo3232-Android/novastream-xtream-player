package com.neo.novastream.ui

import kotlinx.coroutines.flow.first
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import com.neo.novastream.data.PosterMath
import com.neo.novastream.data.UiBackdropArt
import com.neo.novastream.data.UiData
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.StreamItem

// Shimmer + poster/wide-art/avatar art, extracted verbatim
// from Components.kt (audit J). Same package. PosterImage and
// WideArtImage are data-bound (logo/backdrop singletons); see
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
            .clip(NovaTokens.PosterShape)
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
            UiData.bridge.awaitNotScrolling()
            UiData.bridge.resolveChannelLogo(title)
        }
    }
    // Direct snapshot read (v1.2.219): remember(title) cached
    // the empty pre-resolve logo forever for that slot.
    val resolvedLogo = if (isLive && title.isNotBlank()) {
        UiData.bridge.channelLogoFor(title)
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
            UiData.bridge.backdropCacheSize()
        remember(probe, artCacheSize) {
            UiData.bridge.backdropArtFor(probe!!)
        }
    } else UiBackdropArt()
    if (fallbackNeeded &&
        UiData.bridge.backdropNeedsResolve(probe!!, fetchedArt)
    ) {
        LaunchedEffect(probe, serverFailed) {
            // Posters win: metadata fallback waits for scrolling
            // and visible poster downloads to settle. Leaving the
            // lazy window cancels before network fires; BackdropArt
            // dedupes repeats and caps concurrency at four.
            UiData.bridge.awaitBackgroundIdle()
            UiData.bridge.resolveBackdropArt(probe)
        }
    }
    val fallbackUrl = if (fallbackNeeded) {
        UiData.bridge.backdropFallbackUrl(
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
    // v1.2.221 cold-scroll: back to the proven v1.2.196
    // loading path. The v1.2.198/210 title-art timer +
    // gradient under every loading poster + memory-cache
    // probe + onSuccess artLoaded recomposition ran per
    // entering card and competed with decode/JIT warmup.
    // Blank/broken art still shows gradient title art
    // immediately below; a valid loading poster paints
    // over the card surface with zero extra state/effects.
    val posterDensity = LocalDensity.current.density
    val posterDecode = remember(
        effectiveUrl, fitLogo, thumb, DataSaverPrefs.enabled,
        posterDensity,
    ) {
        com.neo.novastream.data.PosterDecodeSize.grid(
            posterDensity, thumb, fitLogo, DataSaverPrefs.enabled,
        )
    }
    // Grid cards fetch TMDB art at w342 (audit item 3);
    // effectiveUrl stays the identity for error/fallback
    // logic and aspect memory. Hero/detail unchanged.
    val displayUrl = remember(effectiveUrl) {
        com.neo.novastream.data.TmdbImageUrl.gridUrl(effectiveUrl)
    }
    val posterCacheKey = remember(displayUrl, posterDecode) {
        "$displayUrl|${posterDecode.first}x${posterDecode.second}"
    }
    Box(
        modifier = modifier
            .then(
                if (naturalAspect) Modifier.aspectRatio(reservedAspect)
                else Modifier
            )
            .then(
                if (effectiveUrl.isBlank()) Modifier.background(
                    NovaColors.posterGradient(title.ifBlank { url }),
                ) else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (effectiveUrl.isBlank()) {
            MonogramArt(title = title, type = type)
        }
        if (effectiveUrl.isNotBlank()) {
            val context = LocalContext.current
            val request = remember(posterCacheKey) {
                ImageRequest.Builder(context)
                    .data(displayUrl)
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
                    val size = result.painter.intrinsicSize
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
 * Detail-hero art candidates, identity-first (v1.2.260):
 * fetched canonical/type-matched poster first, then a
 * trusted provider poster (keeps the small-portrait layout
 * when no fetched poster exists), then fetched backdrop,
 * then provider backdrop. Provider cover used to win
 * whenever it merely loaded — that is how the Deathly
 * Hallows movie poster sat on the HBO series page while
 * correct fetched art waited behind it. When provider art
 * is untrusted (movie-franchise quarantine / canonical type
 * mismatch) it is excluded entirely: clean Nebula monogram
 * beats wrong art.
 */
fun detailArtCandidates(
    icon: String,
    backdrop: String,
    fetchedPoster: String,
    fetchedBackdrop: String,
    providerArtTrusted: Boolean = true,
): List<Pair<String, Float>> {
    val ordered = listOf(
        fetchedPoster to (2f / 3f),
        (if (providerArtTrusted) icon else "") to (2f / 3f),
        fetchedBackdrop to (16f / 9f),
        (if (providerArtTrusted) backdrop else "") to (16f / 9f),
    )
    return ordered
        .map { (url, aspect) -> url.trim() to aspect }
        .filter { it.first.isNotBlank() }
        .distinctBy { it.first }
}

fun detailHeroPredictedWideBanner(
    icon: String,
    backdrop: String,
    fetchedPoster: String,
    fetchedBackdrop: String,
    fetchPending: Boolean,
    knownAspects: Map<String, Float>,
    providerArtTrusted: Boolean = true,
): Boolean {
    val candidates = detailArtCandidates(
        icon, backdrop, fetchedPoster, fetchedBackdrop,
        providerArtTrusted,
    )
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

/**
 * Stable hero-art choice (Mohammed, 2026-12-25): entering a
 * title flashed/reloaded the poster, sometimes swapping to
 * another poster. Cause: fetched identity art inserts at
 * candidate index 0 when it lands, so the showing URL swapped
 * provider -> fetched with crossfade off and a transparent
 * placeholder. Rule: keep the displayed art; allow at most
 * ONE upgrade switch to the new first candidate (identity
 * art arriving), advance only when the displayed URL failed,
 * and never flip back when detail refresh reorders candidates.
 */
fun stableHeroCandidate(
    displayed: Pair<String, Float>?,
    candidates: List<Pair<String, Float>>,
    failedUrls: Set<String>,
    upgraded: Boolean,
): Pair<String, Float>? {
    val usable = candidates.filter { it.first !in failedUrls }
    val first = usable.firstOrNull() ?: return null
    if (displayed == null) return first
    if (displayed.first in failedUrls) return first
    if (!upgraded && first.first != displayed.first) return first
    return usable.firstOrNull { it.first == displayed.first }
        ?: displayed
}

@Composable
fun WideArtImage(
    item: StreamItem,
    modifier: Modifier = Modifier,
    posterFirst: Boolean = false,
    stableWideAspect: Boolean = false,
    // Detail only: false when provider art is identity-suspect
    // (movie-franchise quarantine). Canonical type mismatch is
    // detected here from the item itself.
    providerArtTrusted: Boolean = true,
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
    val fetched = UiData.bridge.backdropArtFor(item)
    val trustProvider = providerArtTrusted &&
        !canonicalTypeMismatch(item.canonicalId, item.type)
    // Detail (posterFirst) resolves fetched art even when a
    // provider cover exists: that cover can be dead/blank — or
    // the WRONG identity entirely (Deathly Hallows movie
    // poster on the HBO series page). Fetched identity art
    // therefore sits BEFORE provider art in candidates.
    val needFetch = if (posterFirst) {
        fetched.poster.isBlank() && fetched.backdrop.isBlank()
    } else {
        item.backdrop.isBlank()
    }
    LaunchedEffect(item.id, item.type, needFetch) {
        if (needFetch) {
            UiData.bridge.awaitNotScrolling()
            UiData.bridge.resolveBackdropArt(item)
        }
    }
    // (url, defaultAspect) — backdrops wide, posters portrait.
    // Detail page (v1.2.26) is poster-first: small centered poster;
    // Featured keeps backdrop-first.
    val candidates = remember(
        item.backdrop, item.icon, fetched, posterFirst,
        trustProvider,
    ) {
        val ordered = if (posterFirst) {
            detailArtCandidates(
                item.icon, item.backdrop,
                fetched.poster, fetched.backdrop,
                trustProvider,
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
    // Stable displayed art (v1.2.261): fetched identity art
    // inserting at candidate 0 used to swap the showing URL
    // provider -> fetched with no crossfade and a transparent
    // placeholder — the entry flash/reload Mohammed saw.
    // Keep the first displayed art, allow one upgrade switch
    // when identity art lands (previous bitmap stays as the
    // placeholder, one smooth crossfade), advance only on
    // failure, never flip back on detail-refresh reorders.
    var displayed by remember(
        item.id, item.type, posterFirst, trustProvider,
    ) { mutableStateOf<Pair<String, Float>?>(null) }
    var failedUrls by remember(
        item.id, item.type, posterFirst, trustProvider,
    ) { mutableStateOf<Set<String>>(emptySet()) }
    var upgraded by remember(
        item.id, item.type, posterFirst, trustProvider,
    ) { mutableStateOf(false) }
    var previousUrl by remember(
        item.id, item.type, posterFirst, trustProvider,
    ) { mutableStateOf("") }
    LaunchedEffect(candidates, failedUrls) {
        val next = stableHeroCandidate(
            displayed, candidates, failedUrls, upgraded,
        )
        if (next != null && next.first != displayed?.first) {
            if (displayed != null) {
                previousUrl = displayed!!.first
                upgraded = true
            }
            displayed = next
        } else if (next == null && displayed != null &&
            displayed!!.first in failedUrls
        ) {
            displayed = null
        }
    }
    val current = displayed
        ?: candidates.firstOrNull { it.first !in failedUrls }
    var loadedUrl by remember(item.id, item.type, posterFirst, trustProvider) {
        mutableStateOf("")
    }
    // A hanging provider cover must not leave a blank tall hero
    // forever: advance to the next candidate after 8s unloaded.
    LaunchedEffect(current?.first, loadedUrl) {
        val url = current?.first ?: return@LaunchedEffect
        if (loadedUrl == url) return@LaunchedEffect
        kotlinx.coroutines.delay(8_000)
        if (loadedUrl != url) {
            failedUrls = failedUrls + url
        }
    }
    // Broken provider art: once every candidate failed, resolve
    // fetched art even though icon was non-blank.
    LaunchedEffect(failedUrls, candidates.size) {
        if (candidates.isNotEmpty() &&
            candidates.all { it.first in failedUrls }
        ) {
            UiData.bridge.awaitNotScrolling()
            UiData.bridge.resolveBackdropArt(item)
        }
    }
    // Aspect keyed by item, not current URL: resetting it on
    // the one upgrade switch relaid out the hero mid-load.
    // Reserved from the first candidate, corrected on load.
    var aspect by remember(item.id, item.type, posterFirst) {
        mutableStateOf(
            candidates.firstOrNull()?.let {
                PosterAspects.byUrl[it.first] ?: it.second
            } ?: (16f / 9f)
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
    Box(
        modifier = modifier
            .aspectRatio(
                if (stableWideAspect) 16f / 9f
                else aspect.coerceIn(0.5f, 2.4f)
            )
            .then(
                if (current == null) Modifier.background(
                    NovaColors.posterGradient(
                        item.name.ifBlank { item.icon },
                    ),
                ) else Modifier
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (current == null) {
            MonogramArt(title = item.name, type = item.type)
        }
        if (current != null) {
            val context = LocalContext.current
            // Decode at display size, not 1280x1280: detail poster is
            // ~52% of screen width, hero backdrop ~full width 16:9.
            // A server "poster" that is actually wide art also
            // decodes at banner size once its aspect is known.
            // One smooth crossfade on the single upgrade
            // switch, previous bitmap as placeholder so the
            // hero never flashes blank while identity art
            // loads. First paint stays instant (cached art
            // chosen before first frame, no fade-in).
            val previousCacheKey = if (previousUrl.isNotBlank() &&
                previousUrl != current.first
            ) {
                "$previousUrl|${heroDecode.first}x${heroDecode.second}"
            } else {
                heroCacheKey
            }
            val request = remember(heroCacheKey, previousCacheKey) {
                ImageRequest.Builder(context)
                    .data(current.first)
                    .size(heroDecode.first, heroDecode.second)
                    .crossfade(
                        if (previousCacheKey != heroCacheKey) 280 else 0
                    )
                    .memoryCacheKey(heroCacheKey)
                    .placeholderMemoryCacheKey(previousCacheKey)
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
                onError = { failedUrls = failedUrls + current.first },
                onSuccess = { result ->
                    loadedUrl = current.first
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

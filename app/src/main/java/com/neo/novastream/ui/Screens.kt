package com.neo.novastream.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import com.neo.novastream.ui.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.neo.novastream.data.BrowseSnapshotLogic
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CatalogReconcile
import com.neo.novastream.data.ComputeOutcome
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.SharedCompute
import com.neo.novastream.data.ExplainedItem
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.Taste
import com.neo.novastream.data.TasteSeed
import com.neo.novastream.data.TasteSignal
import com.neo.novastream.data.Visibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.Category
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StartSection
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.SmartCollections
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.WatchTogetherSession
import androidx.compose.material.icons.filled.Groups
import com.neo.novastream.player.PlayerHost
import com.neo.novastream.player.PlaybackIntelligence
import com.neo.novastream.player.PlayerScreen

private val ContinueEpisodeRegex = Regex("""S(\d+) E(\d+)""")
private val ContinueScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
)

enum class Section(
    @androidx.annotation.StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    HOME(R.string.nav_home, Icons.Filled.Home),
    LIVE(R.string.nav_live, Icons.Filled.LiveTv),
    VOD(R.string.nav_movies, Icons.Filled.Movie),
    SERIES(R.string.nav_series, Icons.Filled.Tv),
    SEARCH(R.string.nav_search, Icons.Filled.Search),
    DOWNLOADS(R.string.nav_downloads, Icons.Filled.Download),
    SETTINGS(R.string.nav_settings, Icons.Filled.Settings),
}

/** Scroll window for one browse filter combination (v1.2.32). */
class BrowseScroll {
    val staggeredState = LazyStaggeredGridState()
    val gridState = LazyGridState()
    val listState = LazyListState()
    var visibleCount by mutableIntStateOf(90)
}

/**
 * Browse UI state hoisted above the detail screen (v1.2.32): opening a
 * title disposes BrowseScreen, so category/query/sort/layout, the sorted
 * list and every lazy scroll position live here instead. Back from a
 * title returns to the exact place, per section and per
 * category/search/sort combination.
 */
class BrowseUiState(initialSort: SortMode) {
    var selectedCategory by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var sort by mutableStateOf(initialSort)
    var grid by mutableStateOf(true)
    var sorted by mutableStateOf<List<StreamItem>>(emptyList())
    var querying by mutableStateOf(true)
    // Batch C: filters + dedupe, hoisted like the rest so opening a
    // title and coming back keeps the exact filtered grid.
    var filters by mutableStateOf(Discovery.BrowseFilters())
    var versionCounts by mutableStateOf<Map<String, Int>>(emptyMap())
    var totalVersions by mutableIntStateOf(0)
    /** Full prepared count; > sorted.size only on snapshot paint. */
    var totalItems by mutableIntStateOf(0)
    var categoryCounts by mutableStateOf<Map<String, Int>>(emptyMap())
    var categoryCountsKey: String? = null
    private val scrollByFilter = mutableMapOf<String, BrowseScroll>()
    fun scrollFor(filterKey: String): BrowseScroll =
        scrollByFilter.getOrPut(filterKey) { BrowseScroll() }
    fun scrollByFilterSnapshot(): List<BrowseScroll> = scrollByFilter.values.toList()
}

/** Same ordered item ids (identity guard for browse re-entry). */
fun sameOrderedItemIds(a: List<StreamItem>, b: List<StreamItem>): Boolean {
    if (a === b) return true
    if (a.size != b.size) return false
    for (i in a.indices) {
        if (a[i].id != b[i].id || a[i].type != b[i].type) return false
    }
    return true
}

/**
 * Instant browse cache (v1.2.139, durable snapshot v1.2.173):
 * Mohammed saw Movies/Series sit on "Loading titles…" for ~2s on
 * first entry every launch while the 32k-title filter/dedupe
 * recomputed. The prepared default list now also persists as a
 * BrowseSnapshot (ordered IDs + first window), seeded here on
 * catalog publish and verified by fingerprint in the background.
 * Entries live in a snapshot state map so a seed/swap landing
 * after the user already tapped the section repaints the grid
 * instead of leaving it on the loading text. Prewarm and tap
 * share ONE computation per key via SharedCompute; a tapped
 * section outranks queued prewarm.
 */
object BrowseResultCache {
    class Entry(
        val catalog: Any,
        val result: Discovery.BrowseResult,
        val categoryCounts: Map<String, Int> = emptyMap(),
        /** False for a snapshot paint not yet fingerprint-verified. */
        val verified: Boolean = true,
    )

    private val entries =
        mutableStateMapOf<String, Entry>()

    // Catalog generation the cache currently serves. Entries
    // hold whole browse results (tens of thousands of items),
    // so a refreshed catalog must evict the previous
    // generation's lists instead of pinning them until the
    // size cap happened to clear everything.
    @Volatile
    private var generation: Any? = null

    private val shared =
        SharedCompute<String, Discovery.BrowseResult>()

    /** Latest default-scope snapshot hash per section (save guard). */
    private val latestDefaultKeyHash = HashMap<ContentType, String>()

    /** New catalog published: drop every older generation. */
    @Synchronized
    fun evictStale(catalog: Any) {
        generation = catalog
        val stale = entries.entries
            .filter { it.value.catalog !== catalog }
            .map { it.key }
        stale.forEach { entries.remove(it) }
    }

    /** No catalog (logout / cleared): drop everything, so the
     * generation reference cannot pin the old catalog. */
    @Synchronized
    fun clear() {
        generation = null
        entries.clear()
        synchronized(latestDefaultKeyHash) { latestDefaultKeyHash.clear() }
    }

    fun isCurrent(catalog: Any): Boolean = generation === catalog

    @Synchronized
    fun markLatestDefault(type: ContentType, keyHash: String) {
        synchronized(latestDefaultKeyHash) {
            latestDefaultKeyHash[type] = keyHash
        }
    }

    @Synchronized
    fun isLatestDefault(type: ContentType, keyHash: String): Boolean =
        synchronized(latestDefaultKeyHash) {
            latestDefaultKeyHash[type] == keyHash
        }

    fun key(
        type: ContentType,
        profileId: String,
        viewerId: String,
        categoryId: String?,
        query: String,
        sort: SortMode,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
        filters: Discovery.BrowseFilters,
        tasteHiddenKeys: Set<String>,
        watchedKeys: Set<String>,
        downloadedKeys: Set<String>,
    ): String = listOf(
        type.name, profileId, viewerId, categoryId ?: "", query,
        sort.name, hideAdult.toString(),
        hiddenKeys.hashCode().toString(), filters.toString(),
        tasteHiddenKeys.hashCode().toString(),
        if (filters.watched != Discovery.WatchedFilter.ANY) {
            watchedKeys.hashCode().toString()
        } else {
            ""
        },
        if (filters.downloadedOnly) {
            downloadedKeys.hashCode().toString()
        } else {
            ""
        },
    ).joinToString("|")

    fun entry(key: String, catalog: Any): Entry? =
        entries[key]?.takeIf { it.catalog === catalog }

    fun get(key: String, catalog: Any): Discovery.BrowseResult? =
        entry(key, catalog)?.result

    @Synchronized
    fun put(
        key: String,
        catalog: Any,
        result: Discovery.BrowseResult,
        categoryCounts: Map<String, Int> = emptyMap(),
        verified: Boolean = true,
    ) {
        val current = generation
        if (current != null && current !== catalog) {
            // A browse compute for the previous catalog finished
            // after the refresh: caching it would pin the old
            // generation (and must not evict the new one).
            return
        }
        if (current == null) generation = catalog
        val stale = entries.entries
            .filter { it.value.catalog !== catalog }
            .map { it.key }
        stale.forEach { entries.remove(it) }
        if (entries.size > 24) entries.clear()
        entries[key] = Entry(catalog, result, categoryCounts, verified)
    }

    /**
     * Adopt-or-start the one computation for [key] on this catalog
     * generation. [block] runs off-main; returning Retry requeues
     * behind higher-priority work, Cancelled drops the task (its
     * waiters see CancellationException and their effects restart
     * with fresh inputs).
     */
    suspend fun computeOnce(
        key: String,
        catalog: Any,
        priority: Int,
        block: suspend (() -> Boolean, () -> Int) -> ComputeOutcome<Discovery.BrowseResult>,
    ): Discovery.BrowseResult {
        entry(key, catalog)?.takeIf { it.verified }?.let { return it.result }
        return shared.computeOnce(
            System.identityHashCode(catalog).toString() + "|" + key,
            priority,
            block,
        )
    }

    private val backgroundScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + Dispatchers.Default,
    )

    /**
     * Fire-and-forget low-priority shared work (snapshot verify).
     * Deduped by [key] through the same coordinator, so repeated
     * entries never stack duplicate verifies; the block itself
     * returns Deferred while the scroll/poster gate is closed.
     */
    fun scheduleBackground(
        key: String,
        catalog: Any,
        block: suspend (() -> Boolean, () -> Int) ->
            ComputeOutcome<Discovery.BrowseResult>,
    ) {
        backgroundScope.launch {
            runCatching { computeOnce(key, catalog, -20, block) }
        }
    }
}

/**
 * Prepare the default Movies/Series browse list (v1.2.173,
 * scroll-first scheduling v1.2.174): seed from the durable
 * snapshot for instant paint, then verify the catalog
 * fingerprint as separate low-priority background work that
 * waits for scroll/poster idle + settle. Mohammed felt the
 * first ~2s of scrolling slower after instant paint landed
 * because verify/full-recompute/other-section prewarm competed
 * with the first fling. A tapped section with nothing painted
 * (priority 10) still computes immediately; prewarm full
 * compute defers while the gate is closed, freeing the shared
 * slot instead of occupying it.
 */
suspend fun prepareDefaultBrowse(
    vm: AppViewModel,
    catalog: Catalog,
    type: ContentType,
    profileId: String,
    viewerId: String,
    sort: SortMode,
    hideAdult: Boolean,
    hiddenKeys: Set<String>,
    hiddenCategoryIds: Set<String>,
    tasteHiddenKeys: Set<String>,
    priority: Int,
): Discovery.BrowseResult {
    val filters = Discovery.BrowseFilters()
    val key = BrowseResultCache.key(
        type, profileId, viewerId, null, "", sort,
        hideAdult, hiddenKeys, filters, tasteHiddenKeys,
        emptySet(), emptySet(),
    )
    val snapshotEligible =
        sort == CatalogQuery.defaultSortFor(type)
    val keyHash = if (snapshotEligible) {
        BrowseSnapshotLogic.keyHash(
            type, profileId, viewerId, sort, hideAdult,
            hiddenKeys, hiddenCategoryIds, tasteHiddenKeys, filters,
        )
    } else {
        ""
    }
    if (snapshotEligible) {
        BrowseResultCache.markLatestDefault(type, keyHash)
    }
    val sectionItems = when (type) {
        ContentType.VOD -> catalog.vod
        ContentType.SERIES -> catalog.series
        ContentType.LIVE -> catalog.live
    }
    val categories = when (type) {
        ContentType.VOD -> catalog.vodCategories
        ContentType.SERIES -> catalog.seriesCategories
        ContentType.LIVE -> catalog.liveCategories
    }

    // Full 32k compute + persist. Returns null when aborted for
    // higher-priority work / a replaced catalog.
    suspend fun computeAndSave(
        shouldContinue: () -> Boolean,
        fingerprintIn: String,
    ): Discovery.BrowseResult? {
        val items = sectionItems.filterNot {
            it.categoryId in hiddenCategoryIds
        }
        val result = Discovery.browseList(
            items, null, "", sort, hideAdult,
            hiddenKeys = hiddenKeys,
            filters = filters,
            tasteHiddenKeys = tasteHiddenKeys,
            shouldContinue = {
                shouldContinue() && BrowseResultCache.isCurrent(catalog)
            },
        )
        if (!BrowseResultCache.isCurrent(catalog)) return null
        if (!shouldContinue()) return null
        val categoryCounts = sectionItems.asSequence()
            .filter { Visibility.isVisible(it, hideAdult, hiddenKeys) }
            .groupingBy { it.categoryId }.eachCount()
        BrowseResultCache.put(
            key, catalog, result,
            categoryCounts = categoryCounts,
            verified = true,
        )
        if (snapshotEligible &&
            BrowseResultCache.isLatestDefault(type, keyHash) &&
            BrowseResultCache.isCurrent(catalog)
        ) {
            val fingerprint = fingerprintIn.ifBlank {
                BrowseSnapshotLogic.fingerprint(
                    type, sectionItems, categories,
                )
            }
            BrowseSnapshotLogic.fromResult(
                keyHash = keyHash,
                type = type,
                catalogFetchedAt = catalog.fetchedAt,
                catalogFingerprint = fingerprint,
                result = result,
                categoryCounts = categoryCounts,
            )?.let { snapshot ->
                vm.saveBrowseSnapshot(profileId, viewerId, snapshot)
            }
        }
        return result
    }

    return BrowseResultCache.computeOnce(key, catalog, priority) { shouldContinue, currentPriority ->
        if (!BrowseResultCache.isCurrent(catalog)) {
            return@computeOnce ComputeOutcome.Cancelled
        }
        if (snapshotEligible) {
            val snapshot = vm.loadBrowseSnapshot(profileId, viewerId, type)
            if (snapshot != null && BrowseSnapshotLogic.isValid(
                    snapshot, keyHash, type, catalog.fetchedAt,
                )
            ) {
                // Instant paint first. Verification is separate
                // background work: it must not hold this task
                // (or the shared slot) while the user scrolls.
                val resolved = BrowseSnapshotLogic.resolve(
                    snapshot, sectionItems,
                )
                BrowseResultCache.put(
                    key, catalog, resolved,
                    categoryCounts = snapshot.categoryCounts,
                    verified = false,
                )
                // Minimum settle after paint too: even with no
                // scroll yet, verify never starts inside the
                // first seconds Mohammed scrolls through.
                val verifyEarliestMs = System.currentTimeMillis() +
                    com.neo.novastream.data.BackgroundWorkGate.SETTLE_MS
                BrowseResultCache.scheduleBackground(
                    "$key|verify", catalog,
                ) { verifyContinue, _ ->
                    if (!BrowseResultCache.isCurrent(catalog)) {
                        return@scheduleBackground ComputeOutcome.Cancelled
                    }
                    val remainingMs = verifyEarliestMs -
                        System.currentTimeMillis()
                    if (remainingMs > 0 ||
                        !com.neo.novastream.data.BackgroundWorkGate
                            .canRunNow()
                    ) {
                        return@scheduleBackground ComputeOutcome.Deferred(
                            maxOf(400L, remainingMs),
                        )
                    }
                    val fingerprint = BrowseSnapshotLogic.fingerprint(
                        type, sectionItems, categories,
                    )
                    if (fingerprint == snapshot.catalogFingerprint &&
                        BrowseSnapshotLogic.isFullyResolved(
                            snapshot, resolved,
                        )
                    ) {
                        BrowseResultCache.put(
                            key, catalog, resolved,
                            categoryCounts = snapshot.categoryCounts,
                            verified = true,
                        )
                        return@scheduleBackground ComputeOutcome.Completed(
                            resolved,
                        )
                    }
                    // Stale/corrupt snapshot: full compute swaps
                    // the paint and overwrites the snapshot.
                    val result = computeAndSave(
                        verifyContinue, fingerprint,
                    ) ?: return@scheduleBackground if (
                        BrowseResultCache.isCurrent(catalog)
                    ) {
                        ComputeOutcome.Retry
                    } else {
                        ComputeOutcome.Cancelled
                    }
                    ComputeOutcome.Completed(result)
                }
                return@computeOnce ComputeOutcome.Completed(resolved)
            }
        }
        // Nothing painted: a tap (priority 10, incl. adopting
        // queued prewarm) computes now; prewarm defers while
        // scrolling/posters are busy, freeing the shared slot.
        if (currentPriority() < 10 &&
            !com.neo.novastream.data.BackgroundWorkGate.canRunNow()
        ) {
            return@computeOnce ComputeOutcome.Deferred(400)
        }
        if (!shouldContinue()) {
            return@computeOnce if (BrowseResultCache.isCurrent(catalog)) {
                ComputeOutcome.Retry
            } else {
                ComputeOutcome.Cancelled
            }
        }
        val result = computeAndSave(shouldContinue, "")
            ?: return@computeOnce if (BrowseResultCache.isCurrent(catalog)) {
                ComputeOutcome.Retry
            } else {
                ComputeOutcome.Cancelled
            }
        ComputeOutcome.Completed(result)
    }
}

/** Search UI state hoisted the same way (v1.2.32). */
class SearchUiState {
    var query by mutableStateOf("")
    var genreFilter by mutableStateOf("")
    var typeFilter by mutableStateOf<ContentType?>(null)
    var arabicOnly by mutableStateOf(false)
    var minRating by mutableStateOf(0.0)
    var yearText by mutableStateOf("")
    var lastSeedGenre: String? = null
    var results by mutableStateOf(
        Triple(emptyList<StreamItem>(), emptyList<StreamItem>(), emptyList<StreamItem>())
    )
    var people by mutableStateOf<List<CatalogQuery.PersonHit>>(emptyList())
    // Query+lock state [people] was computed for; stale people are
    // cleared the moment either changes (audit v1.2.83).
    var peopleKey: String = ""
    // Closest-match recovery + the exact search [results] belong to,
    // so stale results never paint as the new query's answer.
    var closest by mutableStateOf(false)
    var resultsKey: String = ""
    // Show-more windows per section (reset when the search changes).
    var visibleLive by mutableIntStateOf(30)
    var visibleVod by mutableIntStateOf(30)
    var visibleSeries by mutableIntStateOf(30)
    var visiblePeople by mutableIntStateOf(10)
    var lastWindowKey: String = ""
    val gridState = LazyGridState()
    val emptyListState = LazyListState()
}

@androidx.media3.common.util.UnstableApi
@Composable
fun NovaApp(vm: AppViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var savedSection by rememberSaveable { mutableStateOf("") }
    var section by remember {
        mutableStateOf(Section.entries.firstOrNull { it.name == savedSection })
    }
    LaunchedEffect(section) { savedSection = section?.name.orEmpty() }
    var savedDetailKey by rememberSaveable { mutableStateOf("") }
    var downloadsType by remember { mutableStateOf<ContentType?>(null) }
    var detailItem by remember { mutableStateOf<StreamItem?>(null) }
    var detailSiblings by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var playRequest by remember { mutableStateOf<PlayRequest?>(null) }
    // Player-host reuse (structural phase): ONE ExoPlayer
    // survives zap/episode/title transitions. The host lives
    // OUTSIDE the per-title key below, so PlayerScreen still
    // remounts per title (every per-title state resets and
    // animation replays exactly as before) while the player,
    // codecs and audio session are reused when construction
    // config is unchanged. Released exactly once when the
    // player leaves for good or this composition dies.
    val playerHost = remember {
        PlayerHost<androidx.media3.exoplayer.ExoPlayer> { it.release() }
    }
    androidx.compose.runtime.DisposableEffect(playerHost) {
        onDispose { playerHost.release() }
    }
    LaunchedEffect(playRequest == null) {
        if (playRequest == null) playerHost.release()
    }
    var showProfiles by remember { mutableStateOf(false) }
    var showViewers by remember { mutableStateOf(false) }
    var overlay by remember { mutableStateOf<String?>(null) } // "mylist" | "guide"
    var actorPerson by remember { mutableStateOf<CastMember?>(null) }
    var searchGenre by rememberSaveable { mutableStateOf("") }
    var appUnlocked by remember { mutableStateOf(false) }
    var kidsUnlocked by remember { mutableStateOf(false) }
    LaunchedEffect(state.settings.kidsMode) {
        if (state.settings.kidsMode) {
            kidsUnlocked = false
            vm.lockAdult()
        }
    }
    // Re-lock on background (audit v1.2.83): app lock, kids exit
    // and the adult unlock used to survive indefinitely while the
    // process lived — handing the phone over after unlocking once
    // exposed everything. ON_STOP (not ON_PAUSE, so PiP, split
    // screen and permission dialogs don't re-lock) resets all
    // three; playback itself is untouched and the gates reappear
    // when the player exits.
    val lifecycleContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.DisposableEffect(lifecycleContext) {
        val lifecycle = (lifecycleContext as? androidx.activity.ComponentActivity)
            ?.lifecycle
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                appUnlocked = false
                kidsUnlocked = false
                vm.lockAdult()
                // Exact resume after backgrounding: flush any
                // coalesced Continue/History snapshot now.
                // PiP does not fire ON_STOP, so PiP playback
                // keeps its steady-state coalescing.
                vm.flushContinuePersist()
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    var lastChannel by remember { mutableStateOf<StreamItem?>(null) }
    var lastZapAtMs by remember { mutableStateOf(0L) }
    var pendingZapDelta by remember { mutableStateOf(0) }
    LaunchedEffect(pendingZapDelta, playRequest?.itemId) {
        if (pendingZapDelta != 0) {
            kotlinx.coroutines.delay(300)
            val current = playRequest
            val delta = pendingZapDelta
            pendingZapDelta = 0
            if (current != null && delta != 0) {
                val siblings = current.liveSiblings
                val idx = siblings.indexOfFirst { it.id == current.itemId }
                if (siblings.isNotEmpty() && idx >= 0) {
                    lastChannel = siblings[idx]
                    val next = siblings[(idx + delta % siblings.size + siblings.size) % siblings.size]
                    playRequest = vm.playRequestFor(next, siblings)
                }
            }
        }
    }
    var resumedLastLive by remember { mutableStateOf(false) }
    val playState = rememberUpdatedState(playRequest)
    // v1.2.32: browse/search/home scroll + filter state survives opening
    // a title (detail replaces the section screen). Reset per profile.
    val browseStates = remember(
        state.activeProfileId, state.activeViewerId,
    ) {
        ContentType.entries.associateWith { BrowseUiState(vm.sortFor(it)) }
    }
    // Prewarm Movies/Series browse lists as soon as the catalog
    // publishes (v1.2.139; durable snapshot v1.2.173). Snapshot
    // seeding paints instantly on cold launch; full compute only
    // runs when the snapshot is missing/stale. A user tap adopts
    // the same shared computation at higher priority instead of
    // starting a duplicate 32k dedupe.
    LaunchedEffect(
        state.catalog, state.activeProfileId, state.activeViewerId,
        state.tasteByKey, state.hiddenCategories,
        state.settings.parentalEnabled, state.adultUnlocked,
        state.activeViewer?.maturity,
    ) {
        val catalog = state.catalog
        if (catalog == null) {
            BrowseResultCache.clear()
            return@LaunchedEffect
        }
        // Free the previous catalog generation's cached browse
        // lists now, not whenever the size cap next trips.
        BrowseResultCache.evictStale(catalog)
        val profileId = state.activeProfileId
        val viewerId = state.activeViewerId
        val hideAdult = adultHidden(state)
        val hidden = hiddenKeys(state)
        val tasteHidden = state.tasteByKey.entries
            .filter { it.value == TasteSignal.HIDDEN }
            .map { it.key }.toSet()
        for (type in listOf(ContentType.VOD, ContentType.SERIES)) {
            // Playback wins for the full compute: a 32k dedupe
            // must never land mid-playback when he plays quickly
            // after launch. Snapshot seeding inside
            // prepareDefaultBrowse is IO + O(n) resolve, but it
            // shares the compute task, so wait out the player
            // first; a tap on the section still adopts/raises it.
            while (playState.value != null) delay(500)
            if (type == ContentType.SERIES) {
                // Series prewarm is pure background warmth: wait
                // for scroll/poster idle + settle (v1.2.174). A
                // tap on Series seeds/computes urgently itself
                // and this prewarm later adopts that result.
                while (playState.value != null ||
                    !com.neo.novastream.data.BackgroundWorkGate
                        .canRunNow()
                ) {
                    delay(250)
                }
            }
            val hiddenIds = state.hiddenCategories
                .filter { it.profileId == profileId && it.type == type }
                .map { it.categoryId }.toSet()
            try {
                prepareDefaultBrowse(
                    vm = vm,
                    catalog = catalog,
                    type = type,
                    profileId = profileId,
                    viewerId = viewerId,
                    sort = vm.sortFor(type),
                    hideAdult = hideAdult,
                    hiddenKeys = hidden,
                    hiddenCategoryIds = hiddenIds,
                    tasteHiddenKeys = tasteHidden,
                    priority = if (type == ContentType.VOD) 0 else -1,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Prewarm is best-effort; entry recomputes.
            }
        }
    }
    val searchUiState = remember(
        state.activeProfileId, state.activeViewerId,
    ) { SearchUiState() }
    val homeListState = remember(
        state.activeProfileId, state.activeViewerId,
    ) { LazyListState() }
    // v1.2.106: report main-list scrolling to the backdrop gate so
    // Aurora drift pauses during flings (boolean flips only).
    LaunchedEffect(homeListState, browseStates, searchUiState) {
        androidx.compose.runtime.snapshotFlow {
            homeListState.isScrollInProgress ||
                searchUiState.gridState.isScrollInProgress ||
                browseStates.values.any { b ->
                    b.scrollByFilterSnapshot().any { sc ->
                        sc.gridState.isScrollInProgress ||
                            sc.listState.isScrollInProgress ||
                            sc.staggeredState.isScrollInProgress
                    }
                }
        }.collect { ScrollGate.setSource("root", it) }
    }

    // v1.2.188: periodic due-check while open only prompts
    // Refresh now / Later while browsing; it never starts an
    // auto refresh or loading bar, and never prompts playing.
    LaunchedEffect(state.ready) {
        if (!state.ready) return@LaunchedEffect
        while (true) {
            delay(15_000)
            vm.checkAutoRefresh(watching = playRequest != null)
        }
    }
    LaunchedEffect(playRequest) {
        vm.setWatching(playRequest != null)
        if (playRequest == null) vm.onPlayerExited()
    }
    // Deep links (Batch D): launcher shortcuts, download
    // notification taps and EPG reminder "Watch". Section links
    // apply once ready; a reminder channel plays once the
    // catalog resolves it (and only if still visible under
    // parental/hidden rules). App-lock/kids gates still win:
    // the link waits behind them like any other navigation.
    val deepLink by vm.deepLink.collectAsStateWithLifecycle()
    LaunchedEffect(deepLink, state.ready, state.catalog) {
        val link = deepLink ?: return@LaunchedEffect
        if (!state.ready) return@LaunchedEffect
        val gated = (state.settings.appLockEnabled && !appUnlocked) ||
            (state.settings.kidsMode && !kidsUnlocked)
        if (gated) return@LaunchedEffect
        Section.entries.firstOrNull { it.name == link.section }
            ?.let { section = it }
        if (link.channelId.isBlank()) {
            vm.consumeDeepLink()
            return@LaunchedEffect
        }
        val catalog = state.catalog ?: return@LaunchedEffect
        val channel = catalog.live.firstOrNull {
            it.id == link.channelId
        }
        vm.consumeDeepLink()
        if (channel != null &&
            Visibility.isVisible(
                channel,
                adultHidden(state),
                Visibility.hiddenKeys(
                    state.hiddenCategories, state.activeProfileId,
                ),
            )
        ) {
            playRequest = vm.playRequestFor(channel, catalog.live)
        }
    }
    // Resume last live channel on launch (opt-in setting).
    LaunchedEffect(
        state.catalog, state.settings.resumeLastLive,
        appUnlocked, kidsUnlocked,
    ) {
        val gated = (state.settings.appLockEnabled && !appUnlocked) ||
            (state.settings.kidsMode && !kidsUnlocked)
        if (!resumedLastLive && state.settings.resumeLastLive && !gated &&
            state.catalog != null && playRequest == null
        ) {
            resumedLastLive = true
            vm.lastLiveItem()?.let { item ->
                playRequest = vm.playRequestFor(item, state.catalog?.live ?: emptyList())
            }
        }
    }

    val activityContext = androidx.compose.ui.platform.LocalContext.current
    val refreshRateState = rememberUpdatedState(state.settings.refreshRate)
    LaunchedEffect(state.settings.refreshRate) {
        (activityContext as? android.app.Activity)?.let {
            RefreshRate.apply(it, state.settings.refreshRate)
        }
    }
    // Re-apply on resume (v1.2.136): LTPO panels can vote the
    // app down after player exit/background; a one-time hint
    // read as scroll stutter.
    val lifecycleOwner = activityContext as? androidx.lifecycle.LifecycleOwner
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner == null) return@DisposableEffect onDispose {}
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                (activityContext as? android.app.Activity)?.let {
                    RefreshRate.apply(it, refreshRateState.value)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(state.ready, state.settings.startSection) {
        if (state.ready && section == null) {
            section = when (state.settings.startSection) {
                StartSection.HOME -> Section.HOME
                StartSection.LIVE -> Section.LIVE
                StartSection.VOD -> Section.VOD
                StartSection.SERIES -> Section.SERIES
            }
        }
    }

    LaunchedEffect(detailItem) {
        savedDetailKey = detailItem?.let { "${it.type.name}|${it.id}" }.orEmpty()
    }
    LaunchedEffect(state.ready, state.catalog) {
        if (state.ready && detailItem == null && savedDetailKey.isNotBlank()) {
            val parts = savedDetailKey.split("|", limit = 2)
            val catalog = state.catalog
            if (parts.size == 2 && catalog != null) {
                val pool = when (parts[0]) {
                    "LIVE" -> catalog.live
                    "SERIES" -> catalog.series
                    else -> catalog.vod
                }
                detailItem = pool.firstOrNull { it.id == parts[1] }
                if (detailItem == null) savedDetailKey = ""
            }
        }
    }
    ShimmerClockHost()
    androidx.compose.runtime.DisposableEffect(vm) {
        val handler: (StreamItem, Boolean) -> Unit = { item, pressed ->
            if (pressed) vm.prefetchDetail(item)
            else vm.prefetchEpisodes(item)
        }
        DetailPrefetcher.handler = handler
        onDispose {
            if (DetailPrefetcher.handler === handler) {
                DetailPrefetcher.handler = null
            }
        }
    }
    NovaStreamTheme(state.settings) {
        if (state.ready && state.settings.appLockEnabled && !appUnlocked &&
            playRequest == null
        ) {
            AppLockScreen(vm) { appUnlocked = true }
            return@NovaStreamTheme
        }
        if (state.showLoadingScreen && playRequest == null) {
            CatalogLoadingScreen(vm, state)
            return@NovaStreamTheme
        }
        val currentPlay = playRequest
        if (currentPlay != null) {
            // Channel drawer data (Batch B): visibility-filtered
            // and cached in the ViewModel, live requests only.
            val drawerChannels =
                if (currentPlay.type == ContentType.LIVE) {
                    vm.visibleLiveChannels()
                } else {
                    emptyList()
                }
            val drawerCategories =
                if (currentPlay.type == ContentType.LIVE) {
                    vm.visibleLiveCategories()
                } else {
                    emptyList()
                }
            key(currentPlay.url + currentPlay.title) {
                PlayerScreen(
                    request = currentPlay,
                    settings = state.settings,
                    playerHost = playerHost,
                    onBack = { playRequest = null },
                    onPlayRequest = { playRequest = it },
                    onZap = { delta ->
                        val now = System.currentTimeMillis()
                        val decision = PlaybackIntelligence.zap(lastZapAtMs, now, pendingZapDelta, delta)
                        lastZapAtMs = now
                        if (!decision.loadNow) {
                            pendingZapDelta = decision.accumulatedDelta
                        } else {
                            val siblings = currentPlay.liveSiblings
                            val idx = siblings.indexOfFirst { it.id == currentPlay.itemId }
                            if (siblings.isNotEmpty() && idx >= 0) {
                                lastChannel = siblings[idx]
                                val next = siblings[(idx + delta + siblings.size) % siblings.size]
                                playRequest = vm.playRequestFor(next, siblings)
                            }
                        }
                    },
                    onEpisodeNav = { delta ->
                        // Downloaded episodes stay offline (local
                        // file); streamed ones get fresh
                        // primary+backup URLs.
                        vm.episodeNavRequest(currentPlay, delta)?.let {
                            playRequest = it
                        }
                    },
                    onNextEpisodeRequest = { vm.episodeNavRequest(currentPlay, 1) },
                    onWatchTogetherSwitch = { identity, current, pos ->
                        vm.resolveWatchTogetherSwitch(identity, current, pos)
                    },
                    onZapIndex = { number ->
                        val siblings = currentPlay.liveSiblings
                        siblings.getOrNull(number - 1)?.let { next ->
                            lastChannel = siblings.firstOrNull { it.id == currentPlay.itemId }
                            playRequest = vm.playRequestFor(next, siblings)
                        }
                    },
                    onLastChannel = {
                        lastChannel?.let { prev ->
                            val siblings = currentPlay.liveSiblings
                            lastChannel = siblings.firstOrNull { it.id == currentPlay.itemId }
                            playRequest = vm.playRequestFor(prev, siblings)
                        }
                    },
                    onDownload = { vm.download(it) },
                    onSaveContinue = { pos, dur ->
                        val episodeId = currentPlay.episodes
                            .getOrNull(currentPlay.episodeIndex)?.id ?: ""
                        vm.saveContinue(currentPlay, episodeId, pos, dur)
                    },
                    onRecordHistory = { vm.recordHistory(currentPlay) },
                    onFetchEpg = { streamId -> vm.fetchShortEpg(streamId) },
                    liveChannels = drawerChannels,
                    liveCategories = drawerCategories,
                    favoriteLiveIds = vm.favoriteLiveIds(),
                    recentLiveIds = vm.recentLiveIds(),
                    onSelectChannel = { channel ->
                        lastChannel = drawerChannels.firstOrNull {
                            it.id == currentPlay.itemId
                        } ?: currentPlay.liveSiblings.firstOrNull {
                            it.id == currentPlay.itemId
                        }
                        playRequest = vm.playRequestFor(
                            channel,
                            drawerChannels.ifEmpty {
                                currentPlay.liveSiblings
                            },
                        )
                    },
                    onToggleFavoriteChannel = { channel ->
                        vm.toggleFavorite(channel)
                    },
                    onFetchFullEpg = { streamId ->
                        vm.fetchFullEpg(streamId)
                    },
                    onCatchupProgram = { channel, program ->
                        val request = vm.catchupRequest(
                            channel, program, drawerChannels,
                        )
                        if (request != null) playRequest = request
                        request != null
                    },
                    onStartOver = { channel, programs ->
                        val request = vm.startOverRequest(
                            channel, programs, drawerChannels,
                        )
                        if (request != null) playRequest = request
                        request != null
                    },
                    onGoLive = {
                        val request = vm.goLiveRequest(currentPlay)
                        if (request != null) playRequest = request
                        request != null
                    },
                    onToggleBackgroundAudio = { enabled ->
                        vm.updateSettings {
                            it.copy(backgroundAudio = enabled)
                        }
                    },
                    onToggleDlnaArabicSubtitles = { enabled ->
                        vm.updateSettings {
                            it.copy(dlnaArabicSubtitles = enabled)
                        }
                    },
                    onPersistSubtitleStyle = { size, color, bg, bold, outline ->
                        vm.updateSettings {
                            it.copy(
                                subtitleSizeSp = size,
                                subtitleColor = color,
                                subtitleBackground = bg,
                                subtitleBold = bold,
                                subtitleOutline = outline,
                            )
                        }
                    },
                    onPersistAudio = { preset, boost ->
                        vm.updateSettings {
                            it.copy(
                                eqPreset = preset,
                                dialogueBoost = boost,
                            )
                        }
                    },
                )
            }
            return@NovaStreamTheme
        }

        if (!state.ready) {
            StartupSplash()
            return@NovaStreamTheme
        }

        if (state.profiles.isEmpty() || showProfiles) {
            ProfilesScreen(
                vm = vm,
                state = state,
                canGoBack = state.profiles.isNotEmpty(),
                onBack = { showProfiles = false },
                onDone = { showProfiles = false },
            )
            return@NovaStreamTheme
        }

        if (state.settings.kidsMode && !kidsUnlocked) {
            KidsScreen(
                vm = vm,
                state = state,
                onOpenItem = { item, siblings ->
                    detailItem = item; detailSiblings = siblings
                },
                onPlay = { playRequest = it },
                onExitKids = { kidsUnlocked = true },
            )
            // Detail/player still work from kids favorites via playRequest above;
            // detail opens over kids home:
            detailItem?.let { detail ->
                BackHandler { detailItem = null }
                DetailHost(
                    vm = vm, item = detail,
                    siblings = detailSiblings,
                    onBack = { detailItem = null },
                    onPlay = { playRequest = it },
                    onSearch = { },
                    // Kids boundary: More Like This must not let a
                    // child open non-favorite catalog titles.
                    onOpenItem = { item, siblings ->
                        if (state.favorites.any {
                                it.profileId == state.activeProfileId &&
                                    it.itemId == item.id &&
                                    it.type == item.type
                            }
                        ) {
                            detailItem = item; detailSiblings = siblings
                        }
                    },
                )
            }
            return@NovaStreamTheme
        }

        val currentSection = section ?: Section.HOME

        // Badge clearing: browsing poster surfaces marks NEW
        // badges as seen, so they clear at the next catalog
        // refresh (or after 1 day). Background refresh before
        // browsing must not clear unseen NEW, so only mark while
        // the app is started and a browse section is showing.
        LaunchedEffect(
            currentSection, detailItem, actorPerson, overlay,
            state.catalog?.fetchedAt, state.catalogDiff,
        ) {
            val browsing = actorPerson == null &&
                overlay == null && (detailItem != null ||
                    currentSection in setOf(
                        Section.HOME, Section.VOD, Section.SERIES,
                        Section.SEARCH,
                    ))
            if (!browsing) return@LaunchedEffect
            while (true) {
                val started = (lifecycleContext as?
                    androidx.activity.ComponentActivity)?.lifecycle
                    ?.currentState?.isAtLeast(
                        androidx.lifecycle.Lifecycle.State.STARTED,
                    ) ?: true
                if (started) vm.markCatalogBrowsed()
                delay(30_000)
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            // Aurora design: lights move behind the WHOLE app
            // (v1.2.35); Classic/data-saver stay static inside.
            AmbientBackdrop(
                modifier = Modifier.fillMaxSize(),
                // Aurora drift pauses under detail/actor: a
                // full-screen bitmap translating every frame
                // while the detail list scrolls is pure GPU
                // contention (v1.2.58).
                animated = detailItem == null && actorPerson == null,
            )
            Scaffold(
                containerColor = Color.Transparent,
                bottomBar = {
                    if (!wide && detailItem == null && actorPerson == null) {
                        UpdateAwareFloatingGlassNav(
                            vm = vm,
                            current = currentSection,
                            onSelect = {
                                if (section != it) {
                                    com.neo.novastream.data
                                        .BackgroundWorkGate.onTransition()
                                }
                                section = it
                            },
                        )
                    }
                },
            ) { padding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        // Insets already applied via padding: children
                        // using statusBarsPadding must not add them a
                        // second time (detail poster sat far down the
                        // screen, v1.2.27).
                        .consumeWindowInsets(padding)
                ) {
                    if (wide && detailItem == null && actorPerson == null) {
                        UpdateAwareGlassRail(
                            vm = vm,
                            current = currentSection,
                            onSelect = {
                                if (section != it) {
                                    com.neo.novastream.data
                                        .BackgroundWorkGate.onTransition()
                                }
                                section = it
                            },
                        )
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (state.catalogUpdating) {
                            // v1.2.107: float above the bottom bar instead
                            // of TopCenter, where it overlapped the
                            // Movies/Series header title and icons.
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .zIndex(10f)
                                    .padding(bottom = if (wide) 24.dp else 104.dp)
                                    .shadow(12.dp, RoundedCornerShape(50))
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                Color(0xE61B1035),
                                                Color(0xE63A1450),
                                            )
                                        )
                                    )
                                    .border(
                                        1.dp,
                                        NovaColors.Magenta.copy(alpha = 0.55f),
                                        RoundedCornerShape(50),
                                    )
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LinearProgressIndicator(
                                    modifier = Modifier.width(60.dp),
                                    color = NovaColors.Magenta,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    L10n.t("Updating catalog…"),
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        if (state.catalogRefreshPrompt &&
                            currentSection in setOf(
                                Section.HOME, Section.VOD,
                                Section.SERIES, Section.SEARCH,
                            ) &&
                            playRequest == null &&
                            detailItem == null && actorPerson == null &&
                            overlay == null && !state.catalogUpdating
                        ) {
                            // Prompt B (approved): compact card,
                            // vertical accent line, Later /
                            // Refresh now above the bottom panel.
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .zIndex(11f)
                                    .padding(
                                        start = 24.dp, end = 24.dp,
                                        bottom = if (wide) 24.dp else 104.dp,
                                    )
                                    .fillMaxWidth(0.82f)
                                    .shadow(16.dp, RoundedCornerShape(20.dp))
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                Color(0xF21B1035),
                                                Color(0xF22A1245),
                                            )
                                        )
                                    )
                                    .border(
                                        1.dp,
                                        NovaColors.Magenta.copy(alpha = 0.45f),
                                        RoundedCornerShape(20.dp),
                                    )
                                    .padding(16.dp),
                            ) {
                                Row(verticalAlignment = Alignment.Top) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .height(44.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(
                                                NovaColors.accentGradientVertical
                                            ),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            L10n.t("Catalog update available"),
                                            color = Color.White,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            L10n.t("Refresh to see the newest titles."),
                                            color = Color.White.copy(alpha = 0.75f),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    GlassButton(
                                        text = L10n.t("Later"),
                                        onClick = { vm.deferCatalogRefreshPrompt() },
                                        modifier = Modifier.weight(0.85f),
                                        small = true,
                                    )
                                    GradientButton(
                                        text = L10n.t("Refresh now"),
                                        onClick = { vm.refreshCatalogFromPrompt() },
                                        modifier = Modifier.weight(1.4f),
                                        minHeight = 48.dp,
                                    )
                                }
                            }
                        }
                        UpdateDialogHost(vm = vm)
                        val actor = actorPerson
                        val detail = detailItem
                        // Screen entrance (v1.2.31): keyed so each new
                        // screen springs in; outgoing screen is not kept
                        // composed (no AnimatedContent double-compose).
                        val screenKey = actor?.let { "actor_${it.name}" }
                            ?: detail?.let { "detail_${it.type}_${it.id}" }
                            ?: overlay
                            ?: currentSection.name
                        key(screenKey) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (actor != null || detail != null ||
                                        overlay != null
                                    ) {
                                        Modifier.screenEntrance(fromRight = true)
                                    } else {
                                        // Tab switch: no whole-screen
                                        // 3D layer competing with the
                                        // nav pill + first posters.
                                        Modifier
                                    }
                                ),
                        ) {
                        if (actor != null) {
                            BackHandler { actorPerson = null }
                            ActorScreen(
                                vm = vm,
                                state = state,
                                person = actor,
                                onBack = { actorPerson = null },
                                onOpenItem = { item, siblings ->
                                    actorPerson = null
                                    detailItem = item; detailSiblings = siblings
                                },
                            )
                        } else if (detail != null) {
                            BackHandler { detailItem = null }
                            DetailHost(
                                vm = vm,
                                item = detail,
                                siblings = detailSiblings,
                                onBack = { detailItem = null },
                                onPlay = { playRequest = it },
                                onSearch = { genre ->
                                    detailItem = null
                                    searchGenre = genre
                                    section = Section.SEARCH
                                },
                                onOpenItem = { item, siblings ->
                                    detailItem = item; detailSiblings = siblings
                                },
                                onOpenActor = { actorPerson = it },
                            )
                        } else if (overlay == "mylist") {
                            BackHandler { overlay = null }
                            MyListScreen(vm, state, onBack = { overlay = null },
                                onOpenItem = { item, siblings ->
                                    overlay = null
                                    detailItem = item; detailSiblings = siblings
                                },
                                onOpenActor = { actorPerson = it })
                        } else if (overlay == "guide") {
                            BackHandler { overlay = null }
                            TvGuideScreen(vm, state, onBack = { overlay = null },
                                onOpenItem = { item, siblings ->
                                    overlay = null
                                    detailItem = item; detailSiblings = siblings
                                })
                        } else {
                        // Swipe/back from any section goes Home first;
                        // back from Home exits (no handler there).
                        if (CatalogQuery.backDestination(currentSection.name) != null) {
                            BackHandler {
                                section = if (currentSection == Section.DOWNLOADS) {
                                    when (downloadsType) {
                                        ContentType.VOD -> Section.VOD
                                        ContentType.SERIES -> Section.SERIES
                                        else -> Section.HOME
                                    }
                                } else {
                                    Section.HOME
                                }
                            }
                        }
                        when (currentSection) {
                            Section.HOME -> HomeHost(
                                vm = vm,
                                listState = homeListState,
                                onOpenItem = { item, siblings ->
                                    detailItem = item; detailSiblings = siblings
                                },
                                onPlay = { playRequest = it },
                                onSection = { downloadsType = null; section = it },
                                onProfiles = { showViewers = true },
                                onMyList = { overlay = "mylist" },
                                onGuide = { overlay = "guide" },
                            )
                            Section.LIVE -> BrowseHost(
                                vm, ContentType.LIVE,
                                uiState = browseStates.getValue(ContentType.LIVE),
                                onOpenItem = { item, siblings ->
                                    detailItem = item; detailSiblings = siblings
                                },
                            )
                            Section.VOD -> BrowseHost(
                                vm, ContentType.VOD,
                                uiState = browseStates.getValue(ContentType.VOD),
                                onOpenItem = { item, siblings ->
                                    detailItem = item; detailSiblings = siblings
                                },
                                onDownloads = {
                                    downloadsType = ContentType.VOD
                                    section = Section.DOWNLOADS
                                },
                            )
                            Section.SERIES -> BrowseHost(
                                vm, ContentType.SERIES,
                                uiState = browseStates.getValue(ContentType.SERIES),
                                onOpenItem = { item, siblings ->
                                    detailItem = item; detailSiblings = siblings
                                },
                                onDownloads = {
                                    downloadsType = ContentType.SERIES
                                    section = Section.DOWNLOADS
                                },
                            )
                            Section.SEARCH -> SearchHost(
                                vm, seedGenre = searchGenre,
                                uiState = searchUiState,
                                onOpenItem = { item, siblings ->
                                    detailItem = item; detailSiblings = siblings
                                },
                                onOpenActor = { actorPerson = it },
                            )
                            Section.DOWNLOADS -> DownloadsHost(vm, downloadsType) { playRequest = it }
                            Section.SETTINGS -> SettingsHost(
                                vm,
                                onProfiles = { showProfiles = true },
                            )
                        }
                        }
                        }
                        }
                    }
                }
            }
        }
        if (showViewers) {
            ViewerSwitcherHost(
                vm = vm,
                onDismiss = { showViewers = false },
                onServerProfiles = {
                    showViewers = false
                    showProfiles = true
                },
            )
        }
    }
}

/** Adult content is hidden while parental control is on and not unlocked. */
fun adultHidden(state: UiState): Boolean =
    (state.settings.parentalEnabled && !state.adultUnlocked) ||
        com.neo.novastream.data.MaturityFilter.hidesAdult(
            state.activeViewer?.maturity
                ?: com.neo.novastream.data.ViewerMaturity.ADULT,
        )

/** Hidden-category keys for the active profile. */
fun hiddenKeys(state: UiState): Set<String> = Visibility.hiddenKeys(
    state.hiddenCategories, state.activeProfileId,
)

fun adultHidden(slice: DownloadsSlice): Boolean =
    (slice.settings.parentalEnabled && !slice.adultUnlocked) ||
        com.neo.novastream.data.MaturityFilter.hidesAdult(
            slice.activeViewer?.maturity
                ?: com.neo.novastream.data.ViewerMaturity.ADULT,
        )

fun hiddenKeys(slice: DownloadsSlice): Set<String> =
    Visibility.hiddenKeys(
        slice.hiddenCategories, slice.activeProfileId,
    )

/**
 * Poster badge: NEW EP beats NEW, else none. Diff/exact
 * flags win; a recent server `added` stamp keeps labels visible
 * on a fresh launch before any in-session refresh (v1.2.143).
 * The badge pill reserves the heart's corner in the card, so
 * the two can never overlap.
 */
fun browseBadgeLabel(state: UiState, item: StreamItem): String? =
    com.neo.novastream.data.Discovery.badgeLabel(
        item = item,
        diff = state.catalogDiff,
        hasExactNewEpisodes = state.newEpisodeIds[
            "${state.activeProfileId}_${item.type}_${item.id}"
        ].orEmpty().isNotEmpty(),
    )

// Slice overloads (v1.2.212): identical rules, projected inputs.
fun adultHidden(slice: BrowseSlice): Boolean =
    (slice.settings.parentalEnabled && !slice.adultUnlocked) ||
        com.neo.novastream.data.MaturityFilter.hidesAdult(
            slice.activeViewer?.maturity
                ?: com.neo.novastream.data.ViewerMaturity.ADULT,
        )

fun adultHidden(slice: SearchSlice): Boolean =
    (slice.settings.parentalEnabled && !slice.adultUnlocked) ||
        com.neo.novastream.data.MaturityFilter.hidesAdult(
            slice.activeViewer?.maturity
                ?: com.neo.novastream.data.ViewerMaturity.ADULT,
        )

fun hiddenKeys(slice: BrowseSlice): Set<String> = Visibility.hiddenKeys(
    slice.hiddenCategories, slice.activeProfileId,
)

fun hiddenKeys(slice: SearchSlice): Set<String> = Visibility.hiddenKeys(
    slice.hiddenCategories, slice.activeProfileId,
)

fun browseBadgeLabel(slice: BrowseSlice, item: StreamItem): String? =
    com.neo.novastream.data.Discovery.badgeLabel(
        item = item,
        diff = slice.catalogDiff,
        hasExactNewEpisodes = slice.newEpisodeIds[
            "${slice.activeProfileId}_${item.type}_${item.id}"
        ].orEmpty().isNotEmpty(),
    )

fun adultHidden(slice: HomeSlice): Boolean =
    (slice.settings.parentalEnabled && !slice.adultUnlocked) ||
        com.neo.novastream.data.MaturityFilter.hidesAdult(
            slice.activeViewer?.maturity
                ?: com.neo.novastream.data.ViewerMaturity.ADULT,
        )

fun hiddenKeys(slice: HomeSlice): Set<String> = Visibility.hiddenKeys(
    slice.hiddenCategories, slice.activeProfileId,
)

fun browseBadgeLabel(slice: HomeSlice, item: StreamItem): String? =
    com.neo.novastream.data.Discovery.badgeLabel(
        item = item,
        diff = slice.catalogDiff,
        hasExactNewEpisodes = slice.newEpisodeIds[
            "${slice.activeProfileId}_${item.type}_${item.id}"
        ].orEmpty().isNotEmpty(),
    )

fun browseBadgeLabel(slice: DetailSlice, item: StreamItem): String? =
    com.neo.novastream.data.Discovery.badgeLabel(
        item = item,
        diff = slice.catalogDiff,
        hasExactNewEpisodes = slice.newEpisodeIds[
            "${slice.activeProfileId}_${item.type}_${item.id}"
        ].orEmpty().isNotEmpty(),
    )

/**
 * Room Paging availability for the published catalog (v1.2.212).
 * False until proven: the in-memory grid paints instantly and
 * stays if Room is empty, stale (mirror still writing after a
 * refresh) or unavailable. Re-checked per catalog generation /
 * profile, i.e. on entering a section with a new catalog.
 */
@Composable
fun rememberRoomCatalogAvailable(
    vm: AppViewModel,
    profileId: String,
    catalog: Catalog?,
): Boolean {
    // Cached verdict paints on the first frame (v1.2.215):
    // resetting to false on every re-entry (back from detail)
    // painted the in-memory grid first, then swapped to the
    // Room paging grid moments later — the double-load.
    val cached = catalog?.let {
        vm.peekRoomCatalogAvailable(profileId, it)
    }
    val available by produceState(
        initialValue = cached ?: false,
        profileId,
        catalog?.fetchedAt,
        catalog?.live?.size,
        catalog?.vod?.size,
        catalog?.series?.size,
    ) {
        value = cached ?: catalog?.let {
            runCatching { vm.roomCatalogAvailable(it) }
                .getOrDefault(false)
        } ?: false
    }
    return available
}

/**
 * LazyPagingItems over Room pages in the exact [ordered] order,
 * plus whether the paging grid may replace the in-memory grid.
 * Ready only after the first Room page loaded with items and
 * no append error; until then (and on any Room error) the
 * caller renders the identical in-memory window, so posters
 * are instant and a Room failure can never blank/shift a grid.
 * Same item keys + same lazy state on swap: visible cards are
 * retained, Animation v2 does not replay, posters stay cached.
 */
@Composable
fun rememberRoomPagingItems(
    vm: AppViewModel,
    type: ContentType,
    ordered: List<StreamItem>,
    available: Boolean,
    pageSize: Int,
    // Loaded count required before swapping grids: the current
    // fallback window / scroll depth, so the swap can never
    // truncate the grid under the user (rating re-sort while
    // deep-scrolled, Search Show-more). Appends are driven
    // below until this is reached; fallback renders meanwhile.
    minReadyCount: Int,
): Pair<LazyPagingItems<StreamItem>, Boolean> {
    val emptyFlow = remember {
        kotlinx.coroutines.flow.MutableStateFlow(
            PagingData.empty<StreamItem>(),
        )
    }
    val flow = remember(ordered, available, type, pageSize) {
        if (available && ordered.isNotEmpty()) {
            vm.catalogPagingFlow(type, ordered, pageSize)
        } else {
            emptyFlow
        }
    }
    val pagingItems = flow.collectAsLazyPagingItems()
    val required = minOf(ordered.size, minReadyCount)
    // Drive appends while the fallback grid is showing: no
    // paging item is composed yet, so nothing else hints loads.
    LaunchedEffect(
        pagingItems.itemCount, available, required,
        pagingItems.loadState.append,
    ) {
        if (available && pagingItems.itemCount in 1 until required &&
            pagingItems.loadState.append !is LoadState.Error
        ) {
            pagingItems[pagingItems.itemCount - 1]
        }
    }
    val ready = available && ordered.isNotEmpty() &&
        pagingItems.itemCount >= required &&
        pagingItems.itemCount > 0 &&
        pagingItems.loadState.refresh is LoadState.NotLoading &&
        pagingItems.loadState.append !is LoadState.Error
    return pagingItems to ready
}

// Screen hosts (v1.2.212): each collects only its slice, so
// unrelated UiState updates do not recompose the screen.
@Composable
private fun HomeHost(
    vm: AppViewModel,
    listState: LazyListState,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onSection: (Section) -> Unit,
    onProfiles: () -> Unit,
    onMyList: () -> Unit,
    onGuide: () -> Unit,
) {
    // v1.2.221: Home finally collects its slice (exposed
    // since v1.2.212 but never collected); unrelated UiState
    // ticks no longer recompose the whole Home tree.
    val slice by vm.homeSlice.collectAsStateWithLifecycle()
    HomeScreen(
        vm, slice, listState, onOpenItem, onPlay,
        onSection, onProfiles, onMyList, onGuide,
    )
}

@Composable
private fun BrowseHost(
    vm: AppViewModel,
    type: ContentType,
    uiState: BrowseUiState,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onDownloads: (() -> Unit)? = null,
) {
    val slice by vm.browseSlice.collectAsStateWithLifecycle()
    BrowseScreen(vm, slice, type, uiState, onOpenItem, onDownloads)
}

@Composable
private fun SearchHost(
    vm: AppViewModel,
    seedGenre: String,
    uiState: SearchUiState,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onOpenActor: (CastMember) -> Unit,
) {
    val slice by vm.searchSlice.collectAsStateWithLifecycle()
    SearchScreen(vm, slice, seedGenre, uiState, onOpenItem, onOpenActor)
}

@Composable
private fun DownloadsHost(
    vm: AppViewModel,
    filterType: ContentType?,
    onPlay: (PlayRequest) -> Unit,
) {
    val slice by vm.downloadsSlice.collectAsStateWithLifecycle()
    DownloadsScreen(vm, slice, filterType, onPlay)
}

@Composable
private fun SettingsHost(vm: AppViewModel, onProfiles: () -> Unit) {
    val slice by vm.settingsSlice.collectAsStateWithLifecycle()
    SettingsScreen(vm, slice, onProfiles)
}

@androidx.media3.common.util.UnstableApi
@Composable
private fun DetailHost(
    vm: AppViewModel,
    item: StreamItem,
    siblings: List<StreamItem>,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onSearch: (String) -> Unit = {},
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit = { _, _ -> },
    onOpenActor: (CastMember) -> Unit = {},
) {
    val slice by vm.detailSlice.collectAsStateWithLifecycle()
    ItemDetailScreen(
        vm = vm, slice = slice, item = item, siblings = siblings,
        onBack = onBack, onPlay = onPlay, onSearch = onSearch,
        onOpenItem = onOpenItem, onOpenActor = onOpenActor,
    )
}

@Composable
private fun ViewerSwitcherHost(
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onServerProfiles: () -> Unit,
) {
    val slice by vm.settingsSlice.collectAsStateWithLifecycle()
    ViewerSwitcherDialog(vm, slice, onDismiss, onServerProfiles)
}

/**
 * Home Downloads-card count, collecting the hot downloads slice
 * at this leaf so progress ticks recompose only this text, not
 * Home or the root.
 */
@Composable
private fun DownloadsCountText(vm: AppViewModel, state: HomeSlice, cacheMb: Long) {
    val downloadsState by vm.downloadsState.collectAsStateWithLifecycle()
    Text(
        "${Visibility.visibleDownloads(downloadsState.downloads, state.activeProfileId, state.itemIndex, adultHidden(state), hiddenKeys(state)).size} saved · catalog cache ${cacheMb} MB",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    vm: AppViewModel,
    state: HomeSlice,
    listState: LazyListState = rememberLazyListState(),
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onSection: (Section) -> Unit,
    onProfiles: () -> Unit,
    onMyList: () -> Unit = {},
    onGuide: () -> Unit = {},
) {
    val profile = state.activeProfile
    // Hot progress slice collected at Home/LiveNow leaves only.
    val progress by vm.progressState.collectAsStateWithLifecycle()
    var selectedGroupId by remember(
        state.activeProfileId, state.activeViewerId,
    ) {
        mutableStateOf<String?>(null)
    }
    var showGroups by remember { mutableStateOf(false) }
    val catalog = state.catalog
    val snackbarHostState = remember { SnackbarHostState() }
    val homeScope = androidx.compose.runtime.rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf<String?>(null) }
    fun undoSnackbar(message: String, undo: () -> Unit) {
        homeScope.launch {
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "Undo",
                duration = androidx.compose.material3.SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
    val hideAdultRecs = adultHidden(state)
    // Batch C explained recommendations: Liked titles are the
    // strongest seeds, recent history next; Not for me / Hide push
    // their genres/cast away and never appear. Computed off-main;
    // previous row stays while it recomputes, posters win.
    val recommendations by produceState<List<ExplainedItem>>(
        initialValue = emptyList(), progress.history, catalog,
        state.itemIndex, state.watchedKeys, hideAdultRecs,
        state.activeProfileId, state.hiddenCategories,
        state.tasteSignals, state.activeViewerId,
    ) {
        val cat = catalog
        value = if (cat == null) emptyList() else withContext(Dispatchers.Default) {
            val profileId = state.activeProfileId
            val taste = Taste.forProfile(state.tasteSignals, profileId)
            fun seedOf(
                name: String, type: ContentType, genre: String,
                cast: String, director: String, categoryId: String,
                weight: Double, prefix: String,
            ) = TasteSeed(
                name, type, genre, cast, director, categoryId,
                weight, prefix,
            )
            val likedSeeds = taste
                .filter { it.signal == TasteSignal.LIKE }
                .sortedByDescending { it.updatedAt }
                .map { entry ->
                    // Prefer live catalog metadata over the snapshot.
                    val item = state.itemIndex[entry.itemKey]
                    seedOf(
                        entry.name, entry.type,
                        item?.genre?.ifBlank { entry.genre } ?: entry.genre,
                        item?.cast?.ifBlank { entry.cast } ?: entry.cast,
                        item?.director?.ifBlank { entry.director }
                            ?: entry.director,
                        item?.categoryId ?: entry.categoryId,
                        weight = 3.0, prefix = "Because you liked",
                    )
                }
            val historySeeds = progress.history
                .filter { it.profileId == profileId }
                .mapNotNull { state.itemIndex["${it.type}_${it.itemId}"] }
                .distinctBy { Taste.itemKey(it) }
                .take(30)
                .mapIndexed { index, item ->
                    seedOf(
                        item.name, item.type, item.genre, item.cast,
                        item.director, item.categoryId,
                        weight = 1.0 / (1.0 + index * 0.15),
                        prefix = "Because you watched",
                    )
                }
            val negativeSeeds = taste
                .filter { it.signal != TasteSignal.LIKE }
                .map { entry ->
                    seedOf(
                        entry.name, entry.type, entry.genre, entry.cast,
                        entry.director, entry.categoryId,
                        weight = 2.0, prefix = "",
                    )
                }
            val exclude = state.watchedKeys +
                Taste.excludedKeys(state.tasteSignals, profileId) +
                taste.filter { it.signal == TasteSignal.LIKE }
                    .map { it.itemKey }.toSet() +
                progress.history.filter { it.profileId == profileId }
                    .map { "${it.type}_${it.itemId}" }.toSet()
            Discovery.recommendationsExplained(
                positiveSeeds = likedSeeds + historySeeds,
                negativeSeeds = negativeSeeds,
                pool = cat.vod + cat.series,
                excludeKeys = exclude,
                hideAdult = hideAdultRecs,
                hiddenKeys = hiddenKeys(state),
            )
        }
    }
    // Distinct personalized discovery rows (v1.2.226): Because
    // you watched/liked, More from actor, Directed by director and
    // Continue franchise (cached franchise only — no Home network).
    // One off-main pass, min-size rows, cross-row dedupe, exact
    // existing 130dp cards/headers below; posters still win.
    val personalizedRows by produceState<List<Pair<String, List<ExplainedItem>>>>(
        initialValue = emptyList(), recommendations, catalog,
        state.itemIndex, state.watchedKeys, hideAdultRecs,
        state.activeProfileId, state.hiddenCategories,
        state.tasteSignals, progress.history, state.activeViewerId,
    ) {
        val cat = catalog
        value = if (cat == null) emptyList() else withContext(Dispatchers.Default) {
            val profileId = state.activeProfileId
            val taste = Taste.forProfile(state.tasteSignals, profileId)
            val exclude = state.watchedKeys +
                Taste.excludedKeys(state.tasteSignals, profileId) +
                taste.filter { it.signal == TasteSignal.LIKE }.map { it.itemKey }.toSet() +
                progress.history.filter { it.profileId == profileId }
                    .map { "${it.type}_${it.itemId}" }.toSet()
            val hidden = hiddenKeys(state)
            val pool = (cat.vod + cat.series).filter { item ->
                Taste.itemKey(item) !in exclude &&
                    Visibility.isVisible(item, hideAdultRecs, hidden)
            }
            val used = recommendations.map { Taste.itemKey(it.item) }.toMutableSet()
            val rows = mutableListOf<Pair<String, List<ExplainedItem>>>()
            // Because rows: strongest reason groups from explained recs.
            recommendations.groupBy { it.reason.substringBefore(" ·") }
                .entries.filter { it.key.startsWith("Because you") && it.value.size >= 4 }
                .sortedByDescending { it.value.size }.take(1)
                .forEach { rows += it.key to it.value.take(18) }
            val seedItems = (
                taste.filter { it.signal == TasteSignal.LIKE }
                    .sortedByDescending { it.updatedAt }
                    .mapNotNull { state.itemIndex[it.itemKey] } +
                progress.history.filter { it.profileId == profileId }
                    .mapNotNull { state.itemIndex["${it.type}_${it.itemId}"] }
                ).distinctBy { Taste.itemKey(it) }.take(20)
            fun personRow(titlePrefix: String, names: List<String>, director: Boolean) {
                for (name in names.distinctBy { CatalogQuery.personKey(it) }.take(6)) {
                    val key = CatalogQuery.personKey(name)
                    if (key.isBlank()) continue
                    val matches = CatalogQuery.dedupeByTitle(pool.filter { item ->
                        Taste.itemKey(item) !in used &&
                            CatalogQuery.parseCastNames(if (director) item.director else item.cast)
                                .any { CatalogQuery.personKey(it) == key }
                    }).take(18)
                    if (matches.size >= 4) {
                        rows += "$titlePrefix $name" to matches.map {
                            ExplainedItem(it, "$titlePrefix $name")
                        }
                        used += matches.map { Taste.itemKey(it) }
                        return
                    }
                }
            }
            personRow("More from", seedItems.flatMap { CatalogQuery.parseCastNames(it.cast).take(3) }, false)
            personRow("Directed by", seedItems.flatMap { CatalogQuery.parseCastNames(it.director).take(2) }, true)
            // Continue franchise: cached franchise for a recent seed only.
            for (seed in seedItems.take(8)) {
                val franchise = vm.cachedFranchise(seed).orEmpty().filter { item ->
                    Taste.itemKey(item) !in exclude && Taste.itemKey(item) !in used &&
                        Visibility.isVisible(item, hideAdultRecs, hidden)
                }
                val deduped = CatalogQuery.dedupeByTitle(franchise).take(18)
                if (deduped.size >= 3) {
                    rows += "Continue the franchise" to deduped.map {
                        ExplainedItem(it, "From the ${Discovery.cleanTitle(seed.name)} franchise")
                    }
                    break
                }
            }
            rows.take(4)
        }
    }
    // Batch C diff row items, taste-hidden filtered at render so a
    // Hide tap removes the card instantly (small list, remembered).
    val diffItems = remember(state.catalogDiff, state.tasteByKey) {
        state.catalogDiff.items.filter {
            state.tasteByKey[Taste.itemKey(it)] != TasteSignal.HIDDEN
        }
    }
    var homeVersionsFor by remember { mutableStateOf<StreamItem?>(null) }
    // Smart collections (v1.2.68): retained in ViewModel state and
    // persisted in the Home snapshot, precomputed during catalog load.
    // Reading state here means returning from a title paints the rows
    // instantly — no produceState reset/recompute/flicker.
    val smartCollections = state.smartCollections.takeIf {
        state.smartCollectionsKey.startsWith(state.activeProfileId + "|")
    } ?: emptyList()
    var showWatchTogetherJoin by remember { mutableStateOf(false) }
    var seeAll by remember {
        mutableStateOf<Pair<String, List<StreamItem>>?>(null)
    }
    var showCustomizeHome by remember { mutableStateOf(false) }
    var showSurprise by remember { mutableStateOf(false) }
    val hiddenRows = state.settings.homeHiddenRows.toSet()
    val top10Items = remember(state.heroItems, state.topRated) {
        MediumLater.top10(state.heroItems, state.topRated)
    }
    // Memoized (v1.2.135): visibleHistory re-scanned history on
    // every Home recomposition (it sat in the LazyColumn DSL).
    val homeHiddenKeys = remember(
        state.hiddenCategories, state.activeProfileId,
    ) { hiddenKeys(state) }
    val recent = remember(
        progress.history, state.activeProfileId, state.itemIndex,
        hideAdultRecs, homeHiddenKeys, state.activeViewerId,
    ) {
        Visibility.visibleHistory(
            progress.history, state.activeProfileId, state.itemIndex,
            hideAdultRecs, homeHiddenKeys,
        ).take(20)
    }
    // Home derivations remembered (v1.2.136): these ran unremembered
    // in the LazyColumn DSL on every whole-state update.
    val continueItems = remember(
        progress.continueWatching, state.activeProfileId, state.itemIndex,
        hideAdultRecs, homeHiddenKeys, state.activeViewerId,
    ) {
        Visibility.visibleContinue(
            progress.continueWatching, state.activeProfileId, state.itemIndex,
            hideAdultRecs, homeHiddenKeys,
        )
    }
    val groups = remember(state.favGroups, state.activeProfileId) {
        state.favGroups.filter { it.profileId == state.activeProfileId }
    }
    val selectedGroup = remember(groups, selectedGroupId) {
        groups.firstOrNull { it.id == selectedGroupId }
    }
    val visibleFavorites = remember(
        state.favorites, state.watchlist, state.activeProfileId,
        state.itemIndex, groups, selectedGroup,
        hideAdultRecs, homeHiddenKeys, state.activeViewerId,
    ) {
        // Group items resolve from the catalog — visible even when
        // not hearted (filtering favorites hid them). Section shows
        // whenever favorites OR groups exist.
        val savedByKey = (state.favorites + state.watchlist)
            .filter { it.profileId == state.activeProfileId }
            .associateBy { "${it.type}_${it.itemId}" }
        // "All" = hearted titles + every group title (de-duplicated),
        // matching My List; hearted-only made All look empty while a
        // group showed its items.
        // A deleted group must fall back to All, not an empty row
        // with no chip selected.
        val shownKeys = if (selectedGroup == null) {
            CatalogQuery.myListAllKeys(savedByKey.keys.toList(), groups)
        } else {
            selectedGroup.itemKeys.distinct()
        }
        val favorites: List<StreamItem> = shownKeys.mapNotNull { key ->
            val saved = savedByKey[key]
            val catalogItem = state.itemIndex[key]?.takeIf { item ->
                saved == null || CatalogReconcile.isExactCurrent(
                    CatalogReconcile.ref(saved), item,
                )
            }
            catalogItem ?: saved?.takeIf {
                // Pre-catalog instant paint / direct-URL rows only:
                // once the catalog is published a missing id is a
                // removed copy, not a playable Home card.
                state.itemIndex.isEmpty() || it.directUrl.isNotBlank()
            }?.let { fav ->
                StreamItem(
                    id = fav.itemId, name = fav.name, icon = fav.icon,
                    type = fav.type, ext = fav.ext, directUrl = fav.directUrl,
                    categoryId = fav.categoryId, isAdult = fav.isAdult,
                    canonicalId = fav.canonicalId,
                    releaseDate = fav.releaseYear.takeIf { it > 0 }
                        ?.toString().orEmpty(),
                )
            }
        }
        favorites.filter { item ->
            val saved = savedByKey["${item.type}_${item.id}"]
            if (state.itemIndex["${item.type}_${item.id}"] != null) {
                Visibility.isVisible(item, hideAdultRecs, homeHiddenKeys)
            } else if (saved != null) {
                Visibility.isRowVisible(
                    saved.type, saved.categoryId, saved.isAdult, saved.name,
                    hideAdultRecs, homeHiddenKeys,
                )
            } else {
                Visibility.isVisible(item, hideAdultRecs, homeHiddenKeys)
            }
        }
    }
    // Hoisted Home row states (v1.2.217): inner LazyRows keep
    // horizontal position when the outer list disposes them.
    val homeRowStates = remember {
        mutableMapOf<String, LazyListState>()
    }
    fun homeRowState(id: String): LazyListState =
        homeRowStates.getOrPut(id) { LazyListState() }
    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        item(key = "home_header", contentType = "header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NovaLogo(size = 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    val hour = java.util.Calendar.getInstance()
                        .get(java.util.Calendar.HOUR_OF_DAY)
                    // Auto-fit greeting: "Good afternoon" shrinks to
                    // fit its column instead of truncating (v1.2.31).
                    val greeting = when (hour) {
                        in 5..11 -> "Good morning"
                        in 12..17 -> "Good afternoon"
                        in 18..22 -> "Good evening"
                        else -> "Good night"
                    }
                    androidx.compose.foundation.layout.BoxWithConstraints {
                        val base = MaterialTheme.typography.headlineSmall
                            .copy(fontWeight = FontWeight.ExtraBold)
                        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val measured = remember(greeting, base) {
                            measurer.measure(greeting, base, maxLines = 1, softWrap = false)
                                .size.width
                        }
                        val available = with(density) { maxWidth.toPx() }
                        val fit = if (measured > 0 && available > 0) {
                            (available / measured).coerceIn(0.7f, 1f)
                        } else 1f
                        Text(
                            greeting,
                            style = base.copy(fontSize = base.fontSize * fit),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible,
                        )
                    }
                    Text(
                        listOfNotNull(
                            state.activeViewer?.name,
                            profile?.name,
                        ).joinToString(" • ")
                            .ifBlank { "Streamora" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    // Expires pill under the profile name so the greeting
                    // always gets full width and never truncates.
                    (catalog?.account ?: state.homeAccount)?.takeIf { it.expDate > 0 }?.let { account ->
                        val daysLeft = ((account.expDate * 1000L -
                            System.currentTimeMillis()) / 86_400_000L).toInt()
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.04f))
                                .border(
                                    1.5.dp,
                                    Brush.linearGradient(
                                        listOf(NovaColors.Magenta, NovaColors.Cyan)
                                    ),
                                    RoundedCornerShape(50),
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                when {
                                    daysLeft < 0 -> "Expired"
                                    daysLeft == 0 -> "Expires today"
                                    daysLeft == 1 -> "Expires • 1d"
                                    else -> "Expires • ${daysLeft}d"
                                },
                                color = NovaColors.Magenta,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
                GlassIconButton(
                    icon = Icons.Filled.Refresh,
                    contentDescription = L10n.t("Refresh catalog"),
                    onClick = { vm.refreshCatalog() },
                    // Same colour as the profile icon beside it.
                    tint = NovaColors.Magenta,
                )
                Spacer(Modifier.width(10.dp))
                // Viewer avatar (same 48dp slot the profile icon
                // had): tap = who's watching / switch viewer.
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .semantics {
                            contentDescription = L10n.t("Switch viewer") +
                                (state.activeViewer?.name
                                    ?.let { ", current viewer $it" }
                                    ?: "")
                            role = androidx.compose.ui.semantics.Role.Button
                        }
                        .clickable { onProfiles() },
                    contentAlignment = Alignment.Center,
                ) {
                    ViewerAvatar(
                        viewer = state.activeViewer,
                        size = 44.dp,
                        selected = true,
                    )
                }
            }
        }

        item(key = "home_quick", contentType = "home") {
            LazyRow(
                state = homeRowState("quick"),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(vertical = 8.dp),
            ) {
                item {
                    GlassButton(text = L10n.t("Surprise Me"), icon = Icons.Filled.Shuffle, small = true, onClick = {
                        showSurprise = true
                    })
                }
                item {
                    GlassButton(text = stringResource(R.string.nav_my_list), icon = Icons.Filled.Bookmark, small = true, onClick = onMyList)
                }
                item {
                    GlassButton(text = L10n.t("TV Guide"), icon = Icons.Filled.CalendarMonth, small = true, onClick = onGuide)
                }
                item {
                    GlassButton(text = L10n.t("Watch Together"), icon = Icons.Filled.Groups, small = true, onClick = {
                        showWatchTogetherJoin = true
                    })
                }
                item {
                    GlassButton(text = L10n.t("Refresh"), icon = Icons.Filled.Refresh, small = true, onClick = {
                        vm.refreshCatalog()
                    })
                }
                item {
                    GlassButton(text = L10n.t("Customize Home"), icon = Icons.Filled.Sort, small = true, onClick = {
                        showCustomizeHome = true
                    })
                }
            }
        }
        state.serverNotice?.let { notice ->
            item(key = "home_notice", contentType = "home") {
                Text(
                    notice,
                    color = if (LocalNovaDark.current) NovaColors.Gold
                        else Color(0xFFB45309),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }

        // Hero carousel: precomputed off-main in the ViewModel.
        // v1.2.9 stability: the slot is ALWAYS reserved at hero height
        // (skeleton while Featured loads, never a layout jump), the
        // Featured selection paints once and crossfades in only when
        // there was no cached selection, and another profile's hero
        // never shows.
        // Cached Featured shows INSTANTLY on open, before the catalog
        // has decoded (v1.2.10: gating this slot on catalog!=null hid
        // it for seconds). Skeleton only when catalog is in but no
        // cached Featured exists (true first launch).
        val heroItems = state.heroItems.takeIf {
            state.heroProfileId.isBlank() ||
                state.heroProfileId == state.activeProfileId
        }.orEmpty()
        if (catalog != null || heroItems.isNotEmpty()) {
            item(key = "home_hero", contentType = "home") {
                AnimatedContent(
                    targetState = heroItems,
                    transitionSpec = {
                        (fadeIn(tween(380)) + scaleIn(AnimationPrefs.popSpec(), initialScale = 0.9f) + slideInHorizontally(AnimationPrefs.springSpec()) { it / 5 }) togetherWith (fadeOut(tween(220)) + scaleOut(tween(220), targetScale = 0.94f) + slideOutHorizontally(tween(220)) { -it / 6 })
                    },
                    label = "heroFeatured",
                ) { items ->
                    if (items.isNotEmpty()) {
                        HeroCarousel(
                            items = items,
                            onOpen = { item -> onOpenItem(item, items) },
                            onPlay = { item ->
                                vm.playFeatured(
                                    item, items,
                                    onPlay = onPlay,
                                    onFallback = { onOpenItem(it, items) },
                                )
                            },
                            isInMyList = { item ->
                                "${item.type}_${item.id}" in state.watchlistKeys
                            },
                            onToggleMyList = { item ->
                                vm.toggleWatchlist(item)
                            },
                        )
                    } else {
                        // Reserved Featured slot: exact carousel
                        // height so nothing below moves when Featured
                        // lands — 16:9 art (stable from first frame,
                        // v1.2.93) + 162dp text/buttons block
                        // (20 pad + 33 title + 5 + 20 meta + 14 +
                        // 50 buttons + 20 pad), then dots 12 + 7.
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            BoxWithConstraints(
                                modifier = Modifier
                                    .padding(horizontal = 20.dp)
                                    .fillMaxWidth(),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(maxWidth * (9f / 16f) + 162.dp)
                                        .clip(RoundedCornerShape(28.dp))
                                        .background(
                                            NovaColors.Violet.copy(alpha = 0.14f)
                                        )
                                        .border(
                                            1.dp, MaterialTheme.colorScheme.outlineVariant,
                                            RoundedCornerShape(28.dp),
                                        ),
                                )
                            }
                            Spacer(Modifier.height(19.dp))
                        }
                    }
                }
            }
        }

        if (state.catalogLoading && catalog == null) {
            item(key = "home_loading", contentType = "loading") {
            LoadingState("Loading your catalog…")
        }
        }
        if (catalog != null && !state.derivedReady &&
            state.heroItems.isEmpty() && state.recentlyAdded.isEmpty() &&
            state.topRated.isEmpty()
        ) {
            item(key = "home_shimmer", contentType = "loading") {
                HomeShimmerRows(dataSaver = state.settings.dataSaver)
            }
        }
        state.catalogError?.let { error ->
            item(key = "home_error", contentType = "home") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = NovaColors.InkCard
                    ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(error)
                        Spacer(Modifier.height(8.dp))
                        GlassButton(text = L10n.t("Retry"), onClick = { vm.refreshCatalog() }, small = true, compact = true)
                    }
                }
            }
        }

        if (catalog == null && state.homeAccount == null &&
            state.visibleCounts == Triple(0, 0, 0) && state.catalogLoading
        ) {
            // Reserved exact-height placeholders (first launch only) so
            // account/count cards never pop in and shift Home.
            item(key = "home_account_placeholder", contentType = "home") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .height(118.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(NovaColors.Violet.copy(alpha = 0.10f)),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .height(132.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(NovaColors.Violet.copy(alpha = 0.10f)),
                )
            }
        }
        (catalog?.account ?: state.homeAccount)?.let { account ->
            item(key = "home_account", contentType = "home") {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Column {
                        Text(L10n.t("ACCOUNT"), style = MaterialTheme.typography.labelSmall,
                            color = NovaColors.Magenta, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Status: ${account.status.ifBlank { "Unknown" }}" +
                                if (account.isTrial) " (trial)" else "",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Expires: " +
                                if (account.expDate > 0) formatEpochDate(account.expDate)
                                else "Unlimited / not set",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (account.maxConnections > 0) {
                            Text(
                                "Connections: ${account.activeConnections} / ${account.maxConnections}",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
        }

        if (catalog != null || state.visibleCounts != Triple(0, 0, 0)) {
            item(key = "home_counts", contentType = "home") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CountCard(
                        "Live", state.visibleCounts.first,
                        Icons.Filled.LiveTv, Modifier.weight(1f),
                    ) { onSection(Section.LIVE) }
                    CountCard(
                        "Movies", state.visibleCounts.second,
                        Icons.Filled.Movie, Modifier.weight(1f),
                    ) { onSection(Section.VOD) }
                    CountCard(
                        "Series", state.visibleCounts.third,
                        Icons.Filled.Tv, Modifier.weight(1f),
                    ) { onSection(Section.SERIES) }
                }
                if (catalog != null && catalog.fetchedAt > 0) {
                    val nextAuto = CatalogQuery.nextAutoRefreshAt(
                        state.settings.autoRefresh, catalog.fetchedAt
                    )
                    Text(
                        "Catalog updated " + formatCatalogTimestamp(catalog.fetchedAt) +
                            if (nextAuto != null) {
                                " · Auto-refresh " + formatCatalogTimestamp(nextAuto)
                            } else " · Manual refresh only",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }

        // Live Now: favorite/recent channels with EPG now-playing.
        if (catalog != null) {
            item(key = "home_live_now", contentType = "home") {
                LiveNowRow(
                    vm = vm,
                    state = state,
                    onOpenItem = onOpenItem,
                    onPlay = onPlay,
                    undoSnackbar = { message, undo ->
                        undoSnackbar(message, undo)
                    },
                )
            }
        }

        if (continueItems.isNotEmpty() && "continue" !in hiddenRows) {
            item(key = "continue_header", contentType = "home") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(L10n.t("Continue watching"))
                    }
                    ClearAllButton(
                        onClick = { confirmClear = "Continue Watching" },
                    )
                }
            }
            item(key = "continue_row", contentType = "home") {
                LazyRow(
                    state = homeRowState("continue"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(continueItems, key = { it.key }, contentType = { "continue" }) { item ->
                        var showMenu by remember(item.key) { mutableStateOf(false) }
                        GlassCard(
                            onClick = null,
                            modifier = Modifier
                                .width(148.dp)
                                .combinedClickable(
                                    onClick = {
                                        vm.playContinue(item, onPlay)
                                    },
                                    onLongClick = { showMenu = true },
                                ),
                            cornerRadius = 20.dp,
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            DropdownMenu(
                                shape = RoundedCornerShape(20.dp),
                                containerColor = NovaColors.InkCard,
                                shadowElevation = 14.dp,
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(L10n.t("Remove from Continue Watching")) },
                                    onClick = {
                                        showMenu = false
                                        vm.removeContinue(item)
                                        undoSnackbar(
                                            "Removed from Continue Watching"
                                        ) { vm.restoreContinue(item) }
                                    },
                                )
                            }
                            // Premium poster card (v1.2.147): full
                            // portrait poster like every Home card
                            // (was a 200x100 box the portrait art
                            // sat tiny inside, initials when the
                            // stored episode icon was blank/dead),
                            // catalog poster preferred, fetched
                            // poster fallback, play affordance,
                            // episode + time-left label, gradient
                            // progress. Heading unchanged.
                            val catalogItem = state.itemIndex[
                                "${item.type}_${item.itemId}"
                            ]
                            val mainTitle = item.title
                                .substringBefore(" — ").trim()
                                .ifBlank { item.title }
                            val episodeLabel = remember(item.title) {
                                ContinueEpisodeRegex.find(item.title)
                                    ?.let { "S${it.groupValues[1]} E${it.groupValues[2]}" }
                            }
                            val fraction = if (item.durationMs > 0) {
                                (item.positionMs.toFloat() /
                                    item.durationMs.toFloat())
                                    .coerceIn(0f, 1f)
                            } else 0f
                            val leftLabel = remember(
                                item.positionMs, item.durationMs,
                            ) {
                                if (item.durationMs <= 0) ""
                                else {
                                    val leftMin = ((item.durationMs -
                                        item.positionMs) / 60_000L)
                                        .coerceAtLeast(0L)
                                    when {
                                        leftMin < 1L -> "Almost done"
                                        leftMin < 60L -> "$leftMin min left"
                                        else -> "${leftMin / 60}h " +
                                            "${leftMin % 60}m left"
                                    }
                                }
                            }
                            Column {
                                Box {
                                    PosterImage(
                                        url = catalogItem?.icon
                                            ?.ifBlank { item.icon }
                                            ?: item.icon,
                                        type = item.type,
                                        title = mainTitle,
                                        fitLogo = item.type ==
                                            ContentType.LIVE,
                                        fallbackArt = true,
                                        fallbackItem = catalogItem,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(2f / 3f),
                                    )
                                    // Bottom scrim so play/progress
                                    // read over any poster.
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth()
                                            .height(64.dp)
                                            .background(ContinueScrimBrush),
                                    )
                                    DismissXButton(
                                        contentDescription =
                                            L10n.t("Remove from Continue Watching"),
                                        onClick = {
                                            vm.removeContinue(item)
                                            undoSnackbar(
                                                "Removed from Continue Watching"
                                            ) { vm.restoreContinue(item) }
                                        },
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp),
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(8.dp)
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(
                                                NovaColors.accentGradient,
                                            )
                                            .border(
                                                1.dp,
                                                Color.White.copy(
                                                    alpha = 0.35f,
                                                ),
                                                CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            Icons.Filled.PlayArrow,
                                            contentDescription =
                                                "Resume $mainTitle",
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.padding(
                                        horizontal = 10.dp,
                                        vertical = 9.dp,
                                    ),
                                ) {
                                    Text(
                                        mainTitle,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography
                                            .titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(40.dp),
                                    )
                                    val subLabel = listOfNotNull(
                                        episodeLabel,
                                        leftLabel.ifBlank { null },
                                    ).joinToString(" · ")
                                    Text(
                                        subLabel.ifBlank { " " },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    // Gradient progress, reserved
                                    // height so cards never jump.
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(
                                                Color.White.copy(
                                                    alpha = 0.14f,
                                                ),
                                            ),
                                    ) {
                                        if (fraction > 0f) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(fraction)
                                                    .fillMaxHeight()
                                                    .clip(
                                                        RoundedCornerShape(50),
                                                    )
                                                    .background(
                                                        NovaColors
                                                            .accentGradient,
                                                    ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if ((visibleFavorites.isNotEmpty() || groups.isNotEmpty()) && catalog != null && "mylist" !in hiddenRows) {
            item(key = "mylist_header", contentType = "home") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) { SectionHeader(L10n.t("My List")) }
                    GlassButton(text = L10n.t("Groups"), small = true, compact = true, onClick = { showGroups = true })
                }
                if (groups.isNotEmpty()) {
                    LazyRow(
                        state = homeRowState("fav_groups"),
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            NovaChip(L10n.t("All"), selectedGroup == null) { selectedGroupId = null }
                        }
                        items(groups, key = { it.id }, contentType = { "group" }) { group ->
                            NovaChip(group.name, selectedGroupId == group.id) {
                                selectedGroupId =
                                    if (selectedGroupId == group.id) null else group.id
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
            item(key = "mylist_row", contentType = "home") {
                LazyRow(
                    state = homeRowState("favorites"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(visibleFavorites, key = { "${it.type}_${it.id}" }, contentType = { "card" }) { streamItem ->
                        ItemGridCard(
                            item = streamItem,
                            isFavorite = "${streamItem.type}_${streamItem.id}" in state.favoriteKeys,
                            onClick = remember(streamItem.id) {
                                { onOpenItem(streamItem, emptyList()) }
                            },
                            onToggleFavorite = remember(streamItem.id) {
                                { vm.toggleFavorite(streamItem) }
                            },
                            modifier = Modifier.width(130.dp),
                            watched = "${streamItem.type}_${streamItem.id}" in state.watchedKeys,
                        )
                    }
                }
            }
        }

        // Batch C: new since your last visit — diff of the current
        // catalog against the visit-start baseline, precomputed
        // off-main in publishCatalog. NEW = brand-new title,
        // NEW EP = series whose server stamp moved.
        if (diffItems.isNotEmpty()) {
            item(key = "diff_header", contentType = "home") {
                Column {
                    SectionHeader(L10n.t("New since your last visit"))
                    val parts = listOfNotNull(
                        state.catalogDiff.newTitleCount.takeIf { it > 0 }
                            ?.let { "$it new titles" },
                        state.catalogDiff.updatedSeriesCount
                            .takeIf { it > 0 }
                            ?.let { "$it shows with new episodes" },
                    )
                    if (parts.isNotEmpty()) {
                        Text(
                            parts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            modifier = Modifier.padding(
                                start = 30.dp, end = 16.dp, bottom = 10.dp,
                            ),
                        )
                    }
                }
            }
            item(key = "diff_row", contentType = "home") {
                LazyRow(
                    state = homeRowState("diff"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        diffItems,
                        key = { "diff_${it.type}_${it.id}" },
                        contentType = { "card" },
                    ) { item ->
                        val cardKey = Taste.itemKey(item)
                        ItemGridCard(
                            item = item,
                            isFavorite = cardKey in state.favoriteKeys,
                            onClick = remember(item.id, diffItems) {
                                { onOpenItem(item, diffItems) }
                            },
                            onToggleFavorite = remember(item.id) {
                                { vm.toggleFavorite(item) }
                            },
                            modifier = Modifier.width(130.dp),
                            watched = cardKey in state.watchedKeys,
                            badgeLabel = browseBadgeLabel(state, item),
                            versionsCount = state.versionsByItemKey[cardKey]
                                ?.size ?: 0,
                            onVersionsClick = remember(item) {
                                { homeVersionsFor = item }
                            },
                        )
                    }
                }
            }
        }

        // Discovery rows in the user's saved order
        // (Customize Home: hide/show + move up/down).
        MediumLater.homeDiscoveryOrder(
            state.settings.homeRowOrder
        ).forEach { rowId ->
            when (rowId) {
                "recommended" -> {
        // Smart recommendations from watch history (computed above)
        if (recommendations.isNotEmpty() && "recommended" !in hiddenRows) {
                item(key = "recommended_header", contentType = "home") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.weight(1f)) {
                            SectionHeader(L10n.t("Recommended for you"))
                        }
                        SeeAllButton(onClick = {
                                seeAll = "Recommended for you" to
                                    recommendations.map { it.item }
                            })
                    }
                }
                item(key = "recommended_row", contentType = "home") {
                    LazyRow(
                        state = homeRowState("recommended"),
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            recommendations,
                            key = { "rec_${it.item.type}_${it.item.id}" },
                            contentType = { "card" },
                        ) { explained ->
                            val item = explained.item
                            Column(modifier = Modifier.width(130.dp)) {
                                ItemGridCard(
                                    item = item,
                                    isFavorite = "${item.type}_${item.id}" in
                                        state.favoriteKeys,
                                    onClick = remember(item.id, recommendations) {
                                        {
                                            onOpenItem(
                                                item,
                                                recommendations
                                                    .map { it.item },
                                            )
                                        }
                                    },
                                    onToggleFavorite = remember(item.id) {
                                        { vm.toggleFavorite(item) }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    watched = "${item.type}_${item.id}" in
                                        state.watchedKeys,
                                    badgeLabel = browseBadgeLabel(
                                        state, item,
                                    ),
                                    versionsCount = state
                                        .versionsByItemKey[
                                            Taste.itemKey(item)
                                        ]?.size ?: 0,
                                    onVersionsClick = remember(item) {
                                        { homeVersionsFor = item }
                                    },
                                )
                                ReasonText(explained.reason)
                            }
                        }
                    }
                }
        }
                }
                // Distinct personalized rows, same exact card/header.
                personalizedRows.forEach { (rowTitle, rowItems) ->
                    if (rowItems.isNotEmpty()) {
                        item(key = "personal_${rowTitle.hashCode()}_header", contentType = "home") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.weight(1f)) {
                                    SectionHeader(
                                        listOf("Because you watched", "Because you liked", "More from", "Directed by", "Continue the franchise")
                                            .firstOrNull { rowTitle.startsWith(it) }
                                            ?.let { prefix -> L10n.t(prefix) + rowTitle.removePrefix(prefix) }
                                            ?: L10n.t(rowTitle)
                                    )
                                }
                                SeeAllButton(onClick = {
                                    seeAll = rowTitle to rowItems.map { it.item }
                                })
                            }
                        }
                        item(key = "personal_${rowTitle.hashCode()}_row", contentType = "home") {
                            LazyRow(
                                state = homeRowState("personal_${rowTitle.hashCode()}"),
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(rowItems, key = { "personal_${rowTitle.hashCode()}_${it.item.type}_${it.item.id}" }, contentType = { "card" }) { explained ->
                                    val item = explained.item
                                    Column(modifier = Modifier.width(130.dp)) {
                                        ItemGridCard(
                                            item = item,
                                            isFavorite = "${item.type}_${item.id}" in state.favoriteKeys,
                                            onClick = remember(item.id, rowItems) {
                                                { onOpenItem(item, rowItems.map { it.item }) }
                                            },
                                            onToggleFavorite = remember(item.id) {
                                                { vm.toggleFavorite(item) }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            watched = "${item.type}_${item.id}" in state.watchedKeys,
                                            badgeLabel = browseBadgeLabel(state, item),
                                            versionsCount = state.versionsByItemKey[Taste.itemKey(item)]?.size ?: 0,
                                            onVersionsClick = remember(item) {
                                                { homeVersionsFor = item }
                                            },
                                        )
                                        ReasonText(explained.reason)
                                    }
                                }
                            }
                        }
                    }
                }
                "recentAdded" -> {
        // Recently Added + Top Rated (precomputed off-main)
        if (state.recentlyAdded.isNotEmpty() && "recentAdded" !in hiddenRows) {
            item(key = "recent_added_header", contentType = "home") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.weight(1f)) {
                            SectionHeader(L10n.t("Recently Added"))
                        }
                        SeeAllButton(onClick = { seeAll = "Recently Added" to state.recentlyAdded })
                    }
                }
            item(key = "recent_added_row", contentType = "home") {
                LazyRow(
                    state = homeRowState("recently_added"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.recentlyAdded, key = { "ra_${it.type}_${it.id}" }, contentType = { "card" }) { item ->
                        ItemGridCard(
                            item = item,
                            isFavorite = "${item.type}_${item.id}" in state.favoriteKeys,
                            onClick = remember(item.id, state.recentlyAdded) {
                                { onOpenItem(item, state.recentlyAdded) }
                            },
                            onToggleFavorite = remember(item.id) {
                                { vm.toggleFavorite(item) }
                            },
                            modifier = Modifier.width(130.dp),
                            watched = "${item.type}_${item.id}" in state.watchedKeys,
                            badgeLabel = browseBadgeLabel(state, item),
                        )
                    }
                }
            }
        }
                }
                "topRated" -> {
        if (state.topRated.isNotEmpty() && "topRated" !in hiddenRows) {
            item(key = "top_rated_header", contentType = "home") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.weight(1f)) {
                            SectionHeader(L10n.t("Top Rated"))
                        }
                        SeeAllButton(onClick = { seeAll = "Top Rated" to state.topRated })
                    }
                }
            item(key = "top_rated_row", contentType = "home") {
                LazyRow(
                    state = homeRowState("top_rated"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.topRated, key = { "tr_${it.type}_${it.id}" }, contentType = { "card" }) { item ->
                        ItemGridCard(
                            item = item,
                            isFavorite = "${item.type}_${item.id}" in state.favoriteKeys,
                            onClick = remember(item.id, state.topRated) {
                                { onOpenItem(item, state.topRated) }
                            },
                            onToggleFavorite = remember(item.id) {
                                { vm.toggleFavorite(item) }
                            },
                            modifier = Modifier.width(130.dp),
                            watched = "${item.type}_${item.id}" in state.watchedKeys,
                            badgeLabel = browseBadgeLabel(state, item),
                        )
                    }
                }
            }
        }

                }
                "top10" -> {
        // Top 10 today: Featured/trending first, then top rated,
        // ranked 1-10 (hideable/reorderable like other rows).
        if (top10Items.isNotEmpty() && "top10" !in hiddenRows) {
            item(key = "top10_header", contentType = "home") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(L10n.t("Top 10 today"))
                    }
                    SeeAllButton(onClick = { seeAll = "Top 10 today" to top10Items })
                }
            }
            item(key = "top10_row", contentType = "home") {
                LazyRow(
                    state = homeRowState("top10"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        top10Items,
                        key = { _, item -> "top10_${item.type}_${item.id}" },
                        contentType = { _, _ -> "card" },
                    ) { rank, item ->
                        ItemGridCard(
                            item = item,
                            isFavorite = "${item.type}_${item.id}" in
                                state.favoriteKeys,
                            onClick = remember(item, top10Items) {
                                { onOpenItem(item, top10Items) }
                            },
                            onToggleFavorite = remember(item) {
                                { vm.toggleFavorite(item) }
                            },
                            modifier = Modifier.width(130.dp),
                            watched = "${item.type}_${item.id}" in
                                state.watchedKeys,
                            badgeLabel = browseBadgeLabel(state, item),
                            // Rank sits on the poster corner
                            // inside the card — never over the
                            // rating chip below it.
                            rank = rank + 1,
                        )
                    }
                }
            }
        }
                }
                "recent" -> {
        // Recently watched: moved down here (after Top 10 by
        // default) so it no longer sits directly under Continue
        // watching repeating the same posters (v1.2.156). It is a
        // discovery row now: hideable/reorderable in Customize Home.
        if (recent.isNotEmpty() && catalog != null && "recent" !in hiddenRows) {
            item(key = "recent_header", contentType = "home") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(L10n.t("Recently watched"))
                    }
                    ClearAllButton(
                        onClick = { confirmClear = "Recently Watched" },
                    )
                }
            }
            item(key = "recent_row", contentType = "home") {
                LazyRow(
                    state = homeRowState("recently_watched"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(recent, key = { "${it.type}_${it.itemId}_${it.watchedAt}" }, contentType = { "card" }) { hist ->
                        val streamItem = state.itemIndex["${hist.type}_${hist.itemId}"]
                            ?: StreamItem(
                                id = hist.itemId, name = hist.name, icon = hist.icon,
                                type = hist.type, ext = hist.ext, directUrl = hist.directUrl,
                            )
                        ItemGridCard(
                            item = streamItem,
                            isFavorite = vm.isFavorite(streamItem),
                            onClick = remember(streamItem.id) {
                                { onOpenItem(streamItem, emptyList()) }
                            },
                            onToggleFavorite = remember(streamItem.id) {
                                { vm.toggleFavorite(streamItem) }
                            },
                            modifier = Modifier.width(130.dp),
                            watched = "${streamItem.type}_${streamItem.id}" in state.watchedKeys,
                            onRemove = {
                                vm.removeHistory(hist)
                                undoSnackbar("Removed from Recently Watched") {
                                    vm.restoreHistory(hist)
                                }
                            },
                            removeLabel = "Remove from Recently Watched",
                        )
                    }
                }
            }
        }

                }
                "smart" -> {
        // Smart collections (v1.2.63): auto rows from catalog metadata
        if ("smart" !in hiddenRows) smartCollections.forEach { collection ->
            item(key = "smart_header_${collection.title}", contentType = "home") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(collection.title)
                    }
                    SeeAllButton(onClick = { seeAll = collection.title to collection.items })
                }
            }
            item(key = "smart_row_${collection.title}", contentType = "home") {
                LazyRow(
                    state = homeRowState("smart_${collection.title}"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        collection.items,
                        key = { "smart_${collection.title}_${it.type}_${it.id}" },
                        contentType = { "card" },
                    ) { item ->
                        ItemGridCard(
                            item = item,
                            isFavorite = "${item.type}_${item.id}" in state.favoriteKeys,
                            onClick = remember(item.id, collection.items) {
                                { onOpenItem(item, collection.items) }
                            },
                            onToggleFavorite = remember(item.id) {
                                { vm.toggleFavorite(item) }
                            },
                            modifier = Modifier.width(130.dp),
                            watched = "${item.type}_${item.id}" in state.watchedKeys,
                            badgeLabel = browseBadgeLabel(state, item),
                        )
                    }
                }
            }
        }

                }
                "spotlight" -> {
        // Category spotlight (rotates daily, precomputed off-main)
        if (state.spotlightItems.isNotEmpty() && "spotlight" !in hiddenRows) {
            item(key = "spotlight_header", contentType = "home") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(L10n.t("Spotlight") + ": ${state.spotlightTitle}")
                    }
                    SeeAllButton(onClick = {
                            seeAll = "Spotlight: ${state.spotlightTitle}" to
                                state.spotlightItems
                        })
                }
            }
            item(key = "spotlight_row", contentType = "home") {
                LazyRow(
                    state = homeRowState("spotlight"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.bouncyEntrance(6, stagger = false),
                ) {
                    items(state.spotlightItems, key = { "sp_${it.type}_${it.id}" }, contentType = { "card" }) { item ->
                        ItemGridCard(
                            item = item,
                            isFavorite = "${item.type}_${item.id}" in state.favoriteKeys,
                            onClick = remember(item.id, state.spotlightItems) {
                                { onOpenItem(item, state.spotlightItems) }
                            },
                            onToggleFavorite = remember(item.id) {
                                { vm.toggleFavorite(item) }
                            },
                            modifier = Modifier.width(130.dp),
                            watched = "${item.type}_${item.id}" in state.watchedKeys,
                            badgeLabel = browseBadgeLabel(state, item),
                        )
                    }
                }
            }
        }

                }
            }
        }

        // Surprise Me + downloads/storage mini-cards
        if (catalog != null) {
            item(key = "surprise_downloads", contentType = "home") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                        .bouncyEntrance(7, stagger = false),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GlassCard(
                        modifier = Modifier.weight(1f),
                        cornerRadius = 22.dp,
                        onClick = { showSurprise = true },
                    ) {
                        Column {
                            IconTile(Icons.Filled.Shuffle, size = 46.dp)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                L10n.t("Surprise Me"),
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                "Random pick from your catalog",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    GlassCard(
                        modifier = Modifier.weight(1f),
                        cornerRadius = 22.dp,
                        onClick = { onSection(Section.DOWNLOADS) },
                    ) {
                        Column {
                            IconTile(Icons.Filled.Download, size = 46.dp)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                L10n.t("Downloads"),
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            val cacheMb by androidx.compose.runtime
                                .produceState(0L, state.catalog?.fetchedAt) {
                                    value = kotlinx.coroutines.withContext(
                                        kotlinx.coroutines.Dispatchers.IO,
                                    ) {
                                        vm.cacheSizeBytes() / (1024 * 1024)
                                    }
                                }
                            DownloadsCountText(vm, state, cacheMb)
                        }
                    }
                }
            }
        }

        item(key = "home_bottom_spacer", contentType = "spacer") {
            Spacer(Modifier.height(24.dp))
        }
    }
    // Scaffold padding already ends this area above the bottom
    // navigation, so only a small gap is needed here. The old
    // 90.dp bottom padding double-counted the nav height and
    // floated the snackbar over the cards (v1.2.64 fix).
    SnackbarHost(
        hostState = snackbarHostState,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .padding(bottom = 12.dp, start = 16.dp, end = 16.dp),
        snackbar = { data ->
            androidx.compose.material3.Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(20.dp),
                containerColor = NovaColors.InkCard,
                contentColor = NovaColors.TextPrimary,
                actionColor = NovaColors.Magenta,
            )
        },
    )
    }
    if (showGroups) {
        FavGroupsDialog(vm, state.favGroups, state.activeProfileId, item = null, onDismiss = { showGroups = false })
    }
    // See-all: full grid of one Home row (already-derived items,
    // no extra catalog work).
    seeAll?.let { (title, items) ->
        BackHandler { seeAll = null }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 20.dp, top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { seeAll = null }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Close see all",
                        )
                    }
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(
                        state.settings.gridColumns.coerceIn(2, 6)
                    ),
                    contentPadding = PaddingValues(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(
                        items,
                        key = { "seeall_${it.type}_${it.id}" },
                        contentType = { "card" },
                    ) { item ->
                        ItemGridCard(
                            item = item,
                            isFavorite = "${item.type}_${item.id}" in
                                state.favoriteKeys,
                            onClick = { onOpenItem(item, items) },
                            onToggleFavorite = { vm.toggleFavorite(item) },
                            watched = "${item.type}_${item.id}" in
                                state.watchedKeys,
                        )
                    }
                }
            }
        }
    }
    if (showCustomizeHome) {
        val order = MediumLater.homeDiscoveryOrder(
            state.settings.homeRowOrder
        )
        NovaDialog(
            onDismissRequest = { showCustomizeHome = false },
            icon = Icons.Filled.Sort,
            title = L10n.t("Customize Home"),
            subtitle = "Hide rows, reorder discovery rows",
            buttons = {
                GlassButton(
                    text = L10n.t("Done"),
                    onClick = { showCustomizeHome = false },
                    modifier = Modifier.weight(1f), compact = true,
                )
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MediumLater.HOME_ROWS.forEach { (id, label) ->
                    val hidden = id in hiddenRows
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (hidden) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (id in MediumLater.HOME_DISCOVERY_ROWS) {
                            GlassButton(
                                text = "↑", small = true, compact = true,
                                onClick = {
                                    vm.updateSettings {
                                        it.copy(
                                            homeRowOrder =
                                                MediumLater.moveRow(
                                                    it.homeRowOrder, id, -1,
                                                )
                                        )
                                    }
                                },
                            )
                            GlassButton(
                                text = "↓", small = true, compact = true,
                                onClick = {
                                    vm.updateSettings {
                                        it.copy(
                                            homeRowOrder =
                                                MediumLater.moveRow(
                                                    it.homeRowOrder, id, 1,
                                                )
                                        )
                                    }
                                },
                            )
                        }
                        NovaChip(
                            label = if (hidden) "Show" else "Hide",
                            selected = hidden,
                        ) {
                            vm.updateSettings {
                                it.copy(
                                    homeHiddenRows =
                                        MediumLater.toggleHiddenRow(
                                            it.homeHiddenRows, id,
                                        )
                                )
                            }
                        }
                    }
                }
                NovaDialogText(
                    "Continue watching and My List keep their " +
                        "place; discovery rows (including Recently " +
                        "watched) move with " +
                        "the arrows. Order and hidden rows are saved."
                )
                // Keep `order` referenced so the dialog recomposes
                // when arrows change the saved order.
                if (order.isEmpty()) NovaDialogText("")
            }
        }
    }
    if (showSurprise) {
        SurpriseDialog(
            vm = vm,
            onDismiss = { showSurprise = false },
            onOpenItem = { pick ->
                showSurprise = false
                onOpenItem(pick, emptyList())
            },
        )
    }
    homeVersionsFor?.let { versionsItem ->
        val versions = state.versionsByItemKey[
            Taste.itemKey(versionsItem)
        ].orEmpty().ifEmpty { listOf(versionsItem) }
        VersionsDialog(
            title = versionsItem.name,
            versions = versions,
            currentItemId = versionsItem.id,
            onWarm = { vm.warmVersions(versionsItem, versions) },
            onPick = { version ->
                homeVersionsFor = null
                onOpenItem(version, versions)
            },
            onDismiss = { homeVersionsFor = null },
        )
    }
    if (showWatchTogetherJoin) {
        WatchTogetherJoinDialog(
            vm = vm, state = state,
            onDismiss = { showWatchTogetherJoin = false },
            onPlay = { request ->
                showWatchTogetherJoin = false
                onPlay(request)
            },
        )
    }
    confirmClear?.let { which ->
        NovaDialog(
            onDismissRequest = { confirmClear = null },
            icon = Icons.Filled.History,
            title = "Clear $which?",
            subtitle = "Home row",
            danger = true,
            buttons = {
                GlassButton(
                    text = L10n.t("Cancel"),
                    onClick = { confirmClear = null },
                    modifier = Modifier.weight(1f), compact = true,
                )
                DangerButton(
                    text = L10n.t("Clear"),
                    modifier = Modifier.weight(1.15f),
                    onClick = {
                        if (which == "Continue Watching") {
                            val removed = progress.continueWatching.filter {
                                it.profileId == state.activeProfileId
                            }
                            vm.clearContinueWatching()
                            undoSnackbar("Continue Watching cleared") {
                                vm.restoreContinueWatching(removed)
                            }
                        } else {
                            val removed = progress.history.filter {
                                it.profileId == state.activeProfileId
                            }
                            vm.clearRecentWatched()
                            undoSnackbar("Recently Watched cleared") {
                                vm.restoreRecentWatched(removed)
                            }
                        }
                        confirmClear = null
                    },
                )
            },
        ) {
            NovaDialogText(
                "This removes the whole row. You can undo right after."
            )
        }
    }
}

/**
 * Surprise Me v2: filtered random pick — type, genre, minimum
 * rating, unwatched-only and runtime cap, with re-roll that never
 * repeats the previous pick. Pool filtering runs off-main in the
 * ViewModel; a no-match filter says so instead of picking wrong.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SurpriseDialog(
    vm: AppViewModel,
    onDismiss: () -> Unit,
    onOpenItem: (StreamItem) -> Unit,
) {
    var type by remember { mutableStateOf<ContentType?>(null) }
    var genre by remember { mutableStateOf("") }
    var minRating by remember { mutableStateOf(0.0) }
    var unwatchedOnly by remember { mutableStateOf(false) }
    var maxRuntime by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var noMatch by remember { mutableStateOf(false) }
    var lastKey by remember { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun roll() {
        if (busy) return
        busy = true
        noMatch = false
        scope.launch {
            val pick = vm.surprisePickFiltered(
                MediumLater.SurpriseFilters(
                    type = type,
                    genre = genre,
                    minRating = minRating,
                    unwatchedOnly = unwatchedOnly,
                    maxRuntimeMins = maxRuntime,
                ),
                avoidKey = lastKey,
            )
            busy = false
            if (pick == null) {
                noMatch = true
            } else {
                lastKey = "${pick.type}_${pick.id}"
                onOpenItem(pick)
            }
        }
    }
    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Shuffle,
        title = L10n.t("Surprise Me"),
        subtitle = "Random pick, your rules",
        buttons = {
            GlassButton(
                text = L10n.t("Cancel"), onClick = onDismiss,
                modifier = Modifier.weight(1f), compact = true,
            )
            GradientButton(
                text = if (busy) "Picking…" else "Surprise me",
                fitText = true,
                modifier = Modifier.weight(1.2f),
                enabled = !busy,
                onClick = { roll() },
            )
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.type), style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NovaChip(L10n.t("Any"), type == null) { type = null }
                NovaChip(L10n.t("Movies"), type == ContentType.VOD) {
                    type = ContentType.VOD
                }
                NovaChip(L10n.t("Series"), type == ContentType.SERIES) {
                    type = ContentType.SERIES
                }
            }
            Text(stringResource(R.string.genre), style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf(
                    "", "Action", "Comedy", "Drama", "Animation",
                    "Science Fiction", "Horror", "Romance",
                ).forEach { option ->
                    NovaChip(
                        option.ifBlank { "Any" },
                        genre == option,
                    ) { genre = option }
                }
            }
            Text(stringResource(R.string.minimum_rating), style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.0, 6.0, 7.0, 8.0).forEach { rating ->
                    NovaChip(
                        if (rating == 0.0) "Any" else "★${rating.toInt()}+",
                        minRating == rating,
                    ) { minRating = rating }
                }
            }
            Text(stringResource(R.string.runtime), style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Any", 60 to "≤1h", 120 to "≤2h").forEach {
                    (mins, label) ->
                    NovaChip(label, maxRuntime == mins) {
                        maxRuntime = mins
                    }
                }
                NovaChip(L10n.t("Unwatched only"), unwatchedOnly) {
                    unwatchedOnly = !unwatchedOnly
                }
            }
            if (noMatch) {
                Text(
                    "Nothing in your catalog matches those filters. " +
                        "Loosen one and try again.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/**
 * Watch Together join (v1.2.63): enter room code, receive host title
 * identity, match it in THIS catalog (different servers name titles
 * differently), confirm candidate when ambiguous, then play from own
 * account. No credentials/stream URLs ever enter the room.
 */
@Composable
private fun WatchTogetherJoinDialog(
    vm: AppViewModel,
    state: HomeSlice,
    onDismiss: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    var joined by remember { mutableStateOf(false) }
    var resolving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val session by WatchTogetherSession.state.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val identity = session.hostIdentity
    val candidates by produceState<List<WatchTogether.Candidate>>(
        initialValue = emptyList(), identity, state.catalog?.fetchedAt,
        adultHidden(state), state.hiddenCategories, state.activeProfileId,
    ) {
        val cat = state.catalog
        value = if (identity == null || cat == null) {
            emptyList()
        } else {
            withContext(Dispatchers.Default) {
                WatchTogether.matchCandidates(
                    identity, cat, adultHidden(state),
                    hiddenKeys = hiddenKeys(state),
                )
            }
        }
    }
    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Groups,
        title = L10n.t("Watch Together"),
        subtitle = L10n.t("Join a room"),
        buttons = {
            if (joined) {
                GlassButton(
                    text = L10n.t("Leave room"),
                    onClick = {
                        WatchTogetherSession.stop()
                        joined = false
                    },
                    modifier = Modifier.weight(1f), compact = true,
                )
            }
            GradientButton(
                text = L10n.t("Close"), onClick = onDismiss, fitText = true,
                modifier = Modifier.weight(1.15f),
            )
        },
    ) {
            Column {
                Text(
                    "Join with the host's room code. You stream from your " +
                        "own account; the room only syncs playback.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                if (!joined) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.uppercase() },
                        label = { Text(stringResource(R.string.room_code)) },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (code.isNotBlank() &&
                        !WatchTogether.isJoinableRoomCode(code)
                    ) {
                        Text(
                            "Enter the full room code from the host.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    GradientButton(
                        text = L10n.t("Join room"),
                        enabled = WatchTogether.isJoinableRoomCode(code),
                        fitText = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            joined = true
                            WatchTogetherSession.start(
                                code = code.trim(),
                                isHost = false,
                                memberName = state.activeViewer?.name
                                    ?: state.activeProfile?.name ?: "Guest",
                            )
                        },
                    )
                } else {
                    Text(session.status.ifBlank { "Connecting…" })
                    Text(
                        "Members: " + session.members.values
                            .joinToString(", ").ifBlank { "…" },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    when {
                        identity == null -> Text(
                            "Waiting for host title… Host must open the " +
                                "movie/episode and create the room in player.",
                        )
                        candidates.isEmpty() -> Text(
                            "Host is watching “${identity.title}”, but no " +
                                "match was found in your catalog.",
                        )
                        else -> {
                            Text(
                                if (WatchTogether.isUnambiguous(candidates)) {
                                    "Matched in your catalog:"
                                } else {
                                    "Which one is “${identity.title}” in your catalog?"
                                },
                                fontWeight = FontWeight.Bold,
                            )
                            candidates.forEach { candidate ->
                                NovaOptionRow(
                                    label = candidate.item.name +
                                        "  (${candidate.score.toInt()}% match)",
                                    modifier = Modifier.padding(vertical = 4.dp),
                                ) {
                                    if (!resolving) {
                                        resolving = true
                                        error = ""
                                        scope.launch {
                                            val request =
                                                vm.playRequestForWatchTogether(
                                                    candidate.item,
                                                    identity.season,
                                                    identity.episode,
                                                )
                                            resolving = false
                                            if (request != null) {
                                                onPlay(request)
                                            } else {
                                                error = "Couldn't open that title/episode."
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (resolving) Text(L10n.t("Opening…"))
                    if (error.isNotBlank()) Text(error)
                }
            }
    }
}

@Composable
private fun CountCard(
    label: String,
    count: Int,
    icon: ImageVector,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    GlassCard(modifier = modifier, cornerRadius = 22.dp, onClick = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconTile(icon, size = 46.dp)
            Spacer(Modifier.height(10.dp))
            val animatedCount by animateIntAsState(
                targetValue = count,
                animationSpec = tween(900, easing = FastOutSlowInEasing),
                label = "countUp",
            )
            Text(
                java.lang.String.format(java.util.Locale.US, "%,d", animatedCount),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


/**
 * Premium morphing category dropdown: ONE pill that expands into a
 * frosted-glass panel (not a separate popup), spring bounce, aurora
 * selected row + checkmark, counts, search when many categories.
 */
@Composable
private fun CategoryDropdown(
    categories: List<Category>,
    counts: Map<String, Int>,
    totalCount: Int,
    selectedCategory: String?,
    onSelect: (String?) -> Unit,
    horizontalPadding: Int = 20,
) {
    var expanded by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    BackHandler(enabled = expanded) { expanded = false }
    val selectedName = categories.firstOrNull { it.id == selectedCategory }?.name ?: "All categories"
    val shown = remember(categories, filter) {
        if (filter.isBlank()) categories
        else categories.filter { it.name.contains(filter, ignoreCase = true) }
    }
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding.dp)) {
        if (expanded) {
            // Outside-tap dismiss layer (transparent, no blur cost).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { expanded = false },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
                .clip(RoundedCornerShape(if (expanded) 24.dp else 50.dp))
                // Theme surface, not hardcoded dark: in light theme the
                // dark panel made onSurface (near-black) text unreadable.
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(if (expanded) 24.dp else 50.dp)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    selectedName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    String.format(java.util.Locale.US, "%,d",
                        if (selectedCategory == null) totalCount
                        else counts[selectedCategory] ?: 0),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                val chevron = animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    animationSpec = AnimationPrefs.popSpec(),
                    label = "categoryChevron",
                )
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) "Close categories" else "Open categories",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.graphicsLayer { rotationZ = chevron.value },
                )
            }
            if (expanded) {
                if (categories.size > 12) {
                    NovaSearchField(
                        value = filter,
                        onValueChange = { filter = it },
                        placeholder = "Filter categories…",
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
                LazyColumn(modifier = Modifier.height(340.dp)) {
                    item(key = "__all", contentType = "cat") {
                        CategoryRow("All categories", totalCount, selectedCategory == null) {
                            onSelect(null); expanded = false
                        }
                    }
                    items(shown, key = { it.id }, contentType = { "cat" }) { cat ->
                        CategoryRow(cat.name, counts[cat.id] ?: 0, selectedCategory == cat.id) {
                            onSelect(if (selectedCategory == cat.id) null else cat.id)
                            expanded = false
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryRow(name: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (selected) Modifier.background(NovaColors.accentGradient)
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            String.format(java.util.Locale.US, "%,d", count),
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) Color.White.copy(alpha = 0.85f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.Check, contentDescription = L10n.t("Selected"),
                tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun BrowseScreen(
    vm: AppViewModel,
    slice: BrowseSlice,
    type: ContentType,
    uiState: BrowseUiState,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onDownloads: (() -> Unit)? = null,
) {
    val catalog = slice.catalog
    // v1.2.32: hoisted state — survives opening a title, so back
    // returns to the exact category/search/scroll position.
    var selectedCategory by uiState::selectedCategory
    var query by uiState::query
    var sort by uiState::sort
    var grid by uiState::grid
    var filters by uiState::filters
    var showSortDialog by remember { mutableStateOf(false) }
    var showFilterDialog by remember { mutableStateOf(false) }
    var versionsFor by remember { mutableStateOf<StreamItem?>(null) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showCategoryManager by remember { mutableStateOf(false) }
    // Animation v2 entrance runs for every newly composed card:
    // entering while scrolling and re-entering a tab both bounce.
    // Lazy item keys keep already-visible cards composed, so they
    // do not replay; the motion is one transform-only layer.

    // v1.2.46: browse header/search/category/count are the first
    // full-span item INSIDE the lazy grid/list, so everything scrolls
    // away with the content (bottom bar stays pinned outside).
    val browseTopBar: @Composable (Int) -> Unit = { insetDp ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (16 - insetDp).coerceAtLeast(0).dp, end = 4.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                when (type) {
                    ContentType.LIVE -> "Live TV"
                    ContentType.VOD -> "Movies"
                    ContentType.SERIES -> "Series"
                },
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f),
            )
            if (slice.settings.parentalEnabled) {
                IconButton(onClick = {
                    if (slice.adultUnlocked) vm.lockAdult() else showPinDialog = true
                }) {
                    Icon(
                        if (slice.adultUnlocked) Icons.Filled.LockOpen else Icons.Filled.Lock,
                        contentDescription = "Parental lock", tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (type != ContentType.LIVE) {
                // Batch C filters (genre/year/rating/decade/quality/
                // watched/downloaded + dedupe). Badge = active count.
                Box(contentAlignment = Alignment.TopEnd) {
                    IconButton(onClick = { showFilterDialog = true }) {
                        Icon(
                            Icons.Filled.Tune,
                            contentDescription = L10n.t("Filters"),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (filters.activeCount > 0) {
                        Box(
                            modifier = Modifier
                                .padding(top = 4.dp, end = 4.dp)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(NovaColors.accentGradient),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${filters.activeCount}",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
            }
            IconButton(onClick = { showSortDialog = true }) {
                Icon(Icons.Filled.Sort, contentDescription = L10n.t("Sort"))
            }
            // No list-style view on Movies/Series (v1.2.139):
            // posters grid only, header gets the space back so
            // the title never cuts off. Live keeps the toggle.
            if (type == ContentType.LIVE) {
                IconButton(onClick = { grid = !grid }) {
                    Icon(
                        if (grid) Icons.Filled.ViewList else Icons.Filled.GridView,
                        contentDescription = "Toggle layout", tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            IconButton(onClick = { showCategoryManager = true }) {
                Icon(
                    Icons.Filled.VisibilityOff,
                    contentDescription = "Hide/show categories",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = { vm.refreshCatalog() }) {
                Icon(Icons.Filled.Refresh, contentDescription = L10n.t("Refresh"))
            }
        }
    }
    val browseSearch: @Composable (Int) -> Unit = { insetDp ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = (20 - insetDp).coerceAtLeast(0).dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NovaSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search…",
                modifier = Modifier.weight(1f),
            )
            if (onDownloads != null) {
                // Mohammed's exact bottom-panel download icon,
                // no circle, beside Search (v1.2.179).
                IconButton(onClick = onDownloads) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = if (type == ContentType.VOD) {
                            "Movie downloads"
                        } else {
                            "Series downloads"
                        },
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (catalog == null) {
            browseTopBar(0)
            browseSearch(0)
            when {
                slice.catalogLoading -> SkeletonGrid(slice.settings.gridColumns)
                slice.catalogError != null -> ErrorState(slice.catalogError) {
                    vm.refreshCatalog()
                }
                else -> EmptyState("Nothing loaded yet. Tap refresh.")
            }
            return@Column
        }

        val hideAdult = adultHidden(slice)
        val hiddenIds = remember(slice.hiddenCategories, slice.activeProfileId, type) {
            slice.hiddenCategories
                .filter { it.profileId == slice.activeProfileId && it.type == type }
                .map { it.categoryId }.toSet()
        }
        val allCategories = remember(catalog, type, hideAdult) {
            when (type) {
                ContentType.LIVE -> catalog.liveCategories
                ContentType.VOD -> catalog.vodCategories
                ContentType.SERIES -> catalog.seriesCategories
            }.filterNot { hideAdult && AdultFilter.isAdult(it.name) }
        }
        val categories = remember(allCategories, hiddenIds) {
            allCategories.filterNot { it.id in hiddenIds }
        }
        // Category trap: hiding / adult-locking / a refresh removing
        // the selected category left the section filtered to a
        // category that no longer exists (empty list, pill reading
        // "All categories"). Fall back to All instead.
        LaunchedEffect(categories, selectedCategory) {
            val valid = CatalogQuery.validCategorySelection(
                selectedCategory, categories.map { it.id },
            )
            if (valid != selectedCategory) selectedCategory = valid
        }

        // Off-main (v1.2.135): counting scanned the whole section
        // in composition (32k items, AdultFilter tokenising every
        // name when parental hid adult, hiddenKeys(slice) rebuilt
        // per item) on entering Movies/Series.
        val browseHiddenKeys = remember(
            slice.hiddenCategories, slice.activeProfileId,
        ) { hiddenKeys(slice) }
        // Previous counts stay while recomputing (v1.2.135):
        // produceState reset to emptyMap, flashing 0 counts.
        var categoryCounts by uiState::categoryCounts
        val countsKey = "${catalog.fetchedAt}|$type|$hideAdult|" +
            browseHiddenKeys.hashCode()
        LaunchedEffect(countsKey) {
            if (uiState.categoryCountsKey == countsKey &&
                categoryCounts.isNotEmpty()
            ) return@LaunchedEffect
            // Picker counts are not first-paint work: never scan
            // 32k titles during a tab transition / first fling.
            com.neo.novastream.data.BackgroundWorkGate.awaitIdle()
            val items = when (type) {
                ContentType.LIVE -> catalog.live
                ContentType.VOD -> catalog.vod
                ContentType.SERIES -> catalog.series
            }
            val counts = withContext(Dispatchers.Default) {
                items.asSequence()
                    .filter {
                        Visibility.isVisible(it, hideAdult, browseHiddenKeys)
                    }
                    .groupingBy { it.categoryId }.eachCount()
            }
            categoryCounts = counts
            uiState.categoryCountsKey = countsKey
        }

        val allItems = remember(catalog, type, hiddenIds) {
            when (type) {
                ContentType.LIVE -> catalog.live
                ContentType.VOD -> catalog.vod
                ContentType.SERIES -> catalog.series
            }.filterNot { it.categoryId in hiddenIds }
        }
        // Batch C browse inputs (remembered, cheap): category names
        // for genre fallback, downloaded keys, taste-hidden keys.
        val categoryNames = remember(allCategories) {
            allCategories.associate { it.id to it.name }
        }
        // v1.2.222: collect only while Downloaded filter on;
        // download ticks must not recompose Browse root.
        val downloadedFlow = remember(filters.downloadedOnly, type) {
            if (filters.downloadedOnly && type != ContentType.LIVE) {
                vm.downloadedKeys
            } else {
                kotlinx.coroutines.flow.flowOf(emptySet<String>())
            }
        }
        val allDownloadedKeys by downloadedFlow
            .collectAsStateWithLifecycle(emptySet())
        val downloadedKeys = remember(
            allDownloadedKeys, slice.activeProfileId,
            filters.downloadedOnly, type,
        ) {
            // Only built while the Downloaded filter is on:
            // download progress updates downloadsState often,
            // and rebuilding this set (then re-running the whole
            // browse filter below) for a filter that is off was
            // pure churn.
            if (type == ContentType.LIVE || !filters.downloadedOnly) {
                emptySet()
            } else {
                allDownloadedKeys.mapNotNull { key ->
                    val profile = key.substringBefore('|')
                    if (profile.isBlank() ||
                        profile == slice.activeProfileId
                    ) key.substringAfter('|') else null
                }.toSet()
            }
        }
        // Watched/downloaded sets only feed the browse filter
        // when their filter is active (Discovery.browseList
        // ignores them otherwise, and the cache key already
        // hashed them conditionally). Passing empty sets while
        // inactive keeps watched/download changes from
        // restarting the ~32k-item browse compute.
        val watchedFilterKeys =
            if (type != ContentType.LIVE &&
                filters.watched != Discovery.WatchedFilter.ANY
            ) {
                slice.watchedKeys
            } else {
                emptySet()
            }
        val downloadedFilterKeys =
            if (type != ContentType.LIVE && filters.downloadedOnly) {
                downloadedKeys
            } else {
                emptySet()
            }
        val tasteHiddenKeys = remember(slice.tasteByKey) {
            slice.tasteByKey.entries
                .filter { it.value == TasteSignal.HIDDEN }
                .map { it.key }.toSet()
        }
        // Filter + sort ~32k items OFF the main thread, debounced for typing.
        // Previous list stays on screen while the new one computes.
        // Batch C: Discovery.browseList adds filters + one-card-per-
        // title dedupe on top of the same pipeline (posters win).
        var sorted by uiState::sorted
        var querying by uiState::querying
        // Instant cached paint (v1.2.139; snapshot v1.2.173):
        // exact-input cache hit seeds the list in the first frame.
        // Read directly (not remember) so a snapshot seed/verify
        // swap landing after entry repaints via the state map.
        val browseCacheKey = BrowseResultCache.key(
            type, slice.activeProfileId, slice.activeViewerId,
            selectedCategory, query, sort, hideAdult,
            browseHiddenKeys,
            if (type == ContentType.LIVE) {
                Discovery.BrowseFilters(dedupe = false)
            } else {
                filters
            },
            if (type == ContentType.LIVE) emptySet() else tasteHiddenKeys,
            watchedFilterKeys, downloadedFilterKeys,
        )
        val cachedEntry = BrowseResultCache.entry(browseCacheKey, catalog)
        val cachedBrowse = cachedEntry?.result
        LaunchedEffect(cachedEntry) {
            val hit = cachedEntry ?: return@LaunchedEffect
            if (uiState.sorted !== hit.result.items) {
                uiState.sorted = hit.result.items
                uiState.versionCounts = hit.result.versionCounts
                uiState.totalVersions = hit.result.totalVersions
                uiState.totalItems = hit.result.totalItems
            }
            if (hit.categoryCounts.isNotEmpty()) {
                categoryCounts = hit.categoryCounts
            }
            uiState.querying = false
        }
        val isDefaultBrowse = type != ContentType.LIVE &&
            selectedCategory == null && query.isBlank() &&
            filters == Discovery.BrowseFilters()
        LaunchedEffect(
            allItems, selectedCategory, query, sort, hideAdult,
            browseHiddenKeys, filters, watchedFilterKeys,
            downloadedFilterKeys, tasteHiddenKeys,
        ) {
            if (cachedEntry?.verified == true) {
                querying = false
                return@LaunchedEffect
            }
            // Snapshot paint already on screen stays while the
            // shared verify/compute runs; only an empty list shows
            // the loading slice.
            querying = sorted.isEmpty()
            if (query.isNotBlank()) delay(160)
            val result = try {
                if (isDefaultBrowse) {
                    // Tap priority: adopts/raises the prewarm task
                    // for this exact key instead of duplicating it.
                    prepareDefaultBrowse(
                        vm = vm,
                        catalog = catalog,
                        type = type,
                        profileId = slice.activeProfileId,
                        viewerId = slice.activeViewerId,
                        sort = sort,
                        hideAdult = hideAdult,
                        hiddenKeys = browseHiddenKeys,
                        hiddenCategoryIds = hiddenIds,
                        tasteHiddenKeys = tasteHiddenKeys,
                        priority = 10,
                    )
                } else {
                    BrowseResultCache.computeOnce(
                        browseCacheKey, catalog, priority = 10,
                    ) { shouldContinue, _ ->
                        if (!BrowseResultCache.isCurrent(catalog)) {
                            return@computeOnce ComputeOutcome.Cancelled
                        }
                        val computed = Discovery.browseList(
                            allItems, selectedCategory, query, sort,
                            hideAdult,
                            hiddenKeys = browseHiddenKeys,
                            filters = if (type == ContentType.LIVE) {
                                Discovery.BrowseFilters(dedupe = false)
                            } else {
                                filters
                            },
                            categoryNames = categoryNames,
                            watchedKeys = watchedFilterKeys,
                            downloadedKeys = downloadedFilterKeys,
                            tasteHiddenKeys = if (
                                type == ContentType.LIVE
                            ) {
                                emptySet()
                            } else {
                                tasteHiddenKeys
                            },
                            shouldContinue = {
                                shouldContinue() &&
                                    BrowseResultCache.isCurrent(catalog)
                            },
                        )
                        if (!BrowseResultCache.isCurrent(catalog)) {
                            return@computeOnce ComputeOutcome.Cancelled
                        }
                        if (!shouldContinue()) {
                            return@computeOnce ComputeOutcome.Retry
                        }
                        BrowseResultCache.put(
                            browseCacheKey, catalog, computed,
                        )
                        ComputeOutcome.Completed(computed)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Obsolete shared task (catalog replaced) or this
                // effect restarted with fresh inputs; the new
                // effect owns the list now.
                return@LaunchedEffect
            }
            // Identity guard (v1.2.215): re-entering this
            // section recomputes the same list; replacing it
            // recreated the paging flow and reloaded the grid
            // a second time under the entrance animation.
            if (!sameOrderedItemIds(sorted, result.items)) {
                sorted = result.items
            }
            uiState.versionCounts = result.versionCounts
            uiState.totalVersions = result.totalVersions
            uiState.totalItems = result.totalItems
            querying = false
        }
        // Rating sort beyond the cached ratings, without lag: the
        // top of the list (server-rating hint order among unknowns)
        // resolves real IMDb/TMDB ratings in the background — bounded
        // to 150 titles, throttled + miss-cached inside the rating
        // resolvers, never a catalog-wide scan — and the list
        // re-sorts once per burst as ratings land (700ms debounce,
        // off-main) instead of staying in hint order.
        LaunchedEffect(sorted, sort, filters.minRating) {
            if ((sort != SortMode.RATING && filters.minRating <= 0.0) ||
                type == ContentType.LIVE
            ) {
                return@LaunchedEffect
            }
            com.neo.novastream.data.BackgroundWorkGate.awaitIdle()
            withContext(Dispatchers.Default) {
                sorted.take(150)
                    .filter { CatalogQuery.knownRating(it) <= 0.0 }
                    .forEach { item ->
                        vm.resolveRatings(item)
                    }
            }
        }
        // snapshotFlow (not a composition read) so each resolved
        // rating does not recompose the whole browse screen.
        val ratingSortInputs = rememberUpdatedState(
            Triple(allItems, selectedCategory, query) to hideAdult,
        )
        val ratingFilterInputs = rememberUpdatedState(
            Triple(filters, categoryNames, downloadedFilterKeys) to
                (watchedFilterKeys to tasteHiddenKeys),
        )
        LaunchedEffect(sort, filters.minRating) {
            if (sort != SortMode.RATING && filters.minRating <= 0.0) {
                return@LaunchedEffect
            }
            fun cacheSize() =
                com.neo.novastream.data.ImdbRatings.resolved.size +
                    com.neo.novastream.data.TmdbRatings.resolved.size
            var lastSize = cacheSize()
            snapshotFlow { cacheSize() }.collect { size ->
                if (size == lastSize) return@collect
                // Zero-stutter: never re-sort 32k mid-fling.
                com.neo.novastream.data.BackgroundWorkGate.awaitIdle()
                delay(700)
                val latest = cacheSize()
                if (latest == lastSize) return@collect
                lastSize = latest
                val (inputs, hide) = ratingSortInputs.value
                val (filterInputs, keyInputs) = ratingFilterInputs.value
                // Low priority through the shared coordinator: a
                // rating re-sort never competes with a tapped
                // section's browse compute (v1.2.173).
                val result = try {
                    BrowseResultCache.computeOnce(
                        "rating-resort|$browseCacheKey|$latest",
                        catalog, priority = -10,
                    ) { shouldContinue, _ ->
                        if (!BrowseResultCache.isCurrent(catalog)) {
                            return@computeOnce ComputeOutcome.Cancelled
                        }
                        val computed = Discovery.browseList(
                            inputs.first, inputs.second, inputs.third,
                            sort, hide,
                            hiddenKeys = browseHiddenKeys,
                            filters = filterInputs.first,
                            categoryNames = filterInputs.second,
                            watchedKeys = keyInputs.first,
                            downloadedKeys = filterInputs.third,
                            tasteHiddenKeys = keyInputs.second,
                            shouldContinue = {
                                shouldContinue() &&
                                    BrowseResultCache.isCurrent(catalog)
                            },
                        )
                        if (!BrowseResultCache.isCurrent(catalog)) {
                            return@computeOnce ComputeOutcome.Cancelled
                        }
                        if (!shouldContinue()) {
                            return@computeOnce ComputeOutcome.Retry
                        }
                        BrowseResultCache.put(
                            browseCacheKey, catalog, computed,
                        )
                        ComputeOutcome.Completed(computed)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    return@collect
                }
                if (!sameOrderedItemIds(sorted, result.items)) {
                    sorted = result.items
                }
                uiState.versionCounts = result.versionCounts
                uiState.totalVersions = result.totalVersions
                uiState.totalItems = result.totalItems
            }
        }

        // Windowed rendering: reveal in chunks as the user scrolls so the
        // lazy grid never has to manage 32k items at once.
        // One scroll window per category/search/sort combination:
        // switching filter restores that filter's place, and returning
        // from a title restores this one exactly (no reset to top).
        val scroll = uiState.scrollFor(
            "$selectedCategory|$query|$sort|${filters.hashCode()}",
        )
        // Stable card callbacks (v1.2.57): fresh lambdas per item made
        // every visible card non-skippable, so window expansion /
        // favorite toggles recomposed the whole viewport mid-fling.
        val sortedState = rememberUpdatedState(sorted)
        val openState = rememberUpdatedState(onOpenItem)
        var visibleCount by scroll::visibleCount
        // Window expansion is a cheap take() (v1.2.135 root
        // cause): this used to re-filter the whole ~32k catalog
        // for visibility on the MAIN thread every time the
        // scroll window expanded (+150), exactly mid-fling —
        // even though filterAndSort already visibility-filtered
        // `sorted` off-main (and now re-runs when hidden
        // categories change, via browseHiddenKeys above).

        // Zero-stutter (v1.2.219): Room Paging over the
        // already-in-memory ordered list was pure overhead —
        // each append re-read/JSON-decoded 150 duplicate items
        // from Room, retained every page (no maxSize), and
        // invalidated Browse + re-ran staggered key mapping
        // over all loaded items, deeper = slower. The proven
        // in-memory window renders directly (same keys/cards/
        // Animation v2/poster cache); Room catalog store and
        // paging API remain for persistence/future use.
        // subList view, no O(visible) copy per +150 expansion.
        val windowed = remember(sorted, visibleCount) {
            sorted.subList(0, minOf(visibleCount, sorted.size))
        }
        // Every newly entering card bounces once: no time
        // guard, identical keys, one items() call.
        // One card definition for grid + list: exact
        // same design, Animation v2 entrance, heart/NEW/versions.
        val browseCard: @Composable (StreamItem, Int, Boolean) -> Unit =
            { item, index, naturalAspect ->
                val cardKey = "${item.type}_${item.id}"
                ItemGridCard(
                    item = item,
                    isFavorite = cardKey in slice.favoriteKeys,
                    onClick = remember(cardKey) {
                        { openState.value(item, sortedState.value) }
                    },
                    onToggleFavorite = remember(cardKey) {
                        { vm.toggleFavorite(item) }
                    },
                    index = index,
                    watched = cardKey in slice.watchedKeys,
                    naturalAspect = naturalAspect,
                    badgeLabel = browseBadgeLabel(slice, item),
                    versionsCount = slice.versionsByItemKey[cardKey]
                        ?.size ?: uiState.versionCounts[cardKey] ?: 0,
                    onVersionsClick = remember(cardKey) {
                        { versionsFor = item }
                    },
                )
            }
        val browseRow: @Composable (StreamItem, Int) -> Unit =
            { item, index ->
                val cardKey = "${item.type}_${item.id}"
                ItemListRow(
                    item = item,
                    isFavorite = cardKey in slice.favoriteKeys,
                    onClick = remember(cardKey) {
                        { openState.value(item, sortedState.value) }
                    },
                    onToggleFavorite = remember(cardKey) {
                        { vm.toggleFavorite(item) }
                    },
                    index = index,
                    watched = cardKey in slice.watchedKeys,
                    badgeLabel = browseBadgeLabel(slice, item),
                    versionsCount = slice.versionsByItemKey[cardKey]
                        ?.size ?: uiState.versionCounts[cardKey] ?: 0,
                    onVersionsClick = remember(cardKey) {
                        { versionsFor = item }
                    },
                )
            }

        // Rating ahead-prefetch (v1.2.122): resolve the next
        // windows of THIS grid order (category/sort/search) before
        // they scroll into view, front of the prefetch queue, so
        // chips are instant instead of loading on the poster.
        LaunchedEffect(sorted, visibleCount) {
            // Batch D: browse-ahead prefetch waits on metered
            // data while Data saver is on (queue gate also holds
            // anything already enqueued).
            if (type != ContentType.LIVE && visibleCount < sorted.size &&
                vm.gateAllowed(com.neo.novastream.data.GateAction.PREFETCH)
            ) {
                // Enqueue filtering itself is background work:
                // while scrolling this effect keeps restarting,
                // so only the settled window ever enqueues.
                com.neo.novastream.data.BackgroundWorkGate.awaitIdle()
                // Bounded copy only (polish pass): drop() built a
                // ~30k-item list on the main thread at every window
                // expansion, exactly mid-fling.
                com.neo.novastream.data.RatingPrefetch.enqueue(
                    ArrayList(
                        sorted.subList(
                            visibleCount,
                            minOf(sorted.size, visibleCount + 450),
                        ),
                    ),
                    front = true,
                )
            }
        }

        val browseHeader: @Composable (Int) -> Unit = { insetDp ->
            Column(modifier = Modifier.fillMaxWidth()) {
                browseTopBar(insetDp)
                browseSearch(insetDp)
                CategoryDropdown(
                    categories = categories,
                    counts = categoryCounts,
                    totalCount = categoryCounts.values.sum(),
                    selectedCategory = selectedCategory,
                    onSelect = { selectedCategory = it },
                    horizontalPadding = (20 - insetDp).coerceAtLeast(0),
                )
                Spacer(Modifier.height(8.dp))
                Text(
            if (sorted.isEmpty() && (querying || slice.catalogLoading)) {
                "Loading titles…"
            } else (if (type != ContentType.LIVE && filters.dedupe &&
                uiState.totalVersions >
                maxOf(sorted.size, uiState.totalItems)
            ) {
                "%,d titles · %,d versions".format(
                    java.util.Locale.US,
                    maxOf(sorted.size, uiState.totalItems),
                    uiState.totalVersions,
                )
            } else {
                "%,d items".format(
                    java.util.Locale.US,
                    maxOf(sorted.size, uiState.totalItems),
                )
            }) +
                if (filters.activeCount > 0) {
                    " · ${filters.activeCount} filters on"
                } else {
                    ""
                },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = (20 - insetDp).coerceAtLeast(0).dp, vertical = 2.dp),
        )
            }
        }

        if (sorted.isEmpty() && !querying) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item(key = "__browse_header", contentType = "header") { browseHeader(0) }
                item(key = "__browse_empty", contentType = "empty") {
                    EmptyState("No items match.")
                }
            }
        } else if (type != ContentType.LIVE) {
            // Balanced masonry: natural-aspect full posters, consistent
            // card width + title block, heights intentionally varied.
            val staggeredState = scroll.staggeredState
            LaunchedEffect(staggeredState, sorted.size) {
                snapshotFlow {
                    (staggeredState.layoutInfo.visibleItemsInfo
                        .lastOrNull()?.index ?: 0) >= visibleCount - 60
                }.collect { nearEnd ->
                    if (nearEnd && visibleCount < sorted.size) {
                        visibleCount =
                            (visibleCount + 150).coerceAtMost(sorted.size)
                    }
                }
            }
            LazyVerticalStaggeredGrid(
                state = staggeredState,
                columns = StaggeredGridCells.Fixed(
                    slice.settings.gridColumns.coerceIn(2, 6)
                ),
                contentPadding = PaddingValues(
                    start = if (DesignPrefs.aurora) 14.dp else 20.dp,
                    end = if (DesignPrefs.aurora) 14.dp else 20.dp,
                    top = 0.dp, bottom = 14.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (DesignPrefs.aurora) 10.dp else 12.dp),
                verticalItemSpacing = 14.dp,
                modifier = Modifier.fillMaxSize(),
            ) {
                item(
                    span = StaggeredGridItemSpan.FullLine,
                    key = "__browse_header", contentType = "header",
                ) { browseHeader(if (DesignPrefs.aurora) 14 else 20) }
                // ONE items() for both sources (v1.2.216):
                // identical keys retain visible card
                // compositions across the fallback->paging
                // swap, so Animation v2 never replays
                // (double-load) and every card entering
                // while scrolling still bounces once.
                // Staggered grid has no count overload in this
                // Foundation version: one list items() call,
                // source-selected, identical keys either way.
                staggeredItems(
                    windowed,
                    key = { "${it.type}_${it.id}" },
                    contentType = { "card" },
                ) { item ->
                    browseCard(item, -1, true)
                }
            }
        } else if (grid) { // Live grid
            val gridState = scroll.gridState
            LaunchedEffect(gridState, sorted.size) {
                snapshotFlow {
                    (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
                        visibleCount - 60
                }.collect { nearEnd ->
                    if (nearEnd && visibleCount < sorted.size) {
                        visibleCount = (visibleCount + 150).coerceAtMost(sorted.size)
                    }
                }
            }
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(slice.settings.gridColumns.coerceIn(2, 6)),
                contentPadding = PaddingValues(
                    start = if (DesignPrefs.aurora) 14.dp else 20.dp,
                    end = if (DesignPrefs.aurora) 14.dp else 20.dp,
                    top = 0.dp, bottom = 14.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (DesignPrefs.aurora) 10.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(
                    span = { GridItemSpan(maxLineSpan) },
                    key = "__browse_header", contentType = "header",
                ) { browseHeader(if (DesignPrefs.aurora) 14 else 20) }
                items(
                    count = windowed.size,
                    key = { index ->
                        val item = windowed[index]
                        "${item.type}_${item.id}"
                    },
                    contentType = { "card" },
                ) { index ->
                    browseCard(windowed[index], index, false)
                }
            }
        } else {
            val listState = scroll.listState
            LaunchedEffect(listState, sorted.size) {
                snapshotFlow {
                    (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
                        visibleCount - 60
                }.collect { nearEnd ->
                    if (nearEnd && visibleCount < sorted.size) {
                        visibleCount = (visibleCount + 150).coerceAtMost(sorted.size)
                    }
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 0.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "__browse_header", contentType = "header") { browseHeader(20) }
                items(
                    count = windowed.size,
                    key = { index ->
                        val item = windowed[index]
                        "${item.type}_${item.id}"
                    },
                    contentType = { "row" },
                ) { index ->
                    browseRow(windowed[index], index)
                }
            }
        }
    }

    if (showCategoryManager) {
        val catalogNow = slice.catalog
        NovaDialog(
            onDismissRequest = { showCategoryManager = false },
            icon = Icons.Filled.Visibility,
            title = "Hide / show categories",
            subtitle = "Tap a category to toggle it",
            buttons = {
                GradientButton(
                    text = L10n.t("Done"), fitText = true,
                    onClick = { showCategoryManager = false },
                    modifier = Modifier.weight(1f),
                )
            },
        ) {
                if (catalogNow == null) {
                    Text(L10n.t("Catalog not loaded yet."))
                } else {
                    val cats = when (type) {
                        ContentType.LIVE -> catalogNow.liveCategories
                        ContentType.VOD -> catalogNow.vodCategories
                        ContentType.SERIES -> catalogNow.seriesCategories
                    }
                    LazyColumn(modifier = Modifier.height(420.dp)) {
                        items(cats, key = { it.id }, contentType = { "cat" }) { cat ->
                            val hidden = vm.isCategoryHidden(type, cat.id)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(
                                        if (hidden) {
                                            NovaColors.InkCardSoft.copy(alpha = 0.45f)
                                        } else {
                                            NovaColors.InkHighest.copy(alpha = 0.8f)
                                        },
                                    )
                                    .border(
                                        1.dp,
                                        if (hidden) {
                                            NovaColors.glassBorderSoft
                                        } else {
                                            NovaColors.Magenta.copy(alpha = 0.45f)
                                        },
                                        RoundedCornerShape(16.dp),
                                    )
                                    .clickable { vm.toggleCategoryHidden(type, cat.id) }
                                    .padding(
                                        horizontal = 12.dp,
                                        vertical = 10.dp,
                                    ),
                            ) {
                                Icon(
                                    if (hidden) Icons.Filled.VisibilityOff
                                    else Icons.Filled.Visibility,
                                    contentDescription = if (hidden) "Hidden" else "Shown",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    cat.name,
                                    color = if (hidden) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
        }
    }

    if (showSortDialog) {
        NovaDialog(
            onDismissRequest = { showSortDialog = false },
            icon = Icons.Filled.Sort,
            title = L10n.t("Sort by"),
            subtitle = "Order titles",
            buttons = {
                GlassButton(
                    text = L10n.t("Close"),
                    onClick = { showSortDialog = false },
                    modifier = Modifier.weight(1f), compact = true,
                )
            },
        ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        SortMode.NAME to "Name (A–Z)",
                        SortMode.RECENT to "Recently added",
                        SortMode.RATING to "Rating",
                    ).forEach { (mode, label) ->
                        NovaOptionRow(
                            label = label,
                            selected = sort == mode,
                        ) {
                            sort = mode
                            vm.setSessionSort(type, mode)
                            showSortDialog = false
                        }
                    }
                }
        }
    }

    if (showFilterDialog && type != ContentType.LIVE) {
        BrowseFilterDialog(
            filters = filters,
            sort = sort,
            onFilters = { filters = it },
            onSort = { mode ->
                sort = mode
                vm.setSessionSort(type, mode)
            },
            onDismiss = { showFilterDialog = false },
        )
    }

    versionsFor?.let { representative ->
        val versions = slice.versionsByItemKey[
            Taste.itemKey(representative)
        ].orEmpty().ifEmpty { listOf(representative) }
        VersionsDialog(
            title = representative.name,
            versions = versions,
            currentItemId = representative.id,
            onWarm = { vm.warmVersions(representative, versions) },
            categoryNames = remember(catalog, type) {
                val cats = when (type) {
                    ContentType.VOD -> catalog?.vodCategories
                    ContentType.SERIES -> catalog?.seriesCategories
                    ContentType.LIVE -> catalog?.liveCategories
                }.orEmpty()
                cats.associate { it.id to it.name }
            },
            onPick = { version ->
                versionsFor = null
                onOpenItem(version, versions)
            },
            onDismiss = { versionsFor = null },
        )
    }

    if (showPinDialog) {
        PinDialog(
            title = L10n.t("Enter parental PIN"),
            onDismiss = { showPinDialog = false },
            onSubmit = { pin ->
                val ok = vm.tryUnlockAdult(pin)
                if (ok) showPinDialog = false
                ok
            },
            lockMessage = { vm.parentalPinLockMessage() },
        )
    }
}

@Composable
fun SkeletonGrid(columns: Int) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns.coerceIn(2, 6)),
        contentPadding = PaddingValues(20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = false,
    ) {
        items(18) {
            Column {
                ShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                )
                Spacer(Modifier.height(8.dp))
                ShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth(0.8f)
                        .height(14.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    vm: AppViewModel,
    slice: SearchSlice,
    seedGenre: String = "",
    uiState: SearchUiState,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onOpenActor: (CastMember) -> Unit = {},
) {
    // v1.2.32: hoisted state — back from a title keeps query, filters,
    // results and scroll position. A new genre seed (genre chip on a
    // title page) still applies.
    if (seedGenre != uiState.lastSeedGenre) {
        uiState.lastSeedGenre = seedGenre
        if (seedGenre.isNotBlank()) uiState.genreFilter = seedGenre
    }
    var query by uiState::query
    var genreFilter by uiState::genreFilter
    var typeFilter by uiState::typeFilter
    var arabicOnly by uiState::arabicOnly
    var minRating by uiState::minRating
    var yearText by uiState::yearText
    val catalog = slice.catalog
    val context = androidx.compose.ui.platform.LocalContext.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var showYearDialog by remember { mutableStateOf(false) }
    val voiceLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            query = spoken
            vm.recordSearch(spoken)
        }
    }
    fun launchVoiceSearch() {
        val intent = android.content.Intent(
            android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH
        ).apply {
            putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(
                android.speech.RecognizerIntent.EXTRA_LANGUAGE,
                if (L10n.arabic) "ar-EG" else java.util.Locale.getDefault().toLanguageTag(),
            )
            putExtra(
                android.speech.RecognizerIntent.EXTRA_PROMPT,
                L10n.t("Say a title…"),
            )
        }
        runCatching { voiceLauncher.launch(intent) }.onFailure {
            NovaToast.makeText(
                context, "Voice search is not available on this device",
                NovaToast.LENGTH_SHORT,
            ).show()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 20.dp),
        ) {
            Text(
                L10n.t("Search"),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(7.dp))
            Box(
                modifier = Modifier
                    .width(92.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(NovaColors.accentGradient),
            )
            Spacer(Modifier.height(16.dp))
            NovaSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = L10n.t("Titles, channels, actors…"),
                gradientBorder = true,
                onSearch = {
                    vm.recordSearch(query)
                    keyboard?.hide()
                },
                trailingContent = {
                    Row(
                        modifier = Modifier.padding(end = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (query.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .semantics {
                                        contentDescription = L10n.t("Clear search")
                                        role = Role.Button
                                    }
                                    .clickable { query = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(
                                            MaterialTheme.colorScheme
                                                .surfaceVariant.copy(alpha = 0.72f)
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .semantics {
                                    contentDescription = L10n.t("Voice search")
                                    role = Role.Button
                                }
                                .clickable { launchVoiceSearch() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme
                                            .surfaceVariant.copy(alpha = 0.42f)
                                    )
                                    .border(
                                        1.5.dp,
                                        Brush.linearGradient(
                                            listOf(
                                                NovaColors.Cyan,
                                                NovaColors.Violet,
                                                NovaColors.Magenta,
                                            )
                                        ),
                                        CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Filled.Mic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp),
            )
            // Autocomplete: saved/recent searches first, then
            // trending-row titles. Bounded small lists only — the
            // catalog scan stays in the results pipeline below.
            val suggestions = remember(
                query, slice.searchHistory, slice.heroItems,
                slice.topRated, slice.recentlyAdded,
            ) {
                MediumLater.searchSuggestions(
                    query = query,
                    history = slice.searchHistory,
                    titles = (slice.heroItems + slice.topRated +
                        slice.recentlyAdded)
                        .map { MediumLater.cleanTitle(it.name) },
                )
            }
            if (suggestions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        suggestions,
                        key = { "suggest_$it" },
                        contentType = { "suggestion" },
                    ) { suggestion ->
                        NovaChip(suggestion, false, neonGlow = true) {
                            query = suggestion
                            vm.recordSearch(suggestion)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            // Approved fitting: every filter chip fits on one row,
            // Arabic included — nothing is cut off at the edge.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NovaChip(
                    L10n.t("All"),
                    typeFilter == null && !arabicOnly,
                    modifier = Modifier.weight(0.78f),
                    fillWidth = true,
                ) {
                    typeFilter = null
                    arabicOnly = false
                }
                NovaChip(
                    L10n.t("Live"),
                    typeFilter == ContentType.LIVE,
                    modifier = Modifier.weight(0.88f),
                    fillWidth = true,
                ) { typeFilter = ContentType.LIVE }
                NovaChip(
                    L10n.t("Movies"),
                    typeFilter == ContentType.VOD,
                    modifier = Modifier.weight(1.14f),
                    fillWidth = true,
                ) { typeFilter = ContentType.VOD }
                NovaChip(
                    L10n.t("Series"),
                    typeFilter == ContentType.SERIES,
                    modifier = Modifier.weight(1.04f),
                    fillWidth = true,
                ) { typeFilter = ContentType.SERIES }
                NovaChip(
                    L10n.t("Arabic"),
                    arabicOnly,
                    modifier = Modifier.weight(1.08f),
                    fillWidth = true,
                ) { arabicOnly = !arabicOnly }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val yearLabel = when {
                    yearText.isNotBlank() && minRating > 0.0 ->
                        "Year · $yearText · ★${minRating.toInt()}+"
                    yearText.isNotBlank() -> "Year · $yearText"
                    minRating > 0.0 -> "Year · Any · ★${minRating.toInt()}+"
                    else -> "Year · Any"
                }
                SearchFilterPill(
                    label = yearLabel,
                    icon = Icons.Filled.CalendarMonth,
                    borderColors = listOf(NovaColors.Violet, NovaColors.Cyan),
                    modifier = Modifier.weight(1f),
                ) { showYearDialog = true }
                val saved = query.isNotBlank() && slice.searchHistory.any {
                    it.equals(query.trim(), ignoreCase = true)
                }
                SearchFilterPill(
                    label = if (saved) "Saved" else "Save search",
                    icon = if (saved) Icons.Filled.Favorite
                    else Icons.Filled.FavoriteBorder,
                    borderColors = listOf(NovaColors.Magenta, NovaColors.Violet),
                    enabled = query.isNotBlank(),
                    selected = saved,
                    modifier = Modifier.weight(1f),
                ) {
                    if (saved) vm.removeSearchHistory(query)
                    else vm.recordSearch(query)
                }
            }
            if (genreFilter.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NovaChip(L10n.t("Genre") + ": $genreFilter ✕", true) { genreFilter = "" }
                }
            }
        }

        if (showYearDialog) {
            SearchYearRatingDialog(
                initialYear = yearText,
                initialRating = minRating,
                onDismiss = { showYearDialog = false },
                onApply = { year, rating ->
                    yearText = year
                    minRating = rating
                    showYearDialog = false
                },
            )
        }

        if (catalog == null) {
            LazyColumn(
                state = uiState.emptyListState,
                contentPadding = PaddingValues(
                    start = 20.dp, end = 20.dp, top = 28.dp, bottom = 24.dp,
                ),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    SearchOrbEmpty(
                        title = "Catalog not loaded yet",
                        subtitle = "Load your catalog, then find anything instantly",
                    )
                }
            }
            return@Column
        }

        val isEmptySearch = query.isBlank() && genreFilter.isBlank() &&
            !arabicOnly && typeFilter == null &&
            minRating == 0.0 && yearText.isBlank()
        if (isEmptySearch) {
            LazyColumn(
                state = uiState.emptyListState,
                contentPadding = PaddingValues(
                    start = 20.dp, end = 20.dp, top = 22.dp, bottom = 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (slice.searchHistory.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                L10n.t("Recent"),
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            GlassButton(
                                text = L10n.t("Clear"), small = true, compact = true,
                                onClick = { vm.clearSearchHistory() },
                            )
                        }
                    }
                    items(
                        slice.searchHistory.take(3),
                        key = { "recent_$it" },
                        contentType = { "recent" },
                    ) { past ->
                        SearchRecentRow(
                            label = past,
                            onClick = { query = past },
                            onRemove = { vm.removeSearchHistory(past) },
                        )
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
                item {
                    Text(
                        L10n.t("Trending now"),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        NovaChip(L10n.t("Egyptian & Arabic"), false) {
                            arabicOnly = true
                            typeFilter = null
                            genreFilter = ""
                        }
                        NovaChip("Animation", false) {
                            genreFilter = "Animation"
                            arabicOnly = false
                        }
                        NovaChip("Sci-Fi", false) {
                            genreFilter = "Science Fiction"
                            arabicOnly = false
                        }
                        NovaChip("Action", false) {
                            genreFilter = "Action"
                            arabicOnly = false
                        }
                    }
                }
                // Trending titles (Featured/top-rated, cleaned):
                // one tap searches the exact title.
                val trending = MediumLater.trendingTitles(
                    slice.heroItems, slice.topRated,
                )
                if (trending.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            L10n.t("Trending titles"),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    item {
                        FlowRow(
                            horizontalArrangement =
                                Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            trending.forEach { title ->
                                NovaChip(title, false, neonGlow = true) {
                                    query = title
                                    vm.recordSearch(title)
                                }
                            }
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(18.dp))
                    SearchOrbEmpty(
                        title = L10n.t("Find anything, instantly"),
                        subtitle = "Typo-proof · Arabic & English · people too",
                    )
                }
            }
            return@Column
        }

        val hideAdult = adultHidden(slice)
        val year = yearText.toIntOrNull()
        val hidden = remember(slice.hiddenCategories, slice.activeProfileId) {
            hiddenKeys(slice)
        }
        val liveCategoryNames = remember(catalog) {
            catalog.liveCategories.associate { it.id to it.name }
        }
        val vodCategoryNames = remember(catalog) {
            catalog.vodCategories.associate { it.id to it.name }
        }
        val seriesCategoryNames = remember(catalog) {
            catalog.seriesCategories.associate { it.id to it.name }
        }
        // Show-more windows reset for a new search, kept on return
        // from a title (same hoisted-state pattern as the query).
        val searchKey = listOf(
            query, genreFilter, typeFilter, arabicOnly, minRating,
            yearText, hideAdult, slice.activeProfileId, catalog.fetchedAt,
        ).joinToString("|")
        if (searchKey != uiState.lastWindowKey) {
            uiState.lastWindowKey = searchKey
            uiState.visibleLive = 30
            uiState.visibleVod = 30
            uiState.visibleSeries = 30
            uiState.visiblePeople = 10
        }
        val results by produceState(
            // Previous results paint instantly on return from a title.
            // titleIndex key: people search fills in once the cast
            // index has built, without retyping the query.
            initialValue = uiState.results,
            catalog, query, genreFilter, hideAdult, typeFilter,
            arabicOnly, minRating, year, hidden,
            slice.activeProfileId, slice.titleIndex,
        ) {
            // Stale people from a previous query / lock state must
            // not paint under the new one.
            val peopleKey = "$query|$hideAdult|${slice.activeProfileId}"
            if (uiState.peopleKey != peopleKey) {
                uiState.people = emptyList()
                uiState.peopleKey = peopleKey
            }
            // Instant search-as-you-type: a short coalescing window
            // only, with cancellation checkpoints inside the scans.
            delay(55)
            val searchJob = currentCoroutineContext()[kotlinx.coroutines.Job]
            val shouldContinue = { searchJob?.isActive != false }
            // People run beside title search, never in front of it.
            launch {
                uiState.people = if (
                    query.isBlank() || genreFilter.isNotBlank() ||
                    typeFilter == ContentType.LIVE
                ) {
                    emptyList()
                } else {
                    vm.searchPeople(query)
                }
            }
            value = withContext(Dispatchers.Default) {
                // Rating caches copied once per search, not once per
                // section; hidden keys likewise computed once above.
                val imdbCache = com.neo.novastream.data.ImdbRatings.resolved.toMap()
                val tmdbCache = com.neo.novastream.data.TmdbRatings.resolved.toMap()

                fun pool(
                    items: List<StreamItem>,
                    categoryNames: Map<String, String>,
                    applyFilters: Boolean = true,
                ): List<StreamItem> {
                    if (!applyFilters) return items
                    var out = if (genreFilter.isBlank()) {
                        items
                    } else {
                        CatalogQuery.byGenre(
                            items, genreFilter, hideAdult, categoryNames,
                            hiddenKeys = hidden,
                            shouldContinue = shouldContinue,
                        )
                    }
                    if (arabicOnly) {
                        out = out.filter { item ->
                            SmartCollections.isArabic(
                                item, categoryNames[item.categoryId].orEmpty(),
                            )
                        }
                    }
                    return out
                }

                fun dedupe(type: ContentType, items: List<StreamItem>) =
                    if (type == ContentType.LIVE) items
                    else CatalogQuery.dedupeByTitle(items)

                suspend fun section(
                    type: ContentType,
                    items: List<StreamItem>,
                    categoryNames: Map<String, String>,
                    closest: Boolean,
                    applyFilters: Boolean = true,
                ): List<StreamItem> {
                    if (typeFilter != null && typeFilter != type) {
                        return emptyList()
                    }
                    // Indexed path (structural phase): exact same
                    // results as searchFiltered, candidate-narrowed.
                    // Genre/Arabic filter paths and closest-match
                    // keep the scan; no index yet also scans.
                    val indexed = if (
                        !closest && applyFilters &&
                        genreFilter.isBlank() && !arabicOnly &&
                        query.isNotBlank()
                    ) {
                        vm.searchIndexFor(catalog)?.let { index ->
                            CatalogQuery.searchIndexed(
                                index, type, query, hideAdult,
                                hiddenKeys = hidden,
                                shouldContinue = shouldContinue,
                            ) { item ->
                                com.neo.novastream.data.ImdbRatings
                                    .effectiveRating(
                                        item, imdbCache, tmdbCache,
                                    ) >= minRating &&
                                    (year == null ||
                                        CatalogQuery.yearOf(item) == year)
                            }
                        }
                    } else {
                        null
                    }
                    val filteredPool = if (indexed != null) {
                        items
                    } else {
                        pool(items, categoryNames, applyFilters)
                    }
                    val found = if (indexed != null) {
                        indexed
                    } else if (closest) {
                        CatalogQuery.closestFiltered(
                            filteredPool, query, hideAdult,
                            if (applyFilters) minRating else 0.0,
                            if (applyFilters) year else null,
                            imdbCache, tmdbCache,
                            hiddenKeys = hidden,
                            shouldContinue = shouldContinue,
                        )
                    } else {
                        CatalogQuery.searchFiltered(
                            filteredPool, query, hideAdult,
                            minRating, year, imdbCache, tmdbCache,
                            hiddenKeys = hidden,
                            shouldContinue = shouldContinue,
                        )
                    }
                    return dedupe(type, found)
                        .take(if (query.isBlank()) 300 else 500)
                }

                suspend fun allSections(
                    closest: Boolean,
                    applyFilters: Boolean = true,
                ): Triple<List<StreamItem>, List<StreamItem>, List<StreamItem>> =
                    coroutineScope {
                        // Live / Movies / Series scan in parallel on
                        // the Default pool instead of one after another.
                        val live = async {
                            section(
                                ContentType.LIVE, catalog.live,
                                liveCategoryNames, closest, applyFilters,
                            )
                        }
                        val vod = async {
                            section(
                                ContentType.VOD, catalog.vod,
                                vodCategoryNames, closest, applyFilters,
                            )
                        }
                        val series = async {
                            section(
                                ContentType.SERIES, catalog.series,
                                seriesCategoryNames, closest, applyFilters,
                            )
                        }
                        Triple(live.await(), vod.await(), series.await())
                    }

                var found = allSections(closest = false)
                var isClosest = false
                if (query.isNotBlank() &&
                    found.first.isEmpty() && found.second.isEmpty() &&
                    found.third.isEmpty() && shouldContinue()
                ) {
                    // Never a dead end: closest under the same filters
                    // first, then relaxed filters if those excluded
                    // everything (year/rating/genre/Arabic).
                    found = allSections(closest = true)
                    if (found.first.isEmpty() && found.second.isEmpty() &&
                        found.third.isEmpty() && shouldContinue()
                    ) {
                        found = allSections(
                            closest = true, applyFilters = false,
                        )
                    }
                    isClosest = found.first.isNotEmpty() ||
                        found.second.isNotEmpty() || found.third.isNotEmpty()
                }
                if (shouldContinue()) {
                    uiState.closest = isClosest
                    uiState.results = found
                    uiState.resultsKey = searchKey
                }
                found
            }
        }
        val (rawLive, rawVod, rawSeries) = results
        val live = remember(rawLive, hideAdult, hidden) {
            rawLive.filter { Visibility.isVisible(it, hideAdult, hidden) }
        }
        val vod = remember(rawVod, hideAdult, hidden) {
            rawVod.filter { Visibility.isVisible(it, hideAdult, hidden) }
        }
        val series = remember(rawSeries, hideAdult, hidden) {
            rawSeries.filter { Visibility.isVisible(it, hideAdult, hidden) }
        }
        val searching = uiState.resultsKey != searchKey
        val closest = uiState.closest && !searching
        val people = uiState.people
        val visiblePeople = uiState.visiblePeople
        val visibleLive = uiState.visibleLive
        val visibleVod = uiState.visibleVod
        val visibleSeries = uiState.visibleSeries
        val totalMatches = live.size + vod.size + series.size + people.size
        val suggestion = remember(query, results, closest) {
            if (closest) null
            else listOf(vod, series, live).firstOrNull { it.isNotEmpty() }
                ?.let { CatalogQuery.didYouMean(query, it) }
        }

        // Search windows are already fully in memory (30 at a
        // time, v1.2.217): Room paging over them was pure
        // overhead — three flows recreated on every Show-more,
        // Room queries + item-instance swaps for no benefit.
        val liveWindow = remember(live, visibleLive) {
            live.take(visibleLive)
        }
        val vodWindow = remember(vod, visibleVod) {
            vod.take(visibleVod)
        }
        val seriesWindow = remember(series, visibleSeries) {
            series.take(visibleSeries)
        }
        val searchCard: @Composable (
            StreamItem, Int, List<StreamItem>,
        ) -> Unit = { item, index, siblings ->
            SearchResultCard(
                item = item,
                index = index,
                isFavorite = "${item.type}_${item.id}" in
                    slice.favoriteKeys,
                watched = "${item.type}_${item.id}" in
                    slice.watchedKeys,
                onClick = remember(item.type, item.id, query) {
                    {
                        vm.recordSearch(query)
                        onOpenItem(item, siblings)
                    }
                },
                onToggleFavorite = remember(item.type, item.id) {
                    { vm.toggleFavorite(item) }
                },
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = uiState.gridState,
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp, top = 16.dp, bottom = 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "instant") {
                SearchInstantBar(
                    text = when {
                        searching -> "Searching instantly…"
                        closest ->
                            "Closest matches · $totalMatches · best first"
                        totalMatches == 1 -> "Instant · 1 match · best first"
                        else -> "Instant · $totalMatches matches · best first"
                    },
                )
            }
            if (suggestion != null) {
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "suggestion") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Did you mean: ",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        NovaChip(suggestion, false) { query = suggestion }
                    }
                }
            }
            if (people.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    SearchSectionHeader(L10n.t("People") + " (${people.size})")
                }
                items(
                    people.take(visiblePeople),
                    span = { GridItemSpan(maxLineSpan) },
                    key = { "person_${CatalogQuery.personKey(it.name)}" },
                    contentType = { "person" },
                ) { person ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                vm.recordSearch(query)
                                onOpenActor(
                                    CastMember(
                                        name = person.name,
                                        photoUrl = person.photoUrl,
                                    )
                                )
                            }
                            .padding(vertical = 6.dp),
                    ) {
                        PersonAvatar(
                            name = person.name,
                            photoUrl = person.photoUrl,
                            size = 52.dp,
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                person.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (person.titleCount > 0) {
                                Text(
                                    if (person.titleCount == 1) {
                                        "1 title on your server"
                                    } else {
                                        "${person.titleCount} titles on your server"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (people.size > visiblePeople) {
                    item(
                        span = { GridItemSpan(maxLineSpan) },
                        key = "__more_people",
                        contentType = "more",
                    ) {
                        GlassButton(
                            text = "Show more people " +
                                "(${people.size - visiblePeople} left)",
                            onClick = { uiState.visiblePeople += 10 },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            if (closest) {
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    SearchSectionHeader(L10n.t("Closest matches"))
                }
            } else if (typeFilter != null && totalMatches > 0) {
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                    SearchSectionHeader(L10n.t("Best matches"))
                }
            }
            if (!searching && live.isEmpty() && vod.isEmpty() &&
                series.isEmpty() && people.isEmpty()
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                    SearchOrbEmpty(
                        title = L10n.t("No matches on this server"),
                        subtitle = L10n.t("Try another title, actor or genre"),
                    )
                }
            }
            if (live.isNotEmpty()) {
                if (typeFilter == null) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                        SearchSectionHeader(L10n.t("Live") + " (${live.size})")
                    }
                }
                gridItemsIndexed(
                    liveWindow,
                    key = { _, item -> "live_${item.id}" },
                    contentType = { _, _ -> "card" },
                ) { index, item ->
                    searchCard(item, index, live)
                }
                if (live.size > visibleLive) {
                    item(
                        span = { GridItemSpan(maxLineSpan) },
                        key = "__more_live",
                        contentType = "more",
                    ) {
                        GlassButton(
                            text = "Show more channels " +
                                "(${live.size - visibleLive} left)",
                            onClick = { uiState.visibleLive += 30 },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            if (vod.isNotEmpty()) {
                if (typeFilter == null) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                        SearchSectionHeader(L10n.t("Movies") + " (${vod.size})")
                    }
                }
                gridItemsIndexed(
                    vodWindow,
                    key = { _, item -> "vod_${item.id}" },
                    contentType = { _, _ -> "card" },
                ) { index, item ->
                    searchCard(item, index, vod)
                }
                if (vod.size > visibleVod) {
                    item(
                        span = { GridItemSpan(maxLineSpan) },
                        key = "__more_vod",
                        contentType = "more",
                    ) {
                        GlassButton(
                            text = "Show more movies " +
                                "(${vod.size - visibleVod} left)",
                            onClick = { uiState.visibleVod += 30 },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            if (series.isNotEmpty()) {
                if (typeFilter == null) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                        SearchSectionHeader(L10n.t("Series") + " (${series.size})")
                    }
                }
                gridItemsIndexed(
                    seriesWindow,
                    key = { _, item -> "series_${item.id}" },
                    contentType = { _, _ -> "card" },
                ) { index, item ->
                    searchCard(item, index, series)
                }
                if (series.size > visibleSeries) {
                    item(
                        span = { GridItemSpan(maxLineSpan) },
                        key = "__more_series",
                        contentType = "more",
                    ) {
                        GlassButton(
                            text = "Show more series " +
                                "(${series.size - visibleSeries} left)",
                            onClick = { uiState.visibleSeries += 30 },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            if (closest) {
                item(span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
                    Text(
                        "No exact title? We show closest — never a dead end.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** Equal fitted Year / Save pills from the approved Search preview. */
@Composable
private fun SearchFilterPill(
    label: String,
    icon: ImageVector,
    borderColors: List<Color>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val dark = LocalNovaDark.current
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .heightIn(min = 56.dp)
            .pressBounce(interaction, 0.96f)
            .clip(shape)
            .background(
                if (dark) Color.White.copy(alpha = 0.05f)
                else NovaColors.lightSurface
            )
            .border(
                1.2.dp,
                Brush.horizontalGradient(borderColors),
                shape,
            )
            .semantics {
                role = Role.Button
                this.selected = selected
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
            ) { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SearchRecentRow(
    label: String,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(
                if (dark) Color.White.copy(alpha = 0.04f)
                else NovaColors.lightSurface
            )
            .border(
                1.dp,
                NovaColors.Violet.copy(alpha = if (dark) 0.55f else 0.38f),
                shape,
            )
            .clickable { onClick() }
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.History,
            contentDescription = null,
            tint = NovaColors.Cyan,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(48.dp)
                .semantics {
                    contentDescription = "Remove $label from recent searches"
                    role = Role.Button
                }
                .clickable { onRemove() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

/** Concentric search orb + copy from the approved empty state. */
@Composable
private fun SearchOrbEmpty(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(132.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .clip(CircleShape)
                    .border(
                        1.5.dp,
                        Brush.sweepGradient(
                            listOf(
                                NovaColors.Violet, NovaColors.Magenta,
                                NovaColors.Cyan, NovaColors.Violet,
                            )
                        ),
                        CircleShape,
                    ),
            )
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .clip(CircleShape)
                    .border(
                        1.5.dp,
                        NovaColors.Magenta.copy(alpha = 0.72f),
                        CircleShape,
                    ),
            )
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(NovaColors.accentGradientDiagonal)
                    .border(1.5.dp, NovaColors.Cyan.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun SearchInstantBar(text: String) {
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(
                if (dark) NovaColors.Cyan.copy(alpha = 0.08f)
                else NovaColors.lightSurfaceVariant
            )
            .border(
                1.dp,
                NovaColors.Cyan.copy(alpha = if (dark) 0.62f else 0.45f),
                shape,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Bolt,
            contentDescription = null,
            tint = NovaColors.Cyan,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            color = if (dark) Color(0xFFCFFAFE)
            else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchSectionHeader(title: String) {
    Text(
        title,
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/**
 * Poster-grid result from the approved preview: full uncropped art,
 * title and type/year below it. Existing cardMotion is reused as-is;
 * animation v2 itself is untouched.
 */
@Composable
private fun SearchResultCard(
    item: StreamItem,
    index: Int,
    animateEntrance: Boolean = true,
    isFavorite: Boolean,
    watched: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cardMotion(index, interaction, item, 0.94f, animateEntrance)
            .semantics {
                contentDescription = item.name
                role = Role.Button
            }
            .clickable(interactionSource = interaction, indication = null) {
                onClick()
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(
                    if (dark) MaterialTheme.colorScheme.surfaceContainer
                    else NovaColors.lightSurfaceVariant
                )
                .border(
                    1.dp,
                    if (dark) NovaColors.glassBorderSoft
                    else NovaColors.lightOutlineVariant,
                    shape,
                ),
        ) {
            PosterImage(
                url = item.icon,
                type = item.type,
                title = item.name,
                fitLogo = item.type == ContentType.LIVE,
                fallbackArt = item.type != ContentType.LIVE,
                fallbackItem = item,
                modifier = Modifier.fillMaxSize(),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (item.type == ContentType.LIVE) LiveBadge()
                if (watched) WatchedBadge()
            }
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
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.42f))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.18f),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    FavoriteHeart(
                        isFavorite,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            item.name,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(40.dp),
        )
        val year = remember(item.releaseDate, item.name) {
            CatalogQuery.yearOf(item)?.toString().orEmpty()
        }
        val typeLabel = when (item.type) {
            ContentType.LIVE -> "Live"
            ContentType.VOD -> "Movie"
            ContentType.SERIES -> "Series"
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.height(20.dp),
        ) {
            Text(
                listOf(typeLabel, year).filter { it.isNotBlank() }
                    .joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Weighted so the rating badge is measured at its
                // full pill width first and this text ellipsizes
                // into what remains. Unweighted, the text took
                // its full width and squeezed the badge into a
                // yellow blob with wrapped letters (v1.2.146).
                modifier = Modifier.weight(1f, fill = false),
            )
            ImdbRatingBadge(item)
        }
    }
}

/** Year + minimum-rating filters behind the fitted Year pill. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchYearRatingDialog(
    initialYear: String,
    initialRating: Double,
    onDismiss: () -> Unit,
    onApply: (String, Double) -> Unit,
) {
    var draftYear by remember(initialYear) { mutableStateOf(initialYear) }
    var draftRating by remember(initialRating) {
        mutableStateOf(initialRating)
    }
    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.CalendarMonth,
        title = L10n.t("Year & rating"),
        subtitle = L10n.t("Search filters"),
        buttons = {
            GlassButton(
                text = L10n.t("Clear"),
                onClick = { onApply("", 0.0) },
                modifier = Modifier.weight(1f), compact = true,
            )
            GradientButton(
                text = L10n.t("Apply"),
                onClick = { onApply(draftYear, draftRating) },
                modifier = Modifier.weight(1.15f),
                fitText = true,
            )
        },
    ) {
            Column {
                OutlinedTextField(
                    value = draftYear,
                    onValueChange = {
                        draftYear = it.filter { c -> c.isDigit() }.take(4)
                    },
                    label = { Text(L10n.t("Year (optional)")) },
                    placeholder = { Text(stringResource(R.string.any_year)) },
                    singleLine = true,
                    keyboardOptions =
                        androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType =
                                androidx.compose.ui.text.input.KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = novaFieldColors(),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    L10n.t("Minimum rating"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    NovaChip(L10n.t("Any rating"), draftRating == 0.0) {
                        draftRating = 0.0
                    }
                    NovaChip("★ 6+", draftRating == 6.0) { draftRating = 6.0 }
                    NovaChip("★ 7+", draftRating == 7.0) { draftRating = 7.0 }
                    NovaChip("★ 8+", draftRating == 8.0) { draftRating = 8.0 }
                }
            }
    }
}

@Composable
fun PinDialog(
    title: String,
    onDismiss: () -> Unit,
    // Suspend: PIN hashing/verification is PBKDF2 and runs off the
    // UI thread in the ViewModel (audit v1.2.83).
    onSubmit: suspend (String) -> Boolean,
    confirmNewPin: Boolean = false,
    lockMessage: () -> String = { "" },
) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    var mismatch by remember { mutableStateOf(false) }
    var attempts by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val pinScope = androidx.compose.runtime.rememberCoroutineScope()
    val currentLockMessage = lockMessage()
    val locked = currentLockMessage.isNotBlank()
    NovaDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = Icons.Filled.Lock,
        title = title,
        subtitle = "Protected",
        buttons = {
            GlassButton(
                text = L10n.t("Cancel"), onClick = onDismiss, enabled = !busy,
                modifier = Modifier.weight(1f), compact = true,
            )
            GradientButton(
                text = when {
                    busy -> "Checking…"
                    confirmNewPin -> "Set PIN"
                    else -> "Unlock"
                },
                fitText = true,
                modifier = Modifier.weight(1.15f),
                enabled = !locked && !busy && pin.length == 4 &&
                    (!confirmNewPin || confirm.length == 4),
                onClick = {
                    if (busy) return@GradientButton
                    attempts++
                    if (confirmNewPin && pin != confirm) {
                        mismatch = true
                    } else {
                        // Busy guard: a double tap must not submit
                        // twice (double failure-count / double set).
                        busy = true
                        pinScope.launch {
                            try {
                                if (!onSubmit(pin)) error = true
                            } finally {
                                busy = false
                            }
                        }
                    }
                },
            )
        },
    ) {
            Column {
                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        pin = it.filter { c -> c.isDigit() }.take(4)
                        error = false
                        mismatch = false
                    },
                    label = { Text("4-digit PIN") },
                    singleLine = true,
                    enabled = !locked && !busy,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword
                    ),
                    shape = RoundedCornerShape(18.dp),
                    colors = novaFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirmNewPin) {
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = {
                            confirm = it.filter { c -> c.isDigit() }.take(4)
                            mismatch = false
                        },
                        label = { Text(stringResource(R.string.confirm_pin)) },
                        singleLine = true,
                        modifier = Modifier.padding(top = 8.dp),
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword
                        ),
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                    )
                }
                if (locked) {
                    Text(
                        currentLockMessage,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                } else if (mismatch) {
                    Text(
                        "PINs do not match",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                } else if (error) {
                    Text(
                        "Incorrect PIN",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
    }
}

// ------------------------------------------------------------ premium chrome

/**
 * Leaf collectors for the split UpdateState (structural phase 3):
 * the nav badge and dialog observe update ticks here so percent
 * changes never recompose NovaApp. Visuals unchanged.
 */
@Composable
fun UpdateAwareFloatingGlassNav(
    vm: AppViewModel,
    current: Section,
    onSelect: (Section) -> Unit,
) {
    val update by vm.updateState.collectAsStateWithLifecycle()
    FloatingGlassNav(
        current = current,
        onSelect = onSelect,
        updateAvailable = update.updateAvailable,
    )
}

@Composable
fun UpdateAwareGlassRail(
    vm: AppViewModel,
    current: Section,
    onSelect: (Section) -> Unit,
) {
    val update by vm.updateState.collectAsStateWithLifecycle()
    GlassRail(
        current = current,
        onSelect = onSelect,
        updateAvailable = update.updateAvailable,
    )
}

@Composable
fun UpdateDialogHost(vm: AppViewModel) {
    val update by vm.updateState.collectAsStateWithLifecycle()
    if (update.showUpdateDialog && update.availableUpdates.isNotEmpty()) {
        UpdateDialog(vm = vm, state = update)
    }
}

/** Floating glass bottom navigation with a springy gradient pill. */
@Composable
fun FloatingGlassNav(
    current: Section,
    onSelect: (Section) -> Unit,
    updateAvailable: Boolean = false,
) {
    val dark = LocalNovaDark.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .navigationBarsPadding()
            .shadow(10.dp, RoundedCornerShape(30.dp), clip = false)
            .clip(RoundedCornerShape(30.dp))
            .background(
                if (dark) Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.95f),
                    )
                ) else Brush.verticalGradient(listOf(NovaColors.lightSurface, NovaColors.lightSurfaceVariant))
            )
            .border(
                1.dp,
                if (dark) NovaColors.glassBorder else NovaColors.lightOutlineVariant,
                RoundedCornerShape(30.dp),
            )
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Section.entries.filter { it != Section.DOWNLOADS }.forEach { s ->
                key(s) {
                val selected = current == s
                val interaction = remember { MutableInteractionSource() }
                // Layout/draw-phase pill morph (v1.2.180): label is
                // always composed; progress is read only in layout
                // + draw, so switching never recomposes the row or
                // remeasures siblings.
                val progress = animateFloatAsState(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = AnimationPrefs.springSpec(),
                    label = "navPill",
                )
                Row(
                    modifier = Modifier
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(
                                constraints.copy(
                                    minWidth = 0,
                                    maxWidth = Int.MAX_VALUE,
                                )
                            )
                            val iconOnly = 38.dp.roundToPx()
                            val extra = (placeable.width - iconOnly)
                                .coerceAtLeast(0)
                            val w = iconOnly + (extra *
                                progress.value.coerceIn(0f, 1.08f))
                                .toInt()
                            layout(w, placeable.height) {
                                placeable.placeRelative(0, 0)
                            }
                        }
                        .pressBounce(interaction, 0.88f)
                        .clip(RoundedCornerShape(50))
                        .drawBehind {
                            val a = progress.value.coerceIn(0f, 1f)
                            if (a > 0.01f) {
                                drawRoundRect(
                                    brush = NovaColors.accentGradient,
                                    cornerRadius = androidx.compose.ui.geometry
                                        .CornerRadius(size.height / 2f),
                                    alpha = a,
                                )
                            }
                        }
                        .semantics {
                            role = Role.Tab
                            this.selected = selected
                        }
                        .clickable(interactionSource = interaction, indication = null) {
                            onSelect(s)
                        }
                        .padding(horizontal = 8.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        val iconPop = animateFloatAsState(
                            targetValue = if (selected) 1.24f else 1f,
                            animationSpec = AnimationPrefs.popSpec(),
                            label = "navIconPop",
                        )
                        Icon(
                            s.icon,
                            contentDescription = stringResource(s.labelRes),
                            tint = if (selected) Color.White
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(22.dp)
                                .graphicsLayer {
                                    scaleX = iconPop.value
                                    scaleY = iconPop.value
                                    translationY = (1f - iconPop.value) * 34f
                                    rotationZ = (iconPop.value - 1f) *
                                        (1.24f - iconPop.value) * 260f
                                },
                        )
                        if (s == Section.SETTINGS && updateAvailable) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(NovaColors.Magenta)
                                    .border(1.5.dp, Color.White, CircleShape)
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(s.labelRes),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.graphicsLayer {
                            alpha = progress.value.coerceIn(0f, 1f)
                            translationX = (1f - progress.value) * -10f
                        },
                    )
                }
                }
            }
        }
    }
}

/** Glass navigation rail for wide / TV layouts. */
@Composable
fun GlassRail(
    current: Section,
    onSelect: (Section) -> Unit,
    updateAvailable: Boolean = false,
) {
    val dark = LocalNovaDark.current
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .padding(12.dp)
            .width(92.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(
                if (dark) NovaColors.glassFill
                else Brush.verticalGradient(listOf(NovaColors.lightSurface, NovaColors.lightSurfaceVariant))
            )
            .border(
                1.dp,
                if (dark) NovaColors.glassBorderSoft else NovaColors.lightOutlineVariant,
                RoundedCornerShape(28.dp),
            )
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NovaLogo(size = 46.dp)
        Spacer(Modifier.height(14.dp))
        Section.entries.filter { it != Section.DOWNLOADS }.forEach { s ->
            val selected = current == s
            val interaction = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .pressBounce(interaction, 0.9f)
                    .semantics {
                        role = Role.Tab
                        this.selected = selected
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (selected) NovaColors.accentGradient
                        else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                    )
                    .clickable(interactionSource = interaction, indication = null) {
                        onSelect(s)
                    }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    val railPop = animateFloatAsState(
                        targetValue = if (selected) 1.24f else 1f,
                        animationSpec = AnimationPrefs.popSpec(),
                        label = "railIconPop",
                    )
                    Icon(
                        s.icon,
                        contentDescription = stringResource(s.labelRes),
                        tint = if (selected) Color.White
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer {
                                scaleX = railPop.value
                                scaleY = railPop.value
                                translationY = (1f - railPop.value) * 34f
                                rotationZ = (railPop.value - 1f) *
                                    (1.24f - railPop.value) * 260f
                            },
                    )
                    if (s == Section.SETTINGS && updateAvailable) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(NovaColors.Magenta)
                                .border(1.5.dp, Color.White, CircleShape)
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(s.labelRes),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (selected) Color.White
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Home hero carousel with auto-advance, gradient scrim and dots. */
@Composable
fun HeroCarousel(
    items: List<StreamItem>,
    onOpen: (StreamItem) -> Unit,
    onPlay: (StreamItem) -> Unit,
    isInMyList: (StreamItem) -> Boolean = { false },
    onToggleMyList: (StreamItem) -> Unit = {},
) {
    val pagerState = rememberPagerState(pageCount = { items.size })
    // Featured series episodes warm on dwell too (v1.2.134): the
    // hero does not use cardMotion, so it needs its own hook.
    LaunchedEffect(pagerState.currentPage, items) {
        val item = items.getOrNull(pagerState.currentPage)
        if (item?.type == ContentType.SERIES) {
            kotlinx.coroutines.delay(500)
            DetailPrefetcher.handler?.invoke(item, false)
        }
    }
    // Auto-switch every 8s; manual swipe changes currentPage and
    // restarts this effect, resetting the timer. Leaving Home (detail
    // open / section switch) cancels it, so it pauses when not visible.
    LaunchedEffect(items.size, pagerState.currentPage, pagerState.isScrollInProgress) {
        if (items.size > 1 && !pagerState.isScrollInProgress &&
            !DataSaverPrefs.enabled && AnimationPrefs.bouncy
        ) {
            kotlinx.coroutines.delay(8_000)
            // Never auto-advance into a Home fling (v1.2.217).
            while (ScrollGate.scrolling) {
                kotlinx.coroutines.delay(400)
            }
            val next = (pagerState.currentPage + 1) % items.size
            runCatching {
                pagerState.animateScrollToPage(next, animationSpec = AnimationPrefs.springSpec())
            }
        }
    }
    // Every Featured page must measure EXACTLY the same height, or
    // the Account card below jumps up/down as pages change
    // (Mohammed, v1.2.108: one title pushed Account down). Art is
    // locked 16:9 and buttons are fixed-height, so the text block
    // below is the only variable part — title lines, meta/rating
    // row presence, and the Live badge are all pinned below.
    val anyLive = items.any { it.type == ContentType.LIVE }
    Column(modifier = Modifier.padding(top = 10.dp)) {
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 20.dp),
            pageSpacing = 14.dp,
            // Precompose the next page so its art decodes before the
            // swipe/auto-advance animation, not during it (v1.2.28).
            beyondViewportPageCount = 1,
        ) { page ->
            val item = items[page]
            val interaction = remember { MutableInteractionSource() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        // Cover-flow feel, draw-phase only, no alpha
                        // (alpha forces an offscreen layer per page).
                        val pageOffset = runCatching {
                            pagerState.getOffsetDistanceInPages(page)
                        }.getOrDefault(0f)
                        val distance = kotlin.math.abs(pageOffset).coerceIn(0f, 1f)
                        scaleX = 1f - distance * 0.16f
                        scaleY = 1f - distance * 0.16f
                        rotationY = pageOffset.coerceIn(-1f, 1f) * -22f
                        translationY = distance * 34f
                        cameraDistance = 18f * density
                    }
                    .pressBounce(interaction, 0.98f)
                    .shadow(3.dp, RoundedCornerShape(28.dp), clip = false)
                    .clip(RoundedCornerShape(28.dp))
                    .border(1.dp, NovaColors.glassBorderSoft, RoundedCornerShape(28.dp))
                    .background(NovaColors.InkCard)
                    .clickable(interactionSource = interaction, indication = null) {
                        onOpen(item)
                    }
            ) {
                // Art container sized to the art aspect: full
                // backdrop/poster, no cropping, no bars.
                Box(
                    modifier = Modifier.graphicsLayer {
                        // Art drifts slower than the card: parallax depth.
                        val pageOffset = runCatching {
                            pagerState.getOffsetDistanceInPages(page)
                        }.getOrDefault(0f)
                        translationX = pageOffset.coerceIn(-1f, 1f) * -86f
                    },
                ) {
                if (item.type == ContentType.LIVE) {
                    PosterImage(
                        url = item.icon,
                        type = item.type,
                        title = item.name,
                        fitLogo = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f),
                    )
                } else {
                    // Stable 16:9 from the first frame: a portrait
                    // poster must not open huge then shrink when
                    // the fetched backdrop arrives (v1.2.93).
                    WideArtImage(
                        item = item,
                        modifier = Modifier.fillMaxWidth(),
                        stableWideAspect = true,
                    )
                }
                }
                Column(
                    modifier = Modifier.padding(20.dp)
                ) {
                    if (anyLive) {
                        // Reserve the badge slot on every page when
                        // any Featured item is live, so a live page
                        // is not taller than the movie/series pages.
                        Box(modifier = Modifier.height(28.dp)) {
                            if (item.type == ContentType.LIVE) LiveBadge()
                        }
                    }
                    Text(
                        item.name,
                        color = Color.White,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        // ONE line always: a long title wrapping to
                        // a second line made that page ~33dp taller
                        // and pushed the Account card down, even
                        // though the card looked the same size.
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = listOf(
                        item.releaseDate.take(4),
                        com.neo.novastream.data.ImdbRatings.mergedGenre(item),
                        formatDuration(item.durationSecs),
                    ).filter { it.isNotBlank() }.joinToString("  ·  ")
                    Spacer(Modifier.height(5.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ImdbRatingBadge(item)
                        // Always composed (blank = invisible space)
                        // so the meta row keeps its one-line height
                        // even with no meta and no rating yet — a
                        // rating landing late, or a page with no
                        // meta, must not change the card height.
                        // One row only, font shrinks to fit the
                        // full genre list; card height unchanged.
                        OneRowShrinkText(
                            meta.ifBlank { " " },
                            color = Color.White.copy(alpha = 0.82f),
                            style = MaterialTheme.typography.bodyMedium
                                .copy(lineHeight = MaterialTheme
                                    .typography.bodyMedium.fontSize),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GradientButton(
                            text = if (item.type == ContentType.LIVE) "Watch live" else "Play",
                            onClick = { onPlay(item) },
                            icon = Icons.Filled.PlayArrow,
                            modifier = Modifier.weight(1.05f),
                            compact = true,
                            glowingIcon = true,
                            glowingIconScale = 0.70f,
                        )
                        GlassButton(
                            text = L10n.t("Details"),
                            onClick = { onOpen(item) },
                            modifier = Modifier.weight(1f),
                            compact = true,
                        )
                        GlassButton(
                            text = if (isInMyList(item)) "♥ My List" else "♡ My List",
                            onClick = { onToggleMyList(item) },
                            modifier = Modifier.weight(1.2f),
                            compact = true,
                        )
                    }
                }
            }
        }
        if (items.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                items.indices.forEach { i ->
                    val selected = pagerState.currentPage == i
                    val dotPop = animateFloatAsState(
                        targetValue = if (selected) 1.3f else 1f,
                        animationSpec = AnimationPrefs.popSpec(),
                        label = "heroDotPop",
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .graphicsLayer {
                                scaleX = dotPop.value
                                scaleY = dotPop.value
                            }
                            .animateContentSize(animationSpec = AnimationPrefs.springSpec())
                            .width(if (selected) 22.dp else 7.dp)
                            .height(7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) NovaColors.accentGradient
                                else Brush.horizontalGradient(
                                    listOf(
                                        Color.White.copy(alpha = 0.25f),
                                        Color.White.copy(alpha = 0.25f),
                                    )
                                )
                            )
                    )
                }
            }
        }
    }
}


/** Shimmer placeholder rows while derived home data is computed off-main. */
@Composable
private fun HomeShimmerRows(dataSaver: Boolean) {
    val alpha = if (dataSaver || !AnimationPrefs.bouncy) {
        0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "homeShimmer")
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.75f,
            animationSpec = infiniteRepeatable(
                tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse,
            ),
            label = "shimmerAlpha",
        ).value
    }
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        repeat(2) {
            Box(
                modifier = Modifier
                    .width(160.dp)
                    .height(22.dp)
                    .graphicsLayer { this.alpha = alpha }
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.16f))
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .width(130.dp)
                            .height(190.dp)
                            .graphicsLayer { this.alpha = alpha }
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.12f))
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Live Now: favorite + recently watched channels (windowed to 20) with
 * EPG now-playing for the first few. EPG fetches are small, parallel,
 * and only run when this row is composed.
 */
@Composable
private fun LiveNowRow(
    vm: AppViewModel,
    state: HomeSlice,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onPlay: (PlayRequest) -> Unit,
    undoSnackbar: (String, () -> Unit) -> Unit,
) {
    val progress by vm.progressState.collectAsStateWithLifecycle()
    val channels = remember(
        state.favorites, progress.history, state.itemIndex, state.activeProfileId,
        state.settings.parentalEnabled, state.adultUnlocked,
        state.hiddenCategories, state.settings.liveNowDismissedKeys,
    ) {
        // Channels dismissed with the card X (per viewer +
        // server profile) never enter the row, so the next
        // channels fill their slots instead of leaving gaps.
        val dismissed = state.settings.liveNowDismissedKeys.toSet()
        val seen = LinkedHashSet<String>()
        val out = ArrayList<StreamItem>()
        fun add(item: StreamItem?) {
            if (item != null && item.type == ContentType.LIVE &&
                Visibility.isVisible(item, adultHidden(state), hiddenKeys(state)) &&
                com.neo.novastream.data.LiveNowDismissals.key(
                    state.activeProfileId, item.id,
                ) !in dismissed &&
                seen.add(item.id)
            ) {
                out.add(item)
            }
        }
        state.favorites
            .filter { it.profileId == state.activeProfileId && it.type == ContentType.LIVE }
            .forEach { add(state.itemIndex["${it.type}_${it.itemId}"]) }
        progress.history
            .filter { it.profileId == state.activeProfileId && it.type == ContentType.LIVE }
            .forEach { add(state.itemIndex["${it.type}_${it.itemId}"]) }
        out.take(20)
    }
    if (channels.isEmpty()) return

    val epgByChannel by produceState<Map<String, com.neo.novastream.data.EpgProgram>>(
        initialValue = emptyMap(), channels,
    ) {
        value = withContext(Dispatchers.IO) {
            coroutineScope {
                channels.take(8).map { channel ->
                    async {
                        val nowSec = System.currentTimeMillis() / 1000
                        val program = vm.fetchShortEpg(channel.id)
                            .firstOrNull { nowSec in it.start until it.end }
                        if (program != null) channel.id to program else null
                    }
                }.awaitAll().filterNotNull().toMap()
            }
        }
    }

    SectionHeader(L10n.t("Live Now"))
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.bouncyEntrance(2),
    ) {
        items(channels, key = { "ln_${it.id}" }, contentType = { "channel" }) { channel ->
            val program = epgByChannel[channel.id]
            GlassCard(
                onClick = { onPlay(vm.playRequestFor(channel, channels)) },
                // Same width as the rest of the Home cards
                // (130dp ItemGridCard rows); the exact Live Now
                // design is unchanged, just no longer oversized.
                // The 96dp logo area is the live grid card's
                // 4:3 poster height at this width.
                modifier = Modifier.width(130.dp),
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(0.dp),
            ) {
                Column {
                    Box {
                        PosterImage(
                            url = channel.icon,
                            type = ContentType.LIVE,
                            title = channel.name,
                            fitLogo = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(96.dp),
                        )
                        Box(modifier = Modifier.padding(8.dp)) { LiveBadge() }
                        // Exact Continue Watching dismiss X
                        // (shared DismissXButton, same corner
                        // inset), opposite the LIVE badge so
                        // nothing overlaps or is cut off at
                        // 130dp: badge ends ~53dp in, the X
                        // visual starts ~82dp in.
                        DismissXButton(
                            contentDescription =
                                "Remove from Live Now",
                            onClick = {
                                vm.dismissLiveNow(channel)
                                undoSnackbar(
                                    "Removed from Live Now",
                                ) { vm.restoreLiveNow(channel) }
                            },
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .padding(12.dp)
                            .height(72.dp),
                    ) {
                        Text(
                            // Same readable-name cleaning as the
                            // live grid cards: provider decoration
                            // must not eat the narrower card.
                            cleanLiveChannelName(channel.name),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            program?.title ?: "Tap to watch",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (program != null && program.end > program.start) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = {
                                    CatalogQuery.liveProgramFraction(
                                        System.currentTimeMillis() / 1000,
                                        program.start, program.end,
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50)),
                                color = NovaColors.Magenta,
                                trackColor = Color.White.copy(alpha = 0.15f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Premium in-app update dialog with smart patch notes: every version
 * newer than installed (skipped ones included), grouped newest-first.
 * One tap downloads in-app with progress, verifies, then installs.
 *
 * v1.2.45: stylish glass/gradient design and DYNAMIC height — the
 * dialog wraps short notes with no huge empty space, grows with the
 * notes, stops at a max height, and long notes scroll inside.
 */
@Composable
fun UpdateDialog(vm: AppViewModel, state: UpdateState) {
    val latest = state.availableUpdates.firstOrNull() ?: return
    val downloading = state.updateProgress >= 0
    val shape = RoundedCornerShape(28.dp)
    Dialog(
        onDismissRequest = { vm.dismissUpdate() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .popEntrance()
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .shadow(18.dp, shape, clip = false)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xFF15132B),
                            NovaColors.InkRaised,
                            Color(0xFF070A18),
                        )
                    )
                )
                .border(1.2.dp, NovaColors.auroraRim, shape)
                .padding(20.dp),
        ) {
            Column {
                // Header: orb + title + version pill.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NovaLogo(size = 46.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            L10n.t("Update available"),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                        Text(
                            L10n.t("A new Streamora is ready"),
                            style = MaterialTheme.typography.bodySmall,
                            color = NovaColors.TextSecondary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(NovaColors.accentGradient)
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            "v" + latest.versionName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                    }
                }
                if (state.availableUpdates.size > 1) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Includes " + state.availableUpdates.size +
                            " updates you missed",
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.Magenta,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(14.dp))
                // Gradient hairline.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient)
                )
                Spacer(Modifier.height(12.dp))
                // Notes: wrap-content height (dynamic), capped, then
                // scrolls inside — never a fixed tall empty box.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.045f))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.08f),
                            RoundedCornerShape(18.dp),
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    state.availableUpdates.forEachIndexed { index, release ->
                        if (index > 0) Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(NovaColors.accentGradient)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "v" + release.versionName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        val lines = com.neo.novastream.data.Updater
                            .cleanNotes(release.notes)
                        if (lines.isEmpty()) {
                            Text(
                                L10n.t("Bug fixes and improvements."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = NovaColors.TextSecondary,
                            )
                        } else {
                            lines.forEach { line ->
                                Text(
                                    line,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NovaColors.TextSecondary,
                                    modifier = Modifier.padding(
                                        start = 15.dp, bottom = 3.dp
                                    ),
                                )
                            }
                        }
                    }
                }
                if (downloading) {
                    Spacer(Modifier.height(14.dp))
                    // Stylish gradient progress bar.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(9.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.12f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(
                                    (state.updateProgress.coerceIn(0, 100)) / 100f
                                )
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(NovaColors.accentGradient)
                        )
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        "Downloading update… " + state.updateProgress + "%",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                } else if (state.updateStatus.isNotBlank() &&
                    !state.updateStatus.startsWith("Update available")
                ) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        state.updateStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = NovaColors.Gold,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassButton(
                        text = L10n.t("Later"),
                        onClick = { vm.dismissUpdate() },
                        modifier = Modifier.weight(1f),
                        compact = true,
                    )
                    GradientButton(
                        text = if (downloading) "Downloading…" else "Update now",
                        onClick = { vm.downloadAndInstallUpdate() },
                        modifier = Modifier.weight(1.35f),
                        compact = true,
                        enabled = !downloading,
                    )
                }
            }
        }
    }
}

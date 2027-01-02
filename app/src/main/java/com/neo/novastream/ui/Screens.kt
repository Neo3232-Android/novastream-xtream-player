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
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.preferredFrameRate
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
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed as staggeredItemsIndexed
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.isActive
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
import androidx.compose.runtime.mutableLongStateOf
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
import com.neo.novastream.data.ConnectionBudget
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CatalogReconcile
import com.neo.novastream.data.ComputeOutcome
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.HomeDiscoveryCache
import com.neo.novastream.data.PosterDecodeSize
import com.neo.novastream.data.ArtPrefetch
import com.neo.novastream.data.BrowseWindow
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
import androidx.compose.material.icons.filled.FiberManualRecord
import com.neo.novastream.player.PlayerHost
import com.neo.novastream.player.PlaybackIntelligence
import com.neo.novastream.player.PlayerScreen
import coil3.request.allowHardware

internal val ContinueEpisodeRegex = Regex("""S(\d+) E(\d+)""")
internal val ContinueScrimBrush = Brush.verticalGradient(
    listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
)

/** Catalog-refresh prompt placement/visibility (v1.2.405,
 * Mohammed screenshot: popup centred over Featured/buttons).
 * Bottom-right, just above the navigation panel; same card
 * design/text/buttons. The content Box already sits above
 * the Scaffold bottom bar, so a small bottom padding clears
 * the nav panel without floating over Featured. */
object CatalogPromptPlacement {
    const val WIDTH_FRACTION = 0.82f
    const val END_PADDING_DP = 16
    const val BOTTOM_PADDING_DP = 12
    const val WIDE_BOTTOM_PADDING_DP = 24

    fun visible(
        prompt: Boolean,
        section: Section,
        playing: Boolean,
        detailOpen: Boolean,
        actorOpen: Boolean,
        overlayOpen: Boolean,
        updating: Boolean,
    ): Boolean = prompt && !playing && !detailOpen &&
        !actorOpen && !overlayOpen && !updating &&
        section in setOf(
            Section.HOME, Section.VOD,
            Section.SERIES, Section.SEARCH,
        )
}


/** Floating trace pill (Mohammed 2027-01-02): visible only
 * while an explicit trace runs, bottom-left above the nav
 * panel so it never covers Featured or the catalog prompt
 * (bottom-right). Stop/share are his tap only. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.TraceCaptureOverlay(wide: Boolean) {
    val trace by com.neo.novastream.data.TraceCapture.state
        .collectAsStateWithLifecycle()
    if (!trace.active) return
    val context = androidx.compose.ui.platform.LocalContext.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(trace.startedAtMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            com.neo.novastream.data.TraceCapture.tick(nowMs)
            delay(250)
        }
    }
    val remaining = ((trace.endsAtMs - nowMs + 999) / 1000)
        .coerceAtLeast(0)
    Row(
        modifier = Modifier
            .align(androidx.compose.ui.AbsoluteAlignment.BottomLeft)
            .zIndex(12f)
            .padding(
                start = 16.dp,
                bottom = if (wide) 24.dp else 12.dp,
            )
            .shadow(12.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(Color(0xF23A0A14))
            .border(
                1.dp, Color(0xFFFF2E7E).copy(alpha = 0.75f),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "● Trace ${remaining}s",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            L10n.t("Stop"),
            color = Color(0xFFFF8FAB),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clickable {
                com.neo.novastream.data.TraceCapture.stop()
            },
        )
        Text(
            L10n.t("Share trace…"),
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clickable {
                com.neo.novastream.data.TraceCapture.stop()
                    ?.let { text ->
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_SEND,
                        ).apply {
                            type = "text/plain"
                            putExtra(
                                android.content.Intent.EXTRA_SUBJECT,
                                "Streamora trace capture",
                            )
                            putExtra(
                                android.content.Intent.EXTRA_TEXT,
                                text,
                            )
                        }
                        runCatching {
                            context.startActivity(
                                android.content.Intent.createChooser(
                                    intent, L10n.t("Share trace…"),
                                ),
                            )
                        }
                    }
            },
        )
    }
}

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
    // v1.2.319: entrance visible-keys survive detail disposal;
    // back-return cards take fast path, no frozen-offset herd.
    val visibleKeys = mutableStateOf<Set<String>>(emptySet())
    /** Last window expansion (BrowseWindow budget). */
    var lastExpansionMs: Long = 0L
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
    // v1.2.318: last browse-ahead enqueue marker; survives
    // detail so back-return does not re-enqueue same window.
    var lastAheadKey: String? = null
    // Access-ordered, capped (v1.2.227 audit B): every filter
    // combination kept its lazy states + window forever. The
    // cap evicts the least-recently-used combination only —
    // never the current one — so scroll position/back return
    // for anything recently used is unchanged. (The visible
    // window itself is deliberately NOT capped: truncating it
    // would make titles unreachable / jump the scroll.)
    private val scrollByFilter =
        object : LinkedHashMap<String, BrowseScroll>(16, 0.75f, true) {}
    // v1.2.318: snapshot-visible version so root snapshotFlow
    // subscribes to scroll states created AFTER it started.
    // Plain map creation was invisible: first Series/Movies
    // visit + every new filter scrolled gate-blind, releasing
    // background queues into the fling.
    var scrollVersion by mutableIntStateOf(0)
        private set
    fun scrollFor(filterKey: String): BrowseScroll {
        val existing = scrollByFilter[filterKey]
        if (existing != null) return existing
        val created = BrowseScroll()
        scrollByFilter[filterKey] = created
        scrollVersion++
        while (scrollByFilter.size > MAX_SCROLL_STATES) {
            val eldest = scrollByFilter.keys.firstOrNull {
                it != filterKey
            } ?: break
            scrollByFilter.remove(eldest)
        }
        return created
    }

    companion object {
        const val MAX_SCROLL_STATES = 24
    }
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

    /** Put order for bounded LRU eviction (see [put]). */
    private val insertionOrder = ArrayDeque<String>()

    /** Default Movies/Series + recent filter combinations. */
    const val MAX_ENTRIES = 12

    /**
     * Total pinned browse items across entries (audit B P2):
     * defaults (~32k each) plus recent filters, bounded so
     * the cache cannot pin unbounded prepared lists and mask
     * GC pressure behind largeHeap. References only — items
     * are shared with the catalog — but each list + version
     * map is real retained heap.
     */
    const val MAX_PINNED_ITEMS = 160_000

    // Catalog generation the cache currently serves. Entries
    // hold whole browse results (tens of thousands of items),
    // so a refreshed catalog must evict the previous
    // generation's lists instead of pinning them until the
    // size cap happened to clear everything.
    @Volatile
    private var generation: Any? = null

    // Two slots (v1.2.388): the refresh exit gate prepares
    // Movies + Series together; a single slot serialised
    // both full computes on the refresh screen. Priority
    // abort/requeue still protects tapped browsing, and
    // prewarm still defers while scrolling/posters busy.
    private val shared = SharedCompute<String, Discovery.BrowseResult>(
        scope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() +
                Dispatchers.Default.limitedParallelism(2),
        ),
        maxConcurrent = 2,
    )

    /** Latest default-scope snapshot hash per section (save guard). */
    private val latestDefaultKeyHash = HashMap<ContentType, String>()

    /**
     * New catalog published (v1.2.379 stale-while-revalidate):
     * previous-generation entries stay as instant paint for
     * their exact scope key while the new generation computes
     * behind them — evicting them blanked Movies/Series on
     * "Loading titles…" after every catalog refresh. Bounded
     * by the same LRU/pinned caps in [put]; [clear] on logout
     * still drops everything.
     */
    @Synchronized
    fun evictStale(catalog: Any) {
        generation = catalog
        catalogTokens.keys.retainAll { it === catalog }
    }

    /** No catalog (logout / cleared): drop everything, so the
     * generation reference cannot pin the old catalog. */
    @Synchronized
    fun clear() {
        generation = null
        catalogTokens.clear()
        entries.clear()
        insertionOrder.clear()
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
    ): String = com.neo.novastream.data.BrowseSnapshotLogic
        .encodeKeyParts(
            listOf(
                type.name, profileId, viewerId, categoryId ?: "",
                query, sort.name, hideAdult.toString(),
                // Audit2 #39: SHA-256 set fingerprints, never
                // 32-bit Set.hashCode() (collision = wrong
                // hidden/taste filtering, possibly adult shown).
                com.neo.novastream.data.BrowseSnapshotLogic
                    .setFingerprint(hiddenKeys),
                filters.toString(),
                com.neo.novastream.data.BrowseSnapshotLogic
                    .setFingerprint(tasteHiddenKeys),
                if (filters.watched !=
                    Discovery.WatchedFilter.ANY
                ) {
                    com.neo.novastream.data.BrowseSnapshotLogic
                        .setFingerprint(watchedKeys)
                } else {
                    ""
                },
                if (filters.downloadedOnly) {
                    com.neo.novastream.data.BrowseSnapshotLogic
                        .setFingerprint(downloadedKeys)
                } else {
                    ""
                },
            ),
        )

    /**
     * Exact-generation entry, else the previous generation's
     * entry for the same scope key as unverified instant paint
     * (its [Entry.catalog] differs, so callers must still run
     * the compute/verify that swaps in the new generation).
     */
    fun entry(key: String, catalog: Any): Entry? =
        entries[key]

    /** Exact-generation result only; stale paint uses [entry]. */
    fun get(key: String, catalog: Any): Discovery.BrowseResult? =
        entries[key]?.takeIf { it.catalog === catalog }?.result

    /** Drop one scope entry (refresh gate found it stale). */
    @Synchronized
    fun invalidate(key: String) {
        entries.remove(key)
        insertionOrder.remove(key)
    }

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
        // A snapshot paint (unverified) must never downgrade
        // the verified exact-generation list the refresh
        // gate just prepared for the same scope.
        val existing = entries[key]
        if (existing != null && existing.verified &&
            existing.catalog === catalog && !verified
        ) {
            return
        }
        // Stale entries for other keys remain as instant paint
        // until their own swap lands (LRU caps below bound them).
        entries[key] = Entry(catalog, result, categoryCounts, verified)
        insertionOrder.remove(key)
        insertionOrder.addLast(key)
        // Bounded LRU (v1.2.227 audit B): each entry pins a
        // whole prepared browse list (tens of thousands of
        // items); the old clear-all at 25 also threw away the
        // default Movies/Series lists, forcing a cold recompute
        // on next entry. Evict oldest non-default entries
        // first; defaults (categoryCounts present) are kept.
        while (entries.size > MAX_ENTRIES ||
            entries.values.sumOf { it.result.items.size } >
            MAX_PINNED_ITEMS
        ) {
            val victim = insertionOrder.firstOrNull { candidate ->
                candidate != key &&
                    entries[candidate]?.categoryCounts.isNullOrEmpty()
            } ?: insertionOrder.firstOrNull { it != key }
                ?: break
            insertionOrder.remove(victim)
            entries.remove(victim)
        }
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
        entry(key, catalog)?.takeIf { it.verified && it.catalog === catalog }?.let { return it.result }
        return shared.computeOnce(
            catalogToken(catalog).toString() + "|" + key,
            priority,
            block,
        )
    }

    // Audit2 #39: identityHashCode(catalog) can collide across
    // catalog generations and alias two computations. A
    // monotonic token per catalog identity cannot.
    private val catalogTokens =
        java.util.IdentityHashMap<Any, Long>()
    private var nextCatalogToken = 0L

    @Synchronized
    private fun catalogToken(catalog: Any): Long =
        catalogTokens.getOrPut(catalog) { ++nextCatalogToken }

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
            // Stale-generation background work drops instead of
            // computing a list nobody will paint.
            if (!isCurrent(catalog)) return@launch
            if (!com.neo.novastream.data.PerformanceEngine
                    .Flags.discoveryVerify
            ) {
                return@launch
            }
            // Fault isolation + watchdog + backpressure: a sick
            // verify can never crash browsing or herd retries.
            com.neo.novastream.data.PerformanceEngine.run(
                com.neo.novastream.data.PerformanceEngine.Lane.DISCOVERY,
            ) {
                computeOnce(key, catalog, -20, block)
            }
        }
    }
}

/** Default-scope cache key, shared by prepare + gate checks. */
private fun defaultBrowseKey(
    type: ContentType,
    profileId: String,
    viewerId: String,
    sort: SortMode,
    hideAdult: Boolean,
    hiddenKeys: Set<String>,
    tasteHiddenKeys: Set<String>,
): String = BrowseResultCache.key(
    type, profileId, viewerId, null, "", sort,
    hideAdult, hiddenKeys, Discovery.BrowseFilters(),
    tasteHiddenKeys, emptySet(), emptySet(),
)

/**
 * Refresh exit gate proof: the default list for [type] is
 * cached, fingerprint/compute-verified, and belongs to
 * exactly this catalog generation.
 */
fun isDefaultBrowseVerified(
    catalog: Catalog,
    type: ContentType,
    profileId: String,
    viewerId: String,
    sort: SortMode,
    hideAdult: Boolean,
    hiddenKeys: Set<String>,
    tasteHiddenKeys: Set<String>,
): Boolean {
    val key = defaultBrowseKey(
        type, profileId, viewerId, sort, hideAdult,
        hiddenKeys, tasteHiddenKeys,
    )
    val entry = BrowseResultCache.entry(key, catalog)
    return entry != null && entry.verified &&
        entry.catalog === catalog
}

/** Drop a default list the refresh gate proved stale. */
fun invalidateDefaultBrowse(
    type: ContentType,
    profileId: String,
    viewerId: String,
    sort: SortMode,
    hideAdult: Boolean,
    hiddenKeys: Set<String>,
    tasteHiddenKeys: Set<String>,
) {
    BrowseResultCache.invalidate(
        defaultBrowseKey(
            type, profileId, viewerId, sort, hideAdult,
            hiddenKeys, tasteHiddenKeys,
        ),
    )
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
    /**
     * Refresh-screen exit gate: compute the verified list now
     * instead of painting stale, so leaving refresh lands on a
     * prepared index with no loading state.
     */
    forceCompute: Boolean = false,
): Discovery.BrowseResult {
    val filters = Discovery.BrowseFilters()
    val key = defaultBrowseKey(
        type, profileId, viewerId, sort, hideAdult,
        hiddenKeys, tasteHiddenKeys,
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
            val snapshot = if (forceCompute) null else
                vm.loadBrowseSnapshot(profileId, viewerId, type)
            // Explicit degradation tier (v1.2.381): VERIFIED
            // paints final, STALE_PAINT paints now and
            // verifies behind it, RECOMPUTE computes first.
            val browseTier =
                com.neo.novastream.data.DegradationTiers.browseTier(
                    snapshotPaintable = snapshot != null &&
                        BrowseSnapshotLogic.isPaintable(
                            snapshot, keyHash, type,
                        ),
                    sameCatalogGeneration = snapshot != null &&
                        snapshot.catalogFetchedAt ==
                        catalog.fetchedAt,
                )
            if (snapshot != null &&
                browseTier !=
                com.neo.novastream.data.DegradationTiers
                    .BrowseTier.RECOMPUTE
            ) {
                // Refresh-stale paint verifies promptly (the user
                // just refreshed and expects new titles); a
                // same-generation cold-launch paint keeps the
                // settle that protects the first fling.
                val refreshStale = browseTier ==
                    com.neo.novastream.data.DegradationTiers
                        .BrowseTier.STALE_PAINT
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
                    if (refreshStale) 600L else
                        com.neo.novastream.data.BackgroundWorkGate.SETTLE_MS
                BrowseResultCache.scheduleBackground(
                    "$key|verify", catalog,
                ) { verifyContinue, _ ->
                    if (!BrowseResultCache.isCurrent(catalog)) {
                        return@scheduleBackground ComputeOutcome.Cancelled
                    }
                    val remainingMs = verifyEarliestMs -
                        System.currentTimeMillis()
                    val gateWaitExpired = refreshStale &&
                        System.currentTimeMillis() >
                        verifyEarliestMs + 4_000L
                    if (remainingMs > 0 ||
                        (!gateWaitExpired &&
                            !com.neo.novastream.data.BackgroundWorkGate
                                .canRunNow())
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

/**
 * Full-UiState host (v1.2.227 audit B): only the screens that
 * still take UiState collect it, and only while shown, so the
 * root shell can run on [RootSlice] during browsing/scroll.
 */
@Composable
private fun UiStateHost(
    vm: AppViewModel,
    content: @Composable (UiState) -> Unit,
) {
    val full by vm.state.collectAsStateWithLifecycle()
    content(full)
}

@androidx.media3.common.util.UnstableApi
@Composable
fun NovaApp(vm: AppViewModel) {
    // Root slice only (v1.2.227 audit B): the app shell no
    // longer recomposes on every UiState update. Derived here
    // so AppViewModel is untouched; identity-distinct like the
    // per-screen slices. UiState-taking screens collect the
    // full state in their own hosts, only while shown.
    val rootFlow = remember(vm) {
        vm.state.map { it.toRootSlice() }
            .distinctUntilChanged { a, b -> a.sameAs(b) }
    }
    val state by rootFlow.collectAsStateWithLifecycle(
        initialValue = remember(vm) { vm.state.value.toRootSlice() },
    )
    var savedSection by rememberSaveable { mutableStateOf("") }
    var section by remember {
        mutableStateOf(Section.entries.firstOrNull { it.name == savedSection })
    }
    LaunchedEffect(section) {
        savedSection = section?.name.orEmpty()
        // JankStats state tag (v1.2.381): attribute jank to
        // the visible section in diagnostics counters.
        com.neo.novastream.data.PerformanceEngine
            .noteScreenState(section?.name ?: "home")
    }
    // Startup splash logic (Mohammed exact, 2027-01-02):
    // Home ready inside the decide grace -> NO splash at
    // all. Home not ready -> Liquid Silk splash, and once
    // shown the full sting + hold completes before the
    // gentle dissolve, even if Home readies mid-sting.
    // Featured timeout is gate-aware (SplashGate): starts
    // when Home actually composes, runs past the 2.5s
    // proper-art wait, never reveals proper Featured early
    // and never cuts the sting. Driver loop below, after
    // the navigation state it reads is declared.
    var splashPhase by remember {
        mutableStateOf(SplashGate.Phase.DECIDING)
    }
    var featuredReady by remember { mutableStateOf(false) }
    val startupRevealed =
        splashPhase == SplashGate.Phase.NO_SPLASH ||
            splashPhase == SplashGate.Phase.DISSOLVING ||
            splashPhase == SplashGate.Phase.DONE
    var savedDetailKey by rememberSaveable { mutableStateOf("") }
    // Process-death restore (audit2 #40): navigation
    // chrome is saveable; the player request and PIN
    // unlock deliberately are not (no auto-play / no
    // persisted unlock after process death).
    var savedDownloadsType by rememberSaveable { mutableStateOf("") }
    var downloadsType by remember {
        mutableStateOf(
            ContentType.entries.firstOrNull {
                it.name == savedDownloadsType
            },
        )
    }
    LaunchedEffect(downloadsType) {
        savedDownloadsType = downloadsType?.name.orEmpty()
    }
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
    var showProfiles by rememberSaveable { mutableStateOf(false) }
    var showViewers by rememberSaveable { mutableStateOf(false) }
    var overlay by rememberSaveable {
        mutableStateOf<String?>(null)
    } // "mylist" | "guide" | "multiview" | "recordings" | "stalker"
    var actorPerson by remember { mutableStateOf<CastMember?>(null) }
    var searchGenre by rememberSaveable { mutableStateOf("") }
    var appUnlocked by remember { mutableStateOf(false) }
    var kidsUnlocked by remember { mutableStateOf(false) }
    // Splash driver: 16ms ticks only until reveal, then the
    // loop exits for good. Inputs recomputed every
    // recomposition; time transitions happen here.
    val splashHomeDestination = state.ready &&
        state.profiles.isNotEmpty() && !showProfiles &&
        !(state.settings.kidsMode && !kidsUnlocked) &&
        !(state.settings.appLockEnabled && !appUnlocked) &&
        (section == null || section == Section.HOME) &&
        !state.showLoadingScreen
    val splashDestinationReady = state.ready &&
        (state.showLoadingScreen ||
            state.profiles.isEmpty() || showProfiles ||
            (state.settings.kidsMode && !kidsUnlocked) ||
            (state.settings.appLockEnabled && !appUnlocked) ||
            (section != null && section != Section.HOME) ||
            featuredReady)
    val splashSuperseded = playRequest != null ||
        detailItem != null || actorPerson != null ||
        overlay != null
    val splashInputs = rememberUpdatedState(
        Triple(
            splashDestinationReady,
            splashHomeDestination,
            splashSuperseded,
        ),
    )
    LaunchedEffect(Unit) {
        val startMs = android.os.SystemClock.uptimeMillis()
        var splashStartMs: Long? = null
        var dissolveStartMs: Long? = null
        var homeComposedAtMs: Long? = null
        while (splashPhase != SplashGate.Phase.DONE &&
            splashPhase != SplashGate.Phase.NO_SPLASH
        ) {
            val nowMs = android.os.SystemClock.uptimeMillis()
            val elapsedMs = nowMs - startMs
            val (ready, homeDest, superseded) =
                splashInputs.value
            if (homeDest && homeComposedAtMs == null) {
                homeComposedAtMs = elapsedMs
            }
            val next = SplashGate.nextPhase(
                phase = splashPhase,
                sinceStartMs = elapsedMs,
                splashElapsedMs = splashStartMs
                    ?.let { nowMs - it },
                dissolveElapsedMs = dissolveStartMs
                    ?.let { nowMs - it },
                destinationReady = ready,
                gateDeadlineMs = homeComposedAtMs?.plus(
                    SplashGate.FEATURED_GATE_TIMEOUT_MS,
                ),
                superseded = superseded,
                reduceMotion = AnimationPrefs.reduceMotion,
            )
            if (next != splashPhase) {
                if (next == SplashGate.Phase.SPLASH) {
                    splashStartMs = nowMs
                }
                if (next == SplashGate.Phase.DISSOLVING) {
                    dissolveStartMs = nowMs
                }
                splashPhase = next
            }
            if (next == SplashGate.Phase.DONE ||
                next == SplashGate.Phase.NO_SPLASH
            ) {
                break
            }
            delay(16)
        }
    }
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
                    vm.playItem(next, siblings) { playRequest = it }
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
        // Home first paint wins (v1.2.383 diagnostics:
        // home_phase_a 4.9s beside browse prewarm + 24 cold
        // browse-first posters). Prewarm is warmth only; a
        // tap on Movies/Series still seeds/computes urgently
        // through its own entry path.
        com.neo.novastream.data.PerformanceEngine
            .awaitAdmission(
                com.neo.novastream.data
                    .PerformanceEngine.Lane.CATALOG,
                staggerMs = 300L,
            )
        if (state.catalog !== catalog) return@LaunchedEffect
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
                val prepared = prepareDefaultBrowse(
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
                // Batch 6/6 exact-request prefetch: first
                // screenfuls of the prepared grid — the order
                // he actually scrolls — enqueued as the exact
                // ArtImage POSTER_GRID request (record URL +
                // identity|slot|version keys), replacing the
                // provider-icon/url-key prewarm no card would
                // ever hit. Posters-first chunked gate inside
                // prefetchArtTier; separate child so the other
                // section's prewarm is never delayed.
                launch {
                    while (playState.value != null) delay(500)
                    // Browse-first art is background warmth:
                    // wait for Home posters/scroll to settle
                    // instead of enqueueing cold posters into
                    // first paint (v1.2.383).
                    com.neo.novastream.data.PerformanceEngine
                        .awaitAdmission(
                            com.neo.novastream.data
                                .PerformanceEngine.Lane.PREFETCH,
                            staggerMs = if (type == ContentType.VOD) {
                                600L
                            } else {
                                1_200L
                            },
                        )
                    if (!BrowseResultCache.isCurrent(catalog)) {
                        return@launch
                    }
                    prefetchArtTier(
                        context = lifecycleContext,
                        tier = "browse-first-$type",
                        items = ArtPrefetch.firstScreenful(
                            prepared.items,
                        ),
                        slot = com.neo.novastream.data.ArtSlot
                            .POSTER_GRID,
                        chunk = ArtPrefetch.CHUNK,
                    )
                }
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
                    b.scrollVersion // subscribe to late-created states
                    b.scrollByFilterSnapshot().any { sc ->
                        sc.gridState.isScrollInProgress ||
                            sc.listState.isScrollInProgress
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
    // Unlock state is an effect key: without it a link
    // held behind the PIN only fired when the catalog
    // happened to change. Expiry (audit1 #37) drops a
    // link that waited too long behind the gate instead
    // of navigating/playing unexpectedly on unlock.
    LaunchedEffect(
        deepLink, state.ready, state.catalog,
        appUnlocked, kidsUnlocked,
    ) {
        val link = deepLink ?: return@LaunchedEffect
        if (link.isExpired(System.currentTimeMillis())) {
            vm.consumeDeepLink()
            return@LaunchedEffect
        }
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
            vm.playItem(channel, catalog.live) { playRequest = it }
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
                vm.playItem(item, state.catalog?.live ?: emptyList()) {
                    playRequest = it
                }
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
    // Audit P2: re-arm recording alarms / join a due capture
    // on launch (boot receiver covers the closed-app case).
    LaunchedEffect(state.ready) {
        if (state.ready) {
            runCatching {
                RecordingEngine.scheduleAll(lifecycleContext)
            }
        }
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

    var wasDetailOpen by remember { mutableStateOf(false) }
    LaunchedEffect(detailItem) {
        savedDetailKey = detailItem?.let { "${it.type.name}|${it.id}" }.orEmpty()
        // v1.2.319: back edge stamps transition gate like tab
        // switch; background herd waits settle, not entrance.
        if (wasDetailOpen && detailItem == null) {
            com.neo.novastream.data.BackgroundWorkGate.onTransition()
        }
        wasDetailOpen = detailItem != null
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
            else {
                vm.prefetchEpisodes(item)
                // Perf audit: dwell no longer warms the
                // 512x768 detail hero for every visible
                // series card (evicted grid bitmaps, competed
                // with scroll). Press-down still warms it.
            }
        }
        DetailPrefetcher.handler = handler
        onDispose {
            if (DetailPrefetcher.handler === handler) {
                DetailPrefetcher.handler = null
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
    NovaStreamTheme(state.settings) {
        if (state.ready && state.settings.appLockEnabled && !appUnlocked &&
            playRequest == null
        ) {
            AppLockScreen(vm) { appUnlocked = true }
            return@NovaStreamTheme
        }
        PendingCrashReportHost()
        if (state.showLoadingScreen && playRequest == null) {
            UiStateHost(vm) { full -> CatalogLoadingScreen(vm, full) }
            return@NovaStreamTheme
        }
        val currentPlay = playRequest
        // Connection budget (audit slice 4): a streamed title
        // holds one provider slot while the player is open, so
        // downloads/recording yield instead of double-connecting
        // a max-1 account. Local files hold nothing. Playback
        // itself is never blocked.
        androidx.compose.runtime.DisposableEffect(
            currentPlay?.url,
        ) {
            val lease = currentPlay?.url
                ?.takeIf {
                    it.startsWith("http://", true) ||
                        it.startsWith("https://", true)
                }
                ?.let {
                    ConnectionBudget.acquire(
                        ConnectionBudget.Use.PLAYBACK,
                    )
                }
            com.neo.novastream.data.BackgroundWorkGate
                .onPlaybackActiveChanged(currentPlay != null)
            // Phase 3: player budget near-zero for every
            // background lane; restore section on exit.
            if (currentPlay != null) {
                com.neo.novastream.data.PerformanceEngine
                    .setScreenBudget(
                        com.neo.novastream.data
                            .PerformanceEngine.ScreenBudget.PLAYER,
                    )
            }
            onDispose {
                lease?.close()
                com.neo.novastream.data.BackgroundWorkGate
                    .onPlaybackActiveChanged(false)
                com.neo.novastream.data.PerformanceEngine
                    .setScreenBudget(
                        com.neo.novastream.data
                            .PerformanceEngine
                            .screenBudgetFor(
                                section?.name ?: "home",
                            ),
                    )
            }
        }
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
                                vm.playItem(next, siblings) { playRequest = it }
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
                            vm.playItem(next, siblings) { playRequest = it }
                        }
                    },
                    onLastChannel = {
                        lastChannel?.let { prev ->
                            val siblings = currentPlay.liveSiblings
                            lastChannel = siblings.firstOrNull { it.id == currentPlay.itemId }
                            vm.playItem(prev, siblings) { playRequest = it }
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
                        vm.playItem(
                            channel,
                            drawerChannels.ifEmpty {
                                currentPlay.liveSiblings
                            },
                        ) { playRequest = it }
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
                        if (request != null) {
                            playRequest = request
                            true
                        } else {
                            // Stalker: mint a fresh live link.
                            val item = vm.liveItemFor(currentPlay)
                            if (item != null) {
                                vm.playItem(
                                    item, currentPlay.liveSiblings,
                                ) { playRequest = it }
                                true
                            } else {
                                false
                            }
                        }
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
            // Cover/splash overlay below paints this state;
            // Home composes under it once ready.
            return@NovaStreamTheme
        }

        if (state.profiles.isEmpty() || showProfiles) {
            UiStateHost(vm) { full ->
            ProfilesScreen(
                vm = vm,
                state = full,
                canGoBack = state.profiles.isNotEmpty(),
                onBack = { showProfiles = false },
                onDone = { showProfiles = false },
            )
            }
            return@NovaStreamTheme
        }

        if (state.settings.kidsMode && !kidsUnlocked) {
            UiStateHost(vm) { full ->
            KidsScreen(
                vm = vm,
                state = full,
                onOpenItem = { item, siblings ->
                    detailItem = item; detailSiblings = siblings
                },
                onPlay = { playRequest = it },
                onExitKids = { kidsUnlocked = true },
            )
            }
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
                        if ("${item.type}_${item.id}" in
                            state.favoriteKeys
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

        // Compose ARR vote (v1.2.308): the decorView vote
        // alone let ColorOS/LTPO vote the Compose surface
        // down between touches — Mohammed's "not really
        // 120Hz while scrolling". The browse root now votes
        // too: High for Auto/120, exact 90/60 caps. Player
        // is outside this root, so film-rate matching is
        // never fought by the browse vote.
        val frameRateModifier = when (state.settings.refreshRate) {
            "90" -> Modifier.preferredFrameRate(90f)
            "60" -> Modifier.preferredFrameRate(60f)
            else -> Modifier.preferredFrameRate(
                FrameRateCategory.High,
            )
        }
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().then(frameRateModifier),
        ) {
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
                        if (CatalogPromptPlacement.visible(
                                prompt = state.catalogRefreshPrompt,
                                section = currentSection,
                                playing = playRequest != null,
                                detailOpen = detailItem != null,
                                actorOpen = actorPerson != null,
                                overlayOpen = overlay != null,
                                updating = state.catalogUpdating,
                            )
                        ) {
                            // Prompt B (approved): compact card,
                            // vertical accent line, Later /
                            // Refresh now. Bottom-right just
                            // above the navigation panel
                            // (v1.2.405), never over Featured.
                            Column(
                                modifier = Modifier
                                    .align(androidx.compose.ui.AbsoluteAlignment.BottomRight)
                                    .zIndex(11f)
                                    .padding(
                                        end = CatalogPromptPlacement
                                            .END_PADDING_DP.dp,
                                        bottom = if (wide) {
                                            CatalogPromptPlacement
                                                .WIDE_BOTTOM_PADDING_DP.dp
                                        } else {
                                            CatalogPromptPlacement
                                                .BOTTOM_PADDING_DP.dp
                                        },
                                    )
                                    .fillMaxWidth(
                                        CatalogPromptPlacement
                                            .WIDTH_FRACTION
                                    )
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
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            L10n.t("Refresh to see the newest titles."),
                                            color = Color.White.copy(alpha = 0.75f),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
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
                        TraceCaptureOverlay(wide = wide)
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
                            UiStateHost(vm) { full ->
                            ActorScreen(
                                vm = vm,
                                state = full,
                                person = actor,
                                onBack = { actorPerson = null },
                                onOpenItem = { item, siblings ->
                                    actorPerson = null
                                    detailItem = item; detailSiblings = siblings
                                },
                            )
                            }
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
                            UiStateHost(vm) { full ->
                            MyListScreen(vm, full, onBack = { overlay = null },
                                onOpenItem = { item, siblings ->
                                    overlay = null
                                    detailItem = item; detailSiblings = siblings
                                },
                                onOpenActor = { actorPerson = it })
                            }
                        } else if (overlay == "guide") {
                            BackHandler { overlay = null }
                            UiStateHost(vm) { full ->
                            TvGuideScreen(vm, full, onBack = { overlay = null },
                                onOpenItem = { item, siblings ->
                                    overlay = null
                                    detailItem = item; detailSiblings = siblings
                                },
                                onPlay = { playRequest = it },
                                onOpenMultiView = {
                                    overlay = "multiview"
                                },
                                onOpenRecordings = {
                                    overlay = "recordings"
                                })
                            }
                        } else if (overlay == "multiview") {
                            BackHandler { overlay = "guide" }
                            UiStateHost(vm) { full ->
                            MultiViewScreen(
                                vm, full,
                                onBack = { overlay = "guide" },
                            )
                            }
                        } else if (overlay == "recordings") {
                            BackHandler { overlay = "guide" }
                            UiStateHost(vm) { full ->
                            RecordingsScreen(
                                vm, full,
                                onBack = { overlay = "guide" },
                                onPlay = { playRequest = it },
                                onOpenGuide = {
                                    overlay = "guide"
                                },
                            )
                            }
                        } else if (overlay == "stalker") {
                            BackHandler { overlay = null }
                            UiStateHost(vm) { full ->
                            StalkerScreen(
                                vm, full,
                                onBack = { overlay = null },
                                onDone = { overlay = null },
                            )
                            }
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
                                onMultiView = {
                                    overlay = "multiview"
                                },
                                onRecordings = {
                                    overlay = "recordings"
                                },
                                onStalker = {
                                    overlay = "stalker"
                                },
                                featuredActive = startupRevealed &&
                                    detailItem == null &&
                                    actorPerson == null &&
                                    overlay == null &&
                                    playRequest == null,
                                onFeaturedReady = {
                                    featuredReady = true
                                },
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
    // Startup cover/splash: ONE call site above every
    // destination, so the sting clock never restarts when
    // state.ready flips the branch underneath. DECIDING is
    // a plain Deep Ocean cover (Home proving ready — if it
    // does, no splash ever showed); SPLASH/DISSOLVING is
    // the Liquid Silk sting completing + gentle dissolve.
    if (splashPhase == SplashGate.Phase.DECIDING ||
        splashPhase == SplashGate.Phase.SPLASH ||
        splashPhase == SplashGate.Phase.DISSOLVING
    ) {
        Box(
            modifier = Modifier.fillMaxSize().zIndex(20f)
                .clickable(
                    interactionSource = remember {
                        androidx.compose.foundation.interaction
                            .MutableInteractionSource()
                    },
                    indication = null,
                ) {},
        ) {
            if (splashPhase == SplashGate.Phase.DECIDING) {
                StartupDecideCover()
            } else {
                StartupSplash(
                    dissolving = splashPhase ==
                        SplashGate.Phase.DISSOLVING,
                )
            }
        }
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

fun adultHidden(slice: RootSlice): Boolean =
    (slice.settings.parentalEnabled && !slice.adultUnlocked) ||
        com.neo.novastream.data.MaturityFilter.hidesAdult(
            slice.activeViewer?.maturity
                ?: com.neo.novastream.data.ViewerMaturity.ADULT,
        )

fun hiddenKeys(slice: RootSlice): Set<String> =
    Visibility.hiddenKeys(
        slice.hiddenCategories, slice.activeProfileId,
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
    onMultiView: () -> Unit = {},
    onRecordings: () -> Unit = {},
    onStalker: () -> Unit = {},
    featuredActive: Boolean = true,
    onFeaturedReady: () -> Unit = {},
) {
    // v1.2.221: Home finally collects its slice (exposed
    // since v1.2.212 but never collected); unrelated UiState
    // ticks no longer recompose the whole Home tree.
    val slice by vm.homeSlice.collectAsStateWithLifecycle()
    HomeScreen(
        vm, slice, listState, onOpenItem, onPlay,
        onSection, onProfiles, onMyList, onGuide,
        onMultiView, onRecordings, onStalker,
        featuredActive = featuredActive,
        onFeaturedReady = onFeaturedReady,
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
internal fun DownloadsCountText(vm: AppViewModel, state: HomeSlice, cacheMb: Long) {
    val downloadsState by vm.downloadsState.collectAsStateWithLifecycle()
    Text(
        "${Visibility.visibleDownloads(downloadsState.downloads, state.activeProfileId, state.itemIndex, adultHidden(state), hiddenKeys(state)).size} saved · catalog cache ${cacheMb} MB",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

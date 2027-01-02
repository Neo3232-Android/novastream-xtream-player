package com.neo.novastream.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onLongClick
import com.neo.novastream.data.BrowseSnapshotLogic
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.ConnectionBudget
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CatalogReconcile
import com.neo.novastream.data.ComputeOutcome
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.HomeDiscoveryCache
import com.neo.novastream.data.ArtSlot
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
import com.neo.novastream.data.AccountInfo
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



/**
 * Home-discovery lane (engine routing batch): DISCOVERY,
 * never URGENT. Persisted/cache rows paint first frame, so
 * the fresh compute is background refresh of already-
 * visible rows — it defers behind scroll/player/critical/
 * degraded like other background work, and a refused or
 * deferred run keeps the painted rows (produceState
 * initial value), never blanks them. Pure for tests.
 */
internal object HomeDiscoveryRouting {
    fun lane(hasPaintedRows: Boolean):
        com.neo.novastream.data.PerformanceEngine.Lane =
        com.neo.novastream.data.PerformanceEngine
            .Lane.DISCOVERY
}

// Home screen + Surprise/WatchTogether-join dialogs + category rows (integration K god split, verbatim from Screens.kt, same package).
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
    onMultiView: () -> Unit = {},
    onRecordings: () -> Unit = {},
    onStalker: () -> Unit = {},
    featuredActive: Boolean = true,
    onFeaturedReady: () -> Unit = {},
) {
    val profile = state.activeProfile
    // Hot progress slice collected at Home/LiveNow leaves only.
    val progress by vm.homeProgressState.collectAsStateWithLifecycle()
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
                // Central snackbar localization (v229 slice 8).
                message = L10n.t(message),
                actionLabel = L10n.t("Undo"),
                duration = androidx.compose.material3.SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
    val hideAdultRecs = adultHidden(state)
    // Home discovery (v1.2.227 audit B): ONE cached, gated,
    // single-pool-pass computation (Discovery.homeDiscovery)
    // instead of two ungated produceStates that copied the
    // ~60k pool and re-scanned it per candidate actor/director
    // on every return from a title. Same rows/titles/caps.
    // Cache hit paints instantly; a miss waits for scroll/
    // poster idle (bounded, so rows still appear) and computes
    // off-main. Liked titles are the strongest seeds, recent
    // history next; Not for me / Hide never appear.
    // Identity keys, not list hashCode(): hashCode walked
    // every history/taste entry on each Home recomposition
    // and a collision silently reused stale discovery rows.
    // These lists are replaced, never mutated in place.
    val discoveryKey = remember(
        catalog, state.activeProfileId, state.activeViewerId,
        System.identityHashCode(progress.history), progress.history.size,
        progress.history.firstOrNull()?.watchedAt,
        System.identityHashCode(state.tasteSignals),
        state.tasteSignals.size,
        System.identityHashCode(state.watchedKeys), state.watchedKeys.size,
        System.identityHashCode(state.hiddenCategories),
        state.hiddenCategories.size,
        hideAdultRecs, state.itemIndex,
    ) {
        if (catalog == null) "" else listOf(
            System.identityHashCode(catalog).toString(),
            catalog.fetchedAt.toString(),
            catalog.vod.size.toString(),
            catalog.series.size.toString(),
            state.activeProfileId, state.activeViewerId,
            System.identityHashCode(progress.history).toString(),
            progress.history.size.toString(),
            System.identityHashCode(state.tasteSignals).toString(),
            System.identityHashCode(state.watchedKeys).toString(),
            System.identityHashCode(state.hiddenCategories).toString(),
            hideAdultRecs.toString(),
            System.identityHashCode(state.itemIndex).toString(),
        ).joinToString("|")
    }
    val homeDiscovery by produceState(
        // Persisted rows paint first frame; fresh compute
        // replaces them in place (no 2-3s pop-in).
        initialValue = HomeDiscoveryCache.get(discoveryKey)
            ?: state.homeDiscovery,
        discoveryKey,
    ) {
        val cat = catalog
        if (cat == null || discoveryKey.isEmpty()) {
            value = Discovery.HomeDiscovery()
            return@produceState
        }
        HomeDiscoveryCache.get(discoveryKey)?.let {
            value = it
            return@produceState
        }
        // Persisted rows already paint; this refreshes them
        // in place without holding first paint (the old
        // 2-3s pop-in was rows appearing from nothing).
        // Engine routing: Home discovery compute runs
        // through the engine on the DISCOVERY lane, not
        // URGENT — persisted rows already paint first
        // frame, so this refresh defers behind scroll/
        // player/critical/degraded (run() waits for
        // admission) and a refused/deferred run keeps
        // the painted rows, never blanks them.
        val outcome = com.neo.novastream.data.PerformanceEngine
            .run(
                HomeDiscoveryRouting.lane(
                    hasPaintedRows =
                        value.recommendations.isNotEmpty() ||
                            value.personalizedRows
                                .isNotEmpty(),
                ),
                label = "home-discovery",
            ) {
                withContext(Dispatchers.Default) {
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
            val seedItems = (
                taste.filter { it.signal == TasteSignal.LIKE }
                    .sortedByDescending { it.updatedAt }
                    .mapNotNull { state.itemIndex[it.itemKey] } +
                progress.history.filter { it.profileId == profileId }
                    .mapNotNull {
                        state.itemIndex["${it.type}_${it.itemId}"]
                    }
                ).distinctBy { Taste.itemKey(it) }.take(20)
            val scope = currentCoroutineContext()
            Discovery.homeDiscovery(
                positiveSeeds = likedSeeds + historySeeds,
                negativeSeeds = negativeSeeds,
                pool = cat.vod + cat.series,
                excludeKeys = exclude,
                hideAdult = hideAdultRecs,
                hiddenKeys = hiddenKeys(state),
                actorNames = seedItems.flatMap {
                    CatalogQuery.parseCastNames(it.cast).take(3)
                },
                directorNames = seedItems.flatMap {
                    CatalogQuery.parseCastNames(it.director).take(2)
                },
                // Cached franchise only — no Home network.
                franchise = seedItems.take(8).map { seed ->
                    seed to vm.cachedFranchise(seed).orEmpty()
                },
                // Scroll protection (forever-stutter): a
                // fling/player/critical/degraded window
                // starting mid-scan pauses the scan by
                // aborting it; painted rows stay (below).
                shouldContinue = {
                    scope.isActive &&
                        !com.neo.novastream.data
                            .PerformanceEngine.shouldYield(
                                com.neo.novastream.data
                                    .PerformanceEngine
                                    .Lane.DISCOVERY,
                            )
                },
            )
                }
            }
        val computed = (outcome as?
            com.neo.novastream.data.PerformanceEngine
                .Outcome.Completed)?.value
            ?: return@produceState
        if (computed.recommendations.isNotEmpty() ||
            computed.personalizedRows.isNotEmpty()
        ) {
            HomeDiscoveryCache.put(discoveryKey, computed)
            vm.saveHomeDiscovery(computed)
            value = computed
        } else if (value.recommendations.isEmpty() &&
            value.personalizedRows.isEmpty()
        ) {
            // Nothing painted and nothing computed (genuine
            // empty or yield-aborted first compute): keep
            // the empty state, never blank painted rows.
            value = computed
        }
    }
    val recommendations = homeDiscovery.recommendations
    val personalizedRows = homeDiscovery.personalizedRows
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
    val seeAllState = remember {
        mutableStateOf<Pair<String, List<StreamItem>>?>(null)
    }
    var seeAll by seeAllState
    // Phase 3 screen budget: See All grid is strict;
    // background lanes defer behind it, ratings/art for
    // the grid and Featured effect stay admitted.
    LaunchedEffect(seeAll != null) {
        com.neo.novastream.data.PerformanceEngine
            .setScreenBudget(
                if (seeAll != null) {
                    com.neo.novastream.data.PerformanceEngine
                        .ScreenBudget.SEE_ALL
                } else {
                    com.neo.novastream.data.PerformanceEngine
                        .ScreenBudget.HOME
                },
            )
    }
    var showCustomizeHome by remember { mutableStateOf(false) }
    // Even-stylish B (2026-12-25): account info hidden by
    // default; pressing the viewer/server name expands it.
    var accountExpanded by rememberSaveable(state.activeProfileId) {
        mutableStateOf(false)
    }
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
    // Home-perf batch 2: horizontal row flings never reported
    // to ScrollGate (only the outer vertical list did), so
    // rating/art/prefetch queues and Aurora drift thought the
    // screen was idle and competed with every row swipe.
    // Registry is snapshot state so rows created as Home
    // scrolls down join the gate automatically.
    val homeRowScrollStates = remember {
        androidx.compose.runtime.mutableStateListOf<LazyListState>()
    }
    fun homeRowState(id: String): LazyListState =
        homeRowStates.getOrPut(id) {
            LazyListState().also { homeRowScrollStates.add(it) }
        }
    LaunchedEffect(homeRowScrollStates) {
        snapshotFlow {
            homeRowScrollStates.any { it.isScrollInProgress }
        }.collect { ScrollGate.setSource("home-rows", it) }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { ScrollGate.setSource("home-rows", false) }
    }
    // Batch 6/6 Home prefetch tier: visible rows + next row
    // in display order (Continue, My List, new-since, For
    // You, personalized, Recently Added, Top Rated, Top 10,
    // Recently Watched, smart, spotlight), first screenful
    // per row, exact POSTER_GRID request the cards paint.
    // Posters-first: chunks wait out scroll + visible loads,
    // so cold Home paint wins and the tier warms what is one
    // swipe/scroll away. Metered Data-saver gate shared with
    // rating/art prefetch. Featured current+next is its own
    // tier in HeroCarousel.
    val homePrefetchTier = remember(
        continueItems, visibleFavorites, diffItems,
        recommendations, personalizedRows, state.recentlyAdded,
        state.topRated, top10Items, recent, smartCollections,
        state.spotlightItems, state.itemIndex, hiddenRows,
    ) {
        fun row(name: String, items: List<StreamItem>) =
            if (name in hiddenRows) emptyList() else items
        ArtPrefetch.homeTier(
            listOf(
                row(
                    "continue",
                    continueItems.mapNotNull {
                        state.itemIndex["${it.type}_${it.itemId}"]
                    },
                ),
                row("mylist", visibleFavorites),
                diffItems,
                row(
                    "recommended",
                    recommendations.map { it.item },
                ),
            ) + personalizedRows.map { (_, rowItems) ->
                rowItems.map { it.item }
            } + listOf(
                row("recentAdded", state.recentlyAdded),
                row("topRated", state.topRated),
                row("top10", top10Items),
                row(
                    "recent",
                    recent.mapNotNull {
                        state.itemIndex["${it.type}_${it.itemId}"]
                    },
                ),
            ) + smartCollections.map { it.items } + listOf(
                state.spotlightItems,
            ),
        )
    }
    val homePrefetchContext =
        androidx.compose.ui.platform.LocalContext.current
    val homePrefetchKey = remember(homePrefetchTier) {
        homePrefetchTier.joinToString(",") { "${it.type}_${it.id}" }
    }
    LaunchedEffect(
        homePrefetchKey, state.activeProfileId, featuredActive,
    ) {
        // Trace v1.2.409: Home stays composed under other
        // sections; its art tier must not enqueue while
        // hidden (featuredActive = Home is visible).
        if (!featuredActive) return@LaunchedEffect
        if (homePrefetchTier.isEmpty()) return@LaunchedEffect
        if (!vm.gateAllowed(
                com.neo.novastream.data.GateAction.PREFETCH,
            )
        ) return@LaunchedEffect
        // Diagnostics: all 17 JankStats janky frames were
        // Home. Let first paint/Featured settle before the
        // background tier enqueues decode work.
        kotlinx.coroutines.delay(1_200)
        com.neo.novastream.data.PerformanceEngine
            .awaitAdmission(
                com.neo.novastream.data
                    .PerformanceEngine.Lane.PREFETCH,
                staggerMs = 600L,
            )
        prefetchArtTier(
            context = homePrefetchContext,
            tier = "home",
            items = homePrefetchTier,
            slot = ArtSlot.POSTER_GRID,
            chunk = ArtPrefetch.CHUNK,
        )
    }
    // Trace v1.2.408 entry spread (see TraceHomePerf):
    // header + Featured record first frame on return
    // from another section; chips + rows join two
    // frames later. Mid-scroll restore: everything now.
    val homeEntryAtTop = remember {
        listState.firstVisibleItemIndex == 0
    }
    var homeEntryFrames by remember {
        androidx.compose.runtime.mutableIntStateOf(0)
    }
    LaunchedEffect(Unit) {
        if (homeEntryAtTop) {
            repeat(2) {
                androidx.compose.runtime.withFrameNanos { }
            }
            homeEntryFrames = 2
        }
    }
    val homeRowsReady = TraceHomePerf.homeEntryRowsReady(
        homeEntryFrames, homeEntryAtTop,
    )
    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(state = listState, cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f), modifier = Modifier.fillMaxSize()
        // 120Hz: See All is opaque over Home; skip Home
        // draw underneath (no alpha/offscreen layer, state
        // and scroll position kept exactly).
        .drawWithContent {
            if (seeAllState.value == null) drawContent()
        }) {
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
                    val greeting = L10n.t(when (hour) {
                        in 5..11 -> "Good morning"
                        in 12..17 -> "Good afternoon"
                        in 18..22 -> "Good evening"
                        else -> "Good night"
                    })
                    androidx.compose.foundation.layout.BoxWithConstraints(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        // Option A (2026-12-25): greeting fitted a
                        // touch smaller, and it must shrink (then
                        // ellipsize) inside its own column -- never
                        // overflow toward the refresh orb. The old
                        // 0.7 floor + Visible overflow let long /
                        // large-text greetings reach the button.
                        val base = MaterialTheme.typography.headlineSmall
                            .copy(fontWeight = FontWeight.ExtraBold)
                            .let { it.copy(fontSize = it.fontSize * 0.95f) }
                        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        // Batch 4 (audit #18): cached measure
                        // keyed by greeting/style/density, with
                        // two post-font remeasures. History:
                        // "Good afternoon" ellipsized on GT 6
                        // (2026-12-27) because a measure taken
                        // before the display font resolved
                        // under-read the real width and a plain
                        // remember kept it forever -- so the
                        // cache is re-measured at 400ms and
                        // 2s after the greeting appears, well
                        // past font resolution, keeping the
                        // safety margin + lower floor so
                        // Arabic / large-text greetings always
                        // show in full.
                        var measureTick by remember(greeting) {
                            mutableStateOf(0)
                        }
                        LaunchedEffect(greeting) {
                            kotlinx.coroutines.delay(400)
                            measureTick++
                            kotlinx.coroutines.delay(1600)
                            measureTick++
                        }
                        val measured = remember(
                            greeting, base, density, measureTick,
                        ) {
                            measurer.measure(
                                greeting, base,
                                maxLines = 1, softWrap = false,
                            ).size.width
                        }
                        val available = with(density) {
                            maxWidth.toPx()
                        } * 0.94f
                        val fit = headerTextFit(
                            measured, available, minScale = 0.40f,
                        )
                        // Optical nudge A (2026-12-25): greeting
                        // only, 2dp toward start edge (mirrored
                        // in Arabic/RTL) so it looks aligned
                        // with the name below. Offset does not
                        // change layout or shrink-to-fit.
                        val greetingRtl =
                            androidx.compose.ui.platform
                                .LocalLayoutDirection.current ==
                                androidx.compose.ui.unit.LayoutDirection.Rtl
                        Text(
                            greeting,
                            style = base.copy(fontSize = base.fontSize * fit),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.offset(
                                x = greetingOpticalOffsetDp(greetingRtl).dp,
                            ),
                        )
                    }
                    val homeAccount = catalog?.account ?: state.homeAccount
                    val hasAccountInfo = homeAccount != null ||
                        state.visibleCounts != Triple(0, 0, 0)
                    // Name fitted smaller + shrink-to-fit
                    // (2026-12-25): full "Mohamed \u2022 Hydra"
                    // must show; v1.2.252 wider gap shrank the
                    // column and the name ellipsized to "Hy...".
                    // Chevron (18dp) + gap reserved first, text
                    // shrinks, ellipsis only truly long names.
                    BoxWithConstraints {
                        val nameText = listOfNotNull(
                            state.activeViewer?.name,
                            profile?.name,
                        ).joinToString(" \u2022 ")
                            .ifBlank { "Streamora" }
                        val nameBase = MaterialTheme.typography
                            .bodyMedium.let {
                                it.copy(fontSize = it.fontSize * 0.95f)
                            }
                        val nameMeasurer =
                            androidx.compose.ui.text
                                .rememberTextMeasurer()
                        val nameDensity =
                            androidx.compose.ui.platform
                                .LocalDensity.current
                        val nameMeasured = remember(
                            nameText, nameBase, nameDensity,
                        ) {
                            nameMeasurer.measure(
                                nameText, nameBase,
                                maxLines = 1, softWrap = false,
                            ).size.width
                        }
                        val reserved = with(nameDensity) {
                            if (hasAccountInfo) 24.dp.toPx() else 0f
                        }
                        val nameAvailable = headerTextAvailablePx(
                            with(nameDensity) { maxWidth.toPx() },
                            reserved,
                        )
                        val nameFit = headerTextFit(
                            nameMeasured, nameAvailable,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 32.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .semantics(mergeDescendants = true) {
                                    role = Role.Button
                                    contentDescription = L10n.t(
                                        if (accountExpanded) {
                                            "Hide account details"
                                        } else {
                                            "Show account details"
                                        }
                                    )
                                    stateDescription = L10n.t(
                                        if (accountExpanded) "Expanded"
                                        else "Collapsed"
                                    )
                                }
                                .clickable(enabled = hasAccountInfo) {
                                    accountExpanded = !accountExpanded
                                }
                                .padding(vertical = 2.dp),
                        ) {
                            Text(
                                nameText,
                                style = nameBase.copy(
                                    fontSize = nameBase.fontSize * nameFit,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (hasAccountInfo) {
                                Spacer(Modifier.width(6.dp))
                                AccountExpandArrow(accountExpanded)
                            }
                        }
                    }
                }
                // Option A (2026-12-25): guaranteed clean gap
                // between greeting/name column and refresh orb,
                // whichever greeting, language or font scale.
                Spacer(Modifier.width(12.dp))
                GlassIconButton(
                    icon = Icons.Filled.Refresh,
                    contentDescription = L10n.t("Refresh catalog"),
                    onClick = { vm.refreshCatalog() },
                    // Same colour as the profile icon beside it.
                    // Visible orb smaller (44 -> 40dp); the
                    // component keeps a full 48dp tap target.
                    tint = NovaColors.Magenta,
                    size = 40.dp,
                    iconSize = 19.dp,
                )
                Spacer(Modifier.width(6.dp))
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
                    // Option A: visible orb 44 -> 40dp to match
                    // refresh; 48dp tap slot above unchanged.
                    ViewerAvatar(
                        viewer = state.activeViewer,
                        size = 40.dp,
                        selected = true,
                    )
                }
            }
        }

        if (!homeRowsReady) item(
            key = "home_quick_reserve",
            contentType = "home-quick-reserve",
        ) {
            // Exact quick-row height (48 pill + 6 top +
            // 2 bottom): Featured never jumps when chips
            // join two frames after entry.
            Spacer(Modifier.height(56.dp))
        }
        if (homeRowsReady) item(key = "home_quick", contentType = "home-quick") {
            LazyRow(

                cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                state = homeRowState("quick"),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
            ) {
                item {
                    HomeQuickPill(text = L10n.t("Surprise Me"), icon = Icons.Filled.Shuffle, medallion = NovaColors.Magenta, onClick = {
                        showSurprise = true
                    })
                }
                item {
                    HomeQuickPill(text = stringResource(R.string.nav_my_list), icon = Icons.Filled.Bookmark, medallion = NovaColors.Violet, onClick = onMyList)
                }
                // Audit slice 4: no EPG data from this
                // provider -> no guide entry; one (or unknown)
                // connection -> no multi-view entry. Exact
                // design otherwise; the row just has fewer
                // buttons.
                if (ConnectionBudget.hasEpgData(catalog)) {
                    item {
                        HomeQuickPill(text = L10n.t("TV Guide"), icon = Icons.Filled.CalendarMonth, medallion = NovaColors.Cyan, onClick = onGuide)
                    }
                }
                if (ConnectionBudget.showMultiView(
                        catalog?.account?.maxConnections
                            ?: state.homeAccount?.maxConnections,
                    )
                ) {
                    item {
                        HomeQuickPill(text = L10n.t("Multi-view"), icon = Icons.Filled.GridView, medallion = NovaColors.Magenta, onClick = onMultiView)
                    }
                }
                item {
                    HomeQuickPill(text = L10n.t("Recordings"), icon = Icons.Filled.FiberManualRecord, medallion = NovaColors.Cyan, onClick = onRecordings)
                }
                item {
                    HomeQuickPill(text = L10n.t("MAG Portal"), icon = Icons.Filled.Tv, medallion = NovaColors.Violet, onClick = onStalker)
                }
                item {
                    HomeQuickPill(text = L10n.t("Watch Together"), icon = Icons.Filled.Groups, medallion = NovaColors.Cyan, onClick = {
                        showWatchTogetherJoin = true
                    })
                }
                item {
                    HomeQuickPill(text = L10n.t("Refresh"), icon = Icons.Filled.Refresh, medallion = NovaColors.Magenta, onClick = {
                        vm.refreshCatalog()
                    })
                }
                item {
                    HomeQuickPill(text = L10n.t("Customize Home"), icon = Icons.Filled.Sort, medallion = NovaColors.Violet, onClick = {
                        showCustomizeHome = true
                    })
                }
            }
        }
        state.serverNotice?.let { notice ->
            item(key = "home_notice", contentType = "home-notice") {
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

        // Even-stylish B (2026-12-25): hidden by default;
        // expanding pushes Featured down, nothing overlaps.
        val homeAccount = catalog?.account ?: state.homeAccount
        if (homeAccount != null || state.visibleCounts != Triple(0, 0, 0)) {
            item(key = "home_account_panel", contentType = "home-panel") {
                HomeAccountPanel(
                    expanded = accountExpanded,
                    account = homeAccount,
                    serverName = profile?.name,
                    counts = state.visibleCounts,
                    onSection = onSection,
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
        run {
            item(key = "home_hero", contentType = "home-hero") {
                // Direct swap (audit1 #11): AnimatedContent
                // double-composed the whole carousel (art,
                // glow shaders, gradient text) for 380ms on
                // every hero list change. Same final look —
                // skeleton slot, then Featured — without the
                // crossfade/scale/slide. Preview-needed:
                // Mohammed to confirm losing the entrance
                // fade is fine; Animation v2 card bounce
                // inside the carousel is untouched.
                run {
                    val items = heroItems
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
                            active = featuredActive && seeAll == null,
                            ownerKey = state.activeProfileId +
                                "|" + state.activeViewerId,
                            cardStyle =
                                state.settings.featuredCardStyle,
                            onFirstFrameReady = onFeaturedReady,
                        )
                    } else {
                        // Reserved Featured slot: EXACT carousel
                        // geometry so nothing below moves when
                        // Featured lands (Mohammed 2026-12-28:
                        // the old slot was ~55dp taller and wider
                        // than the real card, so rows jumped when
                        // it swapped). Carousel: top pad 6, pager
                        // contentPadding 56/side, page art 16:9,
                        // info = 12 pad + label + 2 + title + 4 +
                        // meta 22 + 8 + buttons 48 + 16 pad, then
                        // dots 8 + 7. Text parts scale with
                        // fontScale like the real card.
                        Column(modifier = Modifier.padding(top = 6.dp)) {
                            BoxWithConstraints(
                                modifier = Modifier
                                    .padding(
                                        horizontal = if (
                                            state.settings.featuredCardStyle ==
                                            com.neo.novastream.data
                                                .FeaturedCardStyle.CLASSIC
                                        ) 20.dp else 56.dp,
                                    )
                                    .fillMaxWidth(),
                            ) {
                                val fontScale =
                                    androidx.compose.ui.platform
                                        .LocalDensity.current.fontScale
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(
                                            maxWidth * (9f / 16f) + (
                                                if (
                                                    state.settings
                                                        .featuredCardStyle ==
                                                    com.neo.novastream.data
                                                        .FeaturedCardStyle
                                                        .CLASSIC
                                                ) {
                                                    102f + 66f * fontScale
                                                } else {
                                                    90f + 62f * fontScale
                                                }
                                            ).dp
                                        )
                                        .clip(RoundedCornerShape(36.dp))
                                        .background(
                                            NovaColors.Violet.copy(alpha = 0.14f)
                                        )
                                        .border(
                                            1.dp, MaterialTheme.colorScheme.outlineVariant,
                                            RoundedCornerShape(36.dp),
                                        ),
                                )
                            }
                            Spacer(Modifier.height(15.dp))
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
            item(key = "home_error", contentType = "home-error") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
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

        // Live Now: favorite/recent channels with EPG now-playing.
        if (catalog != null && homeRowsReady) {
            item(key = "home_live_now", contentType = "home-now") {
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

        if (continueItems.isNotEmpty() && "continue" !in hiddenRows && homeRowsReady) {
            item(key = "continue_header", contentType = "home-header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(L10n.t("Continue watching"))
                    }
                    ClearAllButton(
                        onClick = { confirmClear = "Continue Watching" },
                    )
                }
            }
            item(key = "continue_row", contentType = "home-row") {
                LazyRow(

                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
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
                                // TalkBack (audit1 #43): role,
                                // resume label and a named
                                // long-press action, copying
                                // the ItemGridCard pattern.
                                .semantics {
                                    contentDescription =
                                        L10n.t("Resume ${item.title}")
                                    role = Role.Button
                                    onLongClick(
                                        label = L10n.t(
                                            "Remove from Continue Watching",
                                        ),
                                    ) {
                                        showMenu = true
                                        true
                                    }
                                }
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
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
                                    // Batch 2/6: Continue is a
                                    // Home row, so it paints the
                                    // record's one URL too.
                                    ArtImage(
                                        item = catalogItem
                                            ?: com.neo.novastream.data.StreamItem(
                                                id = item.itemId,
                                                name = mainTitle,
                                                icon = item.icon,
                                                type = item.type,
                                                canonicalId = item.canonicalId,
                                                releaseDate = if (
                                                    item.releaseYear > 0
                                                ) {
                                                    item.releaseYear.toString()
                                                } else "",
                                            ),
                                        slot = ArtSlot.POSTER_GRID,
                                        title = mainTitle,
                                        modifier = Modifier
                                            .fillMaxWidth(),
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
                                                NovaColors
                                                    .accentGradientContrastSafe,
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
                                            // Decorative: the card
                                            // node already says
                                            // "Resume …".
                                            contentDescription = null,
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

        if ((visibleFavorites.isNotEmpty() || groups.isNotEmpty()) && catalog != null && "mylist" !in hiddenRows && homeRowsReady) {
            item(key = "mylist_header", contentType = "home-header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) { SectionHeader(L10n.t("My List")) }
                    GlassButton(text = L10n.t("Groups"), small = true, compact = true, onClick = { showGroups = true }, modifier = Modifier.padding(end = 20.dp))
                }
                if (groups.isNotEmpty()) {
                    LazyRow(

                        cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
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
            item(key = "mylist_row", contentType = "home-row") {
                    ColourListEffect(
            "home|row1",
            visibleFavorites,
            64,
        ) { "${it.type}|${it.id}" }
                    ColourListGeometryEffect(
            homeRowState("favorites"),
            "home|row1",
            64,
        )
                LazyRow(

                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                    state = homeRowState("favorites"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(visibleFavorites, key = { _, it -> "${it.type}_${it.id}" }, contentType = { _, _ -> "card" }) { colorIndex, streamItem ->
                        ItemGridCard(
                            useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row1",
                            colorIndex = colorIndex,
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
        if (diffItems.isNotEmpty() && homeRowsReady) {
            item(key = "diff_header", contentType = "home-header") {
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
            item(key = "diff_row", contentType = "home-row") {
                    ColourListEffect(
            "home|row2",
            diffItems,
            64,
        ) { "${it.type}|${it.id}" }
                    ColourListGeometryEffect(
            homeRowState("diff"),
            "home|row2",
            64,
        )
                LazyRow(

                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                    state = homeRowState("diff"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        diffItems,
                        key = { _, it -> "diff_${it.type}_${it.id}" },
                        contentType = { _, _ -> "card" },
                    ) { colorIndex, item ->
                        val cardKey = Taste.itemKey(item)
                        ItemGridCard(
                            useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row2",
                            colorIndex = colorIndex,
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
        if (recommendations.isNotEmpty() && "recommended" !in hiddenRows && homeRowsReady) {
                item(key = "recommended_header", contentType = "home-header") {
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
                item(key = "recommended_row", contentType = "home-row") {
                    ColourListEffect(
            "home|row3",
            recommendations,
            64,
        ) { "${it.item.type}|${it.item.id}" }
                        ColourListGeometryEffect(
            homeRowState("recommended"),
            "home|row3",
            64,
        )
                    LazyRow(

                        cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                        state = homeRowState("recommended"),
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(
                            recommendations,
                            key = { _, it -> "rec_${it.item.type}_${it.item.id}" },
                            contentType = { _, _ -> "card" },
                        ) { colorIndex, explained ->
                            val item = explained.item
                            Column(modifier = Modifier.width(130.dp)) {
                                ItemGridCard(
                                    useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row3",
                            colorIndex = colorIndex,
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
                // Distinct personalized rows, same exact card/header.
                if (homeRowsReady) personalizedRows.forEach { (rowTitle, rowItems) ->
                    if (rowItems.isNotEmpty()) {
                        item(key = "personal_${rowTitle.hashCode()}_header", contentType = "home-header") {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.weight(1f)) {
                                    SectionHeader(
                                        listOf("Because you watched", "Because you liked", "More from", "Directed by", "Continue the franchise")
                                            .firstOrNull { rowTitle.startsWith(it) }
                                            ?.let { prefix -> L10n.t(prefix) + " " + L10n.isolate(rowTitle.removePrefix(prefix).trim()) }
                                            ?: L10n.t(rowTitle)
                                    )
                                }
                                SeeAllButton(onClick = {
                                    seeAll = rowTitle to rowItems.map { it.item }
                                })
                            }
                        }
                        item(key = "personal_${rowTitle.hashCode()}_row", contentType = "home-row") {
                    ColourListEffect(
            "home|row4|" + rowTitle,
            rowItems,
            64,
        ) { "${it.item.type}|${it.item.id}" }
                                ColourListGeometryEffect(
            homeRowState("personal_${rowTitle.hashCode()}"),
            "home|row4|" + rowTitle,
            64,
        )
                            LazyRow(

                                cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                                state = homeRowState("personal_${rowTitle.hashCode()}"),
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(rowItems, key = { _, it -> "personal_${rowTitle.hashCode()}_${it.item.type}_${it.item.id}" }, contentType = { _, _ -> "card" }) { colorIndex, explained ->
                                    val item = explained.item
                                    Column(modifier = Modifier.width(130.dp)) {
                                        ItemGridCard(
                                            useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row4|" + rowTitle,
                            colorIndex = colorIndex,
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
                }
                "recentAdded" -> {
        // Recently Added + Top Rated (precomputed off-main)
        if (state.recentlyAdded.isNotEmpty() && "recentAdded" !in hiddenRows && homeRowsReady) {
            item(key = "recent_added_header", contentType = "home-header") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.weight(1f)) {
                            SectionHeader(L10n.t("Recently Added"))
                        }
                        SeeAllButton(onClick = { seeAll = "Recently Added" to state.recentlyAdded })
                    }
                }
            item(key = "recent_added_row", contentType = "home-row") {
                    ColourListEffect(
            "home|row5",
            state.recentlyAdded,
            64,
        ) { "${it.type}|${it.id}" }
                    ColourListGeometryEffect(
            homeRowState("recently_added"),
            "home|row5",
            64,
        )
                LazyRow(

                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                    state = homeRowState("recently_added"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(state.recentlyAdded, key = { _, it -> "ra_${it.type}_${it.id}" }, contentType = { _, _ -> "card" }) { colorIndex, item ->
                        ItemGridCard(
                            useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row5",
                            colorIndex = colorIndex,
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
        if (state.topRated.isNotEmpty() && "topRated" !in hiddenRows && homeRowsReady) {
            item(key = "top_rated_header", contentType = "home-header") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.weight(1f)) {
                            SectionHeader(L10n.t("Top Rated"))
                        }
                        SeeAllButton(onClick = { seeAll = "Top Rated" to state.topRated })
                    }
                }
            item(key = "top_rated_row", contentType = "home-row") {
                    ColourListEffect(
            "home|row6",
            state.topRated,
            64,
        ) { "${it.type}|${it.id}" }
                    ColourListGeometryEffect(
            homeRowState("top_rated"),
            "home|row6",
            64,
        )
                LazyRow(

                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                    state = homeRowState("top_rated"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(state.topRated, key = { _, it -> "tr_${it.type}_${it.id}" }, contentType = { _, _ -> "card" }) { colorIndex, item ->
                        ItemGridCard(
                            useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row6",
                            colorIndex = colorIndex,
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
        if (top10Items.isNotEmpty() && "top10" !in hiddenRows && homeRowsReady) {
            item(key = "top10_header", contentType = "home-header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(L10n.t("Top 10 today"))
                    }
                    SeeAllButton(onClick = { seeAll = "Top 10 today" to top10Items })
                }
            }
            item(key = "top10_row", contentType = "home-row") {
                    ColourListEffect(
            "home|row7",
            top10Items,
            64,
        ) { "${it.type}|${it.id}" }
                    ColourListGeometryEffect(
            homeRowState("top10"),
            "home|row7",
            64,
        )
                LazyRow(

                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                    state = homeRowState("top10"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        top10Items,
                        key = { _, item -> "top10_${item.type}_${item.id}" },
                        contentType = { _, _ -> "card" },
                    ) { colorIndex, item ->
                        ItemGridCard(
                            useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row7",
                            colorIndex = colorIndex,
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
                            rank = colorIndex + 1,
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
        if (recent.isNotEmpty() && catalog != null && "recent" !in hiddenRows && homeRowsReady) {
            item(key = "recent_header", contentType = "home-header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(L10n.t("Recently watched"))
                    }
                    ClearAllButton(
                        onClick = { confirmClear = "Recently Watched" },
                    )
                }
            }
            item(key = "recent_row", contentType = "home-row") {
                    ColourListEffect(
            "home|row8",
            recent,
            64,
        ) { "${it.type}|${it.itemId}" }
                    ColourListGeometryEffect(
            homeRowState("recently_watched"),
            "home|row8",
            64,
        )
                LazyRow(

                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                    state = homeRowState("recently_watched"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(recent, key = { _, it -> "${it.type}_${it.itemId}_${it.watchedAt}" }, contentType = { _, _ -> "card" }) { colorIndex, hist ->
                        val streamItem = state.itemIndex["${hist.type}_${hist.itemId}"]
                            ?: StreamItem(
                                id = hist.itemId, name = hist.name, icon = hist.icon,
                                type = hist.type, ext = hist.ext, directUrl = hist.directUrl,
                            )
                        ItemGridCard(
                            useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row8",
                            colorIndex = colorIndex,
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
        if (homeRowsReady && "smart" !in hiddenRows) smartCollections.forEach { collection ->
            item(key = "smart_header_${collection.title}", contentType = "home-header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        SectionHeader(collection.title)
                    }
                    SeeAllButton(onClick = { seeAll = collection.title to collection.items })
                }
            }
            item(key = "smart_row_${collection.title}", contentType = "home-row") {
                    ColourListEffect(
            "home|row9|" + collection.title,
            collection.items,
            64,
        ) { "${it.type}|${it.id}" }
                    ColourListGeometryEffect(
            homeRowState("smart_${collection.title}"),
            "home|row9|" + collection.title,
            64,
        )
                LazyRow(

                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                    state = homeRowState("smart_${collection.title}"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(
                        collection.items,
                        key = { _, it -> "smart_${collection.title}_${it.type}_${it.id}" },
                        contentType = { _, _ -> "card" },
                    ) { colorIndex, item ->
                        ItemGridCard(
                            useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row9|" + collection.title,
                            colorIndex = colorIndex,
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
        if (state.spotlightItems.isNotEmpty() && "spotlight" !in hiddenRows && homeRowsReady) {
            item(key = "spotlight_header", contentType = "home-header") {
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
            item(key = "spotlight_row", contentType = "home-row") {
                    ColourListEffect(
            "home|row10",
            state.spotlightItems,
            64,
        ) { "${it.type}|${it.id}" }
                    ColourListGeometryEffect(
            homeRowState("spotlight"),
            "home|row10",
            64,
        )
                LazyRow(

                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                    state = homeRowState("spotlight"),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.bouncyEntrance(6, stagger = false),
                ) {
                    itemsIndexed(state.spotlightItems, key = { _, it -> "sp_${it.type}_${it.id}" }, contentType = { _, _ -> "card" }) { colorIndex, item ->
                        ItemGridCard(
                            useArtRecord = true,
                            gridColumns = 64,
                            colorSession = "home|row10",
                            colorIndex = colorIndex,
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
            if (homeRowsReady) item(key = "surprise_downloads", contentType = "home-downloads") {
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
                            Text(L10n.t("Random pick from your catalog"),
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
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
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
    seeAll?.let { (title, rawItems) ->
        BackHandler { seeAll = null }
        // One card per title identity: provider copies of
        // the same film/series (quality/language variants
        // that reached the row) must not repeat in See All.
        val items = remember(title, rawItems) {
            val seedName = title
                .removePrefix("Because you liked ")
                .removePrefix("Because you watched ")
            val seedKey = if (seedName != title) {
                CatalogQuery.visibleTitleKey(seedName)
            } else {
                ""
            }
            CatalogQuery.dedupeSeeAll(rawItems).filter {
                seedKey.isBlank() ||
                    CatalogQuery.visibleTitleKey(it.name) != seedKey
            }
        }
        Box(modifier = Modifier.fillMaxSize()) {
            // Opaque See All surface (v1.2.395): v1.2.393
            // removed this backdrop to save overdraw, which
            // made See All transparent and Home cards showed
            // through overlapping (Mohammed screenshots).
            // Window-aligned Nebula: opaque, no seam line.
            WindowAlignedAmbientBackdrop(
                modifier = Modifier.fillMaxSize(),
            )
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
                            contentDescription = L10n.t("Close see all"),
                        )
                    }
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                val seeAllGridState =
                    androidx.compose.foundation.lazy.grid
                        .rememberLazyGridState()
                // See All scroll gate (v1.2.393): this grid
                // never reported scrolling, so art prefetch,
                // rating resolves and index work competed with
                // every See All fling (Mohammed: scroll
                // stutters). Same pattern as Home rows.
                LaunchedEffect(seeAllGridState) {
                    snapshotFlow {
                        seeAllGridState.isScrollInProgress
                    }.collect {
                        ScrollGate.setSource("seeall", it)
                    }
                }
                androidx.compose.runtime.DisposableEffect(Unit) {
                    onDispose {
                        ScrollGate.setSource("seeall", false)
                    }
                }
                ColourListEffect(
            "home|seeall|" + title + "|" +
                        state.settings.gridColumns,
            items,
            state.settings.gridColumns
                        .coerceIn(2, 6),
        ) { "${it.type}|${it.id}" }
                ColourGridGeometryEffect(
            seeAllGridState,
            "home|seeall|" + title + "|" +
                            state.settings.gridColumns,
            state.settings.gridColumns
                            .coerceIn(2, 6),
        )
                LazyVerticalGrid(
                    state = seeAllGridState,
                    cacheWindow = LazyLayoutCacheWindow(aheadFraction = 0.25f, behindFraction = 0.25f),
                    columns = GridCells.Fixed(
                        state.settings.gridColumns.coerceIn(2, 6)
                    ),
                    contentPadding = PaddingValues(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    gridItemsIndexed(
                        items,
                        key = { _, it -> "seeall_${it.type}_${it.id}" },
                        contentType = { _, _ -> "card" },
                    ) { colorIndex, item ->
                        ItemGridCard(
                            useArtRecord = true,
                            gridColumns = state.settings.gridColumns.coerceIn(2, 6),
                            colorSession = "home|seeall|" + title + "|" +
                                state.settings.gridColumns,
                            colorIndex = colorIndex,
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
internal fun SurpriseDialog(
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
internal fun WatchTogetherJoinDialog(
    vm: AppViewModel,
    state: HomeSlice,
    onDismiss: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    var hostFingerprint by remember { mutableStateOf("") }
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
                    val clipboard =
                        androidx.compose.ui.platform
                            .LocalClipboardManager.current
                    GlassButton(
                        text = L10n.t("Paste code"),
                        small = true,
                        compact = true,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val pasted =
                                clipboard.getText()?.text.orEmpty()
                            val invite = WatchTogether
                                .parseInviteDetails(pasted)
                            code = invite?.code
                                ?: pasted.trim().uppercase()
                            hostFingerprint =
                                invite?.hostFingerprint.orEmpty()
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = code,
                        onValueChange = {
                            code = it.uppercase()
                            hostFingerprint = ""
                        },
                        label = { Text(stringResource(R.string.room_code)) },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (code.isNotBlank() &&
                        !WatchTogether.isJoinableRoomCode(code)
                    ) {
                        Text(L10n.t("Enter the full room code from the host."),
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
                                expectedHostFingerprint =
                                    hostFingerprint,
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
                                if (WatchTogether.isUnambiguous(candidates, identity)) {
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

/**
 * Approved 2026-12-25 compact Home quick pill: slim dark-glass
 * pill, Nebula gradient border, icon in a gradient medallion
 * (same language as the approved cast-sheet icons). Visual pill
 * is compact; touch target stays 48dp around it.
 */
@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
internal fun HomeQuickPill(
    text: String,
    icon: ImageVector,
    medallion: Color,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .clickable(interactionSource = interaction, indication = null) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .height(38.dp)
                .clip(shape)
                .background(
                    if (LocalNovaDark.current) NovaColors.InkCard.copy(alpha = 0.72f)
                    else NovaColors.lightSurface,
                )
                .background(
                    if (LocalNovaDark.current) NovaColors.auroraButtonFill
                    else Brush.horizontalGradient(
                        listOf(
                            Color.Transparent, Color.Transparent,
                        ),
                    ),
                )
                .border(
                    1.dp,
                    Brush.horizontalGradient(
                        listOf(NovaColors.Magenta, NovaColors.Violet, NovaColors.Cyan)
                    ),
                    shape,
                )
                .padding(start = 5.dp, end = 14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(27.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            listOf(medallion, medallion.copy(alpha = 0.55f))
                        )
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(Modifier.width(7.dp))
            Text(
                text,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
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
internal fun CategoryDropdown(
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
                    L10n.number(
                        (if (selectedCategory == null) totalCount
                        else counts[selectedCategory] ?: 0).toLong()
                    ),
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
                    contentDescription = if (expanded) L10n.t("Close categories") else L10n.t("Open categories"),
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
internal fun CategoryRow(name: String, count: Int, selected: Boolean, onClick: () -> Unit) {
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
            L10n.number(count.toLong()),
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


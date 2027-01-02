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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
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



// Browse screen + skeleton grid (integration K god split, verbatim from Screens.kt, same package).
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
                .padding(start = (20 - insetDp).coerceAtLeast(0).dp, end = 4.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                L10n.t(when (type) {
                    ContentType.LIVE -> "Live TV"
                    ContentType.VOD -> "Movies"
                    ContentType.SERIES -> "Series"
                }),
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
                        contentDescription = L10n.t("Parental lock"), tint = MaterialTheme.colorScheme.onSurface,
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
                        contentDescription = L10n.t("Toggle layout"), tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            IconButton(onClick = { showCategoryManager = true }) {
                Icon(
                    Icons.Filled.VisibilityOff,
                    contentDescription = L10n.t("Hide/show categories"),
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
                            L10n.t("Movie downloads")
                        } else {
                            L10n.t("Series downloads")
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
        // Remembered (v1.2.308): setFingerprint sorts +
        // SHA-256s on the main thread; it ran on EVERY
        // Browse recomposition, including each +150 window
        // expansion mid-fling, for a value that only
        // changes with these inputs.
        val countsKey = remember(
            catalog.fetchedAt, type, hideAdult, browseHiddenKeys,
        ) {
            "${catalog.fetchedAt}|$type|$hideAdult|" +
                com.neo.novastream.data.BrowseSnapshotLogic
                    .setFingerprint(browseHiddenKeys)
        }
        LaunchedEffect(countsKey) {
            if (uiState.categoryCountsKey == countsKey &&
                categoryCounts.isNotEmpty()
            ) return@LaunchedEffect
            // Picker counts are not first-paint work: never scan
            // 32k titles during a tab transition / first fling.
            com.neo.novastream.data.PerformanceEngine
                .awaitAdmission(
                    com.neo.novastream.data
                        .PerformanceEngine.Lane.CATALOG,
                    staggerMs = 300L,
                )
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
        // Remembered for the same reason: key() fingerprints
        // three sets with SHA-256 per recomposition.
        val browseCacheKey = remember(
            type, slice.activeProfileId, slice.activeViewerId,
            selectedCategory, query, sort, hideAdult,
            browseHiddenKeys, filters, tasteHiddenKeys,
            watchedFilterKeys, downloadedFilterKeys,
        ) {
            BrowseResultCache.key(
                type, slice.activeProfileId, slice.activeViewerId,
                selectedCategory, query, sort, hideAdult,
                browseHiddenKeys,
                if (type == ContentType.LIVE) {
                    Discovery.BrowseFilters(dedupe = false)
                } else {
                    filters
                },
                if (type == ContentType.LIVE) {
                    emptySet()
                } else {
                    tasteHiddenKeys
                },
                watchedFilterKeys, downloadedFilterKeys,
            )
        }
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
            if (cachedEntry?.verified == true &&
                cachedEntry.catalog === catalog
            ) {
                querying = false
                return@LaunchedEffect
            }
            // Snapshot paint already on screen stays while the
            // shared verify/compute runs; only an empty list shows
            // the loading slice.
            querying = sorted.isEmpty()
            if (query.isNotBlank()) delay(80)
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
            com.neo.novastream.data.PerformanceEngine
                .awaitAdmission(
                    com.neo.novastream.data
                        .PerformanceEngine.Lane.PREFETCH,
                    staggerMs = 1_050L,
                )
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
                com.neo.novastream.data.PerformanceEngine
                    .awaitAdmission(
                        com.neo.novastream.data
                            .PerformanceEngine.Lane.CATALOG,
                        staggerMs = 1_050L,
                    )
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
            com.neo.novastream.data.BrowseSnapshotLogic
                .encodeKeyParts(
                    listOf(
                        selectedCategory.orEmpty(), query,
                        sort.name, filters.toString(),
                    ),
                ),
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
        // Colour Engine registration (B1): stable
        // source list as generation key; identity
        // mapping + fingerprint off Main once per
        // actual list change, never in composition
        // over the whole catalog. Refresh insertion
        // changes the fingerprint, so old assignments
        // never paint at new positions.
        ColourListEffect(
            "browse|" + type + "|" +
                selectedCategory.orEmpty() + "|" +
                sort + "|" + query + "|" +
                filters.toString() + "|" +
                slice.settings.gridColumns,
            sorted,
            slice.settings.gridColumns.coerceIn(2, 6),
        ) { "${it.type}|${it.id}" }
        // Every newly entering card bounces once: no time
        // guard, identical keys, one items() call.
        // One card definition for grid + list: exact
        // same design, Animation v2 entrance, heart/NEW/versions.
        val browseCard: @Composable (StreamItem, Int, Boolean, Int) -> Unit =
            { item, index, naturalAspect, colorIndex ->
                val cardKey = "${item.type}_${item.id}"
                ItemGridCard(
                    // Batch 3/6: record art, reserved 2:3.
                    useArtRecord = true,
                    // No genre text on Movies/Series tabs
                    // only (Mohammed approved preview).
                    showGenre = type == ContentType.LIVE,
                    gridColumns = slice.settings.gridColumns.coerceIn(2, 6),
                    colorSession = "browse|" + type + "|" +
                        selectedCategory.orEmpty() + "|" +
                        sort + "|" + query + "|" +
                        filters.toString() + "|" +
                        slice.settings.gridColumns,
                    item = item,
                    isFavorite = cardKey in slice.favoriteKeys,
                    onClick = remember(cardKey) {
                        { openState.value(item, sortedState.value) }
                    },
                    onToggleFavorite = remember(cardKey) {
                        { vm.toggleFavorite(item) }
                    },
                    index = index,
                    colorIndex = colorIndex,
                    watched = cardKey in slice.watchedKeys,
                    naturalAspect = naturalAspect,
                    // Memoized per card (audit B per-card
                    // budget): badge/version derivation must
                    // not rerun on every recomposition of a
                    // visible card during a fling.
                    badgeLabel = remember(
                        cardKey, slice.catalogDiff,
                        slice.newEpisodeIds,
                    ) { browseBadgeLabel(slice, item) },
                    versionsCount = remember(
                        cardKey, slice.versionsByItemKey,
                        uiState.versionCounts,
                    ) {
                        slice.versionsByItemKey[cardKey]?.size
                            ?: uiState.versionCounts[cardKey] ?: 0
                    },
                    onVersionsClick = remember(cardKey) {
                        { versionsFor = item }
                    },
                )
            }
        val browseRow: @Composable (StreamItem, Int) -> Unit =
            { item, index ->
                val cardKey = "${item.type}_${item.id}"
                ItemListRow(
                    // Batch 3/6: record art, exact 84x56 box.
                    useArtRecord = true,
                    showGenre = type == ContentType.LIVE,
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
                    // Memoized per card (audit B per-card
                    // budget): badge/version derivation must
                    // not rerun on every recomposition of a
                    // visible card during a fling.
                    badgeLabel = remember(
                        cardKey, slice.catalogDiff,
                        slice.newEpisodeIds,
                    ) { browseBadgeLabel(slice, item) },
                    versionsCount = remember(
                        cardKey, slice.versionsByItemKey,
                        uiState.versionCounts,
                    ) {
                        slice.versionsByItemKey[cardKey]?.size
                            ?: uiState.versionCounts[cardKey] ?: 0
                    },
                    onVersionsClick = remember(cardKey) {
                        { versionsFor = item }
                    },
                )
            }

        // Window-expansion budget (audit B): coalesce
        // expansions during a fling; urgent when the viewport
        // nears the window end; a throttled expansion retries
        // after the interval so stopping near the end still
        // expands (snapshotFlow would not re-emit).
        suspend fun maybeExpandWindow(lastVisible: () -> Int) {
            val now = System.currentTimeMillis()
            if (BrowseWindow.shouldExpand(
                    now, scroll.lastExpansionMs, lastVisible(),
                    visibleCount, sorted.size,
                )
            ) {
                scroll.lastExpansionMs = now
                visibleCount = BrowseWindow.expandedCount(
                    visibleCount, sorted.size,
                )
                return
            }
            if (lastVisible() >=
                visibleCount - BrowseWindow.NEAR_END_MARGIN &&
                visibleCount < sorted.size
            ) {
                delay(BrowseWindow.MIN_INTERVAL_MS)
                if (BrowseWindow.shouldExpand(
                        System.currentTimeMillis(),
                        scroll.lastExpansionMs, lastVisible(),
                        visibleCount, sorted.size,
                    )
                ) {
                    scroll.lastExpansionMs =
                        System.currentTimeMillis()
                    visibleCount = BrowseWindow.expandedCount(
                        visibleCount, sorted.size,
                    )
                }
            }
        }

        // Rating ahead-prefetch (v1.2.122): resolve the next
        // windows of THIS grid order (category/sort/search) before
        // they scroll into view, front of the prefetch queue, so
        // chips are instant instead of loading on the poster.
        // Batch 6/6: the same settled window also warms the
        // exact POSTER_GRID art request 48 titles ahead of the
        // composed window (non-live browse is the staggered
        // grid), posters-first chunked inside prefetchArtTier.
        val browsePrefetchContext =
            androidx.compose.ui.platform.LocalContext.current
        LaunchedEffect(sorted, visibleCount) {
            // Batch D: browse-ahead prefetch waits on metered
            // data while Data saver is on (queue gate also holds
            // anything already enqueued).
            val aheadKey = "${System.identityHashCode(sorted)}_$visibleCount"
            if (type != ContentType.LIVE && visibleCount < sorted.size &&
                uiState.lastAheadKey != aheadKey &&
                vm.gateAllowed(com.neo.novastream.data.GateAction.PREFETCH)
            ) {
                uiState.lastAheadKey = aheadKey
                // Enqueue filtering itself is background work:
                // while scrolling this effect keeps restarting,
                // so only the settled window ever enqueues.
                com.neo.novastream.data.PerformanceEngine
                    .awaitAdmission(
                        com.neo.novastream.data
                            .PerformanceEngine.Lane.PREFETCH,
                        staggerMs = 450L,
                    )
                // Bounded copy only (polish pass): drop() built a
                // ~30k-item list on the main thread at every window
                // expansion, exactly mid-fling.
                com.neo.novastream.data.RatingPrefetch.enqueue(
                    ArrayList(
                        sorted.subList(
                            visibleCount,
                            minOf(sorted.size, visibleCount + 96),
                        ),
                    ),
                    front = true,
                    profileId = slice.activeProfileId,
                )
                // Ahead of the settled viewport (not the
                // composed window end, which sits up to a
                // full chunk past what he can see).
                val lastVisible = scroll.gridState
                    .layoutInfo.visibleItemsInfo
                    .lastOrNull()?.index ?: 0
                prefetchArtTier(
                    context = browsePrefetchContext,
                    tier = "browse-ahead-$type",
                    items = ArtPrefetch.browseAhead(
                        sorted, lastVisible + 1,
                    ),
                    slot = com.neo.novastream.data.ArtSlot
                        .POSTER_GRID,
                    chunk = ArtPrefetch.CHUNK,
                )
                // Colour Engine sequential precompute:
                // persisted pools for next windows solve
                // ahead of scroll, off Main, pool-only.
                val colourSession = "browse|" + type + "|" +
                    selectedCategory.orEmpty() + "|" + sort +
                    "|" + query + "|" + filters.toString() +
                    "|" + slice.settings.gridColumns
                val precomputeStart = (lastVisible + 1)
                    .coerceAtLeast(0)
                // Degradation tier (v1.2.381): only the Art
                // Colour tier may spend colour-engine work;
                // Accent default / Classic do zero here.
                if (com.neo.novastream.data.DegradationTiers
                        .needsColourPrecompute(
                            com.neo.novastream.data
                                .DegradationTiers.cardColourTier(
                                    slice.settings.titleCardStyle,
                                ),
                        )
                ) {
                    com.neo.novastream.ui.colour.ColourEngine
                        .precomputePools(
                            colourSession,
                            precomputeStart,
                            minOf(
                                24,
                                sorted.size - precomputeStart,
                            ).coerceAtLeast(0),
                            slice.settings.gridColumns
                                .coerceIn(2, 6),
                        )
                }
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
            L10n.t(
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
            ),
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
            val staggeredState = scroll.gridState // uniform grid state
            LaunchedEffect(staggeredState, sorted.size) {
                snapshotFlow {
                    (staggeredState.layoutInfo.visibleItemsInfo
                        .lastOrNull()?.index ?: 0) >=
                        visibleCount - BrowseWindow.NEAR_END_MARGIN
                }.collect { nearEnd ->
                    if (nearEnd) {
                        maybeExpandWindow {
                            staggeredState.layoutInfo
                                .visibleItemsInfo
                                .lastOrNull()?.index ?: 0
                        }
                    }
                }
            }
            val staggeredVisibleKeys = scroll.visibleKeys
            LaunchedEffect(staggeredState) {
                // Emit the key SET, not the index range:
                // a catalog refresh inserting a title into
                // the visible window keeps first/last indices
                // identical, so a range-only flow never
                // republishes and the new card's entrance
                // gate starves frozen-tilted until timeout.
                snapshotFlow {
                    staggeredState.layoutInfo.visibleItemsInfo
                        .mapNotNull { it.key as? String }.toSet()
                }.collect { staggeredVisibleKeys.value = it }
            }
            // Colour Engine geometry (B1): chunk
            // range only, from first/last visible
            // index (header is layout 0, cards offset
            // by -1). No rect mapping per scroll frame;
            // prepares are scroll-gated in the engine.
            ColourGridGeometryEffect(
                staggeredState,
                "browse|" + type + "|" +
                    selectedCategory.orEmpty() + "|" +
                    sort + "|" + query + "|" +
                    filters.toString() + "|" +
                    slice.settings.gridColumns,
                slice.settings.gridColumns
                    .coerceIn(2, 6),
                indexOffset = -1,
            )
            CompositionLocalProvider(
                com.neo.novastream.ui.LocalEntranceVisibleKeys provides
                    staggeredVisibleKeys,
            ) {
            LazyVerticalGrid(
                state = staggeredState,
                cacheWindow = LazyLayoutCacheWindow(
                    // Trace v1.2.408: 0.5 ahead precomposed
                    // half a viewport of offscreen cards
                    // during every fling frame, competing
                    // with visible scroll (browse issue+gpu
                    // 5+5ms avg). 0.25 still precomposes
                    // the next rows; art prefetch tier is
                    // separate and unchanged.
                    aheadFraction = 0.25f, behindFraction = 0.25f,
                ),
                columns = GridCells.Fixed(
                    slice.settings.gridColumns.coerceIn(2, 6)
                ),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 0.dp, bottom = 14.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (DesignPrefs.aurora) 10.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(
                    span = { GridItemSpan(maxLineSpan) },
                    key = "__browse_header", contentType = "header",
                ) { browseHeader(20) }
                // ONE items() for both sources (v1.2.216):
                // identical keys retain visible card
                // compositions across the fallback->paging
                // swap, so Animation v2 never replays
                // (double-load) and every card entering
                // while scrolling still bounces once.
                // Staggered grid has no count overload in this
                // Foundation version: one list items() call,
                // source-selected, identical keys either way.
                // v1.2.228: exact Animation v2 restored.
                // Movies/Series masonry cards always used
                // index -1 in v1.2.181/v1.2.186: same fly/tilt
                // direction for every card, no stagger delay.
                // The audit batch passed the real index, which
                // alternated direction and added stagger —
                // a different animation. Live keeps real index.
                gridItemsIndexed(
                    windowed,
                    key = { _, item -> "${item.type}_${item.id}" },
                    contentType = { _, _ -> "card" },
                ) { colorIndex, item ->
                    // Animation v2 sentinel stays -1;
                    // Colour Engine gets real grid index.
                    browseCard(item, -1, true, colorIndex)
                }
            }
            }
        } else if (grid) { // Live grid
            val gridState = scroll.gridState
            LaunchedEffect(gridState, sorted.size) {
                snapshotFlow {
                    (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
                        visibleCount - BrowseWindow.NEAR_END_MARGIN
                }.collect { nearEnd ->
                    if (nearEnd) {
                        maybeExpandWindow {
                            gridState.layoutInfo.visibleItemsInfo
                                .lastOrNull()?.index ?: 0
                        }
                    }
                }
            }
            val gridVisibleKeys = scroll.visibleKeys
            LaunchedEffect(gridState) {
                // Emit the key SET, not the index range:
                // a catalog refresh inserting a title into
                // the visible window keeps first/last indices
                // identical, so a range-only flow never
                // republishes and the new card's entrance
                // gate starves frozen-tilted until timeout.
                snapshotFlow {
                    gridState.layoutInfo.visibleItemsInfo
                        .mapNotNull { it.key as? String }.toSet()
                }.collect { gridVisibleKeys.value = it }
            }
            CompositionLocalProvider(
                com.neo.novastream.ui.LocalEntranceVisibleKeys provides
                    gridVisibleKeys,
            ) {
            LazyVerticalGrid(
                state = gridState,
                cacheWindow = LazyLayoutCacheWindow(
                    // Trace v1.2.408: 0.5 ahead precomposed
                    // half a viewport of offscreen cards
                    // during every fling frame, competing
                    // with visible scroll (browse issue+gpu
                    // 5+5ms avg). 0.25 still precomposes
                    // the next rows; art prefetch tier is
                    // separate and unchanged.
                    aheadFraction = 0.25f, behindFraction = 0.25f,
                ),
                columns = GridCells.Fixed(slice.settings.gridColumns.coerceIn(2, 6)),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 0.dp, bottom = 14.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(if (DesignPrefs.aurora) 10.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(
                    span = { GridItemSpan(maxLineSpan) },
                    key = "__browse_header", contentType = "header",
                ) { browseHeader(20) }
                items(
                    count = windowed.size,
                    key = { index ->
                        val item = windowed[index]
                        "${item.type}_${item.id}"
                    },
                    contentType = { "card" },
                ) { index ->
                    browseCard(windowed[index], index, false, index)
                }
            }
            }
        } else {
            val listState = scroll.listState
            LaunchedEffect(listState, sorted.size) {
                snapshotFlow {
                    (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >=
                        visibleCount - BrowseWindow.NEAR_END_MARGIN
                }.collect { nearEnd ->
                    if (nearEnd) {
                        maybeExpandWindow {
                            listState.layoutInfo.visibleItemsInfo
                                .lastOrNull()?.index ?: 0
                        }
                    }
                }
            }
            val listVisibleKeys = scroll.visibleKeys
            LaunchedEffect(listState) {
                // Emit the key SET, not the index range:
                // a catalog refresh inserting a title into
                // the visible window keeps first/last indices
                // identical, so a range-only flow never
                // republishes and the new card's entrance
                // gate starves frozen-tilted until timeout.
                snapshotFlow {
                    listState.layoutInfo.visibleItemsInfo
                        .mapNotNull { it.key as? String }.toSet()
                }.collect { listVisibleKeys.value = it }
            }
            CompositionLocalProvider(
                com.neo.novastream.ui.LocalEntranceVisibleKeys provides
                    listVisibleKeys,
            ) {
            LazyColumn(
                state = listState,
                cacheWindow = LazyLayoutCacheWindow(
                    // Trace v1.2.408: 0.5 ahead precomposed
                    // half a viewport of offscreen cards
                    // during every fling frame, competing
                    // with visible scroll (browse issue+gpu
                    // 5+5ms avg). 0.25 still precomposes
                    // the next rows; art prefetch tier is
                    // separate and unchanged.
                    aheadFraction = 0.25f, behindFraction = 0.25f,
                ),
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
                                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f)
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
                                    contentDescription = if (hidden) L10n.t("Hidden") else L10n.t("Shown"),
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

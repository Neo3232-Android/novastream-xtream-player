package com.neo.novastream.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import com.neo.novastream.data.ConnectionBudget
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CatalogReconcile
import com.neo.novastream.data.ComputeOutcome
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.HomeDiscoveryCache
import com.neo.novastream.data.PosterDecodeSize
import com.neo.novastream.data.PosterPrewarm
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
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
        initialValue = HomeDiscoveryCache.get(discoveryKey)
            ?: Discovery.HomeDiscovery(),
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
        // Posters/scroll win the cold seconds; bounded so the
        // rows cannot be starved by a long fling.
        withTimeoutOrNull(6_000) {
            com.neo.novastream.data.BackgroundWorkGate.awaitIdle()
        }
        val computed = withContext(Dispatchers.Default) {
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
                shouldContinue = { scope.isActive },
            )
        }
        if (computed.recommendations.isNotEmpty() ||
            computed.personalizedRows.isNotEmpty()
        ) {
            HomeDiscoveryCache.put(discoveryKey, computed)
        }
        value = computed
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

        // Approved 2026-12-25: one slim stylish account/counts
        // line above Featured (replaces the big ACCOUNT card +
        // count cards that sat below Featured, and the duplicate
        // Expires pill under the greeting).
        val homeAccount = catalog?.account ?: state.homeAccount
        if (homeAccount != null || state.visibleCounts != Triple(0, 0, 0)) {
            item(key = "home_account_line", contentType = "home") {
                HomeAccountLine(
                    account = homeAccount,
                    counts = state.visibleCounts,
                    onSection = onSection,
                )
            }
        } else if (state.catalogLoading) {
            // Reserved exact-height placeholder so Featured never
            // shifts when the line lands (first launch only).
            item(key = "home_account_line_placeholder", contentType = "home") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .clip(RoundedCornerShape(50))
                            .background(NovaColors.Violet.copy(alpha = 0.10f)),
                    )
                }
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
                                                L10n.t("Resume $mainTitle"),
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
                            code = WatchTogether
                                .parseInvite(pasted)
                                ?: pasted.trim().uppercase()
                        },
                    )
                    Spacer(Modifier.height(8.dp))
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
                .background(NovaColors.InkCard.copy(alpha = 0.72f))
                .background(NovaColors.auroraButtonFill)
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
 * Approved 2026-12-25 compact account/counts line above Featured.
 * One slim dark-glass pill with no segment boxes: status, smooth
 * sand-clock expiry, then Live/Movies/Series counts. Type is sized
 * from the actual localized text and available width, so the whole
 * line fits on one row instead of clipping a fixed-weight segment.
 */
@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
internal fun HomeAccountLine(
    account: AccountInfo?,
    counts: Triple<Int, Int, Int>,
    onSection: (Section) -> Unit,
) {
    val shape = RoundedCornerShape(50)
    val active = account?.status?.contains("active", ignoreCase = true) == true
    val statusText = L10n.t(
        account?.status?.replaceFirstChar { it.uppercase() }
            ?.ifBlank { "Unknown" } ?: "Unknown"
    ) + if (account?.isTrial == true) " · trial" else ""
    val expiryDays = account?.takeIf { it.expDate > 0 }?.let {
        ((it.expDate * 1000L - System.currentTimeMillis()) / 86_400_000L).toInt()
    }
    val expiryText = when {
        expiryDays == null -> "∞"
        expiryDays < 0 -> L10n.t("Expired")
        else -> "${expiryDays}d"
    }
    val expiryDescription = if (account != null && account.expDate > 0) {
        L10n.t("Expires: ${formatEpochDate(account.expDate)}")
    } else {
        L10n.t("Unlimited")
    }
    val countTexts = listOf(counts.first, counts.second, counts.third).map {
        java.lang.String.format(java.util.Locale.US, "%,d", it)
    }
    val countLabels = listOf("Live", "Movies", "Series").map { L10n.t(it) }
    val fontScale = LocalDensity.current.fontScale

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        val textUnits = estimateAccountLineUnits(
            listOf(statusText, expiryText) +
                countTexts.zip(countLabels) { count, label -> "$count $label" }
        )
        // 81dp is the pill padding, status dot, sand clock, four
        // hairlines and the small breathing room inside each group.
        val fittedFont = ((maxWidth.value - 81f) / (textUnits * fontScale))
            .coerceIn(8.5f, 12.5f).sp
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(shape)
                .background(NovaColors.InkCard.copy(alpha = 0.72f))
                .background(NovaColors.auroraButtonFill)
                .border(
                    1.2.dp,
                    Brush.horizontalGradient(
                        listOf(NovaColors.Magenta, NovaColors.Violet, NovaColors.Cyan)
                    ),
                    shape,
                )
                .padding(horizontal = 9.dp),
        ) {
            AccountStatusGroup(active, statusText, fittedFont)
            SegmentDivider()
            AccountExpiryGroup(expiryText, expiryDescription, expiryDays, fittedFont)
            SegmentDivider()
            CountSegment(
                countText = countTexts[0],
                label = countLabels[0],
                tint = NovaColors.Magenta,
                fontSize = fittedFont,
            ) { onSection(Section.LIVE) }
            SegmentDivider()
            CountSegment(
                countText = countTexts[1],
                label = countLabels[1],
                tint = NovaColors.Violet,
                fontSize = fittedFont,
            ) { onSection(Section.VOD) }
            SegmentDivider()
            CountSegment(
                countText = countTexts[2],
                label = countLabels[2],
                tint = NovaColors.Cyan,
                fontSize = fittedFont,
            ) { onSection(Section.SERIES) }
        }
    }
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun AccountStatusGroup(
    active: Boolean,
    statusText: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
) {
    AccountInfoGroup(description = statusText) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (active) Color(0xFF34D399) else NovaColors.Gold),
        )
        Spacer(Modifier.width(5.dp))
        AccountLineText(
            text = statusText,
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun AccountExpiryGroup(
    expiryText: String,
    expiryDescription: String,
    expiryDays: Int?,
    fontSize: androidx.compose.ui.unit.TextUnit,
) {
    val tint = if ((expiryDays ?: 0) < 0) Color(0xFFFF6B81) else Color(0xFFF5B544)
    AccountInfoGroup(description = expiryDescription) {
        SandClockIcon(tint = tint)
        Spacer(Modifier.width(4.dp))
        AccountLineText(
            text = expiryText,
            color = tint,
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Suppress("MagicNumber")
private fun estimateAccountLineUnits(texts: List<String>): Float =
    texts.sumOf { text ->
        text.sumOf { char ->
            when {
                char.isDigit() -> 0.56
                char == ' ' -> 0.30
                char == ',' || char == '.' || char == '·' -> 0.28
                char.isUpperCase() -> 0.68
                char.code in 0x0600..0x06FF -> 0.58
                else -> 0.52
            }
        }
    }.toFloat().coerceAtLeast(1f)

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun AccountInfoGroup(
    description: String,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxHeight()
            .semantics(mergeDescendants = true) {
                contentDescription = description
            }
            .padding(horizontal = 3.dp),
        content = content,
    )
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun AccountLineText(
    text: String,
    color: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    fontWeight: FontWeight,
) {
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        lineHeight = fontSize,
        letterSpacing = 0.sp,
        fontWeight = fontWeight,
        maxLines = 1,
        softWrap = false,
    )
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun CountSegment(
    countText: String,
    label: String,
    tint: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxHeight()
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
            }
            .clickable { onClick() }
            .padding(horizontal = 3.dp),
    ) {
        AccountLineText(
            text = countText,
            color = Color.White,
            fontSize = fontSize,
            fontWeight = FontWeight.ExtraBold,
        )
        Spacer(Modifier.width(4.dp))
        AccountLineText(
            text = label,
            color = tint,
            fontSize = fontSize,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun SegmentDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(16.dp)
            .background(Color.White.copy(alpha = 0.18f)),
    )
}

/** Smooth curved sand clock: no sharp X-shaped glass edges. */
@Suppress("FunctionNaming", "MagicNumber") // Compose convention + approved preview dimensions
@Composable
private fun SandClockIcon(tint: Color) {
    Canvas(modifier = Modifier.size(width = 13.dp, height = 15.dp)) {
        val w = size.width
        val h = size.height
        val capHeight = h * 0.13f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.08f, 0f),
            size = Size(w * 0.84f, capHeight),
            cornerRadius = CornerRadius(capHeight / 2f, capHeight / 2f),
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.08f, h - capHeight),
            size = Size(w * 0.84f, capHeight),
            cornerRadius = CornerRadius(capHeight / 2f, capHeight / 2f),
        )
        val glass = Path().apply {
            moveTo(w * 0.20f, capHeight)
            cubicTo(
                w * 0.20f, h * 0.36f,
                w * 0.42f, h * 0.40f,
                w * 0.50f, h * 0.50f,
            )
            cubicTo(
                w * 0.42f, h * 0.60f,
                w * 0.20f, h * 0.64f,
                w * 0.20f, h - capHeight,
            )
            moveTo(w * 0.80f, capHeight)
            cubicTo(
                w * 0.80f, h * 0.36f,
                w * 0.58f, h * 0.40f,
                w * 0.50f, h * 0.50f,
            )
            cubicTo(
                w * 0.58f, h * 0.60f,
                w * 0.80f, h * 0.64f,
                w * 0.80f, h - capHeight,
            )
        }
        drawPath(
            path = glass,
            color = Color.White.copy(alpha = 0.94f),
            style = Stroke(width = w * 0.10f, cap = StrokeCap.Round),
        )
        val topSand = Path().apply {
            moveTo(w * 0.30f, h * 0.24f)
            quadraticBezierTo(w * 0.50f, h * 0.34f, w * 0.70f, h * 0.24f)
            quadraticBezierTo(w * 0.58f, h * 0.42f, w * 0.50f, h * 0.49f)
            quadraticBezierTo(w * 0.42f, h * 0.42f, w * 0.30f, h * 0.24f)
            close()
        }
        drawPath(topSand, tint.copy(alpha = 0.92f))
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.52f),
            end = Offset(w * 0.50f, h * 0.70f),
            strokeWidth = w * 0.08f,
            cap = StrokeCap.Round,
        )
        val bottomSand = Path().apply {
            moveTo(w * 0.29f, h * 0.84f)
            quadraticBezierTo(w * 0.50f, h * 0.66f, w * 0.71f, h * 0.84f)
            quadraticBezierTo(w * 0.50f, h * 0.89f, w * 0.29f, h * 0.84f)
            close()
        }
        drawPath(bottomSand, tint.copy(alpha = 0.92f))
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


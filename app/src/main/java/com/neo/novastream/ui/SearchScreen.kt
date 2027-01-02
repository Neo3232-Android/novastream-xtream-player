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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.neo.novastream.ui.colour.ColourEngine
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.neo.novastream.data.ArtSlot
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



// Search screen + filters/results + PinDialog (integration K god split, verbatim from Screens.kt, same package).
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
                val imdbCache = com.neo.novastream.data.ImdbRatings.resolved.snapshotMap()
                val tmdbCache = com.neo.novastream.data.TmdbRatings.resolved.snapshotMap()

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
                colorIndex = index,
                colorSession = "search|" + query +
                    "|" + item.type + "|3",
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

        // Entrance gate + cache window (v1.2.308, same
        // pattern Browse proved): composition spreads half
        // a viewport ahead instead of bursting at the edge,
        // and Animation v2 starts at partial visibility —
        // same spring, never finished offscreen on a slow
        // scroll. Grid keys are live_/vod_/series_; card
        // motion keys are LIVE_/VOD_/SERIES_.
        // Colour Engine visual neighbour graph for Search
        // (same geometry Browse got in v1.2.365): actual
        // visible+partial rects, per section session.
        val searchColourIndex = remember(
            liveWindow, vodWindow, seriesWindow, query,
        ) {
            buildMap<String, ColourGeometryTarget> {
                liveWindow.forEachIndexed { i, item ->
                    put("live_${item.id}", ColourGeometryTarget(
                        "search|$query|${item.type}|3", i, 3))
                }
                vodWindow.forEachIndexed { i, item ->
                    put("vod_${item.id}", ColourGeometryTarget(
                        "search|$query|${item.type}|3", i, 3))
                }
                seriesWindow.forEachIndexed { i, item ->
                    put("series_${item.id}", ColourGeometryTarget(
                        "search|$query|${item.type}|3", i, 3))
                }
            }
        }
        // Search chunks: each section is its own
        // fingerprinted list (query + type + columns
        // + ordered identities), solved in sequential
        // 12-card chunks like every other surface.
        ColourListEffect(
            "search|" + query + "|LIVE|3",
            live,
            3,
        ) { "${it.type}|${it.id}" }
        ColourListEffect(
            "search|" + query + "|VOD|3",
            vod,
            3,
        ) { "${it.type}|${it.id}" }
        ColourListEffect(
            "search|" + query + "|SERIES|3",
            series,
            3,
        ) { "${it.type}|${it.id}" }
        ColourGridGeometryEffectResolved(
            uiState.gridState, searchColourIndex,
        ) { key, _ -> searchColourIndex[key as? String] }
        val searchVisibleKeys = remember {
            mutableStateOf<Set<String>>(emptySet())
        }
        LaunchedEffect(uiState.gridState) {
            // Key SET, not index range: an in-window
            // insertion keeps first/last indices identical
            // and would starve the new card's entrance gate.
            snapshotFlow {
                uiState.gridState.layoutInfo.visibleItemsInfo
                    .mapNotNull { it.key as? String }
                    .map { key ->
                        when {
                            key.startsWith("live_") ->
                                "LIVE_" + key.removePrefix("live_")
                            key.startsWith("vod_") ->
                                "VOD_" + key.removePrefix("vod_")
                            key.startsWith("series_") ->
                                "SERIES_" +
                                    key.removePrefix("series_")
                            else -> key
                        }
                    }.toSet()
            }.collect { searchVisibleKeys.value = it }
        }
        androidx.compose.runtime.CompositionLocalProvider(
            com.neo.novastream.ui.LocalEntranceVisibleKeys
                provides searchVisibleKeys,
        ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            state = uiState.gridState,
            cacheWindow = androidx.compose.foundation.lazy
                .layout.LazyLayoutCacheWindow(
                    aheadFraction = 0.25f,
                    behindFraction = 0.25f,
                ),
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
                        Text(L10n.t("Did you mean: "),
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
                    Text(L10n.t("No exact title? We show closest — never a dead end."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        }
    }
}

/** Equal fitted Year / Save pills from the approved Search preview. */
@Composable
internal fun SearchFilterPill(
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
internal fun SearchRecentRow(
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
                    contentDescription = L10n.t("Remove $label from recent searches")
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
internal fun SearchOrbEmpty(title: String, subtitle: String) {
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
internal fun SearchInstantBar(text: String) {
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
internal fun SearchSectionHeader(title: String) {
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
internal fun SearchResultCard(
    item: StreamItem,
    index: Int,
    colorIndex: Int = index,
    animateEntrance: Boolean = true,
    isFavorite: Boolean,
    watched: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    colorSession: String = "search",
) {
    val interaction = remember { MutableInteractionSource() }
    val dark = LocalNovaDark.current
    val shape = RoundedCornerShape(16.dp)
    val artColour = DesignPrefs.titleCardArtColour &&
        item.type != ContentType.LIVE
    val accentColour = DesignPrefs.titleCardAccent &&
        item.type != ContentType.LIVE
    // B3 single delivery, same as ItemGridCard:
    // remembered identity/flow, solved flow only,
    // warm card gets no sampling callbacks.
    val identity = remember(item.type, item.id) {
        "${item.type}|${item.id}"
    }
    val solvedAtEntry = remember(
        identity, artColour, colorSession, colorIndex,
    ) {
        if (!artColour) {
            null
        } else {
            val solved = ColourEngine.peekSolved(
                identity, colorSession, colorIndex,
            )
            if (solved == null) {
                ColourEngine.requestColour(
                    identity, colorSession, colorIndex, 3,
                )
            }
            solved
        }
    }
    val fallbackPalette = remember(
        identity, artColour, colorIndex, item.type,
    ) {
        if (!artColour) {
            null
        } else if (colorIndex >= 0) {
            com.neo.novastream.ui.colour.CuratedPalette
                .fallbackPalette(
                    colorIndex, 3,
                    item.type == ContentType.SERIES,
                )
        } else {
            com.neo.novastream.ui.colour.CuratedPalette
                .fallbackPaletteForIdentity(identity)
        }
    }
    var solvedPalette by remember(identity, colorSession) {
        mutableStateOf<FeaturedPalette?>(null)
    }
    if (artColour) {
        LaunchedEffect(identity, colorSession) {
            ColourEngine.solvedFlow(identity, colorSession)
                .collect { solvedPalette = it }
        }
    }
    val artPalette = if (artColour) {
        solvedPalette ?: solvedAtEntry ?: fallbackPalette
    } else {
        null
    }
    val warm = solvedAtEntry != null
    val onArtColor: ((FeaturedPalette, String) -> Unit)? =
        remember(
            identity, artColour, warm, colorSession,
            colorIndex,
        ) {
            if (artColour && !warm) {
                { sampled, key ->
                    ColourEngine.submit(
                        key, sampled, colorIndex, 3,
                        colorSession,
                    )
                }
            } else {
                null
            }
        }
    val onArtNoColour: ((String) -> Unit)? =
        remember(
            identity, artColour, warm, colorSession,
            colorIndex,
        ) {
            if (artColour && !warm) {
                { key ->
                    ColourEngine.submitUnknown(
                        key, colorIndex, 3, colorSession,
                    )
                }
            } else {
                null
            }
        }
    // First frame always coloured: solved
    // assignment, assignment cache, or curated
    // palette-v2 fallback. Never charcoal.
    val primary = artPalette?.primary
        ?: com.neo.novastream.ui.CuratedFallbackPrimary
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
    val titleFillBrush = remember(artColors) {
        artColors?.let { Brush.linearGradient(it.titleFill) }
    }
    val titleOutlineBrush = remember(artColors) {
        artColors?.let {
            Brush.linearGradient(it.titleOutline)
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cardMotion(index, interaction, item, 0.94f, animateEntrance)
            .then(
                when {
                    artColors != null -> Modifier
                        .clip(shape)
                        .background(artBrush!!)
                        .border(2.dp, artColors.outline, shape)
                    accentColour -> Modifier
                        .clip(shape)
                        .background(
                            NovaColors.accentCardPanelBrush,
                        )
                        .border(
                            1.5.dp,
                            NovaColors.accentCardOutlineBrush,
                            shape,
                        )
                    else -> Modifier
                },
            )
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
                .then(
                    // Non-live art/placeholder is opaque:
                    // this fill was never visible (120Hz).
                    if (item.type == ContentType.LIVE) {
                        Modifier.background(
                            if (dark) {
                                MaterialTheme.colorScheme
                                    .surfaceContainer
                            } else {
                                NovaColors.lightSurfaceVariant
                            }
                        )
                    } else {
                        Modifier
                    }
                )
                .border(
                    1.dp,
                    if (dark) NovaColors.glassBorderSoft
                    else NovaColors.lightOutlineVariant,
                    shape,
                ),
        ) {
            // Batch 3/6: record art in the exact 2:3 box
            // (live logos keep PosterImage inside ArtImage).
            ArtImage(
                item = item,
                slot = ArtSlot.POSTER_GRID,
                title = item.name,
                reserveAspect = false,
                modifier = Modifier.fillMaxSize(),
                onArtColor = onArtColor,
                onArtNoColour = onArtNoColour,
                titleCardColour = artColour && !warm,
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
        if (artColors != null) {
            TitleGradientText(
                text = item.name,
                fillBrush = titleFillBrush!!,
                outlineBrush = titleOutlineBrush!!,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier
                    .height(40.dp)
                    .padding(horizontal = 8.dp),
            )
        } else {
            Text(
                item.name,
                color = if (accentColour) {
                    NovaColors.accentCardColors.title
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(40.dp)
                    .then(
                        if (accentColour) {
                            Modifier.padding(horizontal = 8.dp)
                        } else {
                            Modifier
                        },
                    ),
            )
        }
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
            modifier = Modifier
                .height(20.dp)
                .then(
                    if (artColors != null || accentColour) {
                        Modifier.padding(
                            start = 8.dp, end = 8.dp,
                            bottom = 8.dp,
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
            Text(
                listOf(typeLabel, year).filter { it.isNotBlank() }
                    .joinToString(" · "),
                color = artColors?.meta
                    ?: if (accentColour) {
                        NovaColors.accentCardColors.meta
                    } else {
                        MaterialTheme.colorScheme
                            .onSurfaceVariant
                    },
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
internal fun SearchYearRatingDialog(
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
    // FLAG_SECURE (integration K): PIN entry blocks
    // screenshots/recording/recents for activity + dialog.
    SecureWindowEffect(true)
    NovaDialog(
        secure = true,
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
                    label = { Text(L10n.t("4-digit PIN")) },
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
                    Text(L10n.t("PINs do not match"),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                } else if (error) {
                    Text(L10n.t("Incorrect PIN"),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
    }
}

// ------------------------------------------------------------ premium chrome


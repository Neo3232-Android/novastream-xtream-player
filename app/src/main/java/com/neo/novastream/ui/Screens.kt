package com.neo.novastream.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.StartSection
import com.neo.novastream.data.StreamItem
import com.neo.novastream.player.PlayerScreen

enum class Section(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Filled.Home),
    LIVE("Live", Icons.Filled.LiveTv),
    VOD("Movies", Icons.Filled.Movie),
    SERIES("Series", Icons.Filled.Tv),
    SEARCH("Search", Icons.Filled.Search),
    DOWNLOADS("Downloads", Icons.Filled.Download),
    SETTINGS("Settings", Icons.Filled.Settings),
}

@Composable
fun NovaApp(vm: AppViewModel) {
    val state by vm.state.collectAsState()
    var section by remember { mutableStateOf<Section?>(null) }
    var detailItem by remember { mutableStateOf<StreamItem?>(null) }
    var detailSiblings by remember { mutableStateOf<List<StreamItem>>(emptyList()) }
    var playRequest by remember { mutableStateOf<PlayRequest?>(null) }
    var showProfiles by remember { mutableStateOf(false) }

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

    NovaStreamTheme(state.settings) {
        val currentPlay = playRequest
        if (currentPlay != null) {
            key(currentPlay.url + currentPlay.title) {
                PlayerScreen(
                    request = currentPlay,
                    settings = state.settings,
                    onBack = { playRequest = null },
                    onPlayRequest = { playRequest = it },
                    onZap = { delta ->
                        val siblings = currentPlay.liveSiblings
                        val idx = siblings.indexOfFirst { it.id == currentPlay.itemId }
                        if (siblings.isNotEmpty() && idx >= 0) {
                            val next = siblings[(idx + delta + siblings.size) % siblings.size]
                            playRequest = vm.playRequestFor(next, siblings)
                        }
                    },
                    onEpisodeNav = { delta ->
                        val episodes = currentPlay.episodes
                        val nextIdx = currentPlay.episodeIndex + delta
                        if (nextIdx in episodes.indices) {
                            val seriesStub = StreamItem(
                                id = currentPlay.seriesId,
                                name = currentPlay.title.substringBefore(" —"),
                                icon = currentPlay.icon,
                                type = ContentType.SERIES,
                            )
                            playRequest = vm.playRequestForEpisode(
                                seriesStub, episodes[nextIdx], episodes
                            )
                        }
                    },
                    onDownload = { vm.download(it) },
                    onSaveContinue = { pos, dur ->
                        val episodeId = currentPlay.episodes
                            .getOrNull(currentPlay.episodeIndex)?.id ?: ""
                        vm.saveContinue(currentPlay, episodeId, pos, dur)
                    },
                    onRecordHistory = { vm.recordHistory(currentPlay) },
                )
            }
            return@NovaStreamTheme
        }

        if (!state.ready) {
            LoadingState("Starting NovaStream…")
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

        val currentSection = section ?: Section.HOME

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            Scaffold(
                bottomBar = {
                    if (!wide && detailItem == null) {
                        NavigationBar {
                            Section.entries.forEach { s ->
                                NavigationBarItem(
                                    selected = currentSection == s,
                                    onClick = { section = s },
                                    icon = { Icon(s.icon, contentDescription = s.label) },
                                    label = { Text(s.label, maxLines = 1) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    if (wide && detailItem == null) {
                        NavigationRail {
                            Section.entries.forEach { s ->
                                NavigationRailItem(
                                    selected = currentSection == s,
                                    onClick = { section = s },
                                    icon = { Icon(s.icon, contentDescription = s.label) },
                                    label = { Text(s.label) },
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        val detail = detailItem
                        if (detail != null) {
                            BackHandler { detailItem = null }
                            ItemDetailScreen(
                                vm = vm,
                                state = state,
                                item = detail,
                                siblings = detailSiblings,
                                onBack = { detailItem = null },
                                onPlay = { playRequest = it },
                            )
                        } else {
                            AnimatedContent(
                                targetState = currentSection,
                                transitionSpec = {
                                    (slideInHorizontally(
                                        animationSpec = AnimationPrefs.springSpec(),
                                        initialOffsetX = { it / 4 },
                                    ) + fadeIn(AnimationPrefs.springSpec())) togetherWith
                                        (slideOutHorizontally(
                                            animationSpec = AnimationPrefs.springSpec(),
                                            targetOffsetX = { -it / 4 },
                                        ) + fadeOut(AnimationPrefs.springSpec()))
                                },
                                label = "sectionTransition",
                            ) { animatedSection ->
                            when (animatedSection) {
                                Section.HOME -> HomeScreen(
                                    vm = vm,
                                    state = state,
                                    onOpenItem = { item, siblings ->
                                        detailItem = item; detailSiblings = siblings
                                    },
                                    onPlay = { playRequest = it },
                                    onSection = { section = it },
                                    onProfiles = { showProfiles = true },
                                )
                                Section.LIVE -> BrowseScreen(
                                    vm, state, ContentType.LIVE,
                                    onOpenItem = { item, siblings ->
                                        detailItem = item; detailSiblings = siblings
                                    },
                                )
                                Section.VOD -> BrowseScreen(
                                    vm, state, ContentType.VOD,
                                    onOpenItem = { item, siblings ->
                                        detailItem = item; detailSiblings = siblings
                                    },
                                )
                                Section.SERIES -> BrowseScreen(
                                    vm, state, ContentType.SERIES,
                                    onOpenItem = { item, siblings ->
                                        detailItem = item; detailSiblings = siblings
                                    },
                                )
                                Section.SEARCH -> SearchScreen(
                                    vm, state,
                                    onOpenItem = { item, siblings ->
                                        detailItem = item; detailSiblings = siblings
                                    },
                                )
                                Section.DOWNLOADS -> DownloadsScreen(vm, state)
                                Section.SETTINGS -> SettingsScreen(
                                    vm, state,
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
}

/** Adult content is hidden while parental control is on and not unlocked. */
fun adultHidden(state: UiState): Boolean =
    state.settings.parentalEnabled && !state.adultUnlocked

fun visibleItems(state: UiState, items: List<StreamItem>): List<StreamItem> =
    if (adultHidden(state)) items.filterNot { AdultFilter.isAdult(it.name) } else items

@Composable
fun HomeScreen(
    vm: AppViewModel,
    state: UiState,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onSection: (Section) -> Unit,
    onProfiles: () -> Unit,
) {
    val profile = state.activeProfile
    val catalog = state.catalog
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NovaColors.backdropGradient)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "NovaStream",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        profile?.name ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { vm.refreshCatalog() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                }
                TextButton(onClick = onProfiles) { Text("Profiles") }
            }
        }

        if (state.catalogLoading && catalog == null) {
            item { LoadingState("Loading your catalog…") }
        }
        state.catalogError?.let { error ->
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(error)
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { vm.refreshCatalog() }) { Text("Retry") }
                    }
                }
            }
        }

        catalog?.account?.let { account ->
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Account", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("Status: ${account.status.ifBlank { "Unknown" }}" +
                            if (account.isTrial) " (trial)" else "")
                        Text(
                            "Expires: " +
                                if (account.expDate > 0) formatEpochDate(account.expDate)
                                else "Unlimited / not set"
                        )
                        if (account.maxConnections > 0) {
                            Text(
                                "Connections: ${account.activeConnections} / ${account.maxConnections}"
                            )
                        }
                    }
                }
            }
        }

        if (catalog != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CountCard(
                        "Live", visibleItems(state, catalog.live).size,
                        Modifier.weight(1f),
                    ) { onSection(Section.LIVE) }
                    CountCard(
                        "Movies", visibleItems(state, catalog.vod).size,
                        Modifier.weight(1f),
                    ) { onSection(Section.VOD) }
                    CountCard(
                        "Series", visibleItems(state, catalog.series).size,
                        Modifier.weight(1f),
                    ) { onSection(Section.SERIES) }
                }
                if (catalog.fetchedAt > 0) {
                    Text(
                        "Catalog updated " +
                            java.text.SimpleDateFormat(
                                "dd MMM HH:mm", java.util.Locale.getDefault()
                            ).format(java.util.Date(catalog.fetchedAt)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }

        val continueItems = state.continueWatching.filter {
            it.profileId == state.activeProfileId
        }
        if (continueItems.isNotEmpty()) {
            item { SectionHeader("Continue watching") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(continueItems, key = { it.key }) { item ->
                        Card(
                            onClick = {
                                vm.playRequestForContinue(item)?.let(onPlay)
                            },
                            modifier = Modifier.width(180.dp),
                        ) {
                            Column {
                                PosterImage(
                                    url = item.icon,
                                    type = item.type,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(100.dp),
                                )
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            item.title,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = { vm.removeContinue(item) },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = "Remove",
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    if (item.durationMs > 0) {
                                        LinearProgressIndicator(
                                            progress = {
                                                (item.positionMs.toFloat() /
                                                    item.durationMs.toFloat()).coerceIn(0f, 1f)
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val favorites = state.favorites.filter { it.profileId == state.activeProfileId }
        if (favorites.isNotEmpty() && catalog != null) {
            item { SectionHeader("Favorites") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(favorites, key = { "${it.type}_${it.itemId}" }) { fav ->
                        val streamItem = findItem(catalog, fav.type, fav.itemId)
                            ?: StreamItem(
                                id = fav.itemId, name = fav.name, icon = fav.icon,
                                type = fav.type, ext = fav.ext, directUrl = fav.directUrl,
                            )
                        ItemGridCard(
                            item = streamItem,
                            isFavorite = true,
                            onClick = { onOpenItem(streamItem, emptyList()) },
                            onToggleFavorite = { vm.toggleFavorite(streamItem) },
                            modifier = Modifier.width(130.dp),
                        )
                    }
                }
            }
        }

        val recent = state.history.filter { it.profileId == state.activeProfileId }.take(20)
        if (recent.isNotEmpty() && catalog != null) {
            item { SectionHeader("Recently watched") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(recent, key = { "${it.type}_${it.itemId}_${it.watchedAt}" }) { hist ->
                        val streamItem = findItem(catalog, hist.type, hist.itemId)
                            ?: StreamItem(
                                id = hist.itemId, name = hist.name, icon = hist.icon,
                                type = hist.type, ext = hist.ext, directUrl = hist.directUrl,
                            )
                        ItemGridCard(
                            item = streamItem,
                            isFavorite = vm.isFavorite(streamItem),
                            onClick = { onOpenItem(streamItem, emptyList()) },
                            onToggleFavorite = { vm.toggleFavorite(streamItem) },
                            modifier = Modifier.width(130.dp),
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun CountCard(label: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                count.toString(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

fun findItem(
    catalog: com.neo.novastream.data.Catalog,
    type: ContentType,
    id: String,
): StreamItem? = when (type) {
    ContentType.LIVE -> catalog.live.firstOrNull { it.id == id }
    ContentType.VOD -> catalog.vod.firstOrNull { it.id == id }
    ContentType.SERIES -> catalog.series.firstOrNull { it.id == id }
}

@Composable
fun BrowseScreen(
    vm: AppViewModel,
    state: UiState,
    type: ContentType,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
) {
    val catalog = state.catalog
    var selectedCategory by remember(type, state.activeProfileId) { mutableStateOf<String?>(null) }
    var query by remember(type) { mutableStateOf("") }
    var sort by remember(type) { mutableStateOf(SortMode.NAME) }
    var grid by remember(type) { mutableStateOf(true) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                when (type) {
                    ContentType.LIVE -> "Live TV"
                    ContentType.VOD -> "Movies"
                    ContentType.SERIES -> "Series"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (state.settings.parentalEnabled) {
                IconButton(onClick = {
                    if (state.adultUnlocked) vm.lockAdult() else showPinDialog = true
                }) {
                    Icon(
                        if (state.adultUnlocked) Icons.Filled.LockOpen else Icons.Filled.Lock,
                        contentDescription = "Parental lock",
                    )
                }
            }
            IconButton(onClick = { showSortDialog = true }) {
                Icon(Icons.Filled.Sort, contentDescription = "Sort")
            }
            IconButton(onClick = { grid = !grid }) {
                Icon(
                    if (grid) Icons.Filled.ViewList else Icons.Filled.GridView,
                    contentDescription = "Toggle layout",
                )
            }
            IconButton(onClick = { vm.refreshCatalog() }) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search…") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )

        if (catalog == null) {
            when {
                state.catalogLoading -> SkeletonGrid(state.settings.gridColumns)
                state.catalogError != null -> ErrorState(state.catalogError) {
                    vm.refreshCatalog()
                }
                else -> EmptyState("Nothing loaded yet. Tap refresh.")
            }
            return@Column
        }

        val categories = when (type) {
            ContentType.LIVE -> catalog.liveCategories
            ContentType.VOD -> catalog.vodCategories
            ContentType.SERIES -> catalog.seriesCategories
        }.filterNot { adultHidden(state) && AdultFilter.isAdult(it.name) }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("All") },
            )
            categories.forEach { cat ->
                FilterChip(
                    selected = selectedCategory == cat.id,
                    onClick = {
                        selectedCategory = if (selectedCategory == cat.id) null else cat.id
                    },
                    label = { Text(cat.name, maxLines = 1) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        val allItems = when (type) {
            ContentType.LIVE -> catalog.live
            ContentType.VOD -> catalog.vod
            ContentType.SERIES -> catalog.series
        }
        val filtered = visibleItems(state, allItems)
            .filter { selectedCategory == null || it.categoryId == selectedCategory }
            .filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
        val sorted = when (sort) {
            SortMode.NAME -> filtered.sortedBy { it.name.lowercase() }
            SortMode.RECENT -> filtered.sortedByDescending { it.added }
            SortMode.RATING -> filtered.sortedByDescending { it.rating }
        }

        Text(
            "${sorted.size} items" + if (state.catalogLoading) " · refreshing…" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        if (sorted.isEmpty()) {
            EmptyState("No items match.")
        } else if (grid) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(state.settings.gridColumns.coerceIn(2, 6)),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(sorted, key = { _, it -> it.id }) { index, item ->
                    ItemGridCard(
                        item = item,
                        isFavorite = vm.isFavorite(item),
                        onClick = { onOpenItem(item, sorted) },
                        onToggleFavorite = { vm.toggleFavorite(item) },
                        index = index,
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(sorted, key = { _, it -> it.id }) { index, item ->
                    ItemListRow(
                        item = item,
                        isFavorite = vm.isFavorite(item),
                        onClick = { onOpenItem(item, sorted) },
                        onToggleFavorite = { vm.toggleFavorite(item) },
                        index = index,
                    )
                }
            }
        }
    }

    if (showSortDialog) {
        AlertDialog(
            onDismissRequest = { showSortDialog = false },
            title = { Text("Sort by") },
            text = {
                Column {
                    listOf(
                        SortMode.NAME to "Name (A–Z)",
                        SortMode.RECENT to "Recently added",
                        SortMode.RATING to "Rating",
                    ).forEach { (mode, label) ->
                        TextButton(onClick = {
                            sort = mode
                            showSortDialog = false
                        }) {
                            Text(label + if (sort == mode) "  ✓" else "")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSortDialog = false }) { Text("Close") }
            },
        )
    }

    if (showPinDialog) {
        PinDialog(
            title = "Enter parental PIN",
            onDismiss = { showPinDialog = false },
            onSubmit = { pin ->
                val ok = vm.tryUnlockAdult(pin)
                if (ok) showPinDialog = false
                ok
            },
        )
    }
}

@Composable
fun SkeletonGrid(columns: Int) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns.coerceIn(2, 6)),
        contentPadding = PaddingValues(16.dp),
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

@Composable
fun SearchScreen(
    vm: AppViewModel,
    state: UiState,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val catalog = state.catalog
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            "Search",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(16.dp),
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search live, movies and series…") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        if (catalog == null) {
            EmptyState("Catalog not loaded yet.")
            return@Column
        }
        if (query.isBlank()) {
            EmptyState("Type to search everything in your catalog.")
            return@Column
        }
        val live = visibleItems(state, catalog.live)
            .filter { it.name.contains(query, ignoreCase = true) }
        val vod = visibleItems(state, catalog.vod)
            .filter { it.name.contains(query, ignoreCase = true) }
        val series = visibleItems(state, catalog.series)
            .filter { it.name.contains(query, ignoreCase = true) }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (live.isEmpty() && vod.isEmpty() && series.isEmpty()) {
                item { Text("No results for \"$query\"") }
            }
            if (live.isNotEmpty()) {
                item { SectionHeader("Live (${live.size})") }
                items(live.take(50), key = { "live_${it.id}" }) { item ->
                    ItemListRow(item, vm.isFavorite(item),
                        onClick = { onOpenItem(item, live) },
                        onToggleFavorite = { vm.toggleFavorite(item) })
                }
            }
            if (vod.isNotEmpty()) {
                item { SectionHeader("Movies (${vod.size})") }
                items(vod.take(50), key = { "vod_${it.id}" }) { item ->
                    ItemListRow(item, vm.isFavorite(item),
                        onClick = { onOpenItem(item, vod) },
                        onToggleFavorite = { vm.toggleFavorite(item) })
                }
            }
            if (series.isNotEmpty()) {
                item { SectionHeader("Series (${series.size})") }
                items(series.take(50), key = { "series_${it.id}" }) { item ->
                    ItemListRow(item, vm.isFavorite(item),
                        onClick = { onOpenItem(item, series) },
                        onToggleFavorite = { vm.toggleFavorite(item) })
                }
            }
        }
    }
}

@Composable
fun PinDialog(
    title: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Boolean,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = pin,
                    onValueChange = {
                        pin = it.filter { c -> c.isDigit() }.take(4)
                        error = false
                    },
                    label = { Text("4-digit PIN") },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword
                    ),
                )
                if (error) {
                    Text(
                        "Incorrect PIN",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (!onSubmit(pin)) error = true },
                enabled = pin.length == 4,
            ) { Text("Unlock") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

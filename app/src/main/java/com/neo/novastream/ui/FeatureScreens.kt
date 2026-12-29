package com.neo.novastream.ui


import androidx.biometric.BiometricManager
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.neo.novastream.data.ConnectionBudget
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.CatalogReconcile
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.PersonBio
import com.neo.novastream.data.Visibility
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.EpgGuide
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.RecordingRule
import kotlinx.coroutines.launch

@Composable
private fun ReportGridScroll(name: String, state: androidx.compose.foundation.lazy.grid.LazyGridState) {
    LaunchedEffect(state) {
        androidx.compose.runtime.snapshotFlow {
            state.isScrollInProgress
        }.collect { ScrollGate.setSource(name, it) }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { ScrollGate.setSource(name, false) }
    }
}

@Composable
private fun OverlayHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = L10n.t("Back"))
        }
        Text(
            title,
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** My List — the heart list (merged with favorites v1.2.8). */


/**
 * Actor filter pill picker (Mohammed, 2026-12-29): expanding
 * grows ONE connected surface attached to the pill — same
 * border, background and shared edge, no gap and no floating
 * box. Only the outer corners are rounded; a divider inside
 * separates the header from its options.
 */
@Composable
private fun ActorConnectedPicker(
    title: String,
    options: List<Pair<String, String>>,
    selectedId: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalNovaDark.current
    val shape = if (expanded) {
        RoundedCornerShape(24.dp)
    } else {
        RoundedCornerShape(50)
    }
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AnimationPrefs.springSpec(),
        label = "actorPickerChevron",
    )
    val selectedLabel = options.firstOrNull { it.first == selectedId }
        ?.second ?: options.first().second
    Column(
        modifier = modifier
            .animateContentSize(
                animationSpec = AnimationPrefs.springSpec(),
            )
            .clip(shape)
            .background(
                if (dark) {
                    NovaColors.InkCardSoft.copy(alpha = 0.96f)
                } else {
                    NovaColors.lightSurface
                },
            )
            .border(
                1.dp,
                NovaColors.auroraGlowColor.copy(alpha = 0.85f),
                shape,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (expanded) {
                        Modifier.background(
                            NovaColors.accentGradientContrastSafe,
                        )
                    } else {
                        Modifier
                    },
                )
                .clickable { onToggle() }
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(
                "${L10n.t(title)}: ${L10n.t(selectedLabel)}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (expanded || dark) {
                    NovaColors.TextPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = if (expanded || dark) {
                    NovaColors.TextPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = chevron },
            )
        }
        if (expanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(
                        NovaColors.auroraGlowColor.copy(alpha = 0.45f),
                    ),
            )
            options.forEachIndexed { index, (id, label) ->
                val selected = id == selectedId
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .then(
                            if (selected) {
                                Modifier.background(
                                    NovaColors
                                        .accentGradientContrastSafe,
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onSelect(id) }
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        L10n.t(label),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (selected) {
                            FontWeight.Bold
                        } else {
                            FontWeight.Normal
                        },
                        color = if (selected || dark) {
                            NovaColors.TextPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = NovaColors.auroraGlowColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (index < options.lastIndex) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .height(1.dp)
                            .background(
                                if (dark) {
                                    NovaColors.packOutlineVariant
                                } else {
                                    NovaColors.lightOutlineVariant
                                },
                            ),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

/**
 * Actor/director page: photo header + their titles on this server, from
 * the persisted cast index plus catalog items whose known metadata names
 * them. No mass per-title server requests.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ActorScreen(
    vm: AppViewModel,
    state: UiState,
    person: CastMember,
    onBack: () -> Unit,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
) {
    var query by remember(person.name) { mutableStateOf("") }
    var sortMode by remember(person.name) { mutableStateOf("match") }
    var typeFilter by remember(person.name) { mutableStateOf("all") }
    var visibleCount by remember(person.name) { mutableIntStateOf(90) }
    var openPicker by remember(person.name) { mutableStateOf<String?>(null) }
    val catalog = state.catalog
    val hideAdult = adultHidden(state)
    // Hot metadata slice collected at this leaf only.
    val metadata by vm.metadataState.collectAsStateWithLifecycle()
    // Instant inverted-index lookup (fuzzy for misspellings); the old
    // per-tap scan of ~48k titles with regex normalization is gone.
    val titles by produceState<List<StreamItem>?>(
        initialValue = null, person.name, catalog,
        metadata.castIndex, state.itemIndex,
        hideAdult,
    ) {
        value = vm.actorTitlesFor(person.name)
    }
    LaunchedEffect(person.name, state.titleIndex) {
        if (person.photoUrl.isBlank()) vm.resolvePersonPhoto(person.name)
        // Full external filmography matched against the catalog; local
        // index results below show instantly while this fills in.
        vm.loadActorFilmography(person.name)
    }
    val personKey = CatalogQuery.personKey(person.name)
    val externalTitles = metadata.externalActorTitles[personKey].orEmpty()
    val filmographyLoading = personKey in metadata.filmographyLoading
    val knownPhoto = remember(
        person.photoUrl, personKey, metadata.personPhotos, metadata.castIndex,
    ) {
        person.photoUrl.ifBlank {
            metadata.personPhotos[personKey]
                ?.takeUnless { it.startsWith("!") || it.startsWith("~") }
                .orEmpty()
        }.ifBlank {
            metadata.castIndex.firstOrNull {
                it.personKey == personKey && it.photoUrl.isNotBlank()
            }?.photoUrl.orEmpty()
        }
    }
    val allTitles = remember(
        titles, externalTitles, state.settings.parentalEnabled,
        state.adultUnlocked, state.hiddenCategories,
        state.activeProfileId, state.activeViewerId, state.viewerProfiles,
    ) {
        CatalogQuery.mergeActorTitles(titles.orEmpty(), externalTitles)
            .filter {
                Visibility.isVisible(it, adultHidden(state), hiddenKeys(state))
            }
    }
    val filtered = remember(query, allTitles, sortMode, typeFilter) {
        val searched = if (query.isBlank()) {
            allTitles
        } else {
            allTitles.filter {
                CatalogQuery.smartMatchScore(query, it.name) != null
            }
        }
        val typed = when (typeFilter) {
            "movie" -> searched.filter { it.type == ContentType.VOD }
            "series" -> searched.filter {
                it.type == ContentType.SERIES
            }
            else -> searched
        }
        when (sortMode) {
            "az" -> typed.sortedBy { CatalogQuery.nameSortKey(it.name) }
            "year" -> typed.sortedByDescending {
                CatalogQuery.yearOf(it) ?: 0
            }
            "rating" -> typed.sortedByDescending { it.rating }
            else -> typed
        }
    }

    // Whole page scrolls as ONE grid: compact header
    // (photo stays 116dp, name/count/follow beside it),
    // FULL bio (never truncated), then search + sort +
    // filter as a normal row that scrolls away with the
    // page (v1.2.162: sticky bar overlapped posters with
    // a black rectangle), then full posters.
    Column(modifier = Modifier.fillMaxSize()) {
        OverlayHeader(
            CatalogQuery.canonicalPersonName(person.name), onBack,
        )
        val actorGridState = androidx.compose.foundation.lazy.grid
            .rememberLazyGridState()
        ReportGridScroll("actor", actorGridState)
        val actorColourIndex = remember(
            filtered, visibleCount, person.name,
            typeFilter, sortMode, query,
            state.settings.gridColumns,
        ) {
            filtered.take(visibleCount)
                .mapIndexed { i, item ->
                    "actor_${item.type}_${item.id}" to i
                }.toMap()
        }
        ColourListEffect(
            "actor|" + person.name + "|" + typeFilter +
                "|" + sortMode + "|" + query + "|" +
                state.settings.gridColumns,
            filtered.map { "${it.type}|${it.id}" },
            state.settings.gridColumns.coerceIn(2, 6),
        )
        ColourGridGeometryEffect(
            actorGridState, actorColourIndex,
        ) { key, _ ->
            actorColourIndex[key as? String]?.let { i ->
                ColourGeometryTarget(
                    "actor|" + person.name + "|" +
                        typeFilter + "|" + sortMode +
                        "|" + query + "|" +
                        state.settings.gridColumns,
                    i,
                    state.settings.gridColumns
                        .coerceIn(2, 6),
                )
            }
        }
        LazyVerticalGrid(
            state = actorGridState,
            columns = GridCells.Fixed(
                state.settings.gridColumns.coerceIn(2, 5),
            ),
            contentPadding = PaddingValues(
                horizontal = 20.dp, vertical = 8.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(
                span = {
                    androidx.compose.foundation.lazy.grid
                        .GridItemSpan(maxLineSpan)
                },
                contentType = { "actorHeader" },
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement =
                            Arrangement.spacedBy(16.dp),
                    ) {
                        // Photo same size as before (116dp) --
                        // header is smaller by layout, not by
                        // shrinking the photo.
                        PersonAvatar(
                            name = CatalogQuery
                                .canonicalPersonName(person.name),
                            photoUrl = knownPhoto,
                            size = 116.dp,
                        )
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                CatalogQuery
                                    .canonicalPersonName(person.name),
                                style = MaterialTheme.typography
                                    .headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme
                                    .onSurface,
                            )
                            if (person.character.isNotBlank()) {
                                Text(
                                    "as ${person.character}",
                                    style = MaterialTheme.typography
                                        .bodyMedium,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                when {
                                    titles == null &&
                                        allTitles.isEmpty() ->
                                        "Finding titles…"
                                    allTitles.size == 1 ->
                                        "1 title on your server"
                                    else ->
                                        "${allTitles.size} titles " +
                                            "on your server"
                                },
                                style = MaterialTheme.typography
                                    .bodyMedium,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                            val followed = MediumLater.isFollowed(
                                state.settings.followedActors,
                                person.name,
                            )
                            NovaChip(
                                label = if (followed) {
                                    "Following ✓"
                                } else {
                                    "Follow"
                                },
                                selected = followed,
                                neonGlow = true,
                            ) {
                                vm.updateSettings {
                                    it.copy(
                                        followedActors = MediumLater
                                            .toggleFollowed(
                                                it.followedActors,
                                                person.name,
                                                knownPhoto,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                    // Full biography, never shortened: the
                    // whole page scrolls, so it can be whole.
                    val bio by produceState(
                        initialValue = "", person.name,
                    ) {
                        value = PersonBio.fetch(
                            CatalogQuery
                                .canonicalPersonName(person.name),
                        )
                    }
                    if (bio.isNotBlank()) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                    if (filmographyLoading) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment =
                                Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(
                                color = NovaColors.Magenta,
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(L10n.t("Checking full filmography…"),
                                style = MaterialTheme.typography
                                    .bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                    }
                    if (titles != null && !filmographyLoading &&
                        allTitles.size <= 1
                    ) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "No other titles with ${person.name} " +
                                "were found in your server's " +
                                "catalog cast data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                        )
                    }
                }
            }
            if (allTitles.size > 1) {
                item(
                    span = {
                        androidx.compose.foundation.lazy.grid
                            .GridItemSpan(maxLineSpan)
                    },
                    contentType = { "actorSearch" },
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement =
                            Arrangement.spacedBy(8.dp),
                    ) {
                        NovaSearchField(
                            value = query,
                            onValueChange = {
                                query = it
                                visibleCount = 90
                            },
                            placeholder =
                                "Search ${person.name}'s titles",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            ActorConnectedPicker(
                                title = "Type",
                                options = listOf(
                                    "all" to "All",
                                    "movie" to "Movies",
                                    "series" to "Series",
                                ),
                                selectedId = typeFilter,
                                expanded = openPicker == "type",
                                onToggle = {
                                    openPicker =
                                        if (openPicker == "type") null
                                        else "type"
                                },
                                onSelect = { id ->
                                    typeFilter = id
                                    visibleCount = 90
                                    openPicker = null
                                },
                                modifier = Modifier.weight(1f),
                            )
                            ActorConnectedPicker(
                                title = "Sort",
                                options = listOf(
                                    "match" to "Best match",
                                    "az" to "A–Z",
                                    "year" to "Newest",
                                    "rating" to "Top rated",
                                ),
                                selectedId = sortMode,
                                expanded = openPicker == "sort",
                                onToggle = {
                                    openPicker =
                                        if (openPicker == "sort") null
                                        else "sort"
                                },
                                onSelect = { id ->
                                    sortMode = id
                                    visibleCount = 90
                                    openPicker = null
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            when {
                titles == null && allTitles.isEmpty() -> item(
                    span = {
                        androidx.compose.foundation.lazy.grid
                            .GridItemSpan(maxLineSpan)
                    },
                    contentType = { "actorLoading" },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = NovaColors.Magenta,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
                filtered.isEmpty() -> item(
                    span = {
                        androidx.compose.foundation.lazy.grid
                            .GridItemSpan(maxLineSpan)
                    },
                    contentType = { "actorEmpty" },
                ) {
                    EmptyState(
                        if (query.isBlank() &&
                            typeFilter == "all"
                        ) {
                            "No titles found for ${person.name} yet."
                        } else {
                            "No titles match your search/filter."
                        },
                        Icons.Filled.Movie,
                    )
                }
                else -> {
                    gridItemsIndexed(
                        filtered.take(visibleCount),
                        key = { _, it ->
                            "actor_${it.type}_${it.id}"
                        },
                        contentType = { _, _ -> "card" },
                    ) { index, item ->
                        // Batch 4 (audit #17): stable lambdas
                        // so cards can skip recomposition.
                        val onClick = remember(item, filtered) {
                            { onOpenItem(item, filtered) }
                        }
                        val onToggle = remember(item) {
                            { vm.toggleFavorite(item) }
                        }
                        ItemGridCard(
                            item = item,
                            index = index,
                            colorIndex = index,
                            gridColumns = state.settings
                                .gridColumns.coerceIn(2, 6),
                            colorSession = "actor|" +
                                person.name + "|" +
                                typeFilter + "|" + sortMode +
                                "|" + query + "|" +
                                state.settings.gridColumns,
                            isFavorite = "${item.type}_${item.id}" in
                                state.favoriteKeys,
                            onClick = onClick,
                            onToggleFavorite = onToggle,
                            watched = "${item.type}_${item.id}" in
                                state.watchedKeys,
                            // Full posters, natural aspect.
                            naturalAspect = item.type !=
                                ContentType.LIVE,
                        )
                    }
                    if (filtered.size > visibleCount) {
                        item(
                            span = {
                                androidx.compose.foundation.lazy.grid
                                    .GridItemSpan(maxLineSpan)
                            },
                            contentType = { "actorMore" },
                        ) {
                            GlassButton(
                                text = "Show more (" +
                                    "${filtered.size - visibleCount}" +
                                    " left)",
                                onClick = { visibleCount += 90 },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MyListScreen(
    vm: AppViewModel,
    state: UiState,
    onBack: () -> Unit,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onOpenActor: (CastMember) -> Unit = {},
) {
    // Groups always show in My List — even when the heart list is
    // empty — and group items resolve from the catalog, so a title
    // added to a group is visible whether or not it was hearted.
    val groups = state.favGroups.filter { it.profileId == state.activeProfileId }
    var selectedGroupId by remember(state.activeProfileId) {
        mutableStateOf<String?>(null)
    }
    val selectedGroup = groups.firstOrNull { it.id == selectedGroupId }
    val savedByKey = (state.favorites + state.watchlist)
        .filter { it.profileId == state.activeProfileId }
        .associateBy { "${it.type}_${it.itemId}" }
    // "All" = hearted titles + every group title (de-duplicated).
    // It previously read only the legacy watchlist (migrated into
    // favorites and cleared), so All looked empty while a group
    // showed its items.
    val shownKeys = if (selectedGroup == null) {
        CatalogQuery.myListAllKeys(savedByKey.keys.toList(), groups)
    } else {
        selectedGroup.itemKeys.distinct()
    }
    val shown: List<StreamItem> = shownKeys.mapNotNull { key ->
        val saved = savedByKey[key]
        val catalogItem = state.itemIndex[key]?.takeIf { item ->
            saved == null || CatalogReconcile.isExactCurrent(
                CatalogReconcile.ref(saved), item,
            )
        }
        val item = catalogItem ?: saved?.takeIf {
            state.itemIndex.isEmpty() || it.directUrl.isNotBlank()
        }?.let { entry ->
            StreamItem(
                id = entry.itemId, name = entry.name, icon = entry.icon,
                type = entry.type, ext = entry.ext, directUrl = entry.directUrl,
                categoryId = entry.categoryId, isAdult = entry.isAdult,
                canonicalId = entry.canonicalId,
                releaseDate = entry.releaseYear.takeIf { it > 0 }
                    ?.toString().orEmpty(),
            )
        }
        item?.takeIf {
            if (catalogItem != null) {
                Visibility.isVisible(it, adultHidden(state), hiddenKeys(state))
            } else if (saved != null) {
                Visibility.isRowVisible(
                    saved.type, saved.categoryId, saved.isAdult, saved.name,
                    adultHidden(state), hiddenKeys(state),
                )
            } else {
                Visibility.isVisible(it, adultHidden(state), hiddenKeys(state))
            }
        }
    }
    fun visibleGroupCount(group: com.neo.novastream.data.FavGroup): Int =
        group.itemKeys.distinct().count { key ->
            val saved = savedByKey[key]
            val catalogItem = state.itemIndex[key]?.takeIf { item ->
                saved == null || CatalogReconcile.isExactCurrent(
                    CatalogReconcile.ref(saved), item,
                )
            }
            when {
                catalogItem != null -> Visibility.isVisible(
                    catalogItem, adultHidden(state), hiddenKeys(state),
                )
                saved != null &&
                    (state.itemIndex.isEmpty() ||
                        saved.directUrl.isNotBlank()) ->
                    Visibility.isRowVisible(
                    saved.type, saved.categoryId, saved.isAdult, saved.name,
                    adultHidden(state), hiddenKeys(state),
                )
                else -> false
            }
        }
    // Sort/filter/pin (persisted in settings; pinned stay on top).
    val view = remember(
        shown, state.settings.myListSort, state.settings.myListFilter,
        state.settings.myListPinnedKeys, state.activeProfileId,
        state.watchedKeys, savedByKey,
    ) {
        MediumLater.myListView(
            items = shown,
            sort = state.settings.myListSort,
            filter = state.settings.myListFilter,
            pinnedKeys = state.settings.myListPinnedKeys,
            profileId = state.activeProfileId,
            addedAtByKey = savedByKey.mapValues { it.value.addedAt },
            watchedKeys = state.watchedKeys,
        )
    }
    val followedActors = remember(state.settings.followedActors) {
        MediumLater.decodeFollowed(state.settings.followedActors)
    }
    // Followed-actor alerts (B My List Badge): snapshot the
    // unseen alerts on entry so the section + badges show this
    // visit, then mark seen — opening My List is opening the
    // section, so badges clear for the next visit.
    val unseenAlerts = remember(state.activeProfileId) {
        MediumLater.unseenFollowedAlerts(
            state.settings.followedActorAlerts,
            state.activeProfileId,
        )
    }
    val alertCounts = remember(unseenAlerts) {
        unseenAlerts.groupingBy { it.personKey }.eachCount()
    }
    val alertItems = remember(unseenAlerts, state.itemIndex) {
        val seenIdentities = HashSet<String>()
        unseenAlerts.mapNotNull { alert ->
            val item = state.itemIndex[alert.itemKey]
                ?: return@mapNotNull null
            if (!Visibility.isVisible(
                    item, adultHidden(state), hiddenKeys(state),
                )
            ) return@mapNotNull null
            if (!seenIdentities.add(alert.identity)) {
                return@mapNotNull null
            }
            item
        }
    }
    LaunchedEffect(unseenAlerts) {
        if (unseenAlerts.isNotEmpty()) {
            vm.updateSettings {
                it.copy(
                    followedActorAlerts =
                        MediumLater.markFollowedAlertsSeen(
                            it.followedActorAlerts,
                            state.activeProfileId,
                        ),
                )
            }
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        OverlayHeader("My List", onBack)
        if (followedActors.isNotEmpty()) {
            Text(L10n.t("Following"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    followedActors,
                    key = { it.personKey },
                    contentType = { "followed" },
                ) { actor ->
                    val newCount = alertCounts[actor.personKey] ?: 0
                    NovaChip(
                        if (newCount > 0) {
                            "${actor.name} · $newCount NEW"
                        } else actor.name,
                        newCount > 0, neonGlow = true,
                    ) {
                        onOpenActor(
                            CastMember(actor.name, photoUrl = actor.photoUrl)
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (alertItems.isNotEmpty()) {
            Text(L10n.t("New from Following"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(6.dp))
            val alertsRowState =
                androidx.compose.foundation.lazy
                    .rememberLazyListState()
            ColourListEffect(
                "mylist|alerts",
                alertItems.map { "${it.type}|${it.id}" },
                64,
            )
            ColourListGeometryEffect(
                alertsRowState, alertItems.size,
            ) { _, layoutIndex ->
                ColourGeometryTarget(
                    "mylist|alerts", layoutIndex, 64,
                )
            }
            LazyRow(
                state = alertsRowState,
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(
                    alertItems,
                    key = { _, it -> "alert_${it.type}_${it.id}" },
                    contentType = { _, _ -> "followedAlert" },
                ) { colorIndex, item ->
                    ItemGridCard(
                        useArtRecord = true,
                        gridColumns = 64,
                        colorSession = "mylist|alerts",
                        colorIndex = colorIndex,
                        item = item,
                        isFavorite = "${item.type}_${item.id}" in
                            state.favoriteKeys,
                        onClick = { onOpenItem(item, alertItems) },
                        onToggleFavorite = {
                            vm.toggleFavorite(item)
                        },
                        watched = "${item.type}_${item.id}" in
                            state.watchedKeys,
                        badgeLabel = "NEW",
                        modifier = Modifier.width(118.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (groups.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    // selectedGroup (not the raw id): a deleted group
                    // falls back to All and the chip must show it.
                    NovaChip(L10n.t("All"), selectedGroup == null) {
                        selectedGroupId = null
                    }
                }
                items(groups, key = { it.id }, contentType = { "group" }) { group ->
                    NovaChip(
                        "${group.name} (${visibleGroupCount(group)})",
                        selectedGroupId == group.id,
                    ) {
                        selectedGroupId =
                            if (selectedGroupId == group.id) null else group.id
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        // Filter + sort chips (choices persist across launches).
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                listOf(
                    "all" to "All", "live" to "Live",
                    "movie" to "Movies", "series" to "Series",
                    "unwatched" to "Unwatched",
                ),
                key = { it.first },
                contentType = { "filter" },
            ) { (id, label) ->
                NovaChip(
                    label,
                    state.settings.myListFilter == id,
                ) {
                    vm.updateSettings { it.copy(myListFilter = id) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                listOf(
                    "added" to "Recently added", "name" to "A–Z",
                    "rating" to "Top rated", "year" to "Newest year",
                ),
                key = { it.first },
                contentType = { "sort" },
            ) { (id, label) ->
                NovaChip(
                    "Sort: $label",
                    state.settings.myListSort == id,
                ) {
                    vm.updateSettings { it.copy(myListSort = id) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (view.isEmpty()) {
            EmptyState(
                when {
                    shown.isNotEmpty() ->
                        "Nothing matches this filter in your list."
                    selectedGroup != null ->
                        "Nothing in \"${selectedGroup.name}\" yet."
                    else ->
                        "Your list is empty. Tap the heart on any " +
                            "title to add it."
                }
            )
            return@Column
        }
        val myListGridState = androidx.compose.foundation.lazy.grid
            .rememberLazyGridState()
        ReportGridScroll("mylist", myListGridState)
        ColourListEffect(
            "mylist|" + state.settings.myListSort +
                "|" + state.settings.myListFilter +
                "|" + state.settings.gridColumns,
            view.map { "${it.type}|${it.id}" },
            state.settings.gridColumns.coerceIn(2, 6),
        )
        ColourGridGeometryEffect(
            myListGridState,
            state.settings.myListSort to
                state.settings.myListFilter,
        ) { _, layoutIndex ->
            ColourGeometryTarget(
                "mylist|" + state.settings.myListSort +
                    "|" + state.settings.myListFilter +
                    "|" + state.settings.gridColumns,
                layoutIndex,
                state.settings.gridColumns.coerceIn(2, 6),
            )
        }
        LazyVerticalGrid(
            state = myListGridState,
            columns = GridCells.Fixed(state.settings.gridColumns.coerceIn(2, 6)),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            gridItemsIndexed(view, key = { _, it -> "${it.type}_${it.id}" }, contentType = { _, _ -> "card" }) { index, streamItem ->
                val pinned = MediumLater.pinnedKey(
                    state.activeProfileId, streamItem,
                ) in state.settings.myListPinnedKeys
                Column {
                    val onClick = remember(streamItem, view) {
                        { onOpenItem(streamItem, view) }
                    }
                    val onToggle = remember(streamItem) {
                        { vm.toggleFavorite(streamItem) }
                    }
                    ItemGridCard(
                        // Batch 3/6: My List record art.
                        useArtRecord = true,
                        index = index,
                        colorIndex = index,
                        colorSession = "mylist|" +
                            state.settings.myListSort + "|" +
                            state.settings.myListFilter +
                            "|" + state.settings.gridColumns,
                        gridColumns = state.settings.gridColumns.coerceIn(2, 6),
                        item = streamItem,
                        isFavorite = "${streamItem.type}_${streamItem.id}" in state.favoriteKeys,
                        onClick = onClick,
                        onToggleFavorite = onToggle,
                        watched = "${streamItem.type}_${streamItem.id}" in state.watchedKeys,
                    )
                    Spacer(Modifier.height(6.dp))
                    NovaChip(
                        label = if (pinned) "Pinned ✓" else "Pin to top",
                        selected = pinned,
                        modifier = Modifier.fillMaxWidth(),
                        fillWidth = true,
                    ) {
                        vm.updateSettings {
                            it.copy(
                                myListPinnedKeys =
                                    MediumLater.togglePinned(
                                        it.myListPinnedKeys,
                                        state.activeProfileId,
                                        streamItem,
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * TV guide (audit P2 integration): EpgGuide rows over a 6-hour
 * window — favorites / recent / all-live scopes, programme
 * search, now/next with progress, reminder toggle and
 * record-from-guide. Exact existing design: OverlayHeader,
 * GlassCard channel rows (PosterImage 72x44 as before),
 * NovaChip scopes, GlassButton actions, NovaDialog programme
 * sheet. Animation v2 untouched. Preview owed: Mohammed has
 * not seen this guide layout yet.
 *
 * EPG fetching stays bounded: only the visible page of
 * channels is fetched (30, Show more pages further), through
 * the ViewModel's cached/semaphore-capped fetchers (Stalker
 * profiles use the portal short-EPG instead).
 */
@Composable
fun TvGuideScreen(
    vm: AppViewModel,
    state: UiState,
    onBack: () -> Unit,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onPlay: (PlayRequest) -> Unit = {},
    onOpenMultiView: () -> Unit = {},
    onOpenRecordings: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var guideScope by remember { mutableStateOf("favorites") }
    var windowOffsetHours by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var visibleCount by remember(guideScope) {
        mutableIntStateOf(30)
    }
    var selected by remember {
        mutableStateOf<Pair<StreamItem, EpgProgram>?>(null)
    }
    val nowSec = remember(windowOffsetHours) {
        System.currentTimeMillis() / 1000
    }
    val windowStart = nowSec - 1800 + windowOffsetHours * 3600L
    val windowEnd = windowStart + 6 * 3600L

    val allLive = remember(
        state.catalog?.fetchedAt, state.activeProfileId,
        state.settings.parentalEnabled, state.adultUnlocked,
        state.hiddenCategories,
    ) { vm.visibleLiveChannels() }
    val channels = remember(
        guideScope, allLive, state.favorites,
        state.activeProfileId, state.itemIndex,
    ) {
        when (guideScope) {
            "recent" -> {
                val byId = allLive.associateBy { it.id }
                vm.recentLiveIds().mapNotNull { byId[it] }
            }
            "all" -> allLive
            else -> state.favorites
                .filter {
                    it.profileId == state.activeProfileId &&
                        it.type == ContentType.LIVE
                }
                .mapNotNull {
                    state.itemIndex["${it.type}_${it.itemId}"]
                }
                .filter {
                    Visibility.isVisible(
                        it, adultHidden(state), hiddenKeys(state),
                    )
                }
        }
    }
    val visibleChannels = channels.take(visibleCount)
    val profile = state.activeProfile
    val guideState by produceState<
        Pair<Map<String, List<EpgProgram>>, Set<String>>
        >(
        initialValue = emptyMap<String, List<EpgProgram>>() to
            emptySet(),
        visibleChannels.map { it.id },
        windowOffsetHours, profile?.id,
    ) {
        val result = mutableMapOf<String, List<EpgProgram>>()
        val loaded = mutableSetOf<String>()
        for (channel in visibleChannels) {
            val programs = runCatching {
                when {
                    profile?.type == ProfileType.STALKER ->
                        StalkerIntegration.shortEpg(
                            profile, channel,
                        )
                    windowOffsetHours == 0 ->
                        vm.fetchShortEpg(channel.id)
                    else -> vm.fetchFullEpg(channel.id)
                }
            }.getOrDefault(emptyList())
            result[EpgGuide.guideKey(channel)] = programs
            loaded += channel.id
            value = result.toMap() to loaded.toSet()
        }
    }
    val (programsByKey, loadedIds) = guideState
    val rows = remember(
        visibleChannels, programsByKey, windowStart, windowEnd,
    ) {
        EpgGuide.build(
            channels = visibleChannels,
            programsByKey = programsByKey,
            windowStartEpochSec = windowStart,
            windowEndEpochSec = windowEnd,
            nowEpochSec = nowSec,
        )
    }
    val hits = remember(rows, query, nowSec) {
        if (query.isBlank()) {
            emptyList()
        } else {
            EpgGuide.search(rows, query, nowSec)
        }
    }

    fun watch(channel: StreamItem) {
        scope.launch {
            val request = if (
                profile?.type == ProfileType.STALKER
            ) {
                runCatching {
                    StalkerIntegration.resolvePlayRequest(
                        profile, channel, channels,
                    )
                }.getOrNull()
            } else {
                vm.playRequestFor(channel, channels)
            }
            if (request != null) {
                onPlay(request)
            } else {
                NovaToast.makeText(
                    context,
                    "This channel could not be loaded.",
                    NovaToast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OverlayHeader("TV Guide", onBack)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (ConnectionBudget.showMultiView(
                    state.catalog?.account?.maxConnections
                        ?: state.homeAccount?.maxConnections,
                )
            ) {
                GlassButton(
                    text = "Multi-view",
                    icon = Icons.Filled.GridView,
                    small = true,
                    modifier = Modifier.weight(1f),
                    onClick = onOpenMultiView,
                )
            }
            GlassButton(
                text = "Recordings",
                icon = Icons.Filled.FiberManualRecord,
                small = true,
                modifier = Modifier.weight(1f),
                onClick = onOpenRecordings,
            )
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(L10n.t("Search programmes")) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(18.dp),
            colors = novaFieldColors(),
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            item {
                NovaChip(
                    label = "Favorites",
                    selected = guideScope == "favorites",
                    onClick = { guideScope = "favorites" },
                )
            }
            item {
                NovaChip(
                    label = "Recent",
                    selected = guideScope == "recent",
                    onClick = { guideScope = "recent" },
                )
            }
            item {
                NovaChip(
                    label = "All live",
                    selected = guideScope == "all",
                    onClick = { guideScope = "all" },
                )
            }
            item {
                NovaChip(
                    label = "Now",
                    selected = windowOffsetHours == 0,
                    onClick = { windowOffsetHours = 0 },
                )
            }
            item {
                NovaChip(
                    label = "Later",
                    selected = windowOffsetHours == 6,
                    onClick = { windowOffsetHours = 6 },
                )
            }
            item {
                NovaChip(
                    label = "Tomorrow",
                    selected = windowOffsetHours == 24,
                    onClick = { windowOffsetHours = 24 },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        when {
            channels.isEmpty() -> EmptyState(
                when (guideScope) {
                    "recent" -> "Channels you watch will " +
                        "appear here with their programme guide."
                    "all" -> "No live channels are available " +
                        "on this profile."
                    else -> "Favorite some live channels and " +
                        "their programme guide will appear here."
                },
                icon = Icons.Filled.LiveTv,
            )
            query.isNotBlank() -> {
                if (hits.isEmpty()) {
                    EmptyState(
                        "No programmes match \"$query\" in " +
                            "the loaded guide.",
                        icon = Icons.Filled.LiveTv,
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement =
                            Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(
                            hits,
                            key = {
                                "${it.channel.id}|" +
                                    "${it.program.start}|" +
                                    it.program.title
                            },
                            contentType = { "guideHit" },
                        ) { hit ->
                            GlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 20.dp,
                                onClick = {
                                    selected =
                                        hit.channel to hit.program
                                },
                            ) {
                                Column {
                                    Text(
                                        hit.program.title,
                                        style = MaterialTheme
                                            .typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow =
                                            TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${hit.channel.name} · " +
                                            "${formatEpochTime(hit.program.start)}–" +
                                            formatEpochTime(
                                                hit.program.end,
                                            ) +
                                            if (hit.isNow) {
                                                " · On now"
                                            } else {
                                                ""
                                            },
                                        style = MaterialTheme
                                            .typography.bodySmall,
                                        color = MaterialTheme
                                            .colorScheme
                                            .onSurfaceVariant,
                                        maxLines = 1,
                                        overflow =
                                            TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(
                    rows, key = { it.channel.id },
                    contentType = { "guideRow" },
                ) { row ->
                    val channel = row.channel
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 20.dp,
                    ) {
                        Column {
                            Row(
                                verticalAlignment =
                                    Alignment.CenterVertically,
                                modifier = Modifier.clickable {
                                    onOpenItem(channel, channels)
                                },
                            ) {
                                PosterImage(
                                    url = channel.icon,
                                    type = ContentType.LIVE,
                                    title = channel.name,
                                    fitLogo = true,
                                    modifier = Modifier
                                        .size(
                                            width = 72.dp,
                                            height = 44.dp,
                                        )
                                        .clip(
                                            RoundedCornerShape(10.dp),
                                        ),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        channel.name,
                                        color = MaterialTheme
                                            .colorScheme.onSurface,
                                        style = MaterialTheme
                                            .typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow =
                                            TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        when {
                                            channel.id !in
                                                loadedIds ->
                                                "Loading guide…"
                                            row.nowProgram != null ->
                                                "Now: " +
                                                    row.nowProgram!!
                                                        .title
                                            row.nextProgram !=
                                                null ->
                                                "Next: " +
                                                    row.nextProgram!!
                                                        .title
                                            else ->
                                                "No guide data " +
                                                    "for this channel."
                                        },
                                        style = MaterialTheme
                                            .typography.bodySmall,
                                        color = MaterialTheme
                                            .colorScheme
                                            .onSurfaceVariant,
                                        maxLines = 1,
                                        overflow =
                                            TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    onClick = { watch(channel) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.PlayArrow,
                                        contentDescription =
                                            L10n.t("Watch"),
                                        tint = NovaColors.Magenta,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            if (channel.id in loadedIds &&
                                row.cells.any { !it.isGap }
                            ) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(
                                            rememberScrollState(),
                                        ),
                                    horizontalArrangement =
                                        Arrangement.spacedBy(8.dp),
                                ) {
                                    row.cells.forEach { cell ->
                                        GuideCell(
                                            cell = cell,
                                            onClick = {
                                                cell.program?.let {
                                                    selected =
                                                        channel to it
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (visibleCount < channels.size) {
                    item(contentType = { "guideMore" }) {
                        GlassButton(
                            text = "Show more channels",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { visibleCount += 30 },
                        )
                    }
                }
            }
        }
    }

    selected?.let { (channel, program) ->
        GuideProgramDialog(
            vm = vm,
            state = state,
            channel = channel,
            program = program,
            onDismiss = { selected = null },
            onWatch = {
                selected = null
                watch(channel)
            },
        )
    }
}

@Composable
private fun GuideCell(
    cell: EpgGuide.Cell,
    onClick: () -> Unit,
) {
    val widthDp = ((cell.durationSec / 60) * 2)
        .toInt().coerceIn(84, 320).dp
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .width(widthDp)
            .clip(shape)
            .background(
                MaterialTheme.colorScheme.surfaceVariant
                    .copy(alpha = 0.55f),
            )
            .border(
                width = if (cell.isNow && !cell.isGap) {
                    1.5.dp
                } else {
                    1.dp
                },
                color = if (cell.isNow && !cell.isGap) {
                    NovaColors.Magenta
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = shape,
            )
            .clickable(enabled = !cell.isGap) { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            cell.program?.title ?: "No guide data",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (cell.isNow) {
                FontWeight.Bold
            } else {
                FontWeight.SemiBold
            },
            color = if (cell.isGap) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn(min = 40.dp),
        )
        Text(
            "${formatEpochTime(cell.startEpochSec)}–" +
                formatEpochTime(cell.endEpochSec),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        if (cell.isNow && !cell.isGap) {
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        MaterialTheme.colorScheme.outlineVariant,
                    ),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(cell.progress.coerceIn(0f, 1f))
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(NovaColors.accentGradient),
                )
            }
        }
    }
}

@Composable
private fun GuideProgramDialog(
    vm: AppViewModel,
    state: UiState,
    channel: StreamItem,
    program: EpgProgram,
    onDismiss: () -> Unit,
    onWatch: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var weekly by remember(program.start, channel.id) {
        mutableStateOf(false)
    }
    val nowMs = System.currentTimeMillis()
    val existingReminder = state.reminders.firstOrNull {
        it.profileId == state.activeProfileId &&
            it.channelId == channel.id &&
            it.startEpochSec == program.start
    }
    val canRemind = existingReminder != null ||
        EpgGuide.reminderFor(
            state.activeProfileId, channel, program, nowMs,
        ) != null
    val canRecord = program.end * 1000 > nowMs
    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.LiveTv,
        title = program.title,
        subtitle = "${channel.name} · " +
            "${formatEpochTime(program.start)}–" +
            formatEpochTime(program.end),
        buttons = {
            GlassButton(
                text = "Close", onClick = onDismiss,
                modifier = Modifier.weight(1f), compact = true,
            )
            GradientButton(
                text = "Watch",
                icon = Icons.Filled.PlayArrow,
                fitText = true,
                modifier = Modifier.weight(1.15f),
                onClick = onWatch,
            )
        },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (program.description.isNotBlank()) {
                NovaDialogText(program.description)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NovaChip(
                    label = "Once",
                    selected = !weekly,
                    onClick = { weekly = false },
                )
                NovaChip(
                    label = "Weekly",
                    selected = weekly,
                    onClick = { weekly = true },
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassButton(
                    text = if (existingReminder != null) {
                        "Reminder set"
                    } else {
                        "Remind me"
                    },
                    icon = Icons.Filled.Notifications,
                    small = true,
                    enabled = canRemind,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (existingReminder != null) {
                            vm.removeReminder(existingReminder)
                            NovaToast.makeText(
                                context, "Reminder removed",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        } else if (
                            vm.addReminder(channel, program)
                        ) {
                            NovaToast.makeText(
                                context,
                                "Reminder set for " +
                                    program.title,
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        } else {
                            NovaToast.makeText(
                                context,
                                "Too late for a reminder",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
                GlassButton(
                    text = "Record",
                    icon = Icons.Filled.FiberManualRecord,
                    small = true,
                    enabled = canRecord,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            val weekday = java.time.Instant
                                .ofEpochSecond(program.start)
                                .atZone(
                                    java.time.ZoneId
                                        .systemDefault(),
                                ).dayOfWeek
                            val rule = RecordingRule.fromProgram(
                                id = RecordingEngine.ruleIdFor(
                                    state.activeProfileId,
                                    channel.id, program.start,
                                ),
                                profileId =
                                    state.activeProfileId,
                                channel = channel,
                                program = program,
                                weeklyDaysMask = if (weekly) {
                                    RecordingRule.dayBit(weekday)
                                } else {
                                    0
                                },
                                createdAtMs =
                                    System.currentTimeMillis(),
                            )
                            val refusal =
                                RecordingEngine.scheduleRule(
                                    context, rule,
                                    maxConcurrent = state.catalog
                                        ?.account
                                        ?.maxConnections
                                        ?: state.homeAccount
                                            ?.maxConnections
                                        ?: 1,
                                )
                            NovaToast.makeText(
                                context,
                                refusal
                                    ?: "Recording scheduled",
                                NovaToast.LENGTH_SHORT,
                            ).show()
                            if (refusal == null) onDismiss()
                        }
                    },
                )
            }
        }
    }
}


/** App lock gate: PIN, plus biometric when the device offers it. */
@Composable
fun AppLockScreen(vm: AppViewModel, onUnlocked: () -> Unit) {
    // FLAG_SECURE while locked (integration K).
    SecureWindowEffect(true)
    val context = LocalContext.current
    var showPin by remember { mutableStateOf(false) }
    val biometricAvailable = remember {
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }
    fun promptBiometric() {
        val activity = context as? FragmentActivity ?: return
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult,
                ) {
                    onUnlocked()
                }
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Streamora")
                .setNegativeButtonText(L10n.t("Use PIN"))
                .build()
        )
    }
    LaunchedEffect(Unit) {
        if (biometricAvailable) promptBiometric()
    }
    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            NovaLogo(size = 88.dp)
            Spacer(Modifier.height(20.dp))
            Icon(
                Icons.Filled.Lock, null,
                tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(30.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text(L10n.t("Streamora is locked"),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(28.dp))
            GradientButton(text = "Enter PIN", onClick = { showPin = true })
            if (biometricAvailable) {
                Spacer(Modifier.height(14.dp))
                GlassButton(
                    text = "Use fingerprint / face",
                    icon = Icons.Filled.Fingerprint,
                    onClick = { promptBiometric() },
                )
            }
        }
    }
    if (showPin) {
        PinDialog(
            title = "Enter app PIN",
            onDismiss = { showPin = false },
            onSubmit = { pin ->
                val ok = vm.tryAppLock(pin)
                if (ok) {
                    showPin = false
                    onUnlocked()
                }
                ok
            },
            lockMessage = { vm.appLockPinLockMessage() },
        )
    }
}

/** Create / rename / delete favorite groups; optionally assign [item]. */
@Composable
fun FavGroupsDialog(
    vm: AppViewModel,
    favGroups: List<com.neo.novastream.data.FavGroup>,
    activeProfileId: String,
    item: StreamItem?,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    var renamingId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    val groups = favGroups.filter { it.profileId == activeProfileId }
    NovaDialog(
        onDismissRequest = onDismiss,
        icon = Icons.Filled.Favorite,
        title = if (item != null) "Add to group" else "Favorite groups",
        subtitle = "My List groups",
        buttons = {
            GradientButton(
                text = L10n.t("Done"), fitText = true, onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
        },
    ) {
            // Scrollable: many groups pushed Create/Done off-screen.
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (groups.isEmpty()) {
                    Text(L10n.t("No groups yet. Create one below."))
                }
                groups.forEach { group ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f))
                            .border(
                                1.dp, NovaColors.glassBorderSoft,
                                RoundedCornerShape(16.dp),
                            )
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        if (renamingId == group.id) {
                            OutlinedTextField(
                                value = renameText,
                                onValueChange = { renameText = it },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                colors = novaFieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                            GlassIconButton(
                                icon = Icons.Filled.Check,
                                contentDescription = L10n.t("Save group name"),
                                onClick = {
                                    vm.renameFavGroup(group.id, renameText)
                                    renamingId = null
                                },
                            )
                        } else {
                            val inGroup = item != null &&
                                "${item.type}_${item.id}" in group.itemKeys
                            Text(
                                group.name +
                                    " (${group.itemKeys.distinct().size})" +
                                    if (inGroup) "  ✓" else "",
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable(enabled = item != null) {
                                        if (item != null) vm.toggleItemInGroup(group.id, item)
                                    }
                                    .padding(vertical = 8.dp),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            IconButton(onClick = {
                                renamingId = group.id
                                renameText = group.name
                            }) {
                                Icon(Icons.Filled.Edit, contentDescription = L10n.t("Rename group"))
                            }
                            IconButton(onClick = { vm.deleteFavGroup(group.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = L10n.t("Delete group"))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(L10n.t("New group name")) },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        colors = novaFieldColors(),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    GradientButton(
                        text = "Create",
                        icon = Icons.Filled.Add,
                        fitText = true,
                        enabled = newName.isNotBlank(),
                        onClick = {
                            vm.createFavGroup(newName)
                            newName = ""
                        },
                    )
                }
            }
    }
}


/** Kids mode: only favorites, exit behind the parental PIN. */
@Composable
fun KidsScreen(
    vm: AppViewModel,
    state: UiState,
    onOpenItem: (StreamItem, List<StreamItem>) -> Unit,
    onPlay: (com.neo.novastream.data.PlayRequest) -> Unit,
    onExitKids: () -> Unit,
) {
    var showPin by remember { mutableStateOf(false) }
    val favorites = Visibility.visibleFavorites(
        state.favorites, state.activeProfileId, state.itemIndex,
        hideAdult = true, hiddenKeys = hiddenKeys(state),
    )
    Box(modifier = Modifier.fillMaxSize()) {
        AmbientBackdrop(modifier = Modifier.fillMaxSize())
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NovaLogo(size = 44.dp)
                Spacer(Modifier.width(12.dp))
                Text(L10n.t("Kids"),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f),
                )
                GlassButton(text = "Exit kids mode", onClick = { showPin = true })
            }
            if (favorites.isEmpty()) {
                EmptyState("No favorites yet. A grown-up can add favorites, then they will show here.")
            } else {
                val kidsGridState = androidx.compose.foundation.lazy.grid
                    .rememberLazyGridState()
                ReportGridScroll("kids", kidsGridState)
                ColourListEffect(
                    "kids|3",
                    favorites.map {
                        "${it.type}|${it.itemId}"
                    },
                    3,
                )
                ColourGridGeometryEffect(
                    kidsGridState, favorites.size,
                ) { _, layoutIndex ->
                    ColourGeometryTarget(
                        "kids|3", layoutIndex, 3,
                    )
                }
                LazyVerticalGrid(
                    state = kidsGridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    gridItemsIndexed(favorites, key = { _, it -> "${it.type}_${it.itemId}" }, contentType = { _, _ -> "card" }) { colorIndex, fav ->
                        val streamItem = state.itemIndex["${fav.type}_${fav.itemId}"]
                            ?: StreamItem(
                                id = fav.itemId, name = fav.name, icon = fav.icon,
                                type = fav.type, ext = fav.ext, directUrl = fav.directUrl,
                            )
                        ItemGridCard(
                            item = streamItem,
                            colorIndex = colorIndex,
                            gridColumns = 3,
                            colorSession = "kids|3",
                            isFavorite = true,
                            onClick = {
                                if (streamItem.type == ContentType.SERIES) {
                                    onOpenItem(streamItem, emptyList())
                                } else {
                                    vm.playItem(streamItem, emptyList(), onPlay = onPlay)
                                }
                            },
                            onToggleFavorite = { },
                            showFavorite = false,
                        )
                    }
                }
            }
        }
    }
    if (showPin) {
        PinDialog(
            title = "Enter parental PIN to exit kids mode",
            onDismiss = { showPin = false },
            onSubmit = { pin ->
                val ok = vm.tryUnlockAdult(pin)
                if (ok) {
                    showPin = false
                    onExitKids()
                }
                ok
            },
            lockMessage = { vm.parentalPinLockMessage() },
        )
    }
}

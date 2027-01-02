package com.neo.novastream.ui

import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.FavGroup
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.HiddenCategory
import com.neo.novastream.data.Profile
import com.neo.novastream.data.SmartCollections
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TasteSignal
import com.neo.novastream.data.ViewerProfile

/**
 * Per-screen state slices (v1.2.212, audit batch 2).
 *
 * [UiState] stays the single source of truth; each slice is a
 * pure projection of exactly the fields one screen reads.
 * AppViewModel exposes them as StateFlows with
 * distinctUntilChanged, and the browse/search/detail/settings
 * hosts collect only their slice, so an unrelated UiState
 * update (search history, reminders, hero rows, …) no longer
 * recomposes those screens. Slice equality is field equality:
 * unchanged lists/maps/sets keep their identity from UiState,
 * so the comparison is reference-fast in the common case.
 *
 * Fields a screen needs only as a count/timestamp are projected
 * as such (settings favoritesCount/catalogFetchedAt) so a
 * favorites/catalog-object swap that does not change what
 * Settings shows does not recompose it either.
 */

/**
 * Root projection (v1.2.227 audit B): exactly what NovaApp
 * itself reads — gates, section/profile identity, catalog
 * generation, refresh prompt/updating, taste/hidden inputs
 * for browse prewarm, favorite keys for the kids boundary.
 * Root previously collected the full UiState, so every
 * unrelated update (search history, reminders, hero rows,
 * versions…) recomposed the whole app shell during cold
 * scroll. Screens that still take UiState (Profiles, Kids,
 * My List, TV Guide, catalog loading) collect it in their
 * own hosts, only while shown. Favorites project as keys:
 * root only membership-tests them.
 */
@androidx.compose.runtime.Immutable
class RootSlice(
    val ready: Boolean = false,
    val showLoadingScreen: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String = "",
    val viewerProfiles: List<ViewerProfile> = emptyList(),
    val activeViewerId: String = "",
    val catalog: Catalog? = null,
    val adultUnlocked: Boolean = false,
    val favoriteKeys: Set<String> = emptySet(),
    val hiddenCategories: List<HiddenCategory> = emptyList(),
    val tasteByKey: Map<String, TasteSignal> = emptyMap(),
    val catalogUpdating: Boolean = false,
    val catalogRefreshPrompt: Boolean = false,
    val catalogDiff: Discovery.CatalogDiff = Discovery.CatalogDiff(),
) {
    override fun equals(other: Any?): Boolean =
        other is RootSlice && sameAs(other)
    override fun hashCode(): Int =
        ready.hashCode() * 31 + showLoadingScreen.hashCode() * 31 +
            settings.hashCode() * 31 +
            System.identityHashCode(profiles) * 31 +
            activeProfileId.hashCode() * 31 +
            System.identityHashCode(viewerProfiles) * 31 +
            activeViewerId.hashCode() * 31 +
            System.identityHashCode(catalog) * 31 +
            adultUnlocked.hashCode() * 31 +
            System.identityHashCode(favoriteKeys) * 31 +
            System.identityHashCode(hiddenCategories) * 31 +
            System.identityHashCode(tasteByKey) * 31 +
            catalogUpdating.hashCode() * 31 +
            catalogRefreshPrompt.hashCode() * 31 +
            System.identityHashCode(catalogDiff)

    val activeViewer: ViewerProfile?
        get() = viewerProfiles.firstOrNull { it.id == activeViewerId }
}

@androidx.compose.runtime.Immutable
class HomeSlice(
    val activeProfileId: String = "",
    val activeViewerId: String = "",
    val profiles: List<Profile> = emptyList(),
    val viewerProfiles: List<ViewerProfile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val catalog: Catalog? = null,
    val catalogLoading: Boolean = false,
    val catalogError: String? = null,
    val adultUnlocked: Boolean = false,
    val favoriteKeys: Set<String> = emptySet(),
    val favorites: List<FavItem> = emptyList(),
    val watchlist: List<FavItem> = emptyList(),
    val watchlistKeys: Set<String> = emptySet(),
    val favGroups: List<FavGroup> = emptyList(),
    val hiddenCategories: List<HiddenCategory> = emptyList(),
    val watchedKeys: Set<String> = emptySet(),
    val heroItems: List<StreamItem> = emptyList(),
    val heroProfileId: String = "",
    val homeAccount: com.neo.novastream.data.AccountInfo? = null,
    val itemIndex: Map<String, StreamItem> = emptyMap(),
    val recentlyAdded: List<StreamItem> = emptyList(),
    val topRated: List<StreamItem> = emptyList(),
    val spotlightTitle: String = "",
    val spotlightItems: List<StreamItem> = emptyList(),
    val smartCollections: List<SmartCollections.Collection> = emptyList(),
    val smartCollectionsKey: String = "",
    val homeDiscovery: Discovery.HomeDiscovery =
        Discovery.HomeDiscovery(),
    val derivedReady: Boolean = false,
    val serverNotice: String? = null,
    val visibleCounts: Triple<Int, Int, Int> = Triple(0, 0, 0),
    val tasteSignals: List<com.neo.novastream.data.TasteEntry> = emptyList(),
    val tasteByKey: Map<String, TasteSignal> = emptyMap(),
    val catalogDiff: Discovery.CatalogDiff = Discovery.CatalogDiff(),
    val versionsByItemKey: Map<String, List<StreamItem>> = emptyMap(),
    val newEpisodeIds: Map<String, Set<String>> = emptyMap(),
) {
    override fun equals(other: Any?): Boolean =
        other is HomeSlice && sameAs(other)
    override fun hashCode(): Int =
        activeProfileId.hashCode() * 31 + activeViewerId.hashCode() * 31 + System.identityHashCode(profiles) * 31 + System.identityHashCode(viewerProfiles) * 31 + settings.hashCode() * 31 + System.identityHashCode(catalog) * 31 + catalogLoading.hashCode() * 31 + catalogError.hashCode() * 31 + adultUnlocked.hashCode() * 31 + System.identityHashCode(favoriteKeys) * 31 + System.identityHashCode(favorites) * 31 + System.identityHashCode(watchlist) * 31 + System.identityHashCode(watchlistKeys) * 31 + System.identityHashCode(favGroups) * 31 + System.identityHashCode(hiddenCategories) * 31 + System.identityHashCode(watchedKeys) * 31 + System.identityHashCode(heroItems) * 31 + heroProfileId.hashCode() * 31 + System.identityHashCode(homeAccount) * 31 + System.identityHashCode(itemIndex) * 31 + System.identityHashCode(recentlyAdded) * 31 + System.identityHashCode(topRated) * 31 + spotlightTitle.hashCode() * 31 + System.identityHashCode(spotlightItems) * 31 + System.identityHashCode(smartCollections) * 31 + smartCollectionsKey.hashCode() * 31 + System.identityHashCode(homeDiscovery) * 31 + derivedReady.hashCode() * 31 + serverNotice.hashCode() * 31 + visibleCounts.hashCode() * 31 + System.identityHashCode(tasteSignals) * 31 + System.identityHashCode(tasteByKey) * 31 + System.identityHashCode(catalogDiff) * 31 + System.identityHashCode(versionsByItemKey) * 31 + System.identityHashCode(newEpisodeIds)

    val activeProfile: Profile?
        get() = profiles.firstOrNull { it.id == activeProfileId }
    val activeViewer: ViewerProfile?
        get() = viewerProfiles.firstOrNull { it.id == activeViewerId }
}

@androidx.compose.runtime.Immutable
class BrowseSlice(
    val catalog: Catalog? = null,
    val settings: AppSettings = AppSettings(),
    val adultUnlocked: Boolean = false,
    val activeViewer: ViewerProfile? = null,
    val catalogLoading: Boolean = false,
    val catalogError: String? = null,
    val hiddenCategories: List<HiddenCategory> = emptyList(),
    val activeProfileId: String = "",
    val activeViewerId: String = "",
    val favoriteKeys: Set<String> = emptySet(),
    val watchedKeys: Set<String> = emptySet(),
    val tasteByKey: Map<String, TasteSignal> = emptyMap(),
    val versionsByItemKey: Map<String, List<StreamItem>> = emptyMap(),
    val catalogDiff: Discovery.CatalogDiff = Discovery.CatalogDiff(),
    val newEpisodeIds: Map<String, Set<String>> = emptyMap(),
) {
    override fun equals(other: Any?): Boolean =
        other is BrowseSlice && sameAs(other)
    override fun hashCode(): Int =
        System.identityHashCode(catalog) * 31 + settings.hashCode() * 31 + adultUnlocked.hashCode() * 31 + System.identityHashCode(activeViewer) * 31 + catalogLoading.hashCode() * 31 + catalogError.hashCode() * 31 + System.identityHashCode(hiddenCategories) * 31 + activeProfileId.hashCode() * 31 + activeViewerId.hashCode() * 31 + System.identityHashCode(favoriteKeys) * 31 + System.identityHashCode(watchedKeys) * 31 + System.identityHashCode(tasteByKey) * 31 + System.identityHashCode(versionsByItemKey) * 31 + System.identityHashCode(catalogDiff) * 31 + System.identityHashCode(newEpisodeIds)
}


@androidx.compose.runtime.Immutable
class SearchSlice(
    val catalog: Catalog? = null,
    val settings: AppSettings = AppSettings(),
    val adultUnlocked: Boolean = false,
    val activeViewer: ViewerProfile? = null,
    val searchHistory: List<String> = emptyList(),
    val heroItems: List<StreamItem> = emptyList(),
    val topRated: List<StreamItem> = emptyList(),
    val recentlyAdded: List<StreamItem> = emptyList(),
    val hiddenCategories: List<HiddenCategory> = emptyList(),
    val activeProfileId: String = "",
    val titleIndex: CatalogQuery.TitleIndex? = null,
    val favoriteKeys: Set<String> = emptySet(),
    val watchedKeys: Set<String> = emptySet(),
) {
    override fun equals(other: Any?): Boolean =
        other is SearchSlice && sameAs(other)
    override fun hashCode(): Int =
        System.identityHashCode(catalog) * 31 + settings.hashCode() * 31 + adultUnlocked.hashCode() * 31 + System.identityHashCode(activeViewer) * 31 + System.identityHashCode(searchHistory) * 31 + System.identityHashCode(heroItems) * 31 + System.identityHashCode(topRated) * 31 + System.identityHashCode(recentlyAdded) * 31 + System.identityHashCode(hiddenCategories) * 31 + activeProfileId.hashCode() * 31 + System.identityHashCode(titleIndex) * 31 + System.identityHashCode(favoriteKeys) * 31 + System.identityHashCode(watchedKeys)
}


@androidx.compose.runtime.Immutable
class DetailSlice(
    val activeProfileId: String = "",
    val catalog: Catalog? = null,
    val tasteByKey: Map<String, TasteSignal> = emptyMap(),
    val newEpisodeIds: Map<String, Set<String>> = emptyMap(),
    val catalogDiff: Discovery.CatalogDiff = Discovery.CatalogDiff(),
    val versionsByItemKey: Map<String, List<StreamItem>> = emptyMap(),
    val favoriteKeys: Set<String> = emptySet(),
    val watchedKeys: Set<String> = emptySet(),
    val favGroups: List<FavGroup> = emptyList(),
) {
    override fun equals(other: Any?): Boolean =
        other is DetailSlice && sameAs(other)
    override fun hashCode(): Int =
        activeProfileId.hashCode() * 31 + System.identityHashCode(catalog) * 31 + System.identityHashCode(tasteByKey) * 31 + System.identityHashCode(newEpisodeIds) * 31 + System.identityHashCode(catalogDiff) * 31 + System.identityHashCode(versionsByItemKey) * 31 + System.identityHashCode(favoriteKeys) * 31 + System.identityHashCode(watchedKeys) * 31 + System.identityHashCode(favGroups)
}


@androidx.compose.runtime.Immutable
class SettingsSlice(
    val settings: AppSettings = AppSettings(),
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String = "",
    val viewerProfiles: List<ViewerProfile> = emptyList(),
    val activeViewerId: String = "",
    val adultUnlocked: Boolean = false,
    val catalogFetchedAt: Long = 0L,
    val favoritesCount: Int = 0,
) {
    override fun equals(other: Any?): Boolean =
        other is SettingsSlice && sameAs(other)
    override fun hashCode(): Int =
        settings.hashCode() * 31 + System.identityHashCode(profiles) * 31 + activeProfileId.hashCode() * 31 + System.identityHashCode(viewerProfiles) * 31 + activeViewerId.hashCode() * 31 + adultUnlocked.hashCode() * 31 + catalogFetchedAt.hashCode() * 31 + favoritesCount.hashCode()

    val activeProfile: Profile?
        get() = profiles.firstOrNull { it.id == activeProfileId }
    val activeViewer: ViewerProfile?
        get() = viewerProfiles.firstOrNull { it.id == activeViewerId }
}

/**
 * Player reads only settings from UiState today (PlayerScreen
 * already takes AppSettings, never UiState); the slice exists
 * so playback-adjacent UI can collect the same projection
 * without subscribing to the whole root state.
 */
data class PlayerSlice(
    val settings: AppSettings = AppSettings(),
    val adultUnlocked: Boolean = false,
    val activeProfileId: String = "",
)

@androidx.compose.runtime.Immutable
class DownloadsSlice(
    val activeProfileId: String = "",
    val activeViewerId: String = "",
    val viewerProfiles: List<ViewerProfile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val adultUnlocked: Boolean = false,
    val hiddenCategories: List<HiddenCategory> = emptyList(),
    val itemIndex: Map<String, StreamItem> = emptyMap(),
) {
    override fun equals(other: Any?): Boolean =
        other is DownloadsSlice && sameAs(other)
    override fun hashCode(): Int =
        activeProfileId.hashCode() * 31 + activeViewerId.hashCode() * 31 + System.identityHashCode(viewerProfiles) * 31 + settings.hashCode() * 31 + adultUnlocked.hashCode() * 31 + System.identityHashCode(hiddenCategories) * 31 + System.identityHashCode(itemIndex)

    val activeViewer: ViewerProfile?
        get() = viewerProfiles.firstOrNull { it.id == activeViewerId }
}

// Identity distinct (v1.2.222): UiState updates immutably, so
// reference change == content change for catalog/collections/
// maps. Plain data-class equals deep-walked ~60k StreamItems
// per slice on Main at every catalog publish (cold-scroll
// hitch). Primitives/strings/settings compare by value.

fun RootSlice.sameAs(other: RootSlice): Boolean =
    ready == other.ready &&
    showLoadingScreen == other.showLoadingScreen &&
    settings == other.settings &&
    profiles === other.profiles &&
    activeProfileId == other.activeProfileId &&
    viewerProfiles === other.viewerProfiles &&
    activeViewerId == other.activeViewerId &&
    catalog === other.catalog &&
    adultUnlocked == other.adultUnlocked &&
    favoriteKeys === other.favoriteKeys &&
    hiddenCategories === other.hiddenCategories &&
    tasteByKey === other.tasteByKey &&
    catalogUpdating == other.catalogUpdating &&
    catalogRefreshPrompt == other.catalogRefreshPrompt &&
    catalogDiff === other.catalogDiff

fun HomeSlice.sameAs(other: HomeSlice): Boolean =
    activeProfileId == other.activeProfileId &&
    activeViewerId == other.activeViewerId &&
    profiles === other.profiles &&
    viewerProfiles === other.viewerProfiles &&
    settings == other.settings &&
    catalog === other.catalog &&
    catalogLoading == other.catalogLoading &&
    catalogError == other.catalogError &&
    adultUnlocked == other.adultUnlocked &&
    favoriteKeys === other.favoriteKeys &&
    favorites === other.favorites &&
    watchlist === other.watchlist &&
    watchlistKeys === other.watchlistKeys &&
    favGroups === other.favGroups &&
    hiddenCategories === other.hiddenCategories &&
    watchedKeys === other.watchedKeys &&
    heroItems === other.heroItems &&
    heroProfileId == other.heroProfileId &&
    homeAccount === other.homeAccount &&
    itemIndex === other.itemIndex &&
    recentlyAdded === other.recentlyAdded &&
    topRated === other.topRated &&
    spotlightTitle == other.spotlightTitle &&
    spotlightItems === other.spotlightItems &&
    smartCollections === other.smartCollections &&
    smartCollectionsKey == other.smartCollectionsKey &&
    homeDiscovery === other.homeDiscovery &&
    derivedReady == other.derivedReady &&
    serverNotice == other.serverNotice &&
    visibleCounts == other.visibleCounts &&
    tasteSignals === other.tasteSignals &&
    tasteByKey === other.tasteByKey &&
    catalogDiff === other.catalogDiff &&
    versionsByItemKey === other.versionsByItemKey &&
    newEpisodeIds === other.newEpisodeIds

fun BrowseSlice.sameAs(other: BrowseSlice): Boolean =
    catalog === other.catalog &&
    settings == other.settings &&
    adultUnlocked == other.adultUnlocked &&
    activeViewer === other.activeViewer &&
    catalogLoading == other.catalogLoading &&
    catalogError == other.catalogError &&
    hiddenCategories === other.hiddenCategories &&
    activeProfileId == other.activeProfileId &&
    activeViewerId == other.activeViewerId &&
    favoriteKeys === other.favoriteKeys &&
    watchedKeys === other.watchedKeys &&
    tasteByKey === other.tasteByKey &&
    versionsByItemKey === other.versionsByItemKey &&
    catalogDiff === other.catalogDiff &&
    newEpisodeIds === other.newEpisodeIds

fun SearchSlice.sameAs(other: SearchSlice): Boolean =
    catalog === other.catalog &&
    settings == other.settings &&
    adultUnlocked == other.adultUnlocked &&
    activeViewer === other.activeViewer &&
    searchHistory === other.searchHistory &&
    heroItems === other.heroItems &&
    topRated === other.topRated &&
    recentlyAdded === other.recentlyAdded &&
    hiddenCategories === other.hiddenCategories &&
    activeProfileId == other.activeProfileId &&
    titleIndex === other.titleIndex &&
    favoriteKeys === other.favoriteKeys &&
    watchedKeys === other.watchedKeys

fun DetailSlice.sameAs(other: DetailSlice): Boolean =
    activeProfileId == other.activeProfileId &&
    catalog === other.catalog &&
    tasteByKey === other.tasteByKey &&
    newEpisodeIds === other.newEpisodeIds &&
    catalogDiff === other.catalogDiff &&
    versionsByItemKey === other.versionsByItemKey &&
    favoriteKeys === other.favoriteKeys &&
    watchedKeys === other.watchedKeys &&
    favGroups === other.favGroups

fun SettingsSlice.sameAs(other: SettingsSlice): Boolean =
    settings == other.settings &&
    profiles === other.profiles &&
    activeProfileId == other.activeProfileId &&
    viewerProfiles === other.viewerProfiles &&
    activeViewerId == other.activeViewerId &&
    adultUnlocked == other.adultUnlocked &&
    catalogFetchedAt == other.catalogFetchedAt &&
    favoritesCount == other.favoritesCount

fun DownloadsSlice.sameAs(other: DownloadsSlice): Boolean =
    activeProfileId == other.activeProfileId &&
    activeViewerId == other.activeViewerId &&
    viewerProfiles === other.viewerProfiles &&
    settings == other.settings &&
    adultUnlocked == other.adultUnlocked &&
    hiddenCategories === other.hiddenCategories &&
    itemIndex === other.itemIndex

fun UiState.toRootSlice(): RootSlice = RootSlice(
    ready = ready,
    showLoadingScreen = showLoadingScreen,
    settings = settings,
    profiles = profiles,
    activeProfileId = activeProfileId,
    viewerProfiles = viewerProfiles,
    activeViewerId = activeViewerId,
    catalog = catalog,
    adultUnlocked = adultUnlocked,
    favoriteKeys = favoriteKeys,
    hiddenCategories = hiddenCategories,
    tasteByKey = tasteByKey,
    catalogUpdating = catalogUpdating,
    catalogRefreshPrompt = catalogRefreshPrompt,
    catalogDiff = catalogDiff,
)

fun UiState.toDownloadsSlice(): DownloadsSlice = DownloadsSlice(
    activeProfileId = activeProfileId,
    activeViewerId = activeViewerId,
    viewerProfiles = viewerProfiles,
    settings = settings,
    adultUnlocked = adultUnlocked,
    hiddenCategories = hiddenCategories,
    itemIndex = itemIndex,
)

fun UiState.toHomeSlice(): HomeSlice = HomeSlice(
    activeProfileId = activeProfileId,
    activeViewerId = activeViewerId,
    profiles = profiles,
    viewerProfiles = viewerProfiles,
    settings = settings,
    catalog = catalog,
    catalogLoading = catalogLoading,
    catalogError = catalogError,
    adultUnlocked = adultUnlocked,
    favoriteKeys = favoriteKeys,
    favorites = favorites,
    watchlist = watchlist,
    watchlistKeys = watchlistKeys,
    favGroups = favGroups,
    hiddenCategories = hiddenCategories,
    watchedKeys = watchedKeys,
    heroItems = heroItems,
    heroProfileId = heroProfileId,
    homeAccount = homeAccount,
    itemIndex = itemIndex,
    recentlyAdded = recentlyAdded,
    topRated = topRated,
    spotlightTitle = spotlightTitle,
    spotlightItems = spotlightItems,
    smartCollections = smartCollections,
    smartCollectionsKey = smartCollectionsKey,
    homeDiscovery = homeDiscovery,
    derivedReady = derivedReady,
    serverNotice = serverNotice,
    visibleCounts = visibleCounts,
    tasteSignals = tasteSignals,
    tasteByKey = tasteByKey,
    catalogDiff = catalogDiff,
    versionsByItemKey = versionsByItemKey,
    newEpisodeIds = newEpisodeIds,
)

fun UiState.toBrowseSlice(): BrowseSlice = BrowseSlice(
    catalog = catalog,
    settings = settings,
    adultUnlocked = adultUnlocked,
    activeViewer = activeViewer,
    catalogLoading = catalogLoading,
    catalogError = catalogError,
    hiddenCategories = hiddenCategories,
    activeProfileId = activeProfileId,
    activeViewerId = activeViewerId,
    favoriteKeys = favoriteKeys,
    watchedKeys = watchedKeys,
    tasteByKey = tasteByKey,
    versionsByItemKey = versionsByItemKey,
    catalogDiff = catalogDiff,
    newEpisodeIds = newEpisodeIds,
)

fun UiState.toSearchSlice(): SearchSlice = SearchSlice(
    catalog = catalog,
    settings = settings,
    adultUnlocked = adultUnlocked,
    activeViewer = activeViewer,
    searchHistory = searchHistory,
    heroItems = heroItems,
    topRated = topRated,
    recentlyAdded = recentlyAdded,
    hiddenCategories = hiddenCategories,
    activeProfileId = activeProfileId,
    titleIndex = titleIndex,
    favoriteKeys = favoriteKeys,
    watchedKeys = watchedKeys,
)

fun UiState.toDetailSlice(): DetailSlice = DetailSlice(
    activeProfileId = activeProfileId,
    catalog = catalog,
    tasteByKey = tasteByKey,
    newEpisodeIds = newEpisodeIds,
    catalogDiff = catalogDiff,
    versionsByItemKey = versionsByItemKey,
    favoriteKeys = favoriteKeys,
    watchedKeys = watchedKeys,
    favGroups = favGroups,
)

fun UiState.toSettingsSlice(): SettingsSlice = SettingsSlice(
    settings = settings,
    profiles = profiles,
    activeProfileId = activeProfileId,
    viewerProfiles = viewerProfiles,
    activeViewerId = activeViewerId,
    adultUnlocked = adultUnlocked,
    catalogFetchedAt = catalog?.fetchedAt ?: 0L,
    favoritesCount = favorites.size,
)

fun UiState.toPlayerSlice(): PlayerSlice = PlayerSlice(
    settings = settings,
    adultUnlocked = adultUnlocked,
    activeProfileId = activeProfileId,
)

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

data class HomeSlice(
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
    val derivedReady: Boolean = false,
    val serverNotice: String? = null,
    val visibleCounts: Triple<Int, Int, Int> = Triple(0, 0, 0),
    val tasteSignals: List<com.neo.novastream.data.TasteEntry> = emptyList(),
    val tasteByKey: Map<String, TasteSignal> = emptyMap(),
    val catalogDiff: Discovery.CatalogDiff = Discovery.CatalogDiff(),
    val versionsByItemKey: Map<String, List<StreamItem>> = emptyMap(),
    val newEpisodeIds: Map<String, Set<String>> = emptyMap(),
) {
    val activeProfile: Profile?
        get() = profiles.firstOrNull { it.id == activeProfileId }
    val activeViewer: ViewerProfile?
        get() = viewerProfiles.firstOrNull { it.id == activeViewerId }
}

data class BrowseSlice(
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
)

data class SearchSlice(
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
)

data class DetailSlice(
    val activeProfileId: String = "",
    val catalog: Catalog? = null,
    val tasteByKey: Map<String, TasteSignal> = emptyMap(),
    val newEpisodeIds: Map<String, Set<String>> = emptyMap(),
    val catalogDiff: Discovery.CatalogDiff = Discovery.CatalogDiff(),
    val versionsByItemKey: Map<String, List<StreamItem>> = emptyMap(),
    val favoriteKeys: Set<String> = emptySet(),
    val watchedKeys: Set<String> = emptySet(),
    val favGroups: List<FavGroup> = emptyList(),
)

data class SettingsSlice(
    val settings: AppSettings = AppSettings(),
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String = "",
    val viewerProfiles: List<ViewerProfile> = emptyList(),
    val activeViewerId: String = "",
    val adultUnlocked: Boolean = false,
    val catalogFetchedAt: Long = 0L,
    val favoritesCount: Int = 0,
) {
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

data class DownloadsSlice(
    val activeProfileId: String = "",
    val activeViewerId: String = "",
    val viewerProfiles: List<ViewerProfile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val adultUnlocked: Boolean = false,
    val hiddenCategories: List<HiddenCategory> = emptyList(),
    val itemIndex: Map<String, StreamItem> = emptyMap(),
) {
    val activeViewer: ViewerProfile?
        get() = viewerProfiles.firstOrNull { it.id == activeViewerId }
}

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

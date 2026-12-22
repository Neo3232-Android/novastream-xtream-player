@file:OptIn(androidx.media3.common.util.UnstableApi::class)
@file:Suppress("UnsafeOptInUsageError")

package com.neo.novastream.ui

import android.app.Application
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import com.neo.novastream.data.AccountInfo
import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.AppLog
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BackupCrypto
import com.neo.novastream.data.BackupData
import com.neo.novastream.data.BackupMerge
import com.neo.novastream.data.BackupLimits
import com.neo.novastream.data.BackupPreview
import com.neo.novastream.data.BridgeCrypto
import com.neo.novastream.data.BridgeLocalState
import com.neo.novastream.data.BridgeSync
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.DeepLink
import com.neo.novastream.data.DownloadStorage
import com.neo.novastream.data.EncryptedBackup
import com.neo.novastream.data.GateAction
import com.neo.novastream.data.NetSnapshot
import com.neo.novastream.data.NetworkGate
import com.neo.novastream.data.NetworkMonitor
import com.neo.novastream.data.ReminderScheduler
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.ContinuePersistPolicy
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CastIndexEntry
import com.neo.novastream.data.CastIndexDb
import com.neo.novastream.data.CatalogProgress
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.Diagnostics
import com.neo.novastream.data.SubtitleSearch
import com.neo.novastream.data.DownloadSubtitle
import com.neo.novastream.data.DownloadPacks
import com.neo.novastream.data.Catchup
import com.neo.novastream.data.Category
import com.neo.novastream.data.ChannelLogos
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.HomeSnapshot
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.RatingPrefetch
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.Crypto
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.Episode
import com.neo.novastream.data.ExplainedItem
import com.neo.novastream.data.EpisodeTitles
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.EpgReminder
import com.neo.novastream.data.FilmographyCacheEntry
import com.neo.novastream.data.HiddenCategory
import com.neo.novastream.data.FavGroup
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.LoginDiagnostics
import com.neo.novastream.data.MediumLater
import com.neo.novastream.data.MediaDownloadService
import com.neo.novastream.data.PersonPhoto
import com.neo.novastream.data.PinSecurity
import com.neo.novastream.data.ProfileCleanup
import com.neo.novastream.data.Visibility
import com.neo.novastream.data.MaturityFilter
import com.neo.novastream.data.LiveNowDismissals
import com.neo.novastream.data.ViewerMaturity
import com.neo.novastream.data.ViewerProfile
import com.neo.novastream.data.ViewerProfiles
import com.neo.novastream.data.ViewerSettings
import com.neo.novastream.data.PlayRequest
import com.neo.novastream.data.Profile
import com.neo.novastream.data.ProfileType
import com.neo.novastream.data.SeriesDetail
import com.neo.novastream.data.SeriesPlay
import com.neo.novastream.data.SkipSegments
import com.neo.novastream.data.SmartCollections
import com.neo.novastream.data.SmartCollectionSnapshot
import com.neo.novastream.data.SortMode
import com.neo.novastream.data.Store
import com.neo.novastream.data.TmdbCast
import com.neo.novastream.data.Featured
import com.neo.novastream.data.CatalogReconcile
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TrailerCandidate
import com.neo.novastream.data.ReleaseInfo
import com.neo.novastream.data.TrailerSearch
import com.neo.novastream.data.Updater
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.DownloadGroups
import com.neo.novastream.data.XtreamApi
import com.neo.novastream.data.Discovery
import com.neo.novastream.data.Taste
import com.neo.novastream.data.TasteEntry
import com.neo.novastream.data.TasteSignal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

data class TestProfileResult(
    val account: AccountInfo?,
    val viaBackup: Boolean = false,
    val userAgentPreset: String = "",
    val primaryErrorMessage: String? = null,
)

/**
 * Hot catalog-load progress, split out of [UiState] (structural
 * phase 3): percent ticks during a download used to copy the whole
 * UiState and recompose the root. Only CatalogLoadingScreen
 * collects this. showLoadingScreen/catalogUpdating stay in UiState
 * because NovaApp branches on them and they change rarely.
 */
data class CatalogLoadState(
    val loadStep: String = "",
    val loadedLiveCount: Int = -1,
    val loadedVodCount: Int = -1,
    val loadedSeriesCount: Int = -1,
    /** Per-section download percent 0..100 (v1.2.60). */
    val loadLivePercent: Int = 0,
    val loadVodPercent: Int = 0,
    val loadSeriesPercent: Int = 0,
)

/**
 * Hot updater state, split out of [UiState] (structural phase 3):
 * download-percent ticks recomposed the whole app. Collected only
 * by the update dialog host, the nav badge wrappers and the
 * Settings update row.
 */
data class UpdateState(
    /** All releases newer than installed, newest first (skipped included). */
    val availableUpdates: List<ReleaseInfo> = emptyList(),
    val showUpdateDialog: Boolean = false,
    val updateChecking: Boolean = false,
    /** Download progress 0..100, -1 = not downloading / unknown. */
    val updateProgress: Int = -1,
    val updateStatus: String = "",
) {
    val updateAvailable: Boolean get() = availableUpdates.isNotEmpty()
}

/**
 * Hot metadata-cache state, split out of [UiState] (structural
 * phase): person photos / TMDB cast / filmography / trailer
 * entries resolve continuously while browsing and opening
 * titles; in UiState every resolved photo copied the whole root
 * state and recomposed the app. Collected only by the detail
 * and actor leaves that read them.
 */
data class MetadataState(
    /** personKey -> Wikipedia/Wikidata photo URL (cached misses prefixed "!"). */
    val personPhotos: Map<String, String> = emptyMap(),
    /** itemKey -> TMDB cast with photos (one request per title). */
    val tmdbCast: Map<String, List<CastMember>> = emptyMap(),
    /** personKey -> catalog titles matched from external filmography. */
    val externalActorTitles: Map<String, List<StreamItem>> = emptyMap(),
    /** personKeys whose external filmography is currently loading. */
    val filmographyLoading: Set<String> = emptySet(),
    /** Detail-open cast index entries (actor search/photos). */
    val castIndex: List<CastIndexEntry> = emptyList(),
)

/**
 * Hot downloads state, split out of [UiState] (structural
 * phase): progress ticks during a download copied the whole
 * root state. Collected only by the Downloads screen and the
 * Settings downloads row.
 */
data class DownloadsState(
    val downloads: List<DownloadEntry> = emptyList(),
)

/**
 * Hot progress state, split out of [UiState] (structural
 * phase): Continue/History publish every ~5s during playback;
 * in UiState each tick copied the root state and re-invoked
 * the player screen with fresh lambdas. Collected only by
 * Home, title detail, Settings counts and Live Now.
 */
data class ProgressState(
    val history: List<HistoryItem> = emptyList(),
    val continueWatching: List<ContinueItem> = emptyList(),
)

data class UiState(
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String = "",
    /** Viewers under the active server profile (switcher grid). */
    val viewerProfiles: List<ViewerProfile> = emptyList(),
    val activeViewerId: String = "",
    val settings: AppSettings = AppSettings(),
    val catalog: Catalog? = null,
    val catalogLoading: Boolean = false,
    val catalogError: String? = null,
    val favorites: List<FavItem> = emptyList(),
    val adultUnlocked: Boolean = false,
    val ready: Boolean = false,
    /** O(1) favorite lookups: "TYPE_id" keys for the active profile. */
    val favoriteKeys: Set<String> = emptySet(),
    /** Precomputed off-main so Home never sorts ~48k items in composition. */
    val heroItems: List<StreamItem> = emptyList(),
    /** True when [heroItems] is the TMDB Featured selection (stable). */
    val heroIsFeatured: Boolean = false,
    /** Profile [heroItems] belongs to (never show another profile's). */
    val heroProfileId: String = "",
    val visibleCounts: Triple<Int, Int, Int> = Triple(0, 0, 0),
    /** Cached account for instant Home paint; fresh catalog replaces it. */
    val homeAccount: AccountInfo? = null,
    /** O(1) item lookup by "TYPE_id" (favorites/history rows). */
    val itemIndex: Map<String, StreamItem> = emptyMap(),
    // ---- v1.2.0 ----
    val watchlist: List<FavItem> = emptyList(),
    val watchlistKeys: Set<String> = emptySet(),
    val favGroups: List<FavGroup> = emptyList(),
    val hiddenCategories: List<HiddenCategory> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val watched: List<FavItem> = emptyList(),
    val watchedKeys: Set<String> = emptySet(),
    val reminders: List<EpgReminder> = emptyList(),
    val lastLiveKey: String = "",
    val recentlyAdded: List<StreamItem> = emptyList(),
    val topRated: List<StreamItem> = emptyList(),
    /** Home category spotlight (name + windowed items), precomputed off-main. */
    val spotlightTitle: String = "",
    val spotlightItems: List<StreamItem> = emptyList(),
    /**
     * Smart Home rows retained in ViewModel state (v1.2.68). They used
     * to live in produceState inside HomeScreen, so opening a title
     * disposed them and returning recomputed from empty over ~48k
     * titles — rows vanished, then popped in seconds later.
     */
    val smartCollections: List<SmartCollections.Collection> = emptyList(),
    /** Cache key: profile|catalogFetchedAt|hideAdult for smart rows. */
    val smartCollectionsKey: String = "",
    /** False while derived home rows are being computed (shimmer shown). */
    val derivedReady: Boolean = false,
    val serverNotice: String? = null,
    /** Dedicated loading screen state (manual refresh / first load). */
    val showLoadingScreen: Boolean = false,
    val catalogUpdating: Boolean = false,
    val pendingAutoRefresh: Boolean = false,
    /** Due-refresh prompt B while browsing; never while playing. */
    val catalogRefreshPrompt: Boolean = false,
    /** Catalog title index for instant filmography matching, off-main. */
    val titleIndex: CatalogQuery.TitleIndex? = null,
    // ---- Batch C discovery ----
    /** Like / Not for me / Hide signals (all profiles). */
    val tasteSignals: List<TasteEntry> = emptyList(),
    /** Active profile itemKey -> signal, O(1) card/detail lookups. */
    val tasteByKey: Map<String, TasteSignal> = emptyMap(),
    /** "New since your last visit" diff, precomputed off-main. */
    val catalogDiff: Discovery.CatalogDiff = Discovery.CatalogDiff(),
    /** itemKey -> every quality copy (only multi-copy titles). */
    val versionsByItemKey: Map<String, List<StreamItem>> = emptyMap(),
    /** "profileId_SERIES_id" -> exact new episode ids. */
    val newEpisodeIds: Map<String, Set<String>> = emptyMap(),
) {
    val activeProfile: Profile? get() = profiles.firstOrNull { it.id == activeProfileId }
    val activeViewer: ViewerProfile?
        get() = viewerProfiles.firstOrNull { it.id == activeViewerId }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val container = com.neo.novastream.di.AppContainer(application)
    private val store get() = container.store
    private val catalogRepository get() = container.catalogRepository
    private val metadataRepository get() = container.metadataRepository
    private val downloadsRepository get() = container.downloadsRepository
    private val syncRepository get() = container.syncRepository
    private val castDb get() = container.castDb
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    // Per-screen slices (v1.2.212): projections of UiState with
    // distinctUntilChanged, collected only by their screen host
    // so unrelated updates do not recompose that screen.
    // Eagerly: a host's first collect must be the current
    // projection, never the empty initial slice (that would
    // flash skeleton/empty states on entering a section).
    // Projection is field copies + reference-fast equality, and
    // hot progress/downloads/metadata already live outside
    // UiState, so this never runs per frame/tick.
    val homeSlice: StateFlow<HomeSlice> = state
        .map { it.toHomeSlice() }
        .distinctUntilChanged { a, b -> a.sameAs(b) }
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            UiState().toHomeSlice(),
        )
    val browseSlice: StateFlow<BrowseSlice> = state
        .map { it.toBrowseSlice() }
        .distinctUntilChanged { a, b -> a.sameAs(b) }
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            UiState().toBrowseSlice(),
        )
    val searchSlice: StateFlow<SearchSlice> = state
        .map { it.toSearchSlice() }
        .distinctUntilChanged { a, b -> a.sameAs(b) }
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            UiState().toSearchSlice(),
        )
    val detailSlice: StateFlow<DetailSlice> = state
        .map { it.toDetailSlice() }
        .distinctUntilChanged { a, b -> a.sameAs(b) }
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            UiState().toDetailSlice(),
        )
    val settingsSlice: StateFlow<SettingsSlice> = state
        .map { it.toSettingsSlice() }
        .distinctUntilChanged { a, b -> a.sameAs(b) }
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            UiState().toSettingsSlice(),
        )
    val downloadsSlice: StateFlow<DownloadsSlice> = state
        .map { it.toDownloadsSlice() }
        .distinctUntilChanged { a, b -> a.sameAs(b) }
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            UiState().toDownloadsSlice(),
        )
    // v1.2.221: no playerSlice flow — it was eagerly
    // projected on every UiState update but never collected
    // (PlayerScreen takes settings directly). The PlayerSlice
    // type/projection stay for tests/future wiring.

    // Room availability + paging flows are cached across
    // screen re-entry (v1.2.215). Opening a title disposes
    // Browse/Search; on back, availability used to reset to
    // false and a brand-new Pager was created, so the grid
    // painted the in-memory window (entrance animation), then
    // swapped to the Room paging window and reloaded — the
    // animation looked like it glitched/repeated fast
    // ("loading twice"). Cached verdict + cachedIn flow mean
    // the returning grid is the same paging grid, once.
    private var roomAvailableCache:
        Triple<String, Catalog, Boolean>? = null
    private val pagingFlowCache = HashMap<
        String,
        Pair<List<StreamItem>,
            kotlinx.coroutines.flow.Flow<
                androidx.paging.PagingData<StreamItem>>>>()

    /** Synchronous cached Room verdict, null if not yet known. */
    fun peekRoomCatalogAvailable(
        profileId: String,
        catalog: Catalog,
    ): Boolean? {
        val cached = roomAvailableCache ?: return null
        return if (cached.first == profileId &&
            cached.second === catalog
        ) {
            cached.third
        } else {
            null
        }
    }

    /** Room mirror matches the published catalog generation. */
    suspend fun roomCatalogAvailable(catalog: Catalog): Boolean {
        val profileId = _state.value.activeProfileId
        peekRoomCatalogAvailable(profileId, catalog)?.let {
            return it
        }
        val available = catalogRepository.roomCatalogAvailable(
            profileId, catalog,
        )
        roomAvailableCache = Triple(profileId, catalog, available)
        return available
    }

    /** Room Paging 3 flow in the exact ordered result order. */
    fun catalogPagingFlow(
        type: ContentType,
        ordered: List<StreamItem>,
        pageSize: Int,
    ): kotlinx.coroutines.flow.Flow<
        androidx.paging.PagingData<StreamItem>> {
        val profileId = _state.value.activeProfileId
        val key = "$profileId|$type|$pageSize|" +
            "${System.identityHashCode(ordered)}|${ordered.size}"
        synchronized(pagingFlowCache) {
            pagingFlowCache[key]?.let { cached ->
                if (cached.first === ordered) return cached.second
            }
            if (pagingFlowCache.size >= 12) pagingFlowCache.clear()
            val flow = catalogRepository.orderedPagingFlow(
                profileId, type, ordered, pageSize,
            ).cachedIn(viewModelScope)
            pagingFlowCache[key] = ordered to flow
            return flow
        }
    }

    fun resolveRatings(item: StreamItem) =
        metadataRepository.resolveRatings(item)
    private val _catalogLoadState = MutableStateFlow(CatalogLoadState())
    val catalogLoadState: StateFlow<CatalogLoadState> =
        _catalogLoadState.asStateFlow()
    private val _updateState = MutableStateFlow(UpdateState())
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()
    private val _metadataState = MutableStateFlow(MetadataState())
    val metadataState: StateFlow<MetadataState> =
        _metadataState.asStateFlow()
    private val _downloadsState = MutableStateFlow(DownloadsState())
    val downloadsState: StateFlow<DownloadsState> =
        _downloadsState.asStateFlow()
    /** Downloaded identity keys only (v1.2.217): Browse
     *  collects this instead of hot downloadsState, so
     *  progress ticks never recompose the browse grid. */
    val downloadedKeys: StateFlow<Set<String>> = downloadsState
        .map { state ->
            state.downloads.map {
                "${it.profileId}|${it.type}_${it.itemId}"
            }.toSet()
        }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope, SharingStarted.Eagerly, emptySet(),
        )
    private val _progressState = MutableStateFlow(ProgressState())
    val progressState: StateFlow<ProgressState> =
        _progressState.asStateFlow()
    // ---- Private Bridge (opt-in encrypted sync) ----
    // Extracted to SyncViewModel (audit batch); this host supplies
    // snapshots/readiness/persistence, behaviour unchanged.
    private val sync = SyncViewModel(object : SyncViewModel.Host {
        override val scope: kotlinx.coroutines.CoroutineScope
            get() = viewModelScope
        override fun snapshot(): BridgeSync.Snapshot = bridgeSnapshot()
        override fun dataReady(): Boolean = bridgeDataReady()
        override fun watching(): Boolean = watchingNow
        override suspend fun applyApplied(applied: BridgeSync.Applied) =
            applyBridgeApplied(applied)
        override suspend fun saveLocal(state: BridgeLocalState) =
            syncRepository.saveLocal(state)
        override fun encryptCode(code: String): String? =
            Crypto.encrypt(code)
    }, syncRepository)
    val bridgeUiState: StateFlow<BridgeUiState> = sync.uiState
    private var bridgeDownloadsReady = false
    private var bridgeContinueReady = false

    fun setBridgeEnabled(enabled: Boolean) = sync.setEnabled(enabled)
    fun generateBridgeCode(): Boolean = sync.generateCode()
    fun joinBridge(codeInput: String): Boolean = sync.join(codeInput)
    fun syncBridgeNow() = sync.syncNow()

    // Trailer/filmography caches have no UI readers: private
    // vars (searchIndex precedent), never state, so resolving a
    // trailer recomposes nothing.
    @Volatile
    private var filmographyCache: Map<String, FilmographyCacheEntry> =
        emptyMap()

    @Volatile
    private var trailerCache: Map<String, String> = emptyMap()

    private var loadedProfileId: String = ""
    /** Per-section sort chosen this session; fresh launch uses defaults. */
    private val sessionSorts = mutableMapOf<ContentType, SortMode>()

    fun sortFor(type: ContentType): SortMode =
        sessionSorts[type] ?: CatalogQuery.defaultSortFor(type)

    fun setSessionSort(type: ContentType, mode: SortMode) {
        sessionSorts[type] = mode
    }

    /** Durable prepared browse snapshot (v1.2.173), disposable. */
    suspend fun loadBrowseSnapshot(
        profileId: String,
        viewerId: String,
        type: ContentType,
    ): com.neo.novastream.data.BrowseSnapshot? =
        catalogRepository.loadBrowseSnapshot(profileId, viewerId, type)

    suspend fun saveBrowseSnapshot(
        profileId: String,
        viewerId: String,
        snapshot: com.neo.novastream.data.BrowseSnapshot,
    ) = catalogRepository.saveBrowseSnapshot(profileId, viewerId, snapshot)
    /** Profile whose catalog is currently published in state. */
    private var catalogProfileId: String = ""
    private var catalogJob: Job? = null
    /** Generation guard: stale loads never touch state/cache again. */
    private val catalogVm = container.catalogViewModel()
    private val metadataVm = MetadataViewModel(keyOf = { detailKey(it) })
    private var catalogLoadProfileId: String = ""
    private var derivedJob: Job? = null
    // Batch C: catalog fingerprint at visit start, per profile.
    // Captured from the FIRST catalog published this session (the
    // cached one from last visit) on Default, never overwritten by
    // a refresh — that is what "new since your last visit" diffs
    // against. Capture is its own job so a fast refresh cancelling
    // derivedJob cannot lose the baseline.
    private val visitBaselines =
        HashMap<String, Discovery.CatalogBaseline>()
    private val baselineJobs = HashMap<String, Job>()
    private var featuredCache: Pair<Int, List<Featured.PopularTitle>>? = null
    private var networkListener: ((NetSnapshot) -> Unit)? = null
    private var indexJob: Job? = null

    /**
     * Inverted search index (structural phase), deliberately NOT in
     * UiState: publishing it must not recompose the root. Keyed by
     * catalog identity; search falls back to the scan until ready
     * or whenever the catalog object changes.
     */
    @Volatile
    private var searchIndex: CatalogQuery.SearchIndex? = null

    @Volatile
    private var searchIndexCatalog: Catalog? = null

    fun searchIndexFor(catalog: Catalog): CatalogQuery.SearchIndex? =
        if (searchIndexCatalog === catalog) searchIndex else null

    private fun clearSearchIndex() {
        searchIndex = null
        searchIndexCatalog = null
    }
    private var lastHomeSnapshot: HomeSnapshot? = null

    // ---- Viewer profiles ----
    // UiState lists (favorites/history/continue/watched/groups/
    // taste) hold ONLY the active viewer's slice, so every
    // existing screen keeps working unchanged and can never
    // show another viewer's rows. The full lists live here;
    // mutations transform the slice and merge it back with
    // ViewerProfiles.replaceSlice, so clear/toggle/cap on one
    // viewer cannot wipe another. Backup and server-profile
    // deletion read the full lists.
    private var allFavorites: List<FavItem> = emptyList()
    private var allHistory: List<HistoryItem> = emptyList()
    private var allContinue: List<ContinueItem> = emptyList()

    // ---- Continue/History persistence coalescer (phase 1) ----
    // In-memory lists above are always exact and synchronous.
    // Disk writes are single-writer and latest-snapshot-wins:
    // a pending snapshot can never be overwritten by a stale
    // DataStore collector echo, and remove/restore/delete/import
    // either flush immediately or invalidate the pending write.
    private var pendingContinueHistory:
        Pair<List<ContinueItem>, List<HistoryItem>>? = null
    private var inFlightContinueHistory:
        Pair<List<ContinueItem>, List<HistoryItem>>? = null
    private var lastPersistedContinueHistory:
        Pair<List<ContinueItem>, List<HistoryItem>>? = null
    private var continuePersistJob: Job? = null
    private var continueDirtySinceMs = 0L
    private var lastContinuePersistMs = 0L

    private fun authoritativeContinue(
        stored: List<ContinueItem>,
    ): List<ContinueItem> =
        pendingContinueHistory?.first
            ?: inFlightContinueHistory?.first
            ?: stored

    private fun authoritativeHistory(
        stored: List<HistoryItem>,
    ): List<HistoryItem> =
        pendingContinueHistory?.second
            ?: inFlightContinueHistory?.second
            ?: stored

    /**
     * Queue the current full lists for persistence. Steady
     * playback ticks coalesce (see [ContinuePersistPolicy]);
     * [immediate] flushes now for exit/background/explicit
     * mutations so resume stays exact on every normal path.
     */
    private fun queueContinueHistoryPersist(immediate: Boolean = false) {
        val snapshot = allContinue to allHistory
        if (pendingContinueHistory == null &&
            inFlightContinueHistory == null &&
            snapshot == lastPersistedContinueHistory
        ) {
            return
        }
        if (pendingContinueHistory == null) {
            continueDirtySinceMs = System.currentTimeMillis()
        }
        pendingContinueHistory = snapshot
        if (immediate) {
            continuePersistJob?.cancel()
            continuePersistJob = viewModelScope.launch {
                drainContinueHistoryPersist(forceFirst = true)
            }
            return
        }
        if (continuePersistJob?.isActive == true) return
        continuePersistJob = viewModelScope.launch {
            drainContinueHistoryPersist(forceFirst = false)
        }
    }

    private suspend fun drainContinueHistoryPersist(forceFirst: Boolean) {
        var force = forceFirst
        while (true) {
            val snapshot = pendingContinueHistory ?: return
            val decision = ContinuePersistPolicy.decide(
                nowMs = System.currentTimeMillis(),
                lastWriteMs = lastContinuePersistMs,
                dirtySinceMs = continueDirtySinceMs,
                immediate = force,
            )
            if (decision is ContinuePersistPolicy.Decision.Wait) {
                delay(decision.delayMs)
                continue
            }
            // A newer snapshot may have replaced this one while
            // waiting; always write the latest, never the stale.
            val latest = pendingContinueHistory ?: return
            pendingContinueHistory = null
            continueDirtySinceMs = 0L
            inFlightContinueHistory = latest
            try {
                store.saveContinueAndHistory(latest.first, latest.second)
                lastPersistedContinueHistory = latest
                lastContinuePersistMs = System.currentTimeMillis()
            } catch (e: CancellationException) {
                // An immediate flush cancelled this drain; the
                // newest snapshot is already pending (or is this
                // one — restore it so it cannot be lost).
                if (pendingContinueHistory == null) {
                    pendingContinueHistory = latest
                    continueDirtySinceMs = System.currentTimeMillis()
                }
                throw e
            } catch (e: Exception) {
                // Keep the snapshot pending for the next flush
                // instead of silently losing resume progress.
                if (pendingContinueHistory == null) {
                    pendingContinueHistory = latest
                    continueDirtySinceMs = System.currentTimeMillis()
                }
                AppLog.w("continue-persist") { "save failed: ${e.javaClass.simpleName}" }
                return
            } finally {
                if (inFlightContinueHistory == latest) {
                    inFlightContinueHistory = null
                }
            }
            force = false
        }
    }

    /** Flush pending Continue/History now (exit/background). */
    fun flushContinuePersist() {
        if (pendingContinueHistory != null) {
            queueContinueHistoryPersist(immediate = true)
        }
    }

    /**
     * A direct replacement path (viewer/profile delete, backup
     * import) is about to persist its own lists: cancel any
     * coalesced write so it cannot resurrect deleted rows, and
     * record the replacement as the persisted baseline.
     */
    private fun invalidateContinueHistoryPersist(
        continueWatching: List<ContinueItem>,
        history: List<HistoryItem>,
    ) {
        continuePersistJob?.cancel()
        continuePersistJob = null
        pendingContinueHistory = null
        inFlightContinueHistory = null
        continueDirtySinceMs = 0L
        lastPersistedContinueHistory = continueWatching to history
        lastContinuePersistMs = System.currentTimeMillis()
    }
    private var allWatched: List<FavItem> = emptyList()
    private var allFavGroups: List<FavGroup> = emptyList()
    private var allTaste: List<TasteEntry> = emptyList()
    private var allViewers: List<ViewerProfile> = emptyList()
    private var rememberedViewers: Map<String, String> = emptyMap()
    /** Settings as persisted (viewer subset stripped out). */
    private var globalSettings: AppSettings = AppSettings()
    private var coreReady = false
    private var viewersReady = false
    private var activeViewersReady = false

    private fun currentViewer(): ViewerProfile? =
        ViewerProfiles.resolveActive(
            allViewers, _state.value.activeProfileId,
            rememberedViewers[_state.value.activeProfileId],
        )

    private fun viewerKey(): String = currentViewer()
        ?.let { "${it.id}|${it.maturity}" } ?: ""

    /** Legacy snapshots (no viewerKey) were computed for the
     *  default adult viewer; only that viewer may paint them. */
    private fun snapshotViewerMatches(snapshot: HomeSnapshot): Boolean {
        val viewer = currentViewer() ?: return false
        return snapshot.viewerKey == viewerKey() ||
            (snapshot.viewerKey.isBlank() && viewer.isDefault &&
                viewer.maturity == ViewerMaturity.ADULT)
    }

    /**
     * Auto-create/promote each server's default viewer (the
     * migration that preserves all pre-viewer data). No-op
     * until viewers have loaded, so a slow first read can
     * never create a duplicate default.
     */
    private fun ensureViewerDefaults() {
        if (!viewersReady) return
        val servers = _state.value.profiles
        if (servers.isEmpty()) return
        val migration = ViewerProfiles.ensureDefaults(
            viewers = allViewers,
            serverProfiles = servers,
            // First migration: effective settings are not
            // published yet, so seed from the persisted global
            // settings — the default viewer must inherit the
            // exact accent/subtitles/home rows already in use.
            seedSettings = ViewerSettings.from(
                if (currentViewer() == null) {
                    globalSettings
                } else {
                    _state.value.settings
                },
            ),
            nowMs = System.currentTimeMillis(),
        )
        if (migration.changed) {
            allViewers = migration.viewers
            val toSave = allViewers
            viewModelScope.launch { store.saveViewerProfiles(toSave) }
        }
    }

    override fun onCleared() {
        // viewModelScope is being cancelled; hand any pending
        // resume snapshot to a short-lived IO scope so clearing
        // the ViewModel cannot drop the exact position.
        pendingContinueHistory?.let { snapshot ->
            pendingContinueHistory = null
            kotlinx.coroutines.CoroutineScope(
                kotlinx.coroutines.SupervisorJob() + Dispatchers.IO,
            ).launch {
                runCatching {
                    store.saveContinueAndHistory(
                        snapshot.first, snapshot.second,
                    )
                }
            }
        }
        networkListener?.let { NetworkMonitor.removeListener(it) }
        networkListener = null
        RatingPrefetch.gateOpen = { true }
        ChannelLogos.persist = null
        ImdbRatings.persist = null
        TmdbRatings.persist = null
        com.neo.novastream.data.BackdropArt.persist = null
        SkipSegments.persist = null
        com.neo.novastream.data.WikidataFranchise.persist = null
        synchronized(seriesDetailListeners) { seriesDetailListeners.clear() }
        super.onCleared()
    }

    /**
     * Publish the active viewer's slice + effective settings.
     * Cheap by construction: slices are the small saved-row
     * lists, never the catalog. Home derived rows recompute
     * off-main only when the viewer/maturity actually changed
     * (or a restricted viewer resolves after the catalog
     * already published), so normal collector echoes and
     * playback saves never trigger a catalog pass or a
     * recomposition storm — the equality guard returns first.
     */
    private fun publishViewerState() {
        val st = _state.value
        val serverId = st.activeProfileId
        val viewer = currentViewer()
        val siblings = ViewerProfiles.forServer(allViewers, serverId)
        val favorites = ViewerProfiles.slice(
            allFavorites, serverId, viewer, { it.profileId }, { it.viewerId },
        )
        val history = ViewerProfiles.slice(
            allHistory, serverId, viewer, { it.profileId }, { it.viewerId },
        )
        val continueWatching = ViewerProfiles.slice(
            allContinue, serverId, viewer, { it.profileId }, { it.viewerId },
        )
        val watched = ViewerProfiles.slice(
            allWatched, serverId, viewer, { it.profileId }, { it.viewerId },
        )
        val groups = ViewerProfiles.slice(
            allFavGroups, serverId, viewer, { it.profileId }, { it.viewerId },
        )
        val taste = ViewerProfiles.slice(
            allTaste, serverId, viewer, { it.profileId }, { it.viewerId },
        )
        val effective = viewer?.settings?.applyTo(globalSettings)
            ?: globalSettings
        val ready = coreReady && viewersReady && activeViewersReady
        val viewerChanged = st.activeViewerId.isNotBlank() &&
            st.activeViewerId != (viewer?.id ?: "")
        val maturity = viewer?.maturity ?: ViewerMaturity.ADULT
        val maturityChanged = Visibility.activeMaturity != maturity
        Visibility.activeMaturity = maturity
        val progress = _progressState.value
        if (st.viewerProfiles == siblings &&
            st.activeViewerId == (viewer?.id ?: "") &&
            st.favorites == favorites && progress.history == history &&
            progress.continueWatching == continueWatching &&
            st.watched == watched && st.favGroups == groups &&
            st.tasteSignals == taste && st.settings == effective &&
            st.ready == ready
        ) {
            return
        }
        _state.update {
            it.copy(
                viewerProfiles = siblings,
                activeViewerId = viewer?.id ?: "",
                favorites = favorites,
                watchlist = favorites,
                favoriteKeys = favKeys(favorites, serverId),
                watchlistKeys = favKeys(favorites, serverId),
                watched = watched,
                watchedKeys = favKeys(watched, serverId),
                favGroups = groups,
                tasteSignals = taste,
                tasteByKey = Taste.byKey(taste, serverId),
                settings = effective,
                ready = ready,
            )
        }
        // Synchronous with the root publish above: a viewer
        // switch can never paint one viewer's Continue row
        // under another viewer's favorites for a frame.
        _progressState.update {
            it.copy(history = history, continueWatching = continueWatching)
        }
        // Only recompute when the published catalog belongs to
        // the active server: during a server switch the old
        // catalog is about to be cleared, and republishing its
        // rows under the new server would be a leak.
        if ((viewerChanged || maturityChanged) && st.catalog != null &&
            catalogProfileId == serverId
        ) {
            refreshDerived()
        }
    }

    /** Switch the active viewer on the current server. */
    fun switchViewer(viewerId: String) {
        val serverId = _state.value.activeProfileId
        val target = allViewers.firstOrNull {
            it.id == viewerId && it.serverProfileId == serverId
        } ?: return
        if (target.id == _state.value.activeViewerId) return
        // Entering a restricted viewer re-locks adult content,
        // exactly like entering kids mode.
        if (target.maturity != ViewerMaturity.ADULT) {
            _state.update { it.copy(adultUnlocked = false) }
        }
        rememberedViewers = rememberedViewers + (serverId to target.id)
        val toSave = rememberedViewers
        viewModelScope.launch { store.saveActiveViewers(toSave) }
        publishViewerState()
    }

    /** Create a viewer on the current server and switch to it. */
    fun createViewer(
        name: String,
        avatar: String,
        maturity: ViewerMaturity,
    ): Boolean {
        val serverId = _state.value.activeProfileId
        if (serverId.isBlank()) return false
        if (!ViewerProfiles.canCreate(allViewers, serverId)) return false
        if (ViewerProfiles.nameTaken(allViewers, serverId, name)) {
            return false
        }
        val viewer = ViewerProfile(
            id = UUID.randomUUID().toString(),
            serverProfileId = serverId,
            name = ViewerProfiles.sanitizeName(name),
            avatar = com.neo.novastream.data.ViewerAvatars
                .sanitize(avatar),
            maturity = maturity,
            isDefault = false,
            createdAt = System.currentTimeMillis(),
            // Start from the settings in effect now; from here
            // the subset evolves independently per viewer.
            settings = ViewerSettings.from(_state.value.settings),
        )
        allViewers = allViewers + viewer
        val toSave = allViewers
        viewModelScope.launch { store.saveViewerProfiles(toSave) }
        sync.schedule()
        switchViewer(viewer.id)
        return true
    }

    /** Rename / re-avatar / re-mature a viewer (any server). */
    fun updateViewer(
        viewerId: String,
        name: String,
        avatar: String,
        maturity: ViewerMaturity,
    ): Boolean {
        val existing = allViewers.firstOrNull { it.id == viewerId }
            ?: return false
        if (ViewerProfiles.nameTaken(
                allViewers, existing.serverProfileId, name,
                exceptId = viewerId,
            )
        ) {
            return false
        }
        allViewers = allViewers.map {
            if (it.id == viewerId) {
                it.copy(
                    name = ViewerProfiles.sanitizeName(name),
                    avatar = com.neo.novastream.data.ViewerAvatars
                        .sanitize(avatar),
                    maturity = maturity,
                )
            } else {
                it
            }
        }
        val toSave = allViewers
        viewModelScope.launch { store.saveViewerProfiles(toSave) }
        if (viewerId == _state.value.activeViewerId &&
            maturity != ViewerMaturity.ADULT
        ) {
            _state.update { it.copy(adultUnlocked = false) }
        }
        publishViewerState()
        sync.schedule()
        return true
    }

    /**
     * Delete a viewer and only that viewer's rows. The default
     * viewer (owner of legacy unstamped rows) and the last
     * viewer on a server can never be deleted.
     */
    fun deleteViewer(viewerId: String): Boolean {
        val target = allViewers.firstOrNull { it.id == viewerId }
            ?: return false
        if (target.isDefault) return false
        val siblings = ViewerProfiles.forServer(
            allViewers, target.serverProfileId,
        )
        if (siblings.size <= 1) return false
        fun <T> drop(rows: List<T>, server: (T) -> String, owner: (T) -> String) =
            rows.filterNot {
                server(it) == target.serverProfileId &&
                    owner(it) == target.id
            }
        val favorites = drop(allFavorites, { it.profileId }, { it.viewerId })
        val history = drop(allHistory, { it.profileId }, { it.viewerId })
        val continueWatching = drop(
            allContinue, { it.profileId }, { it.viewerId },
        )
        val watched = drop(allWatched, { it.profileId }, { it.viewerId })
        val groups = drop(allFavGroups, { it.profileId }, { it.viewerId })
        val taste = drop(allTaste, { it.profileId }, { it.viewerId })
        allFavorites = favorites
        allHistory = history
        allContinue = continueWatching
        allWatched = watched
        allFavGroups = groups
        allTaste = taste
        allViewers = allViewers.filterNot { it.id == viewerId }
        if (rememberedViewers[target.serverProfileId] == viewerId) {
            rememberedViewers =
                rememberedViewers - target.serverProfileId
            val map = rememberedViewers
            viewModelScope.launch { store.saveActiveViewers(map) }
        }
        val viewers = allViewers
        invalidateContinueHistoryPersist(continueWatching, history)
        viewModelScope.launch {
            store.saveViewerProfiles(viewers)
            store.saveFavorites(favorites)
            store.saveContinueAndHistory(continueWatching, history)
            store.saveWatched(watched)
            store.saveFavGroups(groups)
            store.saveTasteSignals(taste)
        }
        publishViewerState()
        sync.schedule()
        return true
    }

    // ---- Batch D: deep links (shortcuts / notifications) ----
    private val _deepLink = MutableStateFlow<DeepLink?>(null)
    val deepLink: StateFlow<DeepLink?> = _deepLink.asStateFlow()

    /** MainActivity forwards shortcut/notification intents here. */
    fun onDeepLink(link: DeepLink?) {
        if (link != null) _deepLink.value = link
    }

    fun consumeDeepLink() {
        _deepLink.value = null
    }

    // ---- Batch D: metered Data-saver gate ----
    private fun netSnapshot(): NetSnapshot =
        NetworkMonitor.current(getApplication<Application>())

    /** Why background [action] must wait now, or null to run. */
    fun gateBlockReason(action: GateAction): String? =
        NetworkGate.blockReason(action, _state.value.settings, netSnapshot())

    fun gateAllowed(action: GateAction): Boolean =
        gateBlockReason(action) == null

    /** Player visibility, so a network-unmetered transition can
     *  never fire a deferred refresh over playback. */
    @Volatile
    private var watchingNow: Boolean = false

    fun setWatching(watching: Boolean) {
        watchingNow = watching
        // Playback wins instantly: trailer segment warming is
        // ~4MiB of parallel downloads and must never compete
        // with stream startup/buffering. Cancelling here (the
        // moment Play is pressed) + the warm loop's
        // shouldContinue check stops it within one read.
        if (watching) {
            if (_state.value.catalogRefreshPrompt) {
                _state.update { it.copy(catalogRefreshPrompt = false) }
            }
            cancelTrailerPreloads()
            // A catalog refresh already running keeps pulling
            // sequential Live/Movies/Series JSON against the
            // stream. Playback wins: cancel the refresh (old
            // catalog stays, refresh can run after exit).
            // Never cancel the initial loading-screen load.
            val st = _state.value
            if (st.catalogLoading && !st.showLoadingScreen &&
                st.catalog != null
            ) {
                cancelRefresh()
                _state.update { it.copy(pendingAutoRefresh = true) }
            }
            // Bridge sync never competes with playback.
            sync.onWatchingChanged(true)
        } else {
            sync.onWatchingChanged(false)
        }
    }

    /**
     * Background catalog passes wait for playback end AND
     * scroll/poster idle + settle (v1.2.174): instant snapshot
     * paint means Mohammed can scroll within the first seconds,
     * so no full-catalog pass may compete with that fling.
     * No cap: long scrolling simply defers warmth, never forces
     * it mid-scroll.
     */
    private suspend fun awaitBackgroundIdle() {
        while (watchingNow ||
            !com.neo.novastream.data.BackgroundWorkGate.canRunNow()
        ) {
            delay(250)
        }
    }

    private fun cancelTrailerPreloads() {
        val jobs = synchronized(trailerPreloadInFlight) {
            trailerPreloadJobs.values.toList()
        }
        jobs.forEach { it.cancel() }
    }

    init {
        // FIRST: persisted Home/Featured snapshot, so Featured paints
        // instantly on open before any other collector/catalog work
        // can race ahead of it (v1.2.10).
        viewModelScope.launch {
            // One-shot (v1.2.135 stutter hunt): this VM owns every
            // later snapshot write; collecting forever re-decoded
            // it and re-ran tryApplyHomeSnapshot on each save.
            val snapshot = store.homeSnapshot.first()
            lastHomeSnapshot = snapshot
            tryApplyHomeSnapshot()
        }
        // In-app updater: check on launch, throttled to once per 6h.
        viewModelScope.launch { delay(1500); checkForUpdates(manual = false) }
        // Batch D network gate: one cached snapshot for every
        // background-work decision; deferred auto-refresh resumes
        // when the network becomes unmetered. Rating prefetch
        // waits with its queue intact (see RatingPrefetch.gateOpen).
        NetworkMonitor.ensureStarted(application)
        // Playback wins over every background metadata request:
        // while the player is open there are no posters/scroll,
        // so the old poster-quiet gate looked "idle" and rating
        // prefetch drained thousands of titles against the
        // stream's bandwidth/CPU. Queue stays intact and resumes
        // on exit to browse.
        RatingPrefetch.gateOpen = {
            !watchingNow && gateAllowed(GateAction.PREFETCH)
        }
        // v1.2.188: a deferred auto-refresh never fires by
        // itself mid-session; while browsing it prompts
        // Refresh now / Later, never while playing.
        val listener: (NetSnapshot) -> Unit = { }
        networkListener = listener
        NetworkMonitor.addListener(listener)
        // Batch D: merge finished-download locations (SAF folder
        // moves + sizes) into persisted entries.
        viewModelScope.launch {
            downloadsRepository.completions.collect { completions ->
                if (completions.isEmpty()) return@collect
                val current = _downloadsState.value.downloads
                var changed = false
                val updated = current.map { entry ->
                    val done = completions[entry.downloadId]
                    if (done != null &&
                        (entry.storageUri != done.storageUri ||
                            entry.sizeBytes != done.sizeBytes)
                    ) {
                        changed = true
                        entry.copy(
                            storageUri = done.storageUri,
                            sizeBytes = done.sizeBytes,
                        )
                    } else {
                        entry
                    }
                }
                if (changed) {
                    _downloadsState.update { it.copy(downloads = updated) }
                    downloadsRepository.saveEntries(updated)
                }
            }
        }
        // Batch D: re-arm EPG reminders on launch too (boot
        // receiver covers reboots; this covers missed boots,
        // force-stops and restored backups).
        viewModelScope.launch {
            val reminders = store.reminders.first()
            if (reminders.isNotEmpty()) {
                val kept = ReminderScheduler.rearmAll(
                    getApplication<Application>(), reminders,
                )
                if (kept.size != reminders.size) {
                    store.saveReminders(kept)
                }
            }
        }
        viewModelScope.launch {
            combine(
                store.profiles,
                store.activeProfileId,
                store.settings,
                store.favorites,
                store.history,
            ) { profiles, activeId, settings, favorites, history ->
                Quint(profiles, activeId, settings, favorites, history)
            }.collect { q ->
                // Full lists stay private; UiState gets only the
                // active viewer's slice (publishViewerState).
                allFavorites = q.d
                allHistory = authoritativeHistory(q.e)
                globalSettings = q.c
                Diagnostics.setEnabled(q.c.diagnosticsEnabled)
                LocaleSupport.apply(q.c.appLanguage)
                coreReady = true
                _state.update {
                    it.copy(profiles = q.a, activeProfileId = q.b)
                }
                ensureViewerDefaults()
                publishViewerState()
                sync.maybeQueueOpen()
                tryApplyHomeSnapshot()
                val active = q.a.firstOrNull { it.id == q.b }
                if (active != null && active.id != loadedProfileId) {
                    val switching = loadedProfileId.isNotEmpty()
                    loadedProfileId = active.id
                    if (switching) {
                        // Never show/play previous profile's catalog.
                        clearSearchIndex()
                        _state.update {
                            it.copy(
                                catalog = null, catalogError = null,
                                heroItems = emptyList(), recentlyAdded = emptyList(),
                                topRated = emptyList(), spotlightItems = emptyList(), spotlightTitle = "",
                                smartCollections = emptyList(), smartCollectionsKey = "",
                                itemIndex = emptyMap(), titleIndex = null,
                                // search index cleared below
                                catalogDiff = Discovery.CatalogDiff(),
                                versionsByItemKey = emptyMap(),
                            )
                        }
                    }
                    loadCatalog(active)
                } else if (active == null) {
                    loadedProfileId = ""
                    catalogVm.invalidate()
                    catalogJob?.cancel()
                    _catalogLoadState.update { it.copy(loadStep = "") }
                    _state.update {
                        it.copy(
                            catalog = null, catalogError = null,
                            catalogLoading = false, showLoadingScreen = false,
                            catalogUpdating = false,
                            smartCollections = emptyList(),
                            smartCollectionsKey = "",
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            store.continueWatching.collect { list ->
                allContinue = authoritativeContinue(list)
                bridgeContinueReady = true
                publishViewerState()
                sync.maybeQueueOpen()
            }
        }
        viewModelScope.launch {
            store.viewerProfiles.collect { list ->
                // Echo of our own save: state already matches.
                if (viewersReady && list == allViewers) {
                    return@collect
                }
                allViewers = list
                viewersReady = true
                ensureViewerDefaults()
                publishViewerState()
                sync.maybeQueueOpen()
                tryApplyHomeSnapshot()
            }
        }
        viewModelScope.launch {
            store.activeViewers.collect { map ->
                if (activeViewersReady && map == rememberedViewers) {
                    return@collect
                }
                rememberedViewers = map
                activeViewersReady = true
                publishViewerState()
                sync.maybeQueueOpen()
                tryApplyHomeSnapshot()
            }
        }
        viewModelScope.launch {
            downloadsRepository.entries.collect { list ->
                // Downloads are local-only: never trigger Bridge.
                if (!bridgeDownloadsReady) {
                    // Queue persistence: restore paused entries;
                    // incomplete entries interrupted by process
                    // death become paused/resumable, not failed.
                    val activeIds = downloadsRepository.progress.value.keys
                    val completedIds = list
                        .filter { downloadFile(it) != null }
                        .map { it.downloadId }.toSet()
                    val restored = DownloadsViewModel
                        .markInterruptedAsPaused(
                            list, activeIds, completedIds,
                        )
                    downloadsRepository.restorePaused(
                        DownloadsViewModel.restoredPausedIds(restored),
                    )
                    _downloadsState.update {
                        it.copy(downloads = restored)
                    }
                    if (restored != list) {
                        viewModelScope.launch(Dispatchers.IO) {
                            downloadsRepository.saveEntries(restored)
                        }
                    }
                } else {
                    _downloadsState.update { it.copy(downloads = list) }
                }
                bridgeDownloadsReady = true
            }
        }
        viewModelScope.launch {
            syncRepository.storedState.collect { stored ->
                sync.onStored(
                    stored,
                    if (stored.pairingCodeEnc.isBlank()) {
                        ""
                    } else {
                        Crypto.decrypt(stored.pairingCodeEnc)
                    },
                )
            }
        }
        // v1.2.8: Heart favorites + My List merged into ONE list
        // (heart = My List). Migrate any old watchlist entries into
        // favorites without losing any, then clear the old storage.
        viewModelScope.launch {
            // Combine so migration never runs before favorites load
            // (which would overwrite them with watchlist-only entries).
            combine(store.favorites, store.watchlist) { favs, list -> favs to list }
                .collect { (favs, list) ->
                    if (list.isNotEmpty()) {
                        val favKeys = favs.map {
                            "${it.profileId}|${it.viewerId}|${it.type}_${it.itemId}"
                        }.toSet()
                        val missing = list.filter {
                            "${it.profileId}|${it.viewerId}|${it.type}_${it.itemId}" !in favKeys
                        }
                        if (missing.isNotEmpty()) store.saveFavorites(favs + missing)
                        store.saveWatchlist(emptyList())
                    }
                }
        }
        viewModelScope.launch {
            store.favGroups.collect { list ->
                allFavGroups = list
                publishViewerState()
            }
        }
        viewModelScope.launch {
            store.hiddenCategories.collect { list ->
                val before = Visibility.hiddenKeys(
                    _state.value.hiddenCategories, _state.value.activeProfileId,
                )
                _state.update { it.copy(hiddenCategories = list) }
                val after = hiddenKeysNow()
                if (before != after && _state.value.catalog != null) {
                    refreshDerived()
                }
            }
        }
        viewModelScope.launch {
            store.searchHistory.collect { list -> _state.update { it.copy(searchHistory = list) } }
        }
        viewModelScope.launch {
            store.watched.collect { list ->
                allWatched = list
                publishViewerState()
            }
        }
        viewModelScope.launch {
            store.tasteSignals.collect { list ->
                // Synchronous toggles already applied newer state;
                // a collector echo of our own save must not undo
                // a tap that landed after the save started. The
                // echo of the CURRENT full list is a no-op in
                // publishViewerState's equality guard.
                if (list == allTaste) return@collect
                allTaste = list
                publishViewerState()
            }
        }
        viewModelScope.launch {
            // One-shot: this VM owns later writes (cacheSeriesDetail).
            val map = store.newEpisodes.first()
            if (map.isNotEmpty()) {
                _state.update { st ->
                    st.copy(
                        newEpisodeIds = map.mapValues { (_, raw) ->
                            raw.split(',').filter { it.isNotBlank() }.toSet()
                        } + st.newEpisodeIds,
                    )
                }
            }
        }
        viewModelScope.launch {
            store.reminders.collect { list -> _state.update { it.copy(reminders = list) } }
        }
        viewModelScope.launch {
            store.lastLiveKey.collect { key -> _state.update { it.copy(lastLiveKey = key) } }
        }
        viewModelScope.launch {
            delay(900)
            // One-shot: recordCastIndex updates state itself;
            // collecting re-decoded the whole index after every
            // detail open that saved it.
            val list = metadataRepository.castIndex.first()
            // Merge under the same mutex recordCastIndex uses:
            // a record landing before this load must not be
            // overwritten, and persisted entries must not be lost.
            castIndexMutex.withLock {
                val current = _metadataState.value.castIndex
                val merged = if (current.isEmpty()) list
                else withContext(Dispatchers.Default) {
                    CatalogQuery.mergeCastIndex(list, current)
                }
                _metadataState.update { it.copy(castIndex = merged) }
            }
        }
        viewModelScope.launch {
            delay(900)
            // One-shot: resolvePersonPhoto/loadTmdbCast own state
            // after this; collecting overwrote newer photos with
            // the just-saved map and recomposed the whole UI.
            val map = metadataRepository.personPhotos.first()
            _metadataState.update {
                // Merge, never overwrite photos resolved meanwhile.
                it.copy(personPhotos = map + it.personPhotos)
            }
        }
        viewModelScope.launch {
            // Persisted series episodes (v1.2.133): decode off-main
            // and seed the cache so reopening a series after
            // relaunch paints episodes + coloured Play instantly.
            // No startup delay and parallel decode (v1.2.134): the
            // old 250ms delay + serial decode meant a fast tap
            // after relaunch still waited on the panel.
            // One-shot ONLY (v1.2.135 root cause): collecting
            // forever meant EVERY dwell-prefetch cache save
            // (700ms debounce) re-decoded all 40 persisted series
            // in parallel on Dispatchers.Default, competing with
            // poster decode/scroll exactly while browsing Series.
            // This VM already has each fetched detail in memory.
            val map = metadataRepository.seriesDetailCache.first()
            run {
                val decoded = withContext(Dispatchers.Default) {
                    coroutineScope {
                        map.entries.map { (key, raw) ->
                            async {
                                val at = raw.substringBefore('\n')
                                    .toLongOrNull() ?: return@async null
                                val detail = runCatching {
                                    JsonUtil.json.decodeFromString(
                                        SeriesDetail.serializer(),
                                        raw.substringAfter('\n', ""),
                                    )
                                }.getOrNull() ?: return@async null
                                if (detail.episodes.isEmpty()) null
                                else Triple(key, at, detail)
                            }
                        }.mapNotNull { it.await() }
                    }
                }
                decoded.forEach { (key, at, detail) ->
                    val existingAt = synchronized(seriesCache) {
                        seriesCacheAt[key]
                    }
                    if (existingAt == null || at > existingAt) {
                        cacheSeriesDetail(key, detail, at, persist = false)
                    }
                }
            }
        }
        viewModelScope.launch {
            delay(900)
            // One-shot + off-main decode: collecting re-decoded
            // every cached cast list on Main after each save.
            val map = metadataRepository.tmdbCast.first()
            val decoded = withContext(Dispatchers.Default) {
                map.mapValues { (_, raw) ->
                    runCatching {
                        JsonUtil.json.decodeFromString(
                            kotlinx.serialization.builtins.ListSerializer(CastMember.serializer()), raw,
                        )
                    }.getOrDefault(emptyList())
                }.filterValues { it.isNotEmpty() }
            }
            _metadataState.update { it.copy(tmdbCast = decoded + it.tmdbCast) }
        }
        viewModelScope.launch {
            delay(900)
            val map = metadataRepository.filmography.first()
            filmographyCache = map + filmographyCache
        }
        viewModelScope.launch {
            delay(900)
            val map = metadataRepository.trailerCache.first()
            trailerCache = map + trailerCache
        }
        ChannelLogos.init(application, emptyMap())
        // Debounced cache persistence (v1.2.57): every rating/logo
        // resolution used to copy + DataStore-write the WHOLE map,
        // and the collector then re-read it — disk churn exactly
        // while scrolling settled. Coalesce to one write per burst.
        fun debouncedPersist(
            save: suspend (Map<String, String>) -> Unit,
        ): (Map<String, String>) -> Unit {
            var job: kotlinx.coroutines.Job? = null
            var latest: Map<String, String>? = null
            return { map ->
                latest = map
                job?.cancel()
                job = viewModelScope.launch(Dispatchers.IO) {
                    delay(2_000)
                    latest?.let { save(it) }
                }
            }
        }
        // Lazy rating persist (v1.2.122): prefetch resolves
        // thousands of titles; snapshot the map only when the
        // debounced write actually runs, and never let a
        // continuous prefetch stream postpone the write forever.
        // v1.2.123: 5s debounce / 60s max wait (was 2s/20s) —
        // serializing a 20k-entry map is CPU/IO that competed
        // with poster loading; a kill loses at most a minute of
        // background prefetch, which simply refetches.
        fun debouncedPersistLazy(
            save: suspend () -> Unit,
        ): () -> Unit {
            var job: kotlinx.coroutines.Job? = null
            var firstPendingMs = 0L
            return {
                val now = System.currentTimeMillis()
                if (job?.isActive != true) firstPendingMs = now
                val waitMs = minOf(5_000L, 60_000L - (now - firstPendingMs))
                    .coerceAtLeast(0L)
                job?.cancel()
                job = viewModelScope.launch(Dispatchers.IO) {
                    delay(waitMs)
                    save()
                }
            }
        }
        ChannelLogos.persist = debouncedPersist { metadataRepository.saveChannelLogos(it) }
        ImdbRatings.persist = debouncedPersistLazy {
            metadataRepository.saveImdbRatings(ImdbRatings.resolved.toMap())
        }
        viewModelScope.launch {
            delay(900)
            ChannelLogos.loadCached(metadataRepository.channelLogos.first())
        }
        // Rating caches load IMMEDIATELY (v1.2.122): the old 900ms
        // delay meant even cached chips popped in after launch.
        viewModelScope.launch {
            // One-shot: collecting re-decoded the 20k-entry map
            // and re-iterated it on Main after every persist.
            ImdbRatings.loadCached(metadataRepository.imdbRatings.first())
        }
        TmdbRatings.persist = debouncedPersistLazy {
            metadataRepository.saveTmdbRatings(TmdbRatings.resolved.toMap())
        }
        viewModelScope.launch {
            TmdbRatings.loadCached(metadataRepository.tmdbRatings.first())
        }
        com.neo.novastream.data.BackdropArt.persist =
            debouncedPersist { metadataRepository.saveBackdropArt(it) }
        viewModelScope.launch {
            delay(900)
            // One-shot: collecting forever re-decoded the whole map
            // on every DataStore emission (any pref change).
            com.neo.novastream.data.BackdropArt.loadCached(
                metadataRepository.backdropArt.first()
            )
        }
        SkipSegments.persist = debouncedPersist { metadataRepository.saveSkipSegments(it) }
        viewModelScope.launch {
            delay(900)
            SkipSegments.loadCached(metadataRepository.skipSegments.first())
        }
        com.neo.novastream.data.WikidataFranchise.persist =
            debouncedPersist { metadataRepository.saveFranchiseMembers(it) }
        viewModelScope.launch {
            com.neo.novastream.data.WikidataFranchise.loadCached(
                metadataRepository.franchiseMembers.first(),
            )
        }
    }

    /**
     * Paint Home from the persisted rows snapshot before the catalog
     * cache has decoded, so relaunch never sits on skeletons. Only
     * applies to the active profile, only while no catalog/rows are
     * published yet, and only when adult-hiding matches the snapshot.
     */
    private fun tryApplyHomeSnapshot() {
        val snapshot = lastHomeSnapshot ?: return
        val st = _state.value
        // Instant snapshot paint (v1.2.139): Home sometimes sat
        // empty because paint was gated on exact hideAdult /
        // hidden-set / viewer matches, and any startup race or
        // settings change silently skipped it forever. Only the
        // server profile must match now; every row is re-filtered
        // below with the CURRENT adult/maturity/hidden rules, so
        // a kids viewer still never sees adult titles.
        if (snapshot.profileId.isBlank() ||
            snapshot.profileId != st.activeProfileId
        ) {
            return
        }
        val hideNow = adultHiddenNow()
        val hiddenNow = hiddenKeysNow()
        // Cached Featured paints instantly, even if stale/day-old and
        // even if the catalog already published (v1.2.10: previously
        // a catalog!=null gate here plus a catalog-gated hero slot in
        // the UI hid the cached Featured for seconds on open).
        val cachedHero = Featured.cachedHero(
            snapshot, st.activeProfileId, adultHiddenNow(), hiddenKeysNow(),
        )
        if (st.catalog != null) {
            // Catalog already published: persisted rows must prove
            // their ids are current before painting (v1.2.225).
            // Exact-current entries swap to the catalog object;
            // stale ids wait for publish reconciliation to replace
            // or purge them instead of painting a dead copy.
            fun exactCurrent(items: List<StreamItem>): List<StreamItem> =
                if (st.itemIndex.isEmpty()) {
                    items
                } else {
                    items.mapNotNull { item ->
                        st.itemIndex["${item.type}_${item.id}"]?.takeIf {
                            CatalogReconcile.isExactCurrent(
                                CatalogReconcile.ref(item), it,
                            )
                        }
                    }
                }
            val smartKey = smartKey(snapshot.profileId, snapshot.catalogFetchedAt, snapshot.hideAdult)
            if (st.smartCollections.isEmpty() && snapshot.smartCollections.isNotEmpty() &&
                snapshot.catalogFetchedAt == st.catalog.fetchedAt
            ) {
                _state.update {
                    it.copy(
                        // Clean rows persisted by older versions:
                        // no quality-copy dupes, no title repeated
                        // across Home past the cap (v1.2.125).
                        smartCollections = SmartCollections.limitRepeats(
                            snapshot.smartCollections.map { row ->
                                SmartCollections.Collection(
                                    row.title,
                                    exactCurrent(row.items).filter {
                                        Visibility.isVisible(
                                            it, hideNow, hiddenNow,
                                        )
                                    },
                                )
                            },
                            SmartCollections.shownCounts(
                                listOf(
                                    st.recentlyAdded, st.topRated,
                                    st.spotlightItems,
                                )
                            ),
                        ),
                        smartCollectionsKey = smartKey,
                    )
                }
            }
            val exactHero = exactCurrent(cachedHero)
            if (st.heroItems.isEmpty() && exactHero.isNotEmpty()) {
                _state.update {
                    it.copy(
                        heroItems = exactHero,
                        heroIsFeatured = true,
                        heroProfileId = snapshot.profileId,
                    )
                }
            }
            return
        }
        if (st.heroItems.isNotEmpty() ||
            (snapshot.hero.isEmpty() && snapshot.recentlyAdded.isEmpty())
        ) {
            // Still paint cached counts/account instantly.
            if (st.visibleCounts == Triple(0, 0, 0) && snapshot.counts.any { it > 0 }) {
                _state.update {
                    it.copy(
                        visibleCounts = Triple(
                            snapshot.counts.getOrElse(0) { 0 },
                            snapshot.counts.getOrElse(1) { 0 },
                            snapshot.counts.getOrElse(2) { 0 },
                        ),
                        homeAccount = snapshotAccount(snapshot),
                    )
                }
            }
            return
        }
        AppLog.d("StreamoraPerf") { "home snapshot applied (pre-catalog paint)" }
        // Rows persisted by older versions can hold quality-copy
        // dupes (Breaking Bad + 4K in Top Rated) and one title
        // repeated across rows; clean before first paint (v1.2.125).
        val snapRecent = CatalogQuery.dedupeByTitle(
            snapshot.recentlyAdded.filter {
                Visibility.isVisible(it, hideNow, hiddenNow)
            }
        )
        val snapTop = CatalogQuery.dedupeByTitle(
            snapshot.topRated.filter {
                Visibility.isVisible(it, hideNow, hiddenNow)
            }
        )
        val snapSpot = CatalogQuery.dedupeByTitle(
            snapshot.spotlight.filter {
                Visibility.isVisible(it, hideNow, hiddenNow)
            }
        )
        val snapSmart = SmartCollections.limitRepeats(
            snapshot.smartCollections.map { row ->
                SmartCollections.Collection(
                    row.title,
                    row.items.filter {
                        Visibility.isVisible(
                            it, hideNow, hiddenNow,
                        )
                    },
                )
            },
            SmartCollections.shownCounts(listOf(snapRecent, snapTop, snapSpot)),
        )
        _state.update {
            it.copy(
                // Only the persisted Featured selection paints instantly.
                // A rating-based fallback hero stays hidden (reserved
                // skeleton slot) so Home never flashes old picks before
                // the real Featured arrives — the 3-stage flicker
                // Mohammed reported (v1.2.9).
                heroItems = cachedHero,
                heroIsFeatured = cachedHero.isNotEmpty(),
                heroProfileId = snapshot.profileId,
                recentlyAdded = snapRecent,
                topRated = snapTop,
                spotlightTitle = snapshot.spotlightTitle,
                spotlightItems = snapSpot,
                smartCollections = snapSmart,
                smartCollectionsKey = smartKey(
                    snapshot.profileId, snapshot.catalogFetchedAt, snapshot.hideAdult,
                ),
                visibleCounts = Triple(
                    snapshot.counts.getOrElse(0) { 0 },
                    snapshot.counts.getOrElse(1) { 0 },
                    snapshot.counts.getOrElse(2) { 0 },
                ),
                homeAccount = snapshotAccount(snapshot),
                derivedReady = true,
            )
        }
    }

    private fun smartKey(profileId: String, fetchedAt: Long, hideAdult: Boolean): String =
        "$profileId|$fetchedAt|$hideAdult|${Visibility.hiddenKey(hiddenKeysNow())}|${viewerKey()}"

    fun hiddenKeysNow(): Set<String> = Visibility.hiddenKeys(
        _state.value.hiddenCategories, _state.value.activeProfileId,
    )

    private fun snapshotAccount(snapshot: HomeSnapshot): AccountInfo? =
        if (snapshot.accountStatus.isBlank() && snapshot.accountExpDate <= 0L) null
        else AccountInfo(
            status = snapshot.accountStatus,
            expDate = snapshot.accountExpDate,
            maxConnections = snapshot.accountMaxConnections,
            activeConnections = snapshot.accountActiveConnections,
            isTrial = snapshot.accountIsTrial,
        )

    private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    /** v1.2.225 catalog reconciliation computed off-main at publish. */
    private data class PublishReconcile(
        val featured: CatalogReconcile.ItemsResult,
        val rawFeaturedCount: Int,
        val snapshotRecent: List<StreamItem>,
        val snapshotTop: List<StreamItem>,
        val snapshotSpotlight: List<StreamItem>,
        val snapshotSmart: List<SmartCollections.Collection>,
        val stateRecent: List<StreamItem>,
        val stateTop: List<StreamItem>,
        val stateSpotlight: List<StreamItem>,
        val continueRows: Pair<List<ContinueItem>, Boolean>,
        val historyRows: Pair<List<HistoryItem>, Boolean>,
        val favoriteRows: Pair<List<FavItem>, Boolean>,
        val watchedRows: Pair<List<FavItem>, Boolean>,
        val capturedContinue: List<ContinueItem>,
        val capturedHistory: List<HistoryItem>,
        val capturedFavorites: List<FavItem>,
        val capturedWatched: List<FavItem>,
        val capturedGroups: List<FavGroup>,
    )


    /**
     * Apply saved-row remaps computed at catalog publish. Only when
     * the captured lists are still current: a playback tick or user
     * mutation landing during derivation must never be overwritten.
     * In that case a bounded off-main retry reconciles the newer
     * lists instead.
     */
    private fun applyPublishReconcile(
        catalog: Catalog,
        profileId: String,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
        rec: PublishReconcile,
    ) {
        if (_state.value.catalog !== catalog ||
            catalogProfileId != profileId
        ) {
            return
        }
        val listsCurrent =
            allContinue === rec.capturedContinue &&
                allHistory === rec.capturedHistory &&
                allFavorites === rec.capturedFavorites &&
                allWatched === rec.capturedWatched &&
                allFavGroups === rec.capturedGroups
        if (!listsCurrent) {
            scheduleSavedReconcile(catalog, profileId, hideAdult, hiddenKeys, 1)
            return
        }
        var changed = false
        if (rec.continueRows.second) {
            allContinue = rec.continueRows.first
            changed = true
        }
        if (rec.historyRows.second) {
            allHistory = rec.historyRows.first
            changed = true
        }
        if (rec.favoriteRows.second) {
            allFavorites = rec.favoriteRows.first
            changed = true
            val full = allFavorites
            viewModelScope.launch { store.saveFavorites(full) }
        }
        if (rec.watchedRows.second) {
            allWatched = rec.watchedRows.first
            changed = true
            val full = allWatched
            viewModelScope.launch { store.saveWatched(full) }
        }
        // Group keys follow favorite remaps (same title, new id).
        val groupRemap = HashMap<String, String>()
        fun collectGroupRemap(
            before: List<FavItem>,
            after: List<FavItem>,
        ) {
            val afterByIdentity = after.associateBy {
                "${it.profileId}|${it.viewerId}|${it.type}|" +
                    CatalogQuery.titleKey(it.name)
            }
            for (row in before) {
                if (row.profileId != profileId) continue
                val next = afterByIdentity[
                    "${row.profileId}|${row.viewerId}|${row.type}|" +
                        CatalogQuery.titleKey(row.name)
                ] ?: continue
                if (next.itemId != row.itemId) {
                    groupRemap["${row.type}_${row.itemId}"] =
                        "${next.type}_${next.itemId}"
                }
            }
        }
        collectGroupRemap(rec.capturedFavorites, rec.favoriteRows.first)
        collectGroupRemap(rec.capturedWatched, rec.watchedRows.first)
        if (groupRemap.isNotEmpty()) {
            val groups = allFavGroups.map { group ->
                if (group.profileId != profileId) {
                    group
                } else {
                    group.copy(
                        itemKeys = group.itemKeys
                            .map { groupRemap[it] ?: it }
                            .distinct(),
                    )
                }
            }
            if (groups != allFavGroups) {
                allFavGroups = groups
                changed = true
                viewModelScope.launch { store.saveFavGroups(groups) }
            }
            // Last-live key follows a remapped channel.
            val liveRemap = groupRemap.entries.firstOrNull {
                it.key.startsWith("${ContentType.LIVE}_")
            }
            val lastKey = _state.value.lastLiveKey
            if (liveRemap != null && lastKey.isNotBlank()) {
                val oldId = liveRemap.key.substringAfter('_')
                val newId = liveRemap.value.substringAfter('_')
                if (lastKey.endsWith("|$oldId")) {
                    val nextKey = lastKey.removeSuffix(oldId) + newId
                    _state.update { it.copy(lastLiveKey = nextKey) }
                    viewModelScope.launch { store.setLastLiveKey(nextKey) }
                }
            }
        }
        if (rec.continueRows.second || rec.historyRows.second) {
            queueContinueHistoryPersist(immediate = true)
        }
        if (changed) {
            publishViewerState()
            sync.schedule()
        }
    }

    private fun scheduleSavedReconcile(
        catalog: Catalog,
        profileId: String,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
        attempt: Int,
    ) {
        if (attempt > 3) return
        val capturedContinue = allContinue
        val capturedHistory = allHistory
        val capturedFavorites = allFavorites
        val capturedWatched = allWatched
        val capturedGroups = allFavGroups
        viewModelScope.launch {
            val rec = withContext(Dispatchers.Default) {
                val refs = ArrayList<CatalogReconcile.Ref>()
                capturedContinue.filter { it.profileId == profileId }
                    .forEach { refs.add(CatalogReconcile.ref(it)) }
                capturedHistory.filter { it.profileId == profileId }
                    .forEach { refs.add(CatalogReconcile.ref(it)) }
                capturedFavorites.filter { it.profileId == profileId }
                    .forEach { refs.add(CatalogReconcile.ref(it)) }
                capturedWatched.filter { it.profileId == profileId }
                    .forEach { refs.add(CatalogReconcile.ref(it)) }
                val resolver = CatalogReconcile.Resolver(
                    catalog, _state.value.itemIndex, hideAdult, hiddenKeys, refs,
                )
                PublishReconcile(
                    featured = CatalogReconcile.ItemsResult(
                        emptyList(), false, 0, 0,
                    ),
                    rawFeaturedCount = 0,
                    snapshotRecent = emptyList(),
                    snapshotTop = emptyList(),
                    snapshotSpotlight = emptyList(),
                    snapshotSmart = emptyList(),
                    stateRecent = emptyList(),
                    stateTop = emptyList(),
                    stateSpotlight = emptyList(),
                    continueRows = resolver.remapContinue(
                        capturedContinue, profileId,
                    ),
                    historyRows = resolver.remapHistory(
                        capturedHistory, profileId,
                    ),
                    favoriteRows = resolver.remapFavorites(
                        capturedFavorites, profileId,
                    ),
                    watchedRows = resolver.remapFavorites(
                        capturedWatched, profileId,
                    ),
                    capturedContinue = capturedContinue,
                    capturedHistory = capturedHistory,
                    capturedFavorites = capturedFavorites,
                    capturedWatched = capturedWatched,
                    capturedGroups = capturedGroups,
                )
            }
            if (_state.value.catalog !== catalog) return@launch
            val listsCurrent =
                allContinue === capturedContinue &&
                    allHistory === capturedHistory &&
                    allFavorites === capturedFavorites &&
                    allWatched === capturedWatched &&
                    allFavGroups === capturedGroups
            if (!listsCurrent) {
                scheduleSavedReconcile(
                    catalog, profileId, hideAdult, hiddenKeys, attempt + 1,
                )
            } else {
                applyPublishReconcile(
                    catalog, profileId, hideAdult, hiddenKeys, rec,
                )
            }
        }
    }

    /**
     * Current-catalog object for a possibly stale item (Featured /
     * detail tap before publish reconciliation landed). Null when
     * the title is gone with no provable replacement. Pre-catalog
     * instant paint returns the item unchanged: nothing to validate
     * against yet.
     */
    private suspend fun resolveCurrentItem(item: StreamItem): StreamItem? {
        val st = _state.value
        val catalog = st.catalog ?: return item
        if (st.itemIndex.isEmpty()) return item
        val exact = st.itemIndex["${item.type}_${item.id}"]
        if (CatalogReconcile.isExactCurrent(
                CatalogReconcile.ref(item), exact,
            )
        ) {
            return exact
        }
        return withContext(Dispatchers.Default) {
            CatalogReconcile.Resolver(
                catalog, st.itemIndex, adultHiddenNow(), hiddenKeysNow(),
                listOf(CatalogReconcile.ref(item)),
            ).resolve(CatalogReconcile.ref(item), visibleOnly = false)
        }
    }

    private suspend fun resolveCurrentContinue(
        row: ContinueItem,
    ): ContinueItem? {
        val st = _state.value
        val catalog = st.catalog ?: return row
        if (st.itemIndex.isEmpty() ||
            row.directUrl.startsWith("file://") ||
            row.directUrl.startsWith("content://")
        ) {
            return row
        }
        val exact = st.itemIndex["${row.type}_${row.itemId}"]
        if (CatalogReconcile.isExactCurrent(
                CatalogReconcile.ref(row), exact,
            )
        ) {
            return row
        }
        return withContext(Dispatchers.Default) {
            val resolver = CatalogReconcile.Resolver(
                catalog, st.itemIndex, adultHiddenNow(), hiddenKeysNow(),
                listOf(CatalogReconcile.ref(row)),
            )
            val mapped = resolver.remapContinue(
                listOf(row), row.profileId,
            ).first.firstOrNull()
            // remap keeps the row when no replacement exists; that
            // stale row must not play.
            mapped?.takeIf {
                CatalogReconcile.isExactCurrent(
                    CatalogReconcile.ref(it),
                    st.itemIndex["${it.type}_${it.itemId}"],
                )
            }
        }
    }

    /** One shared client (connection pool) per user-agent, not one per call. */
    private fun api(): XtreamApi =
        catalogRepository.api(_state.value.settings.effectiveUserAgent())

    private fun apiForPreset(preset: String): XtreamApi =
        catalogRepository.apiForUserAgent(
            _state.value.settings.copy(userAgentPreset = preset)
                .effectiveUserAgent(),
        )

    fun currentUserAgentPreset(): String = _state.value.settings.userAgentPreset

    fun alternateUserAgentPreset(): String =
        LoginDiagnostics.alternatePreset(currentUserAgentPreset())

    fun applyUserAgentPreset(preset: String) {
        updateSettings { it.copy(userAgentPreset = preset) }
    }

    fun passwordFor(profile: Profile): String = Crypto.decrypt(profile.passwordEnc)

    // ---- Profiles ----

    /**
     * Test a profile. Normal test tries the primary server, then the
     * user-entered backup server (labelled via [TestProfileResult.viaBackup]).
     * An alternate-user-agent retry is user-initiated after an HTML failure
     * and deliberately stays on the same primary host only.
     */
    suspend fun testProfile(
        profile: Profile,
        plainPassword: String,
        alternateUserAgentPreset: String? = null,
    ): Result<TestProfileResult> {
        val preset = alternateUserAgentPreset ?: currentUserAgentPreset()
        val client = if (alternateUserAgentPreset == null) api() else apiForPreset(preset)
        return try {
            when (profile.type) {
                ProfileType.XTREAM -> {
                    val outcome = client.authenticateWithBackup(
                        profile = profile,
                        password = plainPassword,
                        allowBackup = alternateUserAgentPreset == null,
                    )
                    Result.success(
                        TestProfileResult(
                            account = outcome.account,
                            viaBackup = outcome.viaBackup,
                            userAgentPreset = preset,
                            primaryErrorMessage = outcome.primaryErrorMessage,
                        )
                    )
                }
                ProfileType.M3U -> {
                    client.fetchM3u(profile.m3uUrl)
                    Result.success(TestProfileResult(account = null, userAgentPreset = preset))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun saveProfile(profile: Profile, plainPassword: String?, makeActive: Boolean) {
        viewModelScope.launch {
            val toSave = if (plainPassword != null) {
                // On encryption failure keep the previously saved password
                // instead of silently wiping it.
                val encrypted = Crypto.encrypt(plainPassword)
                if (encrypted != null) profile.copy(passwordEnc = encrypted) else profile
            } else profile
            val current = _state.value.profiles.toMutableList()
            val idx = current.indexOfFirst { it.id == toSave.id }
            if (idx >= 0) current[idx] = toSave else current.add(toSave)
            store.saveProfiles(current)
            sync.schedule()
            if (makeActive || _state.value.activeProfileId.isBlank()) {
                store.setActiveProfile(toSave.id)
            }
            if (toSave.id == _state.value.activeProfileId) {
                loadedProfileId = ""
                loadCatalog(toSave, profileEdited = true)
            }
        }
    }

    fun newProfileId(): String = UUID.randomUUID().toString()

    fun deleteProfile(id: String) {
        // Stop an in-flight load for this profile FIRST (synchronously,
        // before any async delete): its cache write checks the guard
        // at commit time, so the deleted cache cannot resurrect, and
        // its handlers cannot republish the deleted catalog.
        if (id == catalogLoadProfileId || id == _state.value.activeProfileId) {
            catalogVm.invalidate()
            catalogJob?.cancel()
        }
        if (_state.value.activeProfileId == id) {
            clearSearchIndex()
            _catalogLoadState.update { it.copy(loadStep = "") }
            _state.update {
                it.copy(
                    catalog = null, catalogError = null,
                    catalogLoading = false, showLoadingScreen = false,
                    catalogUpdating = false,
                    heroItems = emptyList(), recentlyAdded = emptyList(),
                    topRated = emptyList(), spotlightItems = emptyList(),
                    spotlightTitle = "", smartCollections = emptyList(),
                    smartCollectionsKey = "", itemIndex = emptyMap(),
                    titleIndex = null,
                )
            }
        }
        viewModelScope.launch {
            val st = _state.value
            val remaining = st.profiles.filter { it.id != id }
            // Full lists, not the active viewer's slice: deleting
            // a server removes every viewer's rows on it and
            // must not touch other servers' viewers.
            val cleaned = ProfileCleanup.clean(
                profileId = id,
                favorites = allFavorites,
                watchlist = allFavorites,
                watched = allWatched,
                history = allHistory,
                continueWatching = allContinue,
                groups = allFavGroups,
                hiddenCategories = st.hiddenCategories,
                reminders = st.reminders,
                castIndex = _metadataState.value.castIndex,
                downloads = emptyList(), // local-only, excluded from Bridge
                lastLiveKey = st.lastLiveKey,
                homeSnapshotProfileId = lastHomeSnapshot?.profileId ?: "",
            )
            // Cancel reminder alarms + delete owned download files.
            cleaned.removedReminders.forEach { removeReminderAlarm(it) }
            cleaned.removedDownloads.forEach { deleteDownloadFiles(it) }
            store.saveProfiles(remaining)
            store.saveFavorites(cleaned.favorites)
            store.saveWatchlist(cleaned.watchlist)
            store.saveWatched(cleaned.watched)
            invalidateContinueHistoryPersist(
                cleaned.continueWatching, cleaned.history,
            )
            store.saveContinueAndHistory(
                cleaned.continueWatching, cleaned.history,
            )
            store.saveFavGroups(cleaned.groups)
            store.saveHiddenCategories(cleaned.hiddenCategories)
            store.saveReminders(cleaned.reminders)
            metadataRepository.saveCastIndex(cleaned.castIndex)
            downloadsRepository.saveEntries(cleaned.downloads)
            allFavorites = cleaned.favorites
            allWatched = cleaned.watched
            allHistory = cleaned.history
            allContinue = cleaned.continueWatching
            allFavGroups = cleaned.groups
            // The server's viewer profiles go with it.
            allViewers = allViewers.filter {
                it.serverProfileId != id
            }
            store.saveViewerProfiles(allViewers)
            if (rememberedViewers.containsKey(id)) {
                rememberedViewers = rememberedViewers - id
                store.saveActiveViewers(rememberedViewers)
            }
            // Batch C per-profile cleanup.
            val keptTaste = allTaste.filter { it.profileId != id }
            allTaste = keptTaste
            store.saveTasteSignals(keptTaste)
            val keptNewEpisodes = st.newEpisodeIds
                .filterKeys { !it.startsWith("${id}_") }
            store.saveNewEpisodes(
                keptNewEpisodes.mapValues { (_, ids) ->
                    ids.joinToString(",")
                },
            )
            synchronized(visitBaselines) {
                visitBaselines.remove(id)
                baselineJobs.remove(id)?.cancel()
            }
            runCatching {
                val baselines = store.seriesStampBaselines.first()
                val kept = baselines.filterKeys {
                    !it.startsWith("$id|")
                }
                if (kept.size != baselines.size) {
                    store.saveSeriesStampBaselines(kept)
                }
            }
            _state.update {
                it.copy(
                    newEpisodeIds = keptNewEpisodes,
                    catalogDiff = Discovery.CatalogDiff(),
                    versionsByItemKey = emptyMap(),
                )
            }
            publishViewerState()
            sync.schedule()
            if (cleaned.lastLiveKey != st.lastLiveKey) {
                store.setLastLiveKey(cleaned.lastLiveKey)
            }
            if (cleaned.clearHomeSnapshot) {
                lastHomeSnapshot = null
                store.saveHomeSnapshot(HomeSnapshot())
            }
            catalogRepository.deleteCatalogCache(id)
            runCatching { castDb.deleteProfile(id) }
            _metadataState.update {
                it.copy(externalActorTitles = emptyMap())
            }
            synchronized(similarCache) { similarCache.clear() }
            if (st.activeProfileId == id) {
                store.setActiveProfile(remaining.firstOrNull()?.id ?: "")
            }
        }
    }

    private fun removeReminderAlarm(reminder: EpgReminder) {
        ReminderScheduler.cancel(getApplication<Application>(), reminder)
    }

    private fun deleteDownloadFiles(entry: DownloadEntry) {
        val context = getApplication<Application>()
        // Batch D: a finished file in the user's SAF folder is
        // deleted through DocumentsContract; app-folder staging
        // (.part etc.) is cleaned below either way.
        if (entry.storageUri.isNotBlank()) {
            DownloadStorage.deleteDocument(context, entry.storageUri)
        }
        entry.subtitles.forEach { sub ->
            if (sub.storageUri.isNotBlank()) DownloadStorage.deleteDocument(context, sub.storageUri)
            if (sub.fileName.isNotBlank()) runCatching {
                java.io.File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "subtitles/" + java.io.File(sub.fileName).name).delete()
            }
        }
        if (entry.downloadId < 0) {
            downloadsRepository.cancel(entry.downloadId)
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            runCatching { java.io.File(dir, java.io.File(entry.fileName).name).delete() }
            runCatching {
                java.io.File(dir, java.io.File(entry.fileName).name + ".part").delete()
            }
            runCatching {
                java.io.File(dir, java.io.File(entry.fileName).name + ".part.meta").delete()
            }
        } else {
            val dm = context.getSystemService(
                Context.DOWNLOAD_SERVICE
            ) as DownloadManager
            runCatching { dm.remove(entry.downloadId) }
        }
    }

    fun switchProfile(id: String) {
        // Parental re-lock (audit v1.2.83): an adult unlock must
        // not carry into another profile's catalog.
        if (id != _state.value.activeProfileId) lockAdult()
        viewModelScope.launch { store.setActiveProfile(id) }
    }

    /** Adult hidden by parental lock OR a restricted viewer. */
    private fun adultHiddenNow(): Boolean =
        (_state.value.settings.parentalEnabled &&
            !_state.value.adultUnlocked) ||
            MaturityFilter.hidesAdult(
                currentViewer()?.maturity ?: ViewerMaturity.ADULT,
            )

    /** Server routing of the last published catalog (backup or not). */
    private var lastCatalogViaBackup: Boolean? = null

    /**
     * True when the published catalog for [profile] came from its
     * backup server: playback/detail URLs must target backup first
     * (ids belong there), primary becomes the fallback.
     */
    private fun catalogViaBackup(profile: Profile): Boolean =
        catalogProfileId == profile.id &&
            _state.value.catalog?.viaBackupServer == true

    private fun effectiveProfile(profile: Profile): Profile =
        XtreamApi.effectiveProfile(profile, catalogViaBackup(profile))

    private fun fallbackProfile(profile: Profile): Profile? =
        XtreamApi.fallbackProfile(profile, catalogViaBackup(profile))

    /**
     * Publish a catalog plus its derived data (hero picks, visible counts,
     * item index), computed on Dispatchers.Default. Doing this work in
     * composition over ~60k items was the main source of UI lag.
     */
    /**
     * Persisted series-stamp baseline scope: profile + a hash of
     * the server identity (never the raw server/username/URL), so
     * editing a profile onto another server reseeds instead of
     * comparing another panel's ids/stamps. Backup-routed catalogs
     * scope separately for the same reason.
     */
    private fun seriesStampScope(
        profileId: String,
        viaBackupServer: Boolean,
    ): String {
        val profile = _state.value.profiles
            .firstOrNull { it.id == profileId }
        val identity = listOf(
            profile?.type?.name.orEmpty(),
            profile?.server.orEmpty().trim().lowercase(),
            profile?.username.orEmpty().trim(),
            profile?.m3uUrl.orEmpty().trim(),
            if (viaBackupServer) "backup" else "primary",
        ).joinToString("|")
        val digest = java.security.MessageDigest
            .getInstance("SHA-256")
            .digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return "$profileId|$digest"
    }

    /** Capture the visit-start baseline once per profile (off-main). */
    private fun ensureVisitBaseline(profileId: String, catalog: Catalog): Job? {
        synchronized(visitBaselines) {
            if (profileId in visitBaselines) return null
            baselineJobs[profileId]?.let { return it }
            val job = viewModelScope.launch {
                val baseline = withContext(Dispatchers.Default) {
                    Discovery.baselineOf(catalog)
                }
                synchronized(visitBaselines) {
                    if (profileId !in visitBaselines) {
                        visitBaselines[profileId] = baseline
                    }
                    baselineJobs.remove(profileId)
                }
            }
            baselineJobs[profileId] = job
            return job
        }
    }

    private fun publishCatalog(
        rawCatalog: Catalog,
        profileId: String = catalogProfileId,
        adultMarked: Boolean = false,
        catalogRefresh: Boolean = false,
    ) {
        // Detail/episode ids are server-specific: a primary<->backup
        // routing change invalidates cached details.
        if (lastCatalogViaBackup != null &&
            lastCatalogViaBackup != rawCatalog.viaBackupServer
        ) {
            // runCatching: caches are declared later in the class.
            runCatching {
                synchronized(detailCache) { detailCache.clear() }
                synchronized(seriesCache) { seriesCache.clear() }
            }
        }
        lastCatalogViaBackup = rawCatalog.viaBackupServer
        // Parental: items in adult categories are adult even when
        // their own name/flag is innocuous.
        val adultCats = (rawCatalog.liveCategories + rawCatalog.vodCategories +
            rawCatalog.seriesCategories)
            .filter { AdultFilter.isAdult(it.name) }
            .map { "${it.type}_${it.id}" }.toSet()
        fun mark(items: List<StreamItem>) = if (adultCats.isEmpty()) items else
            items.map {
                if (!it.isAdult && "${it.type}_${it.categoryId}" in adultCats)
                    it.copy(isAdult = true) else it
            }
        if (adultCats.isNotEmpty() && !adultMarked) {
            // Mark off-main (v1.2.136): mapping ~60k items ran on
            // Main at publish, exactly when scrolling starts.
            viewModelScope.launch {
                val marked = withContext(Dispatchers.Default) {
                    rawCatalog.copy(
                        live = mark(rawCatalog.live),
                        vod = mark(rawCatalog.vod),
                        series = mark(rawCatalog.series),
                    )
                }
                publishCatalog(
                    marked, profileId, adultMarked = true,
                    catalogRefresh = catalogRefresh,
                )
            }
            return
        }
        val catalog = rawCatalog
        if (searchIndexCatalog !== catalog) clearSearchIndex()
        catalogProfileId = profileId
        val baselineJob = ensureVisitBaseline(profileId, catalog)
        val hiddenKeys = hiddenKeysNow()
        _state.update { it.copy(catalog = catalog, catalogError = null) }
        derivedJob?.cancel()
        indexJob?.cancel()
        val hideAdult = adultHiddenNow()
        // Phase A — Home first paint only: single-pass bounded derivation
        // + item index. v1.2.4 gated the skeleton on ALL derived work
        // (search-token warm over 60k names, people index, title index,
        // full sorts with per-comparison IMDb key building), so Home
        // sat on shimmer for seconds. Nothing heavy gates content now.
        derivedJob = viewModelScope.launch {
            val startNs = System.nanoTime()
            val key = smartKey(profileId, catalog.fetchedAt, hideAdult)
            val retainedSmart = _state.value.smartCollections
                .takeIf { _state.value.smartCollectionsKey == key && it.isNotEmpty() }
                ?: lastHomeSnapshot?.takeIf {
                    it.profileId == profileId && it.hideAdult == hideAdult &&
                        it.hiddenKey == Visibility.hiddenKey(hiddenKeys) &&
                        snapshotViewerMatches(it) &&
                        it.catalogFetchedAt == catalog.fetchedAt &&
                        it.smartCollections.isNotEmpty()
                }?.smartCollections?.map { row ->
                    SmartCollections.Collection(row.title, row.items)
                }
            // Baseline/diff/versions are deferred below: joining
            // the baseline here delayed Home rows behind two extra
            // full-catalog passes (polish audit thundering herd).
            val tasteHiddenKeys = Taste.hiddenKeys(
                _state.value.tasteSignals, profileId,
            )
            // v1.2.225: capture every persisted/displayed reference
            // that must prove its id against THIS catalog. A panel
            // re-upload changes the stream id; Featured/Home rows
            // and Continue/History/Favorites used to keep playing
            // the removed copy forever.
            val snapshotAtPublish = lastHomeSnapshot?.takeIf {
                it.profileId == profileId && it.hideAdult == hideAdult &&
                    it.hiddenKey == Visibility.hiddenKey(hiddenKeys) &&
                    snapshotViewerMatches(it)
            }
            val stateAtPublish = _state.value
            val rawFeatured = when {
                stateAtPublish.heroIsFeatured &&
                    stateAtPublish.heroProfileId == profileId &&
                    stateAtPublish.heroItems.isNotEmpty() ->
                    stateAtPublish.heroItems
                else -> Featured.cachedHero(
                    snapshotAtPublish, profileId, hideAdult, hiddenKeys,
                )
            }
            val capturedContinue = allContinue
            val capturedHistory = allHistory
            val capturedFavorites = allFavorites
            val capturedWatched = allWatched
            val capturedGroups = allFavGroups
            val derivedAll =
                withContext(Dispatchers.Default) {
                val derivedRaw = CatalogQuery.homeDerived(
                    catalog, hideAdult,
                    java.util.Calendar.getInstance()
                        .get(java.util.Calendar.DAY_OF_YEAR),
                    imdbCache = ImdbRatings.resolved.toMap(),
                    tmdbCache = TmdbRatings.resolved.toMap(),
                    hiddenKeys = hiddenKeys,
                )
                // Taste-hidden titles leave Home rows (Batch C).
                val derived = if (tasteHiddenKeys.isEmpty()) {
                    derivedRaw
                } else {
                    fun List<StreamItem>.visible() = filter {
                        Taste.itemKey(it) !in tasteHiddenKeys
                    }
                    derivedRaw.copy(
                        heroItems = derivedRaw.heroItems.visible(),
                        recentlyAdded = derivedRaw.recentlyAdded.visible(),
                        topRated = derivedRaw.topRated.visible(),
                        spotlightItems = derivedRaw.spotlightItems.visible(),
                    )
                }
                val itemIndex = CatalogQuery.itemIndex(catalog)
                // Reconcile persisted/displayed references against
                // this catalog, off-main, inside the derivation
                // that already runs at publish. Exact-current refs
                // (the normal case) trigger no catalog scan.
                val refs = ArrayList<CatalogReconcile.Ref>()
                fun addItems(items: List<StreamItem>) {
                    items.forEach { refs.add(CatalogReconcile.ref(it)) }
                }
                addItems(rawFeatured)
                snapshotAtPublish?.let { snap ->
                    addItems(snap.hero)
                    addItems(snap.recentlyAdded)
                    addItems(snap.topRated)
                    addItems(snap.spotlight)
                    snap.smartCollections.forEach { addItems(it.items) }
                }
                addItems(stateAtPublish.recentlyAdded)
                addItems(stateAtPublish.topRated)
                addItems(stateAtPublish.spotlightItems)
                stateAtPublish.smartCollections.forEach { addItems(it.items) }
                retainedSmart?.forEach { addItems(it.items) }
                capturedContinue.filter { it.profileId == profileId }
                    .forEach { refs.add(CatalogReconcile.ref(it)) }
                capturedHistory.filter { it.profileId == profileId }
                    .forEach { refs.add(CatalogReconcile.ref(it)) }
                capturedFavorites.filter { it.profileId == profileId }
                    .forEach { refs.add(CatalogReconcile.ref(it)) }
                capturedWatched.filter { it.profileId == profileId }
                    .forEach { refs.add(CatalogReconcile.ref(it)) }
                val resolver = CatalogReconcile.Resolver(
                    catalog, itemIndex, hideAdult, hiddenKeys, refs,
                )
                fun reconcileRow(
                    items: List<StreamItem>,
                ): List<StreamItem> =
                    resolver.resolveItems(items).items
                fun reconcileSmart(
                    rows: List<SmartCollections.Collection>,
                ): List<SmartCollections.Collection> =
                    rows.mapNotNull { row ->
                        val items = reconcileRow(row.items)
                        if (items.isEmpty()) null
                        else SmartCollections.Collection(row.title, items)
                    }
                val reconcile = PublishReconcile(
                    featured = resolver.resolveItems(rawFeatured),
                    rawFeaturedCount = rawFeatured.size,
                    snapshotRecent = reconcileRow(
                        snapshotAtPublish?.recentlyAdded.orEmpty(),
                    ),
                    snapshotTop = reconcileRow(
                        snapshotAtPublish?.topRated.orEmpty(),
                    ),
                    snapshotSpotlight = reconcileRow(
                        snapshotAtPublish?.spotlight.orEmpty(),
                    ),
                    snapshotSmart = reconcileSmart(
                        snapshotAtPublish?.smartCollections?.map { row ->
                            SmartCollections.Collection(row.title, row.items)
                        }.orEmpty(),
                    ),
                    stateRecent = reconcileRow(stateAtPublish.recentlyAdded),
                    stateTop = reconcileRow(stateAtPublish.topRated),
                    stateSpotlight = reconcileRow(
                        stateAtPublish.spotlightItems,
                    ),
                    continueRows = resolver.remapContinue(
                        capturedContinue, profileId,
                    ),
                    historyRows = resolver.remapHistory(
                        capturedHistory, profileId,
                    ),
                    favoriteRows = resolver.remapFavorites(
                        capturedFavorites, profileId,
                    ),
                    watchedRows = resolver.remapFavorites(
                        capturedWatched, profileId,
                    ),
                    capturedContinue = capturedContinue,
                    capturedHistory = capturedHistory,
                    capturedFavorites = capturedFavorites,
                    capturedWatched = capturedWatched,
                    capturedGroups = capturedGroups,
                )
                Quint(
                    derived,
                    itemIndex,
                    // Precompute with the other Home rows during catalog
                    // load; reuse retained/disk rows for same catalog.
                    // Repeat cap counts the main rows too, so a title
                    // already in Recently Added + Top Rated does not
                    // also fill every smart row (v1.2.125). Retained
                    // rows are reconciled first: a re-uploaded title
                    // swaps to its current copy, a removed one purges.
                    retainedSmart?.let { rows ->
                        SmartCollections.limitRepeats(
                            reconcileSmart(rows),
                            SmartCollections.shownCounts(
                                listOf(
                                    derived.recentlyAdded, derived.topRated,
                                    derived.spotlightItems,
                                )
                            ),
                        )
                    } ?: emptyList<SmartCollections.Collection>(),
                    reconcile,
                    emptyMap<String, List<StreamItem>>(),
                )
            }
            val home = derivedAll.a
            val itemIndex = derivedAll.b
            val smartCollections: List<SmartCollections.Collection> =
                if (tasteHiddenKeys.isEmpty()) {
                derivedAll.c
            } else {
                derivedAll.c.mapNotNull { row ->
                    val items = row.items.filter {
                        Taste.itemKey(it) !in tasteHiddenKeys
                    }
                    if (items.isEmpty()) null
                    else SmartCollections.Collection(row.title, items)
                }
            }
            AppLog.d("StreamoraPerf") {
                "home derived in ${(System.nanoTime() - startNs) / 1_000_000}ms " +
                    "(${catalog.live.size}/${catalog.vod.size}/${catalog.series.size})"
            }
            if (_state.value.catalog !== catalog) return@launch
            // ---- Home stability (v1.2.9) + reconciliation ----
            // Mohammed: Home changed 3 times — snapshot rows, then old
            // rating hero, then TMDB Featured. Home paints ONCE, with
            // one correctness exception (v1.2.225): a Featured/Home
            // entry whose stream id was removed/re-uploaded swaps to
            // the current copy or purges at publish. A dead copy must
            // never keep painting just because it was stable.
            val rec = derivedAll.d
            val snapshot = snapshotAtPublish
            val st = _state.value
            val keepRows = snapshot != null &&
                snapshot.catalogFetchedAt == catalog.fetchedAt &&
                st.recentlyAdded.isNotEmpty()
            val displayedFeatured = rec.featured.items
            val displayedFeaturedDay = if (displayedFeatured.isEmpty()) {
                -1
            } else {
                snapshot?.featuredDay ?: -1
            }
            val featuredNeedsRepair =
                rec.featured.purged > 0 ||
                    (rec.rawFeaturedCount > 0 && displayedFeatured.size < 3)
            _state.update {
                it.copy(
                    heroItems = displayedFeatured,
                    heroIsFeatured = displayedFeatured.isNotEmpty(),
                    heroProfileId = profileId,
                    visibleCounts = home.visibleCounts,
                    homeAccount = catalog.account ?: it.homeAccount,
                    itemIndex = itemIndex,
                    // Empty derivation never blanks a painted Home,
                    // but retained rows are the RECONCILED ones.
                    recentlyAdded = when {
                        keepRows -> rec.snapshotRecent
                            .ifEmpty { rec.stateRecent }
                        home.recentlyAdded.isEmpty() &&
                            it.recentlyAdded.isNotEmpty() -> rec.stateRecent
                        else -> home.recentlyAdded
                    },
                    topRated = when {
                        keepRows -> rec.snapshotTop.ifEmpty { rec.stateTop }
                        home.topRated.isEmpty() &&
                            it.topRated.isNotEmpty() -> rec.stateTop
                        else -> home.topRated
                    },
                    spotlightTitle = if (keepRows ||
                        (home.spotlightItems.isEmpty() &&
                            it.spotlightItems.isNotEmpty())
                    ) {
                        it.spotlightTitle
                    } else {
                        home.spotlightTitle
                    },
                    spotlightItems = when {
                        keepRows -> rec.snapshotSpotlight
                            .ifEmpty { rec.stateSpotlight }
                        home.spotlightItems.isEmpty() &&
                            it.spotlightItems.isNotEmpty() ->
                            rec.stateSpotlight
                        else -> home.spotlightItems
                    },
                    smartCollections = smartCollections,
                    smartCollectionsKey = key,
                    // Keep previous diff/versions until the deferred
                    // idle pass replaces them: no row/pill flicker.
                    catalogDiff = it.catalogDiff,
                    versionsByItemKey = it.versionsByItemKey,
                    derivedReady = true,
                )
            }
            // Saved rows remap onto re-uploaded copies in the same
            // publish, so Continue/My List/Recently Watched play
            // the current id from this frame on.
            applyPublishReconcile(catalog, profileId, hideAdult, hiddenKeys, rec)
            fun snapshotWith(
                hero: List<StreamItem>,
                isFeatured: Boolean,
                day: Int,
            ) = HomeSnapshot(
                profileId = profileId,
                catalogFetchedAt = catalog.fetchedAt,
                hideAdult = hideAdult,
                hiddenKey = Visibility.hiddenKey(hiddenKeys),
                viewerKey = viewerKey(),
                hero = hero,
                // Fallbacks are reconciled rows only: raw snapshot
                // rows would resurrect removed ids next launch.
                recentlyAdded = home.recentlyAdded.ifEmpty {
                    rec.snapshotRecent
                },
                topRated = home.topRated.ifEmpty { rec.snapshotTop },
                spotlightTitle = home.spotlightTitle.ifBlank {
                    snapshot?.spotlightTitle ?: ""
                },
                spotlight = home.spotlightItems.ifEmpty {
                    rec.snapshotSpotlight
                },
                smartCollections = smartCollections.ifEmpty {
                    rec.snapshotSmart
                }.map { row ->
                    SmartCollectionSnapshot(row.title, row.items)
                },
                counts = listOf(
                    home.visibleCounts.first,
                    home.visibleCounts.second,
                    home.visibleCounts.third,
                ),
                featuredDay = day,
                heroIsFeatured = isFeatured,
                accountStatus = catalog.account?.status ?: "",
                accountExpDate = catalog.account?.expDate ?: 0L,
                accountMaxConnections = catalog.account?.maxConnections ?: 0,
                accountActiveConnections = catalog.account?.activeConnections ?: 0,
                accountIsTrial = catalog.account?.isTrial ?: false,
            )
            suspend fun persistSnapshot(snapshot: HomeSnapshot) {
                lastHomeSnapshot = snapshot
                store.saveHomeSnapshot(snapshot)
            }
            // Persist rows + displayed Featured for instant stable
            // paint on next launch. An empty hero persists ONLY when
            // reconciliation proved the cached selection stale
            // (purged): never when the snapshot simply has not
            // emitted yet (v1.2.10).
            when {
                displayedFeatured.isNotEmpty() -> persistSnapshot(
                    snapshotWith(
                        displayedFeatured, true, displayedFeaturedDay,
                    ),
                )
                featuredNeedsRepair -> persistSnapshot(
                    snapshotWith(emptyList(), false, -1),
                )
                smartCollections.isNotEmpty() && snapshot != null ->
                    persistSnapshot(
                        snapshotWith(emptyList(), false, -1),
                    )
            }
            // Featured refresh: famous/popular only (TMDB trending+
            // popular matched to his catalog).
            launch {
                val day = java.util.Calendar.getInstance()
                    .get(java.util.Calendar.DAY_OF_YEAR)
                // Today's Featured already on screen and every id
                // proved current: nothing to do. A purge forces a
                // rematch even same-day (v1.2.225).
                if (displayedFeatured.isNotEmpty() &&
                    displayedFeaturedDay == day &&
                    !featuredNeedsRepair
                ) {
                    return@launch
                }
                val popular = featuredCache?.takeIf { it.first == day }?.second
                    ?: Featured.fetchPopular().also {
                        if (it.isNotEmpty()) featuredCache = day to it
                    }
                if (_state.value.catalog !== catalog) return@launch
                val featured = if (popular.isEmpty()) emptyList()
                    else withContext(Dispatchers.Default) {
                        Featured.match(popular, catalog, hideAdult, day, hiddenKeys = hiddenKeys)
                    }
                if (_state.value.catalog !== catalog) return@launch
                when {
                    featured.size >= 3 -> {
                        // Seed next launch with today's selection.
                        persistSnapshot(snapshotWith(featured, true, day))
                        if (displayedFeatured.isEmpty() ||
                            featuredNeedsRepair
                        ) {
                            // No cache, or stale entries purged:
                            // swap in the repaired selection ONCE.
                            _state.update {
                                it.copy(
                                    heroItems = featured,
                                    heroIsFeatured = true,
                                    heroProfileId = profileId,
                                )
                            }
                        }
                        // Else: keep showing last session's Featured;
                        // today's selection appears next launch.
                    }
                    displayedFeatured.isEmpty() -> {
                        // Offline / no match: rating hero, once only.
                        // home.heroItems comes from THIS catalog, so
                        // it can never be a removed copy.
                        _state.update {
                            it.copy(
                                heroItems = home.heroItems,
                                heroIsFeatured = false,
                                heroProfileId = profileId,
                            )
                        }
                        if (snapshot != null || featuredNeedsRepair) {
                            persistSnapshot(
                                snapshotWith(home.heroItems, false, -1),
                            )
                        }
                    }
                    // Else keep repaired Featured; retry next launch.
                }
            }
            buildIndexesAsync(catalog)
            // Deferred catalog work (polish audit): diff, versions
            // index, rating-prefetch plan and similar-warm used to
            // fire in parallel with Home derivation at publish —
            // six full-catalog passes saturating Default exactly
            // when scrolling starts. Now serialized after Home
            // paints, gated on scroll-idle + poster-quiet.
            launch {
                var effectiveSmart = smartCollections
                suspend fun buildSmartIfNeeded() {
                if (effectiveSmart.isEmpty()) {
                    effectiveSmart = withContext(Dispatchers.Default) {
                        SmartCollections.build(
                            catalog, hideAdult, hiddenKeys,
                            alreadyShown = SmartCollections.shownCounts(
                                listOf(
                                    home.recentlyAdded, home.topRated,
                                    home.spotlightItems,
                                )
                            ),
                        ).mapNotNull { row ->
                            val items = if (tasteHiddenKeys.isEmpty()) {
                                row.items
                            } else {
                                row.items.filter {
                                    Taste.itemKey(it) !in tasteHiddenKeys
                                }
                            }
                            if (items.isEmpty()) null
                            else SmartCollections.Collection(
                                row.title, items,
                            )
                        }
                    }
                    if (_state.value.catalog === catalog &&
                        effectiveSmart.isNotEmpty()
                    ) {
                        _state.update {
                            it.copy(
                                smartCollections = effectiveSmart,
                                smartCollectionsKey = key,
                            )
                        }
                    }
                }
                }
                // Badge clearing is correctness, not warmth
                // (v1.2.176): after a manual/auto refresh it must
                // not wait behind scroll/poster idle + smart-row
                // building, or cleared NEW badges stay painted
                // while Mohammed scrolls the refreshed grid.
                // One off-main pass; everything else stays gated.
                // Badge pass runs immediately on every publish:
                // gating it behind scroll idle repainted cleared
                // NEW/NEW EP while scrolling a fresh launch.
                // Smart rows still build after diff publishes.
                baselineJob?.join()
                val visitBaseline = synchronized(visitBaselines) {
                    visitBaselines[profileId]
                }
                // Persisted series stamps (v1.2.170): compare this
                // catalog with the baseline saved on earlier
                // launches, so a known current-year series whose
                // stamp moved badges NEW EP on a fresh launch too.
                // First run seeds silently (no flood); the next
                // catalog refresh after an update is what earns
                // NEW EP for titles updated before seeding.
                val stampScope = seriesStampScope(
                    profileId, catalog.viaBackupServer,
                )
                val persistedBaselines = runCatching {
                    store.seriesStampBaselines.first()
                }.getOrDefault(emptyMap())
                val persistedRaw = persistedBaselines[stampScope]
                val browsedProof =
                    stampScope in browsedSinceRefreshScopes
                if (catalogRefresh) {
                    // Consume only the in-memory proof captured for
                    // this refresh. Browsing the refreshed grid
                    // during the badge pass re-adds the scope and
                    // counts toward the NEXT refresh. Disk proof
                    // stays until the merged baseline below saves,
                    // so a cancelled pass cannot lose it.
                    browsedSinceRefreshScopes.remove(stampScope)
                }
                val deferred = withContext(Dispatchers.Default) {
                    val sessionDiff = visitBaseline?.let { baseline ->
                        Discovery.diff(
                            baseline, catalog, hideAdult,
                            hiddenKeys, tasteHiddenKeys,
                        )
                    } ?: Discovery.CatalogDiff()
                    val persistedBaseline =
                        Discovery.decodeSeriesStampBaseline(
                            persistedRaw,
                        )?.let { baseline ->
                            if (browsedProof) {
                                Discovery.markCatalogBrowsed(
                                    baseline,
                                    lastCatalogBrowsedSecs,
                                    lastCatalogBrowsedCatalogFetchedAt,
                                )
                            } else {
                                baseline
                            }
                        }
                    val stampUpdate =
                        Discovery.updateSeriesStampBaseline(
                            persistedBaseline,
                            catalog,
                            isCatalogRefresh = catalogRefresh,
                        )
                    val tapSuppressed =
                        if (refreshTapAckProfileId == profileId) {
                            Discovery.refreshTapSuppressedKeys(
                                refreshTapAck, catalog,
                            )
                        } else {
                            emptySet()
                        }
                    val suppressed =
                        stampUpdate.suppressedBadgeKeys + tapSuppressed
                    val mergedDiff = sessionDiff.copy(
                        newEpisodeSeriesKeys =
                            (sessionDiff.newEpisodeSeriesKeys +
                                stampUpdate.newEpisodeKeys) -
                                suppressed,
                        newTitleKeys =
                            (sessionDiff.newTitleKeys +
                                stampUpdate.newTitleKeys) -
                                stampUpdate.newEpisodeKeys -
                                suppressed,
                        suppressedBadgeKeys = suppressed,
                    )
                    mergedDiff to stampUpdate.baseline
                }
                // Merge browse/acknowledge writes that landed
                // while the badge pass computed, instead of
                // overwriting them with the older snapshot.
                // v1.2.221: decode/merge/filter/encode off Main —
                // this publish could land mid-scroll in the
                // first minutes and hitch a frame; only the
                // final state publication stays on Main.
                val badgeMerge = withContext(Dispatchers.Default) {
                val latestBaselines = runCatching {
                    store.seriesStampBaselines.first()
                }.getOrDefault(persistedBaselines)
                val latestBaseline =
                    Discovery.decodeSeriesStampBaseline(
                        latestBaselines[stampScope],
                    )
                val mergedAcknowledged = HashMap(
                    deferred.second.acknowledgedBadges,
                )
                if (refreshTapAckProfileId == profileId) {
                    Discovery.refreshTapSuppressedKeys(
                        refreshTapAck, catalog,
                    ).forEach { key ->
                        mergedAcknowledged[key] = maxOf(
                            mergedAcknowledged[key]
                                ?: Long.MIN_VALUE,
                            refreshTapAck[key] ?: 0L,
                        )
                    }
                }
                latestBaseline?.acknowledgedBadges?.forEach {
                    (key, stamp) ->
                    mergedAcknowledged[key] = maxOf(
                        mergedAcknowledged[key] ?: 0L, stamp,
                    )
                }
                val mergedBaseline = deferred.second.copy(
                    lastBrowsedAtSecs = maxOf(
                        deferred.second.lastBrowsedAtSecs,
                        latestBaseline?.lastBrowsedAtSecs ?: 0L,
                        if (lastCatalogBrowsedScope == stampScope) {
                            lastCatalogBrowsedSecs
                        } else {
                            0L
                        },
                    ),
                    lastBrowsedCatalogFetchedAt = when {
                        lastCatalogBrowsedScope == stampScope &&
                            lastCatalogBrowsedCatalogFetchedAt != 0L ->
                            lastCatalogBrowsedCatalogFetchedAt
                        (latestBaseline
                            ?.lastBrowsedCatalogFetchedAt ?: 0L) != 0L ->
                            latestBaseline
                                ?.lastBrowsedCatalogFetchedAt ?: 0L
                        else -> deferred.second
                            .lastBrowsedCatalogFetchedAt
                    },
                    newEpisodeBadges = deferred.second
                        .newEpisodeBadges.filter { (key, badge) ->
                            (mergedAcknowledged[key]
                                ?: Long.MIN_VALUE) < badge.stamp
                        },
                    newTitleBadges = deferred.second
                        .newTitleBadges.filter { (key, badge) ->
                            (mergedAcknowledged[key]
                                ?: Long.MIN_VALUE) < badge.stamp
                        },
                    acknowledgedBadges = mergedAcknowledged,
                    browsedSinceLastCatalogRefresh =
                        stampScope in browsedSinceRefreshScopes ||
                            (!catalogRefresh &&
                                (deferred.second
                                    .browsedSinceLastCatalogRefresh ||
                                    latestBaseline
                                        ?.browsedSinceLastCatalogRefresh
                                        == true)),
                )
                cachedStampBaselineScope = stampScope
                cachedStampBaseline = mergedBaseline
                val encodedBaseline =
                    Discovery.encodeSeriesStampBaseline(
                        mergedBaseline,
                    )
                if (encodedBaseline != latestBaselines[stampScope] &&
                    _state.value.profiles.any { it.id == profileId }
                ) {
                    runCatching {
                        store.saveSeriesStampBaselines(
                            latestBaselines +
                                (stampScope to encodedBaseline),
                        )
                    }
                }
                val mergedDiff = deferred.first.copy(
                    newEpisodeSeriesKeys = deferred.first
                        .newEpisodeSeriesKeys -
                        mergedBaseline.suppressedBadgeKeys,
                    newTitleKeys = deferred.first.newTitleKeys -
                        mergedBaseline.suppressedBadgeKeys,
                    suppressedBadgeKeys =
                        mergedBaseline.suppressedBadgeKeys,
                )
                mergedDiff
                }
                val mergedDiff = badgeMerge
                if (_state.value.catalog !== catalog) return@launch
                // Repaint badges immediately; the full versions
                // pass must not delay cleared NEW leaving the grid
                // (snapshot-painted cards read this diff).
                _state.update { it.copy(catalogDiff = mergedDiff) }
                val versions = withContext(Dispatchers.Default) {
                    Discovery.versionsByItemKey(catalog)
                }
                if (_state.value.catalog === catalog) {
                    _state.update {
                        it.copy(versionsByItemKey = versions)
                    }
                }
                awaitBackgroundIdle()
                buildSmartIfNeeded()
                // Rating prefetch plan (posters win via gate).
                awaitBackgroundIdle()
                if (gateAllowed(GateAction.PREFETCH)) {
                    val priority = displayedFeatured +
                        mergedDiff.items + home.recentlyAdded +
                        home.topRated + home.spotlightItems +
                        effectiveSmart.flatMap { it.items }
                    val plan = withContext(Dispatchers.Default) {
                        RatingPrefetch.plan(
                            priority = priority,
                            vod = catalog.vod,
                            series = catalog.series,
                            visible = {
                                Visibility.isVisible(
                                    it, hideAdult, hiddenKeys,
                                )
                            },
                        )
                    }
                    if (_state.value.catalog === catalog) {
                        RatingPrefetch.enqueue(plan)
                    }
                    // Cold-scroll poster prewarm (v1.2.221):
                    // first Movies/Series screenfuls decode
                    // into Coil memory cache while idle, so
                    // the first scroll after opening does not
                    // pay decode+JIT on entering cards. Gated
                    // on the same idle/scroll gate; enqueue
                    // only, never blocks a frame.
                    awaitBackgroundIdle()
                    if (_state.value.catalog === catalog &&
                        gateAllowed(GateAction.PREFETCH)
                    ) {
                        prewarmFirstPosters(catalog, hideAdult, hiddenKeys)
                    }
                }
                // Similar-warm: 8 titles (was 30), each gated on
                // idle so it never competes with a fling.
                val warm = (home.heroItems + home.recentlyAdded +
                    effectiveSmart.flatMap { it.items.take(4) })
                    .distinctBy { "${it.type}_${it.id}" }
                    .take(8)
                for (warmItem in warm) {
                    if (_state.value.catalog !== catalog) break
                    awaitBackgroundIdle()
                    if (cachedSimilar(warmItem) == null) {
                        runCatching { similarFor(warmItem) }
                        delay(30)
                    }
                }
            }
        }
    }

    private suspend fun prewarmFirstPosters(
        catalog: Catalog,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
    ) {
        val urls = withContext(Dispatchers.Default) {
            (catalog.vod.asSequence()
                .filter {
                    it.icon.isNotBlank() &&
                        Visibility.isVisible(it, hideAdult, hiddenKeys)
                }
                .take(36) + catalog.series.asSequence()
                .filter {
                    it.icon.isNotBlank() &&
                        Visibility.isVisible(it, hideAdult, hiddenKeys)
                }
                .take(36))
                .map { it.icon }
                .distinct()
                .toList()
        }
        if (urls.isEmpty()) return
        val context = getApplication<Application>()
        val density = context.resources.displayMetrics.density
        val decode = com.neo.novastream.data.PosterDecodeSize.grid(
            density, thumb = false, fitLogo = false,
            dataSaver = DataSaverPrefs.enabled,
        )
        val loader = coil3.SingletonImageLoader.get(context)
        for (url in urls) {
            val key = "$url|${decode.first}x${decode.second}"
            if (loader.memoryCache?.get(
                    coil3.memory.MemoryCache.Key(key),
                ) != null
            ) continue
            loader.enqueue(
                coil3.request.ImageRequest.Builder(context)
                    .data(url)
                    .size(decode.first, decode.second)
                    .memoryCacheKey(key)
                    .build(),
            )
        }
    }

    /**
     * Phase B — people/title/search indexes, built after Home has
     * painted, chunked with yields so they never starve the UI or the
     * first frame. Actor pages/search work (slower) before these land;
     * they publish atomically when ready.
     */
    private fun buildIndexesAsync(catalog: Catalog) {
        indexJob?.cancel()
        indexJob = viewModelScope.launch {
            delay(250)
            // Index builds are browse warmth: wait for playback
            // end and scroll/poster settle, rechecking between
            // passes so a fling starting mid-build pauses the
            // next pass instead of competing with it.
            awaitBackgroundIdle()
            if (_state.value.catalog !== catalog) return@launch
            val startNs = System.nanoTime()
            // SQLite cast index instead of the in-memory people map:
            // chunked off-main build, only when the catalog changed.
            val profileId = _state.value.activeProfileId
            withContext(Dispatchers.IO) {
                runCatching {
                    if (!castDb.isBuiltFor(profileId, catalog.fetchedAt)) {
                        castDb.build(profileId, catalog)
                    }
                }
            }
            awaitBackgroundIdle()
            val title = withContext(Dispatchers.Default) {
                CatalogQuery.buildTitleIndex(catalog)
            }
            awaitBackgroundIdle()
            val search = withContext(Dispatchers.Default) {
                CatalogQuery.buildSearchIndex(catalog)
            }
            if (_state.value.catalog !== catalog) return@launch
            searchIndex = search
            searchIndexCatalog = catalog
            _state.update { it.copy(titleIndex = title) }
            AppLog.d("StreamoraPerf") {
                "cast-db+title indexes in " +
                    "${(System.nanoTime() - startNs) / 1_000_000}ms"
            }
            // No eager search-token warming (v1.2.136): tokens
            // compute lazily on first search; warming 60k names
            // competed with first scroll after publish.
            AppLog.d("StreamoraPerf") {
                "indexes ready in " +
                    "${(System.nanoTime() - startNs) / 1_000_000}ms total"
            }
        }
    }

    /** Recompute adult-dependent derived data after PIN/settings changes. */
    private fun refreshDerived() {
        val catalog = _state.value.catalog ?: return
        // Clear derived rows first so newly hidden/adult titles
        // never flash while recomputation runs.
        _state.update {
            it.copy(
                heroItems = emptyList(), heroIsFeatured = false,
                recentlyAdded = emptyList(), topRated = emptyList(),
                spotlightItems = emptyList(), spotlightTitle = "",
                smartCollections = emptyList(), smartCollectionsKey = "",
                catalogDiff = Discovery.CatalogDiff(
                    suppressedBadgeKeys =
                        if (refreshTapAckProfileId ==
                            _state.value.activeProfileId
                        ) {
                            Discovery.refreshTapSuppressedKeys(
                                refreshTapAck, catalog,
                            )
                        } else {
                            emptySet()
                        },
                ),
            )
        }
        _metadataState.update { it.copy(externalActorTitles = emptyMap()) }
        synchronized(similarCache) { similarCache.clear() }
        publishCatalog(catalog)
    }


    // ---- In-app updater ----

    fun installedVersion(): String = runCatching {
        getApplication<Application>().packageManager
            .getPackageInfo(getApplication<Application>().packageName, 0)
            .versionName.orEmpty()
    }.getOrDefault("")

    /** Last automatic check (in-memory only, brief de-dupe). */
    @Volatile private var lastAutoUpdateCheckMs = 0L

    /**
     * Check GitHub Releases for a newer version. BOTH paths exist
     * (Mohammed: "Both auto and manual update so we get both"):
     * automatic check on EVERY launch/foreground auto-pops the dialog
     * when an update exists; manual Check for updates in Settings
     * always runs and reports a status. The old 6-hour throttle meant
     * reopening the app after a release showed nothing until he
     * pressed check manually — removed (v1.2.9); only a 60s in-memory
     * de-dupe stops launch+resume double-firing. A recent explicit
     * "Later" still suppresses the auto-pop for 24h (badge remains).
     * When an update exists, ALL missed versions' patch notes are
     * aggregated.
     */
    suspend fun checkForUpdates(manual: Boolean) {
        if (_updateState.value.updateChecking) return
        // Batch D: automatic checks wait on metered data while
        // Data saver is on; a manual tap always checks.
        if (!manual && !gateAllowed(GateAction.UPDATE_CHECK_AUTO)) return
        val now = System.currentTimeMillis()
        if (!manual && now - lastAutoUpdateCheckMs < 60_000L) return
        if (!manual) lastAutoUpdateCheckMs = now
        _updateState.update { it.copy(updateChecking = true) }
        try {
            val releases = Updater.fetchReleases()
            store.setUpdateLastCheck(now)
            val newer = Updater.newerReleases(releases, installedVersion())
            if (newer.isEmpty()) {
                _updateState.update {
                    it.copy(
                        availableUpdates = emptyList(),
                        updateStatus = if (manual) {
                            if (releases.isEmpty()) {
                                "Couldn't check for updates (offline?)"
                            } else {
                                "You're on the latest version"
                            }
                        } else it.updateStatus,
                    )
                }
                return
            }
            // Respect a recent "Later" for this exact version (24h),
            // unless the user asked manually. Badge stays either way.
            val dismissed = runCatching { store.updateDismissed.first() }
                .getOrDefault("")
            val dismissedVersion = dismissed.substringBefore('|')
            val dismissedAt = dismissed.substringAfter('|', "")
                .toLongOrNull() ?: 0L
            val suppressed = !manual &&
                dismissedVersion == newer.first().versionName &&
                now - dismissedAt < 24 * 60 * 60 * 1000L
            _updateState.update {
                it.copy(
                    availableUpdates = newer,
                    showUpdateDialog = !suppressed,
                    updateStatus = "Update available: " +
                        "v" + newer.first().versionName,
                )
            }
        } finally {
            _updateState.update { it.copy(updateChecking = false) }
        }
    }

    fun checkForUpdatesManual() {
        viewModelScope.launch { checkForUpdates(manual = true) }
    }

    /** Auto-pop check on every foreground (MainActivity.onResume). */
    fun checkForUpdatesOnForeground() {
        viewModelScope.launch { delay(1500); checkForUpdates(manual = false) }
    }

    fun openUpdateDialog() {
        if (_updateState.value.availableUpdates.isNotEmpty()) {
            _updateState.update { it.copy(showUpdateDialog = true) }
        } else {
            checkForUpdatesManual()
        }
    }

    /** In-flight update download, so "Later" can cancel it. */
    private var updateDownloadJob: Job? = null

    /**
     * "Later": close now, remind again after 24h (badge remains).
     * Works WHILE downloading too (v1.2.51: it was gated on
     * !downloading, so tapping Later during a download did nothing):
     * cancels the download job and resets progress.
     */
    fun dismissUpdate() {
        val latest = _updateState.value.availableUpdates.firstOrNull()
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _updateState.update {
            it.copy(
                showUpdateDialog = false,
                updateProgress = -1,
                updateStatus = if (latest != null) {
                    "Update available: v" + latest.versionName
                } else it.updateStatus,
            )
        }
        if (latest != null) {
            viewModelScope.launch {
                store.setUpdateDismissed(
                    latest.versionName + "|" + System.currentTimeMillis()
                )
            }
        }
    }

    /**
     * One-tap update: download the newest APK in-app with progress,
     * verify size/sha256, then launch the system installer. Handles the
     * "install unknown apps" permission by sending the user to Settings
     * first; tapping Update again after granting installs immediately
     * from the already-downloaded file.
     */
    fun downloadAndInstallUpdate() {
        val latest = _updateState.value.availableUpdates.firstOrNull() ?: return
        if (_updateState.value.updateProgress >= 0) return
        val app = getApplication<Application>()
        // Batch D: the APK download waits on metered data while
        // Data saver is on — but installing an already-downloaded
        // APK needs no network and always proceeds.
        val gateReason = gateBlockReason(GateAction.UPDATE_DOWNLOAD)
        if (gateReason != null &&
            Updater.cachedApk(app, latest) == null
        ) {
            _updateState.update {
                it.copy(updateProgress = -1, updateStatus = gateReason)
            }
            return
        }
        updateDownloadJob = viewModelScope.launch {
            _updateState.update {
                it.copy(updateProgress = 0, updateStatus = "Downloading…")
            }
            val file = try {
                Updater.downloadApk(app, latest) { percent ->
                    _updateState.update { it.copy(updateProgress = percent) }
                }
            } catch (e: CancellationException) {
                // "Later" cancelled us; dismissUpdate already reset UI.
                throw e
            }
            if (file == null) {
                _updateState.update {
                    it.copy(
                        updateProgress = -1,
                        updateStatus = "Download failed — check connection " +
                            "and try again",
                    )
                }
                return@launch
            }
            when (Updater.installApk(app, file)) {
                Updater.InstallResult.Launched -> _updateState.update {
                    it.copy(
                        updateProgress = -1,
                        showUpdateDialog = false,
                        updateStatus = "Installer opened",
                    )
                }
                Updater.InstallResult.NeedsPermission -> {
                    _updateState.update {
                        it.copy(
                            updateProgress = -1,
                            updateStatus = "Allow Streamora to install " +
                                "updates, then tap Update again",
                        )
                    }
                    Updater.openInstallPermissionSettings(app)
                }
                Updater.InstallResult.Failed -> _updateState.update {
                    it.copy(
                        updateProgress = -1,
                        updateStatus = "Couldn't open the installer",
                    )
                }
            }
        }
    }

    // ---- Catalog ----

    /** Manual refresh — always available; auto-refresh interval is in Settings. */
    fun refreshCatalog() {
        val profile = _state.value.activeProfile ?: return
        catalogRefreshPromptDeferredUntilMs = 0L
        _state.update {
            it.copy(catalogRefreshPrompt = false, pendingAutoRefresh = false)
        }
        loadCatalog(profile, manualRefresh = true)
    }

    /** Later on the due prompt: defer re-prompting for an hour. */
    fun deferCatalogRefreshPrompt() {
        catalogRefreshPromptDeferredUntilMs =
            System.currentTimeMillis() + 60L * 60 * 1000
        // Persist per profile: process death must not revive
        // the prompt, and one profile must not defer another.
        val profileId = _state.value.activeProfileId
        if (profileId.isNotBlank()) {
            getApplication<Application>().getSharedPreferences(
                "catalog_prompt", Context.MODE_PRIVATE,
            ).edit().putLong(
                profileId, catalogRefreshPromptDeferredUntilMs,
            ).apply()
        }
        _state.update { it.copy(catalogRefreshPrompt = false) }
    }

    /**
     * Refresh now on the due prompt (v1.2.189): navigate to the
     * catalog refresh screen immediately — synchronous state, so
     * the Live/Movies/Series progress page is the next frame,
     * never a background update behind browsing. The manual
     * refresh then runs on that screen (background = false).
     */
    fun refreshCatalogFromPrompt() {
        if (_state.value.activeProfile == null) return
        _catalogLoadState.value = CatalogLoadState(loadStep = "account")
        _state.update {
            it.copy(
                catalogRefreshPrompt = false,
                pendingAutoRefresh = false,
                catalogLoading = true,
                showLoadingScreen = true,
                catalogUpdating = false,
            )
        }
        refreshCatalog()
    }

    private var catalogRefreshPromptDeferredUntilMs: Long = 0L

    /**
     * Mid-session due-check (v1.2.188): never starts an auto
     * refresh or loading bar by itself. Due while browsing ->
     * prompt B (Refresh now / Later); due while playing ->
     * pending only, prompt after player exit; Later defers
     * the prompt for an hour. Data-saver gate keeps it pending
     * without prompting on metered data.
     */
    fun checkAutoRefresh(watching: Boolean) {
        watchingNow = watching
        if (watching) cancelTrailerPreloads()
        val st = _state.value
        if (st.activeProfile == null || st.catalog == null) return
        if (st.catalogLoading || st.showLoadingScreen) return
        val due = CatalogQuery.shouldFetchCatalog(
            hasCache = true,
            manualRefresh = false,
            profileEdited = false,
            autoRefreshOption = st.settings.autoRefresh,
            cacheFetchedAtMs = st.catalog.fetchedAt,
        )
        if (!due) {
            if (st.catalogRefreshPrompt || st.pendingAutoRefresh) {
                _state.update {
                    it.copy(
                        catalogRefreshPrompt = false,
                        pendingAutoRefresh = false,
                    )
                }
            }
            return
        }
        val action = CatalogQuery.refreshAction(
            due = true,
            watching = watching,
            manual = false,
            atLaunch = false,
            promptDeferred = System.currentTimeMillis() <
                maxOf(
                    catalogRefreshPromptDeferredUntilMs,
                    getApplication<Application>().getSharedPreferences(
                        "catalog_prompt", Context.MODE_PRIVATE,
                    ).getLong(st.activeProfileId, 0L),
                ),
        )
        when (action) {
            CatalogQuery.RefreshAction.PROMPT ->
                if (gateAllowed(GateAction.AUTO_REFRESH)) {
                    _state.update {
                        it.copy(
                            pendingAutoRefresh = true,
                            catalogRefreshPrompt = true,
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            pendingAutoRefresh = true,
                            catalogRefreshPrompt = false,
                        )
                    }
                }
            CatalogQuery.RefreshAction.DEFER_UNTIL_PLAYER_EXIT,
            CatalogQuery.RefreshAction.DEFER_UNTIL_LATER ->
                _state.update {
                    it.copy(
                        pendingAutoRefresh = true,
                        catalogRefreshPrompt = false,
                    )
                }
            else -> Unit
        }
    }

    fun onPlayerExited() {
        watchingNow = false
        flushContinuePersist()
        // Due while playing prompts now that Mohammed is back
        // to browsing (unless Later deferred it).
        checkAutoRefresh(watching = false)
    }

    fun cancelRefresh() {
        // Invalidate first: the cancelled job's own handler, progress
        // callbacks and any pending cache commit become no-ops, so
        // they cannot clear a newer load's state or save over it.
        catalogVm.invalidate()
        catalogJob?.cancel()
        _catalogLoadState.update { it.copy(loadStep = "") }
        _state.update {
            it.copy(catalogLoading = false, showLoadingScreen = false, catalogUpdating = false)
        }
        // The load cleared derived indexes while streaming; rebuild
        // them for the catalog we kept (only that profile's catalog).
        val st = _state.value
        val kept = st.catalog
        if (kept != null && catalogProfileId == st.activeProfileId &&
            st.itemIndex.isEmpty()
        ) {
            publishCatalog(kept, catalogProfileId)
        }
    }

    /**
     * Refresh START acknowledgement (v1.2.178): if Mohammed
     * browsed since the last refresh (proof for the active
     * catalog scope), clear every known NEW synchronously —
     * state diff first, persisted baseline immediately after —
     * instead of inside derivedJob, which publishCatalog
     * cancels on every republish after the proof was consumed
     * but before save/paint. No browse proof = no clear.
     * Every manual/auto entry point funnels through loadCatalog.
     */
    private fun acknowledgeNewAtRefreshStart(profile: Profile) {
        val st = _state.value
        val catalog = st.catalog ?: return
        if (catalogProfileId != profile.id ||
            st.activeProfileId != profile.id
        ) return
        val scope = seriesStampScope(
            profile.id, catalog.viaBackupServer,
        )
        // Consumable proof only: lastCatalogBrowsedScope is a
        // timestamp record, not permanent permission to clear
        // unseen NEW on every later refresh.
        val proof = scope in browsedSinceRefreshScopes
        if (!proof) return
        browsedSinceRefreshScopes.remove(scope)
        if (lastCatalogBrowsedScope == scope) {
            lastCatalogBrowsedScope = null
        }
        val ack = Discovery.acknowledgeKnownNewAtRefreshStart(
            catalog, st.catalogDiff,
            baseline = cachedStampBaseline
                ?.takeIf { cachedStampBaselineScope == scope },
        )
        if (ack.acknowledged.isEmpty()) return
        refreshTapAckProfileId = profile.id
        refreshTapAck = refreshTapAck + ack.acknowledged
        _state.update { it.copy(catalogDiff = ack.diff) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val all = store.seriesStampBaselines.first()
                val baseline = Discovery
                    .decodeSeriesStampBaseline(all[scope])
                    ?: withContext(Dispatchers.Default) {
                        Discovery.updateSeriesStampBaseline(
                            null, catalog,
                        ).baseline
                    }
                val updated = Discovery.applyRefreshTapAck(
                    baseline, ack.acknowledged,
                ).copy(
                    browsedSinceLastCatalogRefresh =
                        scope in browsedSinceRefreshScopes,
                )
                store.saveSeriesStampBaselines(
                    all + (scope to Discovery
                        .encodeSeriesStampBaseline(updated)),
                )
            }
        }
    }

    private fun loadCatalog(
        profile: Profile,
        manualRefresh: Boolean = false,
        profileEdited: Boolean = false,
        background: Boolean = false,
        /** Batch D: this fetch is automatic (due-check / deferred),
         *  so metered Data saver may defer it. First loads (no
         *  cache), manual refresh and profile edits never defer. */
        autoRefresh: Boolean = false,
    ) {
        if (manualRefresh || autoRefresh) {
            val gatedAuto = autoRefresh &&
                _state.value.catalog != null &&
                !gateAllowed(GateAction.AUTO_REFRESH)
            if (!gatedAuto) acknowledgeNewAtRefreshStart(profile)
        }
        val generation = catalogVm.beginLoad()
        catalogLoadProfileId = profile.id
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            fun isCurrent() = catalogVm.isCurrent(generation)
            // Reuse the catalog already in memory for this profile instead
            // of stream-decoding a second ~60k-item copy from disk on every
            // refresh (that duplicate was part of the Series OOM spike).
            val inMemory = _state.value.catalog
                ?.takeIf { catalogProfileId == profile.id }
            val cacheStartNs = System.nanoTime()
            val cached = inMemory ?: catalogRepository.loadCachedCatalog(profile.id)
            if (!isCurrent()) return@launch
            if (inMemory == null) {
                AppLog.d("StreamoraPerf") {
                    "catalog cache decode in " +
                        "${(System.nanoTime() - cacheStartNs) / 1_000_000}ms " +
                        "(hit=${cached != null})"
                }
            }
            if (cached != null && cached !== inMemory &&
                _state.value.activeProfileId == profile.id
            ) {
                publishCatalog(cached, profile.id)
            }
            if (!CatalogQuery.shouldFetchCatalog(
                    hasCache = cached != null,
                    manualRefresh = manualRefresh,
                    profileEdited = profileEdited,
                    autoRefreshOption = _state.value.settings.autoRefresh,
                    cacheFetchedAtMs = cached?.fetchedAt ?: 0L,
                )
            ) {
                if (isCurrent()) {
                    _state.update {
                        it.copy(catalogLoading = false, showLoadingScreen = false)
                    }
                }
                return@launch
            }
            // Batch D: an automatic fetch with a usable cache
            // defers on metered data while Data saver is on. The
            // cached catalog above is already published, so the
            // app stays fully usable; pendingAutoRefresh fires
            // it when the network becomes unmetered.
            val isAutomatic = autoRefresh ||
                (!manualRefresh && !profileEdited)
            if (isAutomatic && cached != null &&
                !gateAllowed(GateAction.AUTO_REFRESH)
            ) {
                if (isCurrent()) {
                    _state.update {
                        it.copy(
                            catalogLoading = false,
                            showLoadingScreen = false,
                            catalogUpdating = false,
                            pendingAutoRefresh = true,
                        )
                    }
                }
                return@launch
            }
            if (!isCurrent()) return@launch
            _catalogLoadState.value = CatalogLoadState(loadStep = "account")
            _state.update {
                it.copy(
                    catalogLoading = true,
                    showLoadingScreen = !background,
                    catalogUpdating = background,
                    serverNotice = null,
                    // Keep old indexes alive until replacements swap
                    // in at publish (polish audit): clearing them made
                    // Home/search/actor rows recompute degraded, then
                    // again when indexes returned.
                    derivedReady = it.derivedReady &&
                        (it.heroItems.isNotEmpty() || it.recentlyAdded.isNotEmpty()),
                )
            }
            // Percentage per section: Content-Length when usable, else
            // last successful section size (persisted), else estimate
            // from previous counts. Monotonic, capped 99 until done.
            val persistedBytes = runCatching {
                catalogRepository.catalogSectionBytes(profile.id)
            }.getOrDefault(emptyMap())
            val estimates = mapOf(
                "live" to CatalogProgress.estimate(
                    "live", persistedBytes["live"] ?: 0L, cached?.live?.size ?: 0,
                ),
                "vod" to CatalogProgress.estimate(
                    "vod", persistedBytes["vod"] ?: 0L, cached?.vod?.size ?: 0,
                ),
                "series" to CatalogProgress.estimate(
                    "series", persistedBytes["series"] ?: 0L, cached?.series?.size ?: 0,
                ),
                "all" to CatalogProgress.estimate(
                    "vod", persistedBytes["all"] ?: 0L, 0,
                ),
            )
            val shownPercent = java.util.concurrent.ConcurrentHashMap<String, Int>()
            val sectionBytes = java.util.concurrent.ConcurrentHashMap<String, Long>()
            val onProgress: (String, Int) -> Unit = progress@{ step, count ->
                if (!isCurrent()) return@progress
                shownPercent[step] = 100
                _catalogLoadState.update { st ->
                    when (step) {
                        "live" -> st.copy(
                            loadStep = "vod", loadedLiveCount = count, loadLivePercent = 100,
                        )
                        "vod" -> st.copy(
                            loadStep = "series", loadedVodCount = count, loadVodPercent = 100,
                        )
                        "series" -> st.copy(
                            loadStep = "done", loadedSeriesCount = count,
                            loadSeriesPercent = 100,
                        )
                        else -> st.copy(loadStep = "live")
                    }
                }
            }
            val onBytes: (String, Long, Long) -> Unit = bytes@{ step, received, total ->
                if (!isCurrent()) return@bytes
                val steps = if (step == "all") {
                    listOf("live", "vod", "series")
                } else listOf(step)
                val percent = CatalogProgress.percent(
                    received, total, estimates[step] ?: 0L,
                )
                var changed = false
                for (s2 in steps) {
                    val prev = shownPercent[s2] ?: 0
                    // Background refresh: 5% steps only — every 1%
                    // copied whole UiState and recomposed the screen
                    // Mohammed was scrolling (polish audit).
                    val stepOk = !background || percent >= 100 ||
                        percent - prev >= 5
                    if (percent > prev && stepOk) {
                        shownPercent[s2] = percent
                        changed = true
                    }
                }
                if (changed) {
                    _catalogLoadState.update { st ->
                        st.copy(
                            loadLivePercent = shownPercent["live"] ?: st.loadLivePercent,
                            loadVodPercent = shownPercent["vod"] ?: st.loadVodPercent,
                            loadSeriesPercent = shownPercent["series"]
                                ?: st.loadSeriesPercent,
                        )
                    }
                }
            }
            val onWarning: (String) -> Unit = { message ->
                if (isCurrent()) {
                    _state.update { it.copy(serverNotice = message) }
                }
            }
            suspend fun fetch(p: Profile): Catalog = when (p.type) {
                ProfileType.XTREAM -> api().fetchCatalog(
                    p, passwordFor(p),
                    previous = cached,
                    onProgress = onProgress,
                    onBytes = onBytes,
                    onSectionBytes = { step, bytes -> sectionBytes[step] = bytes },
                    onWarning = onWarning,
                )
                ProfileType.M3U -> api().fetchM3u(p.m3uUrl) { received, total ->
                    sectionBytes["all"] = received
                    onBytes("all", received, total)
                }.also { c ->
                    onProgress("live", c.live.size)
                    onProgress("vod", c.vod.size)
                    onProgress("series", c.series.size)
                }
            }
            try {
                val fresh = try {
                    fetch(profile)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (e !is OutOfMemoryError && CatalogQuery.shouldFailover(
                            primaryFailed = true,
                            backupServer = profile.backupServer,
                            alreadyTriedBackup = false,
                        ) && profile.type == ProfileType.XTREAM
                    ) {
                        val backupCatalog = fetch(
                            profile.copy(server = profile.backupServer)
                        ).copy(viaBackupServer = true)
                        if (isCurrent()) {
                            _state.update {
                                it.copy(serverNotice = "Primary server failed — loaded from your backup server.")
                            }
                        }
                        backupCatalog
                    } else throw e
                }
                if (!isCurrent()) return@launch
                runCatching {
                    catalogRepository.saveCatalogSectionBytes(profile.id, sectionBytes.toMap())
                }
                if (isCurrent() && _state.value.activeProfileId == profile.id) {
                    _catalogLoadState.update { it.copy(loadStep = "") }
                    _state.update {
                        it.copy(catalogLoading = false, showLoadingScreen = false, catalogUpdating = false)
                    }
                    // Publish first; encoding/writing a 60k-title
                    // cache delayed the visible result (audit).
                    publishCatalog(
                        fresh, profile.id, catalogRefresh = true,
                    )
                    viewModelScope.launch(Dispatchers.IO) {
                        delay(2_000)
                        // Commit-time guard: cancel/delete/clear
                        // must not resurrect this cache afterwards.
                        runCatching {
                            catalogRepository.saveCatalogCache(profile.id, fresh) {
                                isCurrent()
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                // Only the current generation may touch UI state: a
                // superseded load's handler used to clear the new
                // load's loading flags and republish the old catalog.
                if (isCurrent()) {
                    _catalogLoadState.update { it.copy(loadStep = "") }
                    _state.update {
                        it.copy(catalogLoading = false, showLoadingScreen = false, catalogUpdating = false)
                    }
                    if (catalogProfileId == profile.id) {
                        _state.value.catalog?.let { publishCatalog(it, profile.id) }
                    }
                }
                throw e
            } catch (e: Throwable) {
                // Includes OutOfMemoryError: degrade to an error state with
                // the old catalog intact instead of crashing.
                if (isCurrent() && _state.value.activeProfileId == profile.id) {
                    _catalogLoadState.update { it.copy(loadStep = "") }
                    _state.update {
                        it.copy(
                            catalogLoading = false,
                            showLoadingScreen = false,
                            catalogUpdating = false,
                            catalogError = if (it.catalog == null) {
                                if (e is OutOfMemoryError) {
                                    "Catalog is too large for available memory. " +
                                        "Tap Refresh to try again."
                                } else {
                                    e.message ?: "Could not load from server"
                                }
                            } else null,
                            serverNotice = if (it.catalog != null) {
                                "Refresh failed — kept your current catalog."
                            } else it.serverNotice,
                        )
                    }
                    if (catalogProfileId == profile.id) {
                        _state.value.catalog?.let { publishCatalog(it, profile.id) }
                    }
                }
            }
        }
    }

    // ---- Detail / EPG (suspend, called from UI) ----

    private val castIndexMutex = Mutex()
    private val photoFetchInFlight = java.util.Collections.synchronizedSet(HashSet<String>())

    // Coalesced person-photo persistence (v1.2.133 stutter fix):
    // cast photos resolve one by one during title entry and each
    // used to DataStore-write the WHOLE photo map immediately.
    // One write 2s after the burst settles instead.
    private var personPhotosSaveJob: kotlinx.coroutines.Job? = null
    // Batched person-photo STATE updates (v1.2.135): each photo
    // landing used to copy the whole map + update UiState, which
    // recomposed the entire detail screen (whole-state collect)
    // once per cast member during entry/scroll. Flush at most
    // every 300ms as one update; photos still appear promptly.
    private val pendingPersonPhotos = HashMap<String, String>()
    private var personPhotosFlushJob: kotlinx.coroutines.Job? = null
    private fun queuePersonPhoto(key: String, stored: String) {
        synchronized(pendingPersonPhotos) {
            pendingPersonPhotos[key] = stored
            if (personPhotosFlushJob?.isActive == true) return
            personPhotosFlushJob = viewModelScope.launch {
                // Loop (v1.2.135): a photo queued after the batch
                // copy but before job end used to be stranded,
                // because queuePersonPhoto saw the job active.
                while (true) {
                    delay(300)
                    val batch = synchronized(pendingPersonPhotos) {
                        val copy = HashMap(pendingPersonPhotos)
                        pendingPersonPhotos.clear()
                        copy
                    }
                    if (batch.isNotEmpty()) {
                        _metadataState.update {
                            it.copy(personPhotos = it.personPhotos + batch)
                        }
                        schedulePersonPhotosSave()
                    }
                    val done = synchronized(pendingPersonPhotos) {
                        if (pendingPersonPhotos.isEmpty()) {
                            personPhotosFlushJob = null
                            true
                        } else false
                    }
                    if (done) break
                }
            }
        }
    }
    private fun schedulePersonPhotosSave() {
        personPhotosSaveJob?.cancel()
        personPhotosSaveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(2_000)
            metadataRepository.savePersonPhotos(_metadataState.value.personPhotos)
        }
    }

    /**
     * Resolve a displayed person's photo (Wikipedia/Wikidata) when the
     * server gave none. Cached persistently incl. misses (retried after
     * 30 days); throttled inside PersonPhoto; never blocks UI.
     */
    /**
     * Actor titles via the SQLite cast index (indexed query, FHD
     * dedupe); falls back to the previous lookup while the index is
     * still building or if it failed. Always off-main.
     */
    suspend fun actorTitlesFor(personName: String): List<StreamItem> {
        val st = _state.value
        val catalog = st.catalog ?: return emptyList()
        val hideAdult = adultHiddenNow()
        val hiddenKeys = hiddenKeysNow()
        return withContext(Dispatchers.Default) {
            // Superseded actor/search work stops instead of running
            // its CPU scan to completion (audit v1.2.83).
            val job = currentCoroutineContext()[Job]
            val shouldContinue = { job?.isActive != false }
            ensureActive()
            if (runCatching {
                    castDb.isBuiltFor(st.activeProfileId, catalog.fetchedAt)
                }.getOrDefault(false)
            ) {
                val fromDb = castDb.titleKeysFor(
                    st.activeProfileId, personName, hideAdult,
                )
                    .mapNotNull { st.itemIndex[it] }
                    .filter { Visibility.isVisible(it, hideAdult, hiddenKeys) }
                ensureActive()
                val fromCastIndex = _metadataState.value.castIndex
                    .filter {
                        it.profileId == st.activeProfileId &&
                            CatalogQuery.personMatches(personName, it.personName)
                    }
                    .mapNotNull { entry ->
                        val catalogItem =
                            st.itemIndex["${entry.itemType}_${entry.itemId}"]
                        when {
                            // Catalog item gone: only the entry's
                            // parental snapshot can prove it safe;
                            // name-only checking leaked adult-
                            // category titles while locked.
                            catalogItem == null -> StreamItem(
                                id = entry.itemId, name = entry.itemName,
                                icon = entry.itemIcon, type = entry.itemType,
                                categoryId = entry.categoryId,
                                isAdult = entry.isAdult == true,
                            ).takeIf {
                                Visibility.isCastEntryVisible(
                                    entry, hideAdult, hiddenKeys,
                                )
                            }
                            Visibility.isVisible(
                                catalogItem, hideAdult, hiddenKeys,
                            ) -> catalogItem
                            else -> null
                        }
                    }
                CatalogQuery.dedupeActorTitles(fromDb + fromCastIndex)
            } else {
                CatalogQuery.dedupeActorTitles(
                    CatalogQuery.actorTitles(
                        index = _metadataState.value.castIndex,
                        profileId = st.activeProfileId,
                        personName = personName,
                        catalogItems = catalog.vod + catalog.series,
                        hideAdult = hideAdult,
                        peopleIndex = null,
                        hiddenKeys = hiddenKeys,
                        shouldContinue = shouldContinue,
                    )
                )
            }
        }
    }

    /**
     * Person search for the Search screen: bounded candidates from
     * the SQLite cast index (title counts attached), ranked by
     * CatalogQuery.rankPeople. Before the index is built, falls back
     * to people already in the local cast index. Off-main; never a
     * catalog scan per keystroke.
     */
    suspend fun searchPeople(
        query: String,
    ): List<CatalogQuery.PersonHit> {
        if (query.isBlank()) return emptyList()
        val st = _state.value
        val catalog = st.catalog ?: return emptyList()
        val hideAdult = adultHiddenNow()
        val hiddenKeys = hiddenKeysNow()
        return withContext(Dispatchers.Default) {
            val job = currentCoroutineContext()[Job]
            val shouldContinue = { job?.isActive != false }
            ensureActive()
            val fromDb = runCatching {
                castDb.searchPeople(
                    st.activeProfileId, catalog.fetchedAt, query,
                    hideAdult = hideAdult,
                )
            }.getOrDefault(emptyList())
            ensureActive()
            val dbCandidates = if (fromDb.isNotEmpty()) {
                val photoByKey = _metadataState.value.castIndex
                    .filter { it.photoUrl.isNotBlank() }
                    .associate { it.personKey to it.photoUrl }
                fromDb.map { hit ->
                    hit.copy(
                        photoUrl = photoByKey[
                            CatalogQuery.personKey(hit.name)
                        ] ?: _metadataState.value.personPhotos[
                            CatalogQuery.personKey(hit.name)
                        ]?.takeUnless {
                            it.startsWith("!") || it.startsWith("~")
                        }.orEmpty(),
                    )
                }
            } else emptyList()
            // Local cast entries always merge in: a person learned
            // from an opened title must be searchable even when the
            // catalog index pool missed them.
            val localCandidates = run {
                // Local candidates obey parental/hidden rules too:
                // a person known only from adult (or legacy
                // unproven) cast entries must not surface in search
                // while locked, and counts exclude hidden titles.
                _metadataState.value.castIndex
                    .filter {
                        it.profileId == st.activeProfileId &&
                            Visibility.isCastEntryVisible(
                                it, hideAdult, hiddenKeys,
                            )
                    }
                    .groupBy { it.personKey }
                    .map { (_, entries) ->
                        CatalogQuery.PersonHit(
                            name = entries.first().personName,
                            photoUrl = entries.firstOrNull {
                                it.photoUrl.isNotBlank()
                            }?.photoUrl.orEmpty(),
                            titleCount = entries
                                .map { "${it.itemType}_${it.itemId}" }
                                .distinct().size,
                        )
                    }
            }
            val candidates = dbCandidates + localCandidates
            CatalogQuery.rankPeople(
                candidates, query, shouldContinue = shouldContinue,
            )
        }
    }

    fun resolvePersonPhoto(name: String) {
        val key = CatalogQuery.personKey(name)
        if (key.isBlank()) return
        val cached = _metadataState.value.personPhotos[key]
        if (cached != null) {
            when {
                cached.startsWith("!") -> {
                    // Genuine no-result: retry after a day (sources grow).
                    val missDay = cached.drop(1).toLongOrNull() ?: 0L
                    val today = System.currentTimeMillis() / 86_400_000L
                    if (today - missDay < 1) return
                }
                cached.startsWith("~") -> {
                    // Network failure: retry after an hour, never poison
                    // the cache for 30 days like v1.2.4 did.
                    val failAt = cached.drop(1).toLongOrNull() ?: 0L
                    if (System.currentTimeMillis() - failAt < 3_600_000L) return
                }
                else -> return
            }
        }
        if (!photoFetchInFlight.add(key)) return
        viewModelScope.launch {
            try {
                val result = PersonPhoto.fetchPhoto(name)
                val today = System.currentTimeMillis() / 86_400_000L
                val stored = when {
                    result.url.isNotBlank() -> result.url
                    result.networkError -> "~${System.currentTimeMillis()}"
                    else -> "!$today"
                }
                queuePersonPhoto(key, stored)
            } finally {
                photoFetchInFlight.remove(key)
            }
        }
    }


    private val tmdbCastInFlight =
        java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * TMDB cast photos for a detail title — ONE request for all cast.
     * Chain: IMDb-ID meta -> TMDB title search (not on IMDb) -> server
     * photos -> per-person TVmaze/Wikidata/Openverse -> initials.
     * Photos also populate personPhotos so actor pages reuse them.
     */
    fun loadTmdbCast(item: StreamItem) {
        if (item.type == ContentType.LIVE) return
        val itemKey = "${item.type}_${item.id}"
        if (_metadataState.value.tmdbCast.containsKey(itemKey)) return
        if (!tmdbCastInFlight.add(itemKey)) return
        viewModelScope.launch {
            try {
                val imdbId = ImdbRatings.ensureImdbId(item)
                val cast = TmdbCast.fetchCast(item, imdbId)
                if (cast.isEmpty()) return@launch
                val photos = _metadataState.value.personPhotos.toMutableMap()
                for (member in cast) {
                    if (member.photoUrl.isNotBlank()) {
                        photos[CatalogQuery.personKey(member.name)] = member.photoUrl
                    }
                }
                val updatedCast = _metadataState.value.tmdbCast + (itemKey to cast)
                _metadataState.update {
                    it.copy(tmdbCast = updatedCast, personPhotos = photos)
                }
                // Encode+persist off-main (v1.2.135): re-encoding
                // EVERY cached cast list ran on Main (viewModelScope
                // default) each time a title's cast landed.
                val castSnapshot = _metadataState.value.tmdbCast
                withContext(Dispatchers.IO) {
                    metadataRepository.savePersonPhotos(photos)
                    val cacheKey = imdbId ?: ImdbRatings.cacheKey(item)
                    val raw = JsonUtil.json.encodeToString(
                        kotlinx.serialization.builtins.ListSerializer(CastMember.serializer()),
                        cast.take(40),
                    )
                    val persisted = castSnapshot.entries.associate { (k, v) ->
                        k to JsonUtil.json.encodeToString(
                            kotlinx.serialization.builtins.ListSerializer(CastMember.serializer()),
                            v.take(40),
                        )
                    } + (cacheKey to raw) + (itemKey to raw)
                    metadataRepository.saveTmdbCast(persisted)
                }
            } finally {
                tmdbCastInFlight.remove(itemKey)
            }
        }
    }

    private val filmographyInFlight =
        java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * Load the person's FULL external filmography (Wikidata cast/director
     * credits) and match it against the catalog. The local cast index
     * only knows a couple of titles per actor on Mohammed's server
     * (Chris Evans showed 2, missing all Marvel), so actor pages call
     * this on open: local results show instantly, external matches fill
     * in. Credits are cached persistently (30-day freshness); matching
     * runs off-main against the prebuilt title index. Offline/unresolved
     * degrades silently to the local index.
     */
    fun loadActorFilmography(name: String) {
        val key = CatalogQuery.personKey(name)
        if (key.isBlank()) return
        if (!filmographyInFlight.add(key)) return
        _metadataState.update { it.copy(filmographyLoading = it.filmographyLoading + key) }
        viewModelScope.launch {
            try {
                val cached = filmographyCache[key]
                val freshMs = 30L * 86_400_000L
                val entry = if (cached != null && cached.entries.isNotEmpty() &&
                    System.currentTimeMillis() - cached.fetchedAt < freshMs
                ) {
                    cached
                } else {
                    val fetched = PersonPhoto.fetchFilmography(name)
                    if (fetched.entries.isNotEmpty()) {
                        filmographyCache =
                            filmographyCache + (key to fetched)
                        metadataRepository.saveFilmography(filmographyCache)
                        fetched
                    } else {
                        cached ?: fetched
                    }
                }
                val index = _state.value.titleIndex
                if (index != null && entry.entries.isNotEmpty()) {
                    val hideAdult = adultHiddenNow()
                    val matched = withContext(Dispatchers.Default) {
                        CatalogQuery.matchFilmography(entry.entries, index, hideAdult, hiddenKeysNow())
                    }
                    _metadataState.update {
                        it.copy(
                            externalActorTitles =
                                it.externalActorTitles + (key to matched),
                        )
                    }
                }
            } finally {
                filmographyInFlight.remove(key)
                _metadataState.update {
                    it.copy(filmographyLoading = it.filmographyLoading - key)
                }
            }
        }
    }

    private fun trailerCacheKey(item: StreamItem): String =
        CatalogQuery.titleKey(item.name) + "|" +
            (CatalogQuery.yearOf(item)?.toString() ?: "")

    /**
     * Ranked official-trailer candidates for a title, cached choice
     * first. Search/ranking in TrailerSearch; never leaves the app.
     */
    private val trailerPreloadInFlight = mutableSetOf<String>()
    private val trailerPreloadJobs = mutableMapOf<String, Job>()

    /**
     * v1.2.102: warm the trailer (search + stream resolve) in the
     * background while the detail page is open, so tapping Trailer
     * starts instantly instead of searching/extracting then.
     */
    @androidx.media3.common.util.UnstableApi
    fun preloadTrailer(item: StreamItem) {
        if (item.type == ContentType.LIVE) return
        // Never start warming over playback.
        if (watchingNow) return
        // Data saver/metered: never download ~4MiB of trailer
        // segments for a title he may not trailer (polish audit).
        if (!gateAllowed(GateAction.PREFETCH)) return
        val key = trailerCacheKey(item)
        synchronized(trailerPreloadInFlight) {
            if (!trailerPreloadInFlight.add(key)) return
        }
        val job = viewModelScope.launch(
            Dispatchers.IO,
            kotlinx.coroutines.CoroutineStart.LAZY,
        ) {
            try {
                if (watchingNow) return@launch
                val candidates = fetchTrailers(item)
                if (watchingNow) return@launch
                candidates.firstOrNull()?.let { candidate ->
                    val attempts =
                        TrailerSearch.resolveStream(candidate.videoId)
                    if (watchingNow) return@launch
                    // Warm first segments into the disk cache so
                    // tapping Trailer starts from disk: 480p
                    // video+audio, plus the 720p ramp head.
                    val app = getApplication<Application>()
                    // Warm segments in parallel (v1.2.104): sequential
                    // warm-ups left the cache half-ready when the
                    // user tapped Trailer quickly.
                    kotlinx.coroutines.supervisorScope {
                        // Warm the stream playback actually starts
                        // with (best 480..720, v1.2.105) deep:
                        // 3 MiB video + 1 MiB audio from disk.
                        val chosen = attempts
                            .filter { it.height in 480..720 }
                            .maxByOrNull { it.height }
                            ?: attempts.firstOrNull()
                        chosen?.let { first ->
                            launch(Dispatchers.IO) {
                                val warmJob =
                                    currentCoroutineContext()[Job]
                                com.neo.novastream.data.TrailerMediaCache.warm(
                                    app, candidate.videoId, first,
                                    audio = false, bytes = 3L * 1024 * 1024,
                                    shouldContinue = {
                                        !watchingNow &&
                                            warmJob?.isActive != false
                                    },
                                )
                            }
                            launch(Dispatchers.IO) {
                                val warmJob =
                                    currentCoroutineContext()[Job]
                                com.neo.novastream.data.TrailerMediaCache.warm(
                                    app, candidate.videoId, first,
                                    audio = true, bytes = 1024L * 1024,
                                    shouldContinue = {
                                        !watchingNow &&
                                            warmJob?.isActive != false
                                    },
                                )
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Warming is best-effort; tapping Trailer still
                // resolves on demand exactly as before.
            } finally {
                synchronized(trailerPreloadInFlight) {
                    trailerPreloadInFlight.remove(key)
                    trailerPreloadJobs.remove(key)
                }
            }
        }
        synchronized(trailerPreloadInFlight) {
            trailerPreloadJobs[key] = job
        }
        // Covers cancel-before-start, where the body/finally
        // never runs.
        job.invokeOnCompletion {
            synchronized(trailerPreloadInFlight) {
                trailerPreloadInFlight.remove(key)
                if (trailerPreloadJobs[key] === job) {
                    trailerPreloadJobs.remove(key)
                }
            }
        }
        job.start()
    }
    suspend fun fetchTrailers(item: StreamItem): List<TrailerCandidate> {
        // Cache-first: a previously chosen official trailer starts
        // resolving immediately; no search round-trip on tap.
        val cachedRaw = trailerCache[trailerCacheKey(item)]
        val cachedParts = cachedRaw?.split('|', limit = 3)
        if (cachedParts != null && cachedParts.size == 3 &&
            cachedParts[0].isNotBlank()
        ) {
            return listOf(
                TrailerCandidate(cachedParts[0], cachedParts[1], cachedParts[2])
            )
        }
        val ranked = TrailerSearch.findTrailers(
            title = item.name,
            year = CatalogQuery.yearOf(item),
            serverTrailer = item.trailer,
        )
        val cachedId = trailerCache[trailerCacheKey(item)]
            ?.substringBefore('|').orEmpty()
        if (cachedId.isBlank()) {
            ranked.firstOrNull()?.let { cacheTrailerChoice(item, it) }
            return ranked
        }
        val cached = ranked.firstOrNull { it.videoId == cachedId }
            ?: trailerCache[trailerCacheKey(item)]
                ?.split('|', limit = 3)
                ?.takeIf { it.size == 3 && it[0].isNotBlank() }
                ?.let { TrailerCandidate(it[0], it[1], it[2]) }
        return if (cached == null) ranked
        else listOf(cached) + ranked.filter { it.videoId != cached.videoId }
    }

    fun cacheTrailerChoice(item: StreamItem, candidate: TrailerCandidate) {
        val key = trailerCacheKey(item)
        val value = listOf(candidate.videoId, candidate.title, candidate.channel)
            .joinToString("|") { it.replace('|', ' ') }
        trailerCache = trailerCache + (key to value)
        viewModelScope.launch(Dispatchers.IO) { metadataRepository.saveTrailerCache(trailerCache) }
    }

    // ---- Instant detail (v1.2.34): description must not say
    // "Loading" for 2s. Catalog items carry no plot (memory), so
    // fetched details are cached in-memory (LRU) and prefetched
    // when a card is pressed / stays visible. Reopening a title,
    // or opening a prefetched one, shows the plot instantly.
    private val detailCache = object : LinkedHashMap<String, StreamItem>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, StreamItem>) = size > 200
    }
    private val seriesCache = object : LinkedHashMap<String, SeriesDetail>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, SeriesDetail>) = size > 100
    }
    // When each cached series detail was fetched (v1.2.133):
    // persisted episodes paint instantly on reopen/relaunch and
    // refresh in the background once older than the TTL, so Play
    // is coloured and tappable from the first frame instead of
    // grey until the panel answers.
    private val seriesCacheAt = HashMap<String, Long>()
    // Last open/access per cached series (v1.2.134): the persisted
    // 40 are chosen by access, not fetch time, so dwell-prefetch
    // of a screenful cannot evict the series he actually opens.
    private val seriesCacheAccessAt = HashMap<String, Long>()
    private val SERIES_DETAIL_TTL_MS = 6L * 60 * 60 * 1000
    // Latest listener only: reopening a title replaces the stale
    // screen callback instead of accumulating leaked listeners.
    private val seriesDetailListeners =
        HashMap<String, (SeriesDetail) -> Unit>()
    private var seriesCacheSaveJob: kotlinx.coroutines.Job? = null
    private val seriesEncodedCache =
        HashMap<String, Pair<SeriesDetail, String>>()

    private fun cacheSeriesDetail(
        key: String,
        detail: SeriesDetail,
        fetchedAt: Long = System.currentTimeMillis(),
        persist: Boolean = true,
    ) {
        if (detail.episodes.isEmpty()) return
        // Batch C exact new-episode badges: episodes this refresh
        // has that the previously cached detail did not. First-ever
        // fetch badges nothing (Discovery.newEpisodeIds).
        val previous = synchronized(seriesCache) { seriesCache[key] }
        synchronized(seriesCache) {
            seriesCache[key] = detail
            seriesCacheAt[key] = fetchedAt
            if (key !in seriesCacheAccessAt) {
                seriesCacheAccessAt[key] = fetchedAt
            }
            // Prune companion maps to the LRU's live keys so a
            // long session cannot grow them without bound.
            if (seriesCacheAt.size > seriesCache.size + 8) {
                val live = seriesCache.keys.toSet()
                seriesCacheAt.keys.retainAll(live)
                seriesCacheAccessAt.keys.retainAll(live)
                synchronized(seriesEncodedCache) {
                    seriesEncodedCache.keys.retainAll(live)
                }
            }
        }
        synchronized(detailCache) { detailCache[key] = detail.item }
        if (persist) {
            scheduleSeriesCacheSave()
            val freshIds = Discovery.newEpisodeIds(previous, detail)
            if (freshIds.isNotEmpty()) {
                val merged = _state.value.newEpisodeIds.toMutableMap()
                merged[key] = (merged[key].orEmpty() + freshIds)
                _state.update { it.copy(newEpisodeIds = merged) }
                persistNewEpisodes(merged)
            }
        }
    }

    private fun persistNewEpisodes(map: Map<String, Set<String>>) {
        val raw = map.filterValues { it.isNotEmpty() }
            .mapValues { (_, ids) -> ids.joinToString(",") }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { store.saveNewEpisodes(raw) }
        }
    }

    private var lastCatalogBrowsedMarkMs = 0L
    @Volatile private var lastCatalogBrowsedScope: String? = null
    @Volatile private var lastCatalogBrowsedSecs: Long = 0L
    @Volatile private var lastCatalogBrowsedCatalogFetchedAt: Long = 0L
    private val browsedSinceRefreshScopes =
        java.util.Collections.synchronizedSet(HashSet<String>())
    @Volatile private var cachedStampBaselineScope: String? = null
    @Volatile private var cachedStampBaseline:
        Discovery.SeriesStampBaseline? = null
    /** Refresh-tap NEW acknowledgement (v1.2.178): key -> stamp
     *  at tap. Session suppression survives derivedJob
     *  cancellation/republish and primary<->backup scope change;
     *  a stamp moving forward in the refresh earns fresh. */
    @Volatile private var refreshTapAckProfileId: String = ""
    @Volatile private var refreshTapAck: Map<String, Long> =
        emptyMap()

    /**
     * Mohammed browsed poster surfaces (Home/Movies/Series/
     * Search). Persisted so a NEW badge clears at the next
     * catalog refresh after browsing — and so a background
     * refresh before browsing cannot clear an unseen NEW.
     * Throttled; called periodically while a browse screen shows.
     */
    fun markCatalogBrowsed() {
        val catalog = _state.value.catalog ?: return
        val profileId = _state.value.activeProfileId
        if (profileId.isBlank()) return
        val nowMs = System.currentTimeMillis()
        val scope = seriesStampScope(profileId, catalog.viaBackupServer)
        // Synchronous in-memory mark on EVERY call (v1.2.176):
        // the old throttle returned before recording, so a quick
        // scroll/open/back/refresh could leave the browse time
        // stale from before the previous refresh and NEW never
        // cleared. Only the disk persist below is throttled.
        lastCatalogBrowsedScope = scope
        lastCatalogBrowsedSecs = nowMs / 1000
        lastCatalogBrowsedCatalogFetchedAt = catalog.fetchedAt
        browsedSinceRefreshScopes.add(scope)
        if (nowMs - lastCatalogBrowsedMarkMs < 25_000) return
        lastCatalogBrowsedMarkMs = nowMs
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val all = store.seriesStampBaselines.first()
                val baseline = Discovery.decodeSeriesStampBaseline(
                    all[scope],
                ) ?: return@launch
                val marked = Discovery.markCatalogBrowsed(
                    baseline, nowMs / 1000, catalog.fetchedAt,
                )
                if (marked != baseline) {
                    store.saveSeriesStampBaselines(
                        all + (scope to Discovery
                            .encodeSeriesStampBaseline(marked)),
                    )
                }
            }
        }
    }

    /**
     * Opening a series detail clears its NEW EP poster badge
     * (every quality copy). Exact new-episode badges inside stay
     * until those episodes are played.
     */
    fun acknowledgeNewEpisodePoster(item: StreamItem) {
        if (item.type != ContentType.SERIES) return
        val catalog = _state.value.catalog ?: return
        val profileId = _state.value.activeProfileId
        if (profileId.isBlank()) return
        val scope = seriesStampScope(profileId, catalog.viaBackupServer)
        // Suppress synchronously so open/back never repaints
        // NEW EP while persistence runs; quality copies expand
        // asynchronously below.
        val openedKey = com.neo.novastream.data.Taste.itemKey(item)
        _state.update { state ->
            state.copy(
                catalogDiff = state.catalogDiff.copy(
                    newEpisodeSeriesKeys = state.catalogDiff
                        .newEpisodeSeriesKeys - openedKey,
                    suppressedBadgeKeys = state.catalogDiff
                        .suppressedBadgeKeys + openedKey,
                ),
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val all = store.seriesStampBaselines.first()
                val baseline = Discovery.decodeSeriesStampBaseline(
                    all[scope],
                ) ?: Discovery.updateSeriesStampBaseline(
                    null, catalog,
                ).baseline
                val (updated, clearedKeys) = Discovery
                    .acknowledgeNewEpisodePoster(baseline, item)
                if (updated != baseline) {
                    store.saveSeriesStampBaselines(
                        all + (scope to Discovery
                            .encodeSeriesStampBaseline(updated)),
                    )
                }
                cachedStampBaselineScope = scope
                cachedStampBaseline = updated
                withContext(Dispatchers.Main) {
                    if (_state.value.activeProfileId != profileId) {
                        return@withContext
                    }
                    _state.update { state ->
                        state.copy(
                            catalogDiff = state.catalogDiff.copy(
                                newEpisodeSeriesKeys = state.catalogDiff
                                    .newEpisodeSeriesKeys - clearedKeys,
                                suppressedBadgeKeys = state.catalogDiff
                                    .suppressedBadgeKeys + clearedKeys,
                            ),
                        )
                    }
                }
            }
        }
    }

    /** Playing a badged episode clears its NEW badge. */
    fun clearNewEpisodeBadge(seriesItemId: String, episodeId: String) {
        val key = "${_state.value.activeProfileId}_" +
            "${ContentType.SERIES}_$seriesItemId"
        val current = _state.value.newEpisodeIds[key] ?: return
        if (episodeId !in current) return
        val merged = _state.value.newEpisodeIds.toMutableMap()
        val remaining = current - episodeId
        if (remaining.isEmpty()) merged.remove(key)
        else merged[key] = remaining
        _state.update { it.copy(newEpisodeIds = merged) }
        persistNewEpisodes(merged)
    }

    private fun scheduleSeriesCacheSave() {
        seriesCacheSaveJob?.cancel()
        seriesCacheSaveJob = viewModelScope.launch(Dispatchers.IO) {
            delay(700)
            val snapshot = synchronized(seriesCache) {
                seriesCache.entries
                    .map { (key, detail) ->
                        Triple(
                            key,
                            seriesCacheAt[key] ?: 0L,
                            detail,
                        ) to (seriesCacheAccessAt[key] ?: 0L)
                    }
                    .sortedByDescending { it.second }
                    .take(40)
                    .map { it.first }
            }
            // Reuse encoded strings for unchanged instances
            // (v1.2.135): every save re-encoded all 40 series.
            val encoded = snapshot.associate { (key, fetchedAt, detail) ->
                val cached = synchronized(seriesEncodedCache) {
                    seriesEncodedCache[key]
                }
                val raw = if (cached != null && cached.first === detail &&
                    cached.second.startsWith("$fetchedAt\n")
                ) cached.second else {
                    val fresh = "$fetchedAt\n" +
                        JsonUtil.json.encodeToString(
                            SeriesDetail.serializer(), detail,
                        )
                    synchronized(seriesEncodedCache) {
                        seriesEncodedCache[key] = detail to fresh
                    }
                    fresh
                }
                key to raw
            }
            runCatching { metadataRepository.saveSeriesDetailCache(encoded) }
        }
    }

    private fun notifySeriesDetail(key: String, detail: SeriesDetail) {
        val listener = synchronized(seriesDetailListeners) {
            seriesDetailListeners.remove(key)
        }
        listener?.let { runCatching { it(detail) } }
    }

    private val detailInFlight = mutableSetOf<String>()
    private val detailSemaphore = kotlinx.coroutines.sync.Semaphore(2)
    private fun detailKey(item: StreamItem) =
        "${_state.value.activeProfileId}_${item.type}_${item.id}"

    fun cachedDetail(item: StreamItem): StreamItem? =
        synchronized(detailCache) { detailCache[detailKey(item)] }
    fun cachedSeriesDetail(item: StreamItem): SeriesDetail? =
        synchronized(seriesCache) { seriesCache[detailKey(item)] }

    /**
     * Warm the other quality copies while the Versions picker is
     * open (polish pass): switching copies used to be a cold full
     * detail open — every cache is keyed by item id, so the same
     * title re-fetched detail/cast/similar from zero and froze,
     * then stuttered through the enrichment cascade. Seed the
     * title-level metadata from the copy already enriched on
     * screen (identity/ext/category/direct URL stay the target's,
     * so Play uses the picked copy; series episodes are NOT
     * seeded — episode ids differ per copy) and prefetch the
     * rest through the existing bounded, Data-saver-gated path.
     */
    fun warmVersions(current: StreamItem, versions: List<StreamItem>) {
        if (current.type == ContentType.LIVE) return
        val source = cachedDetail(current) ?: current
        val sourceCast = _metadataState.value.tmdbCast[
            "${source.type}_${source.id}"
        ]
        val sourceSimilar = cachedSimilar(source)
        var castAliases: MutableMap<String, List<CastMember>>? = null
        for (target in versions) {
            if (target.id == current.id || target.type != current.type) {
                continue
            }
            val seeded = target.copy(
                icon = source.icon.ifBlank { target.icon },
                plot = source.plot.ifBlank { target.plot },
                cast = source.cast.ifBlank { target.cast },
                castMembers = source.castMembers.ifEmpty {
                    target.castMembers
                },
                director = source.director.ifBlank { target.director },
                genre = source.genre.ifBlank { target.genre },
                releaseDate = source.releaseDate.ifBlank {
                    target.releaseDate
                },
                durationSecs = if (source.durationSecs > 0) {
                    source.durationSecs
                } else {
                    target.durationSecs
                },
                trailer = source.trailer.ifBlank { target.trailer },
                backdrop = source.backdrop.ifBlank { target.backdrop },
                isAdult = source.isAdult || target.isAdult,
            )
            val existing = cachedDetail(target)
            if (existing == null || existing.plot.isBlank()) {
                synchronized(detailCache) {
                    detailCache[detailKey(target)] = seeded
                }
            }
            if (sourceCast != null &&
                "${target.type}_${target.id}" !in _metadataState.value.tmdbCast
            ) {
                val aliases = castAliases ?: _metadataState.value.tmdbCast
                    .toMutableMap().also { castAliases = it }
                aliases["${target.type}_${target.id}"] = sourceCast
            }
            if (sourceSimilar != null) {
                val hideAdult = adultHiddenNow()
                synchronized(similarCache) {
                    similarCache.putIfAbsent(
                        similarKey(seeded, hideAdult), sourceSimilar,
                    )
                }
            } else {
                viewModelScope.launch {
                    runCatching { similarFor(seeded) }
                }
            }
            // Episodes (series) / any remaining detail warmth via
            // the existing deduped, capped, gated prefetch.
            prefetchDetail(target)
        }
        castAliases?.let { aliases ->
            _metadataState.update { it.copy(tmdbCast = aliases) }
        }
    }

    // Dwell episode prefetch queue (v1.2.134): series cards that
    // stay on screen 500ms enqueue here; 3 workers fetch in
    // parallel, newest screenful first, queue capped at 30 with
    // the oldest (scrolled-past) dropped. Episodes only — no
    // cast/similar work holding a slot. Press/open bypasses the
    // queue and shares the same in-flight fetch.
    fun prefetchEpisodes(item: StreamItem) {
        if (item.type != ContentType.SERIES) return
        // Batch D: dwell prefetch is background work — metered
        // Data saver blocks it. Opening the title still fetches.
        if (!gateAllowed(GateAction.PREFETCH)) return
        if (cachedSeriesDetail(item) != null) return
        val key = detailKey(item)
        val inFlight = synchronized(seriesDetailInFlight) {
            key in seriesDetailInFlight
        }
        if (metadataVm.enqueue(item, inFlight)) {
            viewModelScope.launch { episodePrefetchWorker() }
        }
    }

    private suspend fun episodePrefetchWorker() {
        while (true) {
            val item = metadataVm.poll() ?: return
            if (cachedSeriesDetail(item) != null) continue
            // Yield to scroll + posters (v1.2.135): dwell fetches
            // are background warmth, never a reason to miss a
            // frame. Press/open bypasses this queue entirely.
            while (watchingNow || ScrollGate.scrolling ||
                com.neo.novastream.data.PosterLoads.shouldYieldNow()
            ) delay(150)
            if (cachedSeriesDetail(item) != null) continue
            // Dwell = single request, no hedge fan-out (v1.2.136):
            // hedging is for the title he actually opens.
            runCatching { fetchSeriesDetail(item, hedge = false) }
        }
    }

    /** Fire-and-forget prefetch; deduped, max 2 concurrent, drops
     *  excess so scrolling never queues a request storm. */
    fun prefetchDetail(item: StreamItem) {
        // Warm DNS/TCP/TLS to the stream origin on press intent
        // (HEAD "/" only, throttled per host, no credentials or
        // stream URL): Play then skips the handshake even when
        // tapped immediately on the detail screen.
        preconnectPlayback(item)
        // Series prefetch even when the catalog carries a plot
        // (v1.2.133): episodes are the slow part, and skipping
        // prefetch left Play grey until the panel answered.
        if (item.type == ContentType.LIVE) return
        if (item.type == ContentType.VOD && item.plot.isNotBlank()) return
        // Batch D: press-warm is still prefetch, not the open
        // itself — metered Data saver blocks it; the detail
        // screen's own fetch on open is unaffected.
        if (!gateAllowed(GateAction.PREFETCH)) return
        val key = detailKey(item)
        synchronized(detailInFlight) {
            if (key in detailInFlight || detailInFlight.size >= 8) return
            if (item.type == ContentType.SERIES) {
                if (cachedSeriesDetail(item) != null) return
            } else if (cachedDetail(item) != null) return
            detailInFlight += key
        }
        viewModelScope.launch {
            try {
                // Press intent jumps the queue (v1.2.134): episodes
                // start now, not behind two dwell prefetches.
                if (item.type == ContentType.SERIES) {
                    fetchSeriesDetail(item)
                }
                detailSemaphore.acquire()
                try {
                    if (item.type != ContentType.SERIES) fetchVodDetail(item)
                    // Warm More Like This + cast on press intent
                    // (off-main, bounded) so first entry is instant.
                    runCatching { similarFor(item) }
                    runCatching { loadTmdbCast(item) }
                    CatalogQuery.parseCastNames(item.cast).take(8)
                        .forEach { resolvePersonPhoto(it) }
                } finally { detailSemaphore.release() }
            } finally { synchronized(detailInFlight) { detailInFlight -= key } }
        }
    }

    // In-flight detail fetches shared by press-prefetch and the
    // detail screen (audit v1.2.83): opening a title whose plot
    // was already loading used to start a SECOND request and wait
    // for that one, so the description popped in late even though
    // the preload was nearly done. The shared fetch runs in
    // viewModelScope: leaving the screen doesn't cancel it, it
    // lands in the cache for the next open.
    private val vodDetailInFlight = mutableMapOf<String, Deferred<StreamItem>>()
    private val seriesDetailInFlight =
        mutableMapOf<String, Deferred<Result<SeriesDetail>>>()

    suspend fun fetchVodDetail(rawItem: StreamItem): StreamItem {
        // Stale snapshot/detail id: resolve to the current copy
        // before cache/network so episodes/metadata/play all use
        // the re-uploaded id (v1.2.225).
        val item = resolveCurrentItem(rawItem) ?: rawItem
        cachedDetail(item)?.let { return it }
        val profile = _state.value.activeProfile ?: return item
        if (profile.type != ProfileType.XTREAM) return item
        val key = detailKey(item)
        val deferred = synchronized(vodDetailInFlight) {
            vodDetailInFlight.getOrPut(key) {
                viewModelScope.async {
                    try {
                        val detail = runCatching {
                            api().vodInfo(
                                effectiveProfile(profile),
                                passwordFor(profile), item,
                            )
                        }.recoverCatching {
                            if (it is CancellationException) throw it
                            val fallback = fallbackProfile(profile) ?: throw it
                            api().vodInfo(
                                fallback, passwordFor(profile), item,
                            )
                        }.getOrDefault(item)
                        if (detail !== item) {
                            synchronized(detailCache) {
                                detailCache[key] = detail
                            }
                        }
                        recordCastIndex(detail)
                        detail
                    } finally {
                        synchronized(vodDetailInFlight) {
                            vodDetailInFlight.remove(key)
                        }
                    }
                }
            }
        }
        return deferred.await()
    }

    /**
     * Series detail, instant-first (v1.2.133): a cached detail
     * (memory or persisted from a previous session) returns
     * immediately so episodes and a coloured, tappable Play paint
     * on the first frame; when it is stale a background refresh
     * runs and [onRefreshed] receives the newer detail. A cold
     * fetch returns as soon as the panel answers — episode-title
     * enrichment (TVmaze/Cinemeta/TMDB) no longer blocks it, it
     * lands afterwards via [onRefreshed] and the cache.
     */
    suspend fun fetchSeriesDetail(
        rawItem: StreamItem,
        onRefreshed: ((SeriesDetail) -> Unit)? = null,
        hedge: Boolean = true,
    ): Result<SeriesDetail> {
        val item = resolveCurrentItem(rawItem) ?: rawItem
        val key = detailKey(item)
        if (onRefreshed != null) {
            synchronized(seriesDetailListeners) {
                seriesDetailListeners[key] = onRefreshed
            }
        }
        cachedSeriesDetail(item)?.let { cached ->
            if (onRefreshed != null) {
                synchronized(seriesCache) {
                    seriesCacheAccessAt[key] = System.currentTimeMillis()
                }
                // No save for an access touch (v1.2.135): it
                // re-encoded all 40 series + rewrote DataStore
                // 700ms after every cached open, exactly as the
                // user started scrolling. Access order is picked
                // up by the next real cache save.
            }
            val fetchedAt = synchronized(seriesCache) {
                seriesCacheAt[key] ?: 0L
            }
            val fresh = System.currentTimeMillis() - fetchedAt <
                SERIES_DETAIL_TTL_MS
            if (!fresh) {
                // Stale-while-revalidate: paint cached now,
                // refresh behind it, notify when newer lands.
                viewModelScope.launch {
                    fetchSeriesDetailNetwork(item, key)
                        .onSuccess { notifySeriesDetail(key, it) }
                }
            } else if (onRefreshed != null) {
                // Fresh cache may still gain enriched titles.
                enrichSeriesTitlesInBackground(item, key, cached)
            }
            return Result.success(cached)
        }
        return fetchSeriesDetailNetwork(item, key, hedge)
    }

    private suspend fun fetchSeriesDetailNetwork(
        item: StreamItem,
        key: String,
        hedge: Boolean = true,
    ): Result<SeriesDetail> {
        val profile = _state.value.activeProfile
            ?: return Result.failure(Exception("No active profile"))
        val deferred = synchronized(seriesDetailInFlight) {
            seriesDetailInFlight.getOrPut(key) {
                viewModelScope.async {
                    try {
                        // Hedged parallel load (v1.2.134): primary
                        // panel request races a delayed quality-twin
                        // request; whichever returns episodes first
                        // wins, so one slow copy cannot hold the
                        // episode list hostage. Losers run in
                        // viewModelScope (abandoned, not awaited —
                        // a blocking socket read cannot be cancelled
                        // and must not block the winner).
                        val primaryDeferred = viewModelScope.async {
                            seriesInfoFast(item, profile, hedge)
                        }
                        val twinDeferred = viewModelScope.async {
                            if (!hedge) return@async null
                            delay(1_800)
                            if (primaryDeferred.isCompleted) null
                            else runCatching {
                                seriesEpisodeFallback(item, profile, null)
                            }.getOrNull()
                        }
                        var primaryResult: Result<SeriesDetail>? = null
                        var twin: SeriesDetail? = null
                        var twinDone = false
                        while (primaryResult == null && twin == null &&
                            !twinDone
                        ) {
                            select<Unit> {
                                if (primaryResult == null) {
                                    primaryDeferred.onAwait {
                                        primaryResult = it
                                    }
                                }
                                if (!twinDone) {
                                    twinDeferred.onAwait {
                                        twin = it
                                        twinDone = true
                                    }
                                }
                            }
                        }
                        val twinWin = twin
                        val withEpisodes: Result<SeriesDetail> =
                            if (twinWin != null &&
                                primaryResult?.getOrNull()?.episodes
                                    .isNullOrEmpty()
                            ) {
                                // Twin episodes paint now; if the
                                // primary lands later with episodes,
                                // it replaces the borrowed list.
                                viewModelScope.launch {
                                    primaryDeferred.await().onSuccess {
                                        if (it.episodes.isNotEmpty()) {
                                            cacheSeriesDetail(key, it)
                                            notifySeriesDetail(key, it)
                                        }
                                    }
                                }
                                Result.success(twinWin)
                            } else {
                                val result = primaryResult
                                    ?: primaryDeferred.await()
                                if (result.getOrNull()?.episodes
                                        ?.isNotEmpty() == true
                                ) {
                                    twinDeferred.cancel()
                                    result
                                } else {
                                    // Quality-duplicate fallback
                                    // (v1.2.133): borrow episodes from
                                    // a lighter twin, FHD first. The
                                    // opened title/poster stay the
                                    // copy he tapped.
                                    val borrowed = twin ?: if (!hedge) null else runCatching {
                                        seriesEpisodeFallback(
                                            item, profile,
                                            result.getOrNull(),
                                        )
                                    }.recoverCatching {
                                        if (it is CancellationException) {
                                            throw it
                                        }
                                        null
                                    }.getOrNull()
                                    if (borrowed != null) {
                                        val primaryDetail =
                                            result.getOrNull()
                                        Result.success(
                                            if (primaryDetail != null &&
                                                borrowed.item.id == item.id &&
                                                primaryDetail.episodes
                                                    .isEmpty()
                                            ) {
                                                primaryDetail.copy(
                                                    seasons = borrowed.seasons,
                                                    episodes = borrowed.episodes,
                                                )
                                            } else borrowed
                                        )
                                    } else result
                                }
                            }
                        withEpisodes.onSuccess { detail ->
                            // Never cache an empty-episode detail:
                            // the next open must retry (panel fixed,
                            // catalog refreshed, twin now present)
                            // instead of serving 0 episodes forever.
                            cacheSeriesDetail(key, detail)
                            if (detail.episodes.isEmpty()) {
                                synchronized(detailCache) {
                                    detailCache[key] = detail.item
                                }
                            }
                            recordCastIndex(detail.item)
                            // Titles/stills enrich behind the load,
                            // never in front of Play.
                            enrichSeriesTitlesInBackground(item, key, detail)
                        }
                        withEpisodes
                    } finally {
                        synchronized(seriesDetailInFlight) {
                            seriesDetailInFlight.remove(key)
                        }
                    }
                }
            }
        }
        return deferred.await()
    }

    /**
     * One series-info request with a hedged backup-host race
     * (v1.2.134): if the primary host has not answered in 900ms
     * and a backup host exists, both run in parallel and the
     * first answer with episodes wins. Previously the backup was
     * tried only after the primary failed outright, so a slow
     * (not dead) primary meant waiting it out in full.
     */
    private suspend fun seriesInfoFast(
        item: StreamItem,
        profile: Profile,
        hedge: Boolean = true,
    ): Result<SeriesDetail> {
        val primary = viewModelScope.async {
            runCatching {
                api().seriesInfo(
                    effectiveProfile(profile), passwordFor(profile), item,
                )
            }
        }
        if (!hedge) return primary.await()
        val fallback = fallbackProfile(profile)
            ?: return primary.await()
        val first = withTimeoutOrNull(900) { primary.await() }
        if (first != null &&
            first.getOrNull()?.episodes?.isNotEmpty() == true
        ) return first
        val backup = viewModelScope.async {
            runCatching {
                api().seriesInfo(fallback, passwordFor(profile), item)
            }
        }
        if (first != null) {
            val backupResult = backup.await()
            return if (backupResult.getOrNull()?.episodes
                    ?.isNotEmpty() == true
            ) backupResult else first
        }
        var primaryResult: Result<SeriesDetail>? = null
        var backupResult: Result<SeriesDetail>? = null
        while (primaryResult == null || backupResult == null) {
            select<Unit> {
                if (primaryResult == null) {
                    primary.onAwait { primaryResult = it }
                }
                if (backupResult == null) {
                    backup.onAwait { backupResult = it }
                }
            }
            val winner = listOfNotNull(primaryResult, backupResult)
                .firstOrNull {
                    it.getOrNull()?.episodes?.isNotEmpty() == true
                }
            if (winner != null) {
                primary.cancel()
                backup.cancel()
                return winner
            }
        }
        return primaryResult ?: backupResult
            ?: Result.failure(Exception("Could not load series"))
    }

    private fun enrichSeriesTitlesInBackground(
        item: StreamItem,
        key: String,
        detail: SeriesDetail,
    ) {
        viewModelScope.launch(Dispatchers.Default) {
            // needsTitle regex scan over all episodes off-main
            // (v1.2.135); it ran on Main on every cached open.
            if (detail.episodes.none {
                    EpisodeTitles.needsTitle(it.title) || it.icon.isBlank()
                }
            ) {
                // Nothing to enrich: drop listener so it cannot leak.
                synchronized(seriesDetailListeners) {
                    seriesDetailListeners.remove(key)
                }
                return@launch
            }
            val enriched = runCatching { EpisodeTitles.enrich(detail) }
                .getOrDefault(detail)
            if (enriched != detail) {
                val fetchedAt = synchronized(seriesCache) {
                    seriesCacheAt[key] ?: System.currentTimeMillis()
                }
                cacheSeriesDetail(key, enriched, fetchedAt)
                notifySeriesDetail(key, enriched)
            }
        }
    }

    /**
     * Borrow episodes from a quality-duplicate twin (v1.2.133).
     * Tries at most 4 same-title copies, best quality first, and
     * returns the first detail that actually has episodes, merged
     * onto the opened copy's item. Null when no twin helps.
     */
    private suspend fun seriesEpisodeFallback(
        item: StreamItem,
        profile: Profile,
        primary: SeriesDetail?,
    ): SeriesDetail? {
        if (profile.type != ProfileType.XTREAM) return null
        val pool = _state.value.catalog?.series ?: return null
        val candidates = CatalogQuery
            .seriesEpisodeFallbackCandidates(item, pool)
            .take(4)
        if (candidates.isEmpty()) return null
        fun merged(detail: SeriesDetail): SeriesDetail =
            if (primary != null) {
                primary.copy(
                    seasons = detail.seasons,
                    episodes = detail.episodes,
                )
            } else {
                detail.copy(
                    item = detail.item.copy(
                        id = item.id,
                        name = item.name,
                        icon = item.icon.ifBlank { detail.item.icon },
                        categoryId = item.categoryId,
                    ),
                )
            }
        // Twins in parallel (v1.2.134): serially trying up to 4
        // copies multiplied the wait when the panel was slow.
        // First copy that actually has episodes wins.
        val deferreds = candidates.map { candidate ->
            viewModelScope.async {
                seriesInfoFast(candidate, profile).getOrNull()
                    ?.takeIf { it.episodes.isNotEmpty() }
            }
        }
        val remaining = deferreds.toMutableList()
        while (remaining.isNotEmpty()) {
            val done = select<Deferred<SeriesDetail?>> {
                remaining.forEach { deferred ->
                    deferred.onAwait { deferred }
                }
            }
            remaining.remove(done)
            val detail = done.await()
            if (detail != null) {
                remaining.forEach { it.cancel() }
                return merged(detail)
            }
        }
        return null
    }

    // ---- More Like This (v1.2.52, revived Batch C): nothing runs
    // until a title opens (or idle warm): Discovery.similarExplained
    // on Default — fast matcher first, honest fallbacks so the row
    // never sits empty, taste signals applied, reason per title.
    // Result LRU-cached; no index, no network, no queue.
    private val similarCache =
        object : LinkedHashMap<String, List<ExplainedItem>>(64, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, List<ExplainedItem>>,
            ) = size > 100
        }

    private fun similarKey(item: StreamItem, hideAdult: Boolean): String {
        val catalog = _state.value.catalog
        return "${_state.value.activeProfileId}|${catalog?.fetchedAt ?: 0L}|" +
            "${item.type}|${item.id}|$hideAdult|" +
            "${Visibility.hiddenKey(hiddenKeysNow())}|${viewerKey()}|" +
            "${item.genre.hashCode()}|${item.cast.hashCode()}|" +
            // Taste change = new row (hidden/not-for-me/liked).
            "${_state.value.tasteByKey.hashCode()}"
    }

    fun cachedSimilar(item: StreamItem): List<ExplainedItem>? {
        if (item.type == ContentType.LIVE) return null
        return synchronized(similarCache) {
            similarCache[similarKey(item, adultHiddenNow())]
        }
    }

    // ---- Franchise row (v1.2.143): complete same-franchise
    // titles from the whole catalog, not just the similar list.
    // One prefiltered off-main pass (MediumLater.franchiseTitles),
    // LRU-cached per catalog/profile/viewer so reopening a title
    // paints the row instantly.
    private val franchiseCache =
        object : LinkedHashMap<String, List<StreamItem>>(64, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, List<StreamItem>>,
            ) = size > 100
        }

    private fun franchiseKey(item: StreamItem, hideAdult: Boolean): String {
        val catalog = _state.value.catalog
        return "${_state.value.activeProfileId}|${catalog?.fetchedAt ?: 0L}|" +
            "${item.type}|${item.id}|$hideAdult|" +
            "${Visibility.hiddenKey(hiddenKeysNow())}|${viewerKey()}|" +
            // Cast arrival can confirm more siblings (F9 rescue).
            "${item.cast.hashCode()}"
    }

    fun cachedFranchise(item: StreamItem): List<StreamItem>? {
        if (item.type == ContentType.LIVE) return null
        return synchronized(franchiseCache) {
            franchiseCache[franchiseKey(item, adultHiddenNow())]
        }
    }

    suspend fun franchiseFor(item: StreamItem): List<StreamItem> {
        if (item.type == ContentType.LIVE) return emptyList()
        cachedFranchise(item)?.let { return it }
        val catalog = _state.value.catalog ?: return emptyList()
        val hideAdult = adultHiddenNow()
        val hiddenKeys = hiddenKeysNow()
        val pool = catalog.vod + catalog.series
        // Metadata-first (v1.2.145): real Wikidata collection
        // membership by IMDb ID, strict title fallback fills
        // gaps. A failed lookup (null) still shows the strict
        // fallback row but is not session-cached, so reopening
        // online retries the metadata.
        val imdbId = runCatching {
            ImdbRatings.ensureImdbId(item)
        }.getOrNull()
        val franchiseContext = kotlin.coroutines.coroutineContext
        val metadata = if (watchingNow) {
            null
        } else {
            imdbId?.let {
                com.neo.novastream.data.WikidataFranchise
                    .membersFor(it) {
                        franchiseContext[
                            kotlinx.coroutines.Job
                        ]?.isActive != false && !watchingNow
                    }
            }
        }
        val result = withContext(Dispatchers.Default) {
            com.neo.novastream.data.MediumLater.franchiseTitles(
                item, pool,
                hideAdult = hideAdult, hiddenKeys = hiddenKeys,
                metadataMembers = metadata.orEmpty(),
            )
        }
        if (_state.value.catalog === catalog &&
            (imdbId == null || metadata != null)
        ) {
            synchronized(franchiseCache) {
                franchiseCache[franchiseKey(item, hideAdult)] = result
            }
        }
        return result
    }

    suspend fun similarFor(item: StreamItem): List<ExplainedItem> {
        if (item.type == ContentType.LIVE) return emptyList()
        cachedSimilar(item)?.let { return it }
        val catalog = _state.value.catalog ?: return emptyList()
        val hideAdult = adultHiddenNow()
        val pool = when (item.type) {
            ContentType.VOD -> catalog.vod
            ContentType.SERIES -> catalog.series
            ContentType.LIVE -> return emptyList()
        }
        val categories = when (item.type) {
            ContentType.VOD -> catalog.vodCategories
            ContentType.SERIES -> catalog.seriesCategories
            ContentType.LIVE -> emptyList()
        }
        val tasteByKey = _state.value.tasteByKey
        val hiddenKeys = hiddenKeysNow()
        val result = withContext(Dispatchers.Default) {
            Discovery.similarExplained(
                item, pool,
                categoryNames = categories.associate { it.id to it.name },
                tasteByKey = tasteByKey,
                hideAdult = hideAdult, hiddenKeys = hiddenKeys,
            )
        }
        // Only cache if this catalog is still current.
        if (_state.value.catalog === catalog) {
            synchronized(similarCache) {
                similarCache[similarKey(item, hideAdult)] = result
            }
        }
        return result
    }

    /**
     * Persist cast/director -> title mapping from a fetched detail so the
     * actor screen's filmography grows without hammering the server with
     * per-title requests for the whole catalog.
     */
    private fun recordCastIndex(item: StreamItem) {
        val profileId = _state.value.activeProfileId
        if (profileId.isBlank() || item.type == ContentType.LIVE) return
        val people = CatalogQuery.mergeCastMembers(
            item.castMembers,
            CatalogQuery.parseCastNames(item.cast).map {
                com.neo.novastream.data.CastMember(it)
            } + CatalogQuery.parseCastNames(item.director).map {
                com.neo.novastream.data.CastMember(it)
            },
        )
        if (people.isEmpty()) return
        val now = System.currentTimeMillis()
        val entries = people.map { person ->
            CastIndexEntry(
                profileId = profileId,
                personKey = CatalogQuery.personKey(person.name),
                personName = person.name,
                photoUrl = person.photoUrl,
                itemType = item.type,
                itemId = item.id,
                itemName = item.name,
                itemIcon = item.icon,
                updatedAt = now,
                // Parental snapshot: catalog items are adult-marked
                // at publish, detail copies preserve the flag.
                categoryId = item.categoryId,
                isAdult = AdultFilter.isAdult(item),
            )
        }
        viewModelScope.launch {
            // Merge off-main (v1.2.135): sorting/copying up to
            // 6,000 index entries inside _state.update ran on
            // Main on every detail fetch landing. Serialized by
            // castIndexMutex so two fetches cannot merge over
            // the same stale index.
            castIndexMutex.withLock {
                val merged = withContext(Dispatchers.Default) {
                    CatalogQuery.mergeCastIndex(
                        _metadataState.value.castIndex, entries,
                    )
                }
                _metadataState.update { it.copy(castIndex = merged) }
                withContext(Dispatchers.IO) {
                    metadataRepository.saveCastIndex(merged)
                }
            }
        }
    }

    // ---- EPG (cached: drawer now/next + catch-up browser) ----
    //
    // Batch B: the in-player drawer shows now/next for every
    // visible row and the catch-up browser lists past programmes.
    // Without a cache that is an EPG request per row (Xtream) or a
    // whole-guide re-download per row (M3U XMLTV) while video is
    // playing on the account's single connection. Short/full EPG
    // cache 5 minutes per channel, the M3U guide is fetched once
    // and shared for 30 minutes, and Xtream EPG concurrency is
    // capped at 3 so rows filling in never storm the panel.
    private data class EpgCacheEntry(
        val atMs: Long,
        val programs: List<EpgProgram>,
    )

    private val epgCache = mutableMapOf<String, EpgCacheEntry>()
    private val epgSemaphore = Semaphore(3)
    private val m3uGuideMutex = Mutex()
    private var m3uGuideCache:
        Triple<String, Long, Map<String, List<EpgProgram>>>? = null

    private fun cachedEpg(key: String): List<EpgProgram>? =
        synchronized(epgCache) {
            val entry = epgCache[key] ?: return null
            if (System.currentTimeMillis() - entry.atMs > 5 * 60_000L) {
                epgCache.remove(key)
                null
            } else {
                entry.programs
            }
        }

    private fun storeEpg(key: String, programs: List<EpgProgram>) {
        synchronized(epgCache) {
            if (epgCache.size > 512) epgCache.clear()
            epgCache[key] =
                EpgCacheEntry(System.currentTimeMillis(), programs)
        }
    }

    suspend fun fetchShortEpg(streamId: String): List<EpgProgram> {
        val profile = _state.value.activeProfile ?: return emptyList()
        val key = "${profile.id}|short|$streamId"
        cachedEpg(key)?.let { return it }
        val programs = if (profile.type == ProfileType.M3U) {
            val item = _state.value.itemIndex["${ContentType.LIVE}_$streamId"]
            val nowSec = System.currentTimeMillis() / 1000
            fetchM3uGuidePrograms(item)
                .filter { it.end > nowSec }
                .take(12)
        } else if (profile.type == ProfileType.XTREAM) {
            epgSemaphore.withPermit {
                // Re-check inside the permit: queued rows for the
                // same channel share the first fetch.
                cachedEpg(key)?.let { return it }
                runCatching {
                    api().shortEpg(
                        effectiveProfile(profile),
                        passwordFor(profile), streamId,
                    )
                }.recoverCatching {
                    if (it is CancellationException) throw it
                    val fallback = fallbackProfile(profile) ?: throw it
                    api().shortEpg(fallback, passwordFor(profile), streamId)
                }.getOrDefault(emptyList())
            }
        } else {
            emptyList()
        }
        storeEpg(key, programs)
        return programs
    }

    suspend fun fetchFullEpg(streamId: String): List<EpgProgram> {
        val profile = _state.value.activeProfile ?: return emptyList()
        val key = "${profile.id}|full|$streamId"
        cachedEpg(key)?.let { return it }
        val programs = if (profile.type == ProfileType.M3U) {
            // Full guide includes PAST programmes (catch-up
            // browser); the shared guide cache already retains
            // the archive window.
            val item = _state.value.itemIndex["${ContentType.LIVE}_$streamId"]
            fetchM3uGuidePrograms(item).take(600)
        } else if (profile.type == ProfileType.XTREAM) {
            epgSemaphore.withPermit {
                cachedEpg(key)?.let { return it }
                runCatching {
                    api().fullEpg(
                        effectiveProfile(profile),
                        passwordFor(profile), streamId,
                    )
                }.recoverCatching {
                    if (it is CancellationException) throw it
                    val fallback = fallbackProfile(profile) ?: throw it
                    api().fullEpg(fallback, passwordFor(profile), streamId)
                }.getOrDefault(emptyList())
            }
        } else {
            emptyList()
        }
        storeEpg(key, programs)
        return programs
    }

    /** Programmes for one M3U channel from the shared guide cache. */
    private suspend fun fetchM3uGuidePrograms(
        item: StreamItem?,
    ): List<EpgProgram> {
        val epgUrl = _state.value.catalog?.epgUrl.orEmpty()
        val channelId = item?.epgChannelId.orEmpty()
        if (epgUrl.isBlank() || channelId.isBlank()) return emptyList()
        val guide = m3uGuideMutex.withLock {
            val cached = m3uGuideCache
            val fresh = cached != null && cached.first == epgUrl &&
                System.currentTimeMillis() - cached.second <
                if (cached.third.isEmpty()) 2 * 60_000L else 30 * 60_000L
            if (fresh) {
                cached.third
            } else {
                val nowSec = System.currentTimeMillis() / 1000
                val fetched = api().fetchXmltvGuide(
                    epgUrl,
                    fromEpochSec = nowSec - 31L * 86_400L,
                    toEpochSec = nowSec + 2L * 86_400L,
                )
                m3uGuideCache =
                    Triple(epgUrl, System.currentTimeMillis(), fetched)
                fetched
            }
        }
        return guide[channelId].orEmpty()
    }

    // ---- Live drawer data (Batch B) ----

    private var visibleLiveCache: Pair<String, List<StreamItem>>? = null

    /**
     * Every live channel the drawer may show: parental/hidden
     * rules applied, cached per catalog+visibility state so
     * opening the drawer never re-filters the catalog on the
     * main thread while video plays.
     */
    fun visibleLiveChannels(): List<StreamItem> {
        val st = _state.value
        val catalog = st.catalog ?: return emptyList()
        val key = "${st.activeProfileId}|${catalog.fetchedAt}|" +
            "${adultHiddenNow()}|${Visibility.hiddenKey(hiddenKeysNow())}|" +
            viewerKey()
        visibleLiveCache?.takeIf { it.first == key }?.let {
            return it.second
        }
        val visible = catalog.live.filter {
            Visibility.isVisible(it, adultHiddenNow(), hiddenKeysNow())
        }
        visibleLiveCache = key to visible
        return visible
    }

    /** Live categories the drawer may show (same visibility rules). */
    fun visibleLiveCategories(): List<Category> {
        val catalog = _state.value.catalog ?: return emptyList()
        return catalog.liveCategories.filter { category ->
            Visibility.isVisibleCategory(
                ContentType.LIVE, category.id, category.name,
                adultHiddenNow(), hiddenKeysNow(),
            )
        }
    }

    /** Favorite live channel ids for the active profile. */
    fun favoriteLiveIds(): Set<String> {
        val pid = _state.value.activeProfileId
        return _state.value.favorites.asSequence()
            .filter { it.profileId == pid && it.type == ContentType.LIVE }
            .map { it.itemId }
            .toSet()
    }

    /** Recently watched live channel ids, most recent first. */
    fun recentLiveIds(): List<String> {
        val pid = _state.value.activeProfileId
        return _progressState.value.history.asSequence()
            .filter { it.profileId == pid && it.type == ContentType.LIVE }
            .map { it.itemId }
            .distinct()
            .take(60)
            .toList()
    }

    /** Catalog item behind a live/catch-up play request, if known. */
    fun liveItemFor(request: PlayRequest): StreamItem? =
        _state.value.itemIndex["${ContentType.LIVE}_${request.itemId}"]
            ?: request.liveSiblings.firstOrNull { it.id == request.itemId }

    // ---- Playback URL building ----

    fun streamUrlFor(item: StreamItem): String {
        if (item.directUrl.isNotBlank()) return item.directUrl
        val profile = _state.value.activeProfile ?: return ""
        return streamUrlOn(effectiveProfile(profile), profile, item)
    }

    /**
     * Same title on the profile's other server (backup, or primary
     * when the catalog came from backup), for one-shot player
     * failover. Empty for M3U/direct URLs or no backup configured.
     */
    fun fallbackStreamUrlFor(item: StreamItem): String {
        if (item.directUrl.isNotBlank()) return ""
        val profile = _state.value.activeProfile ?: return ""
        val fallback = fallbackProfile(profile) ?: return ""
        return streamUrlOn(fallback, profile, item)
    }

    /**
     * Other versions of this movie for player recovery: when
     * the chosen copy fails (dead file, wrong container) while
     * sibling copies play, the player tries these at the same
     * resume position instead of retrying the broken copy.
     * Quality-ranked by the version group (FHD first), capped,
     * primary/backup excluded. Movies only — a series version
     * is a different series entry whose episode ids differ,
     * so episodes recover via container swap + backup instead.
     */
    private fun alternateVersionUrls(
        item: StreamItem,
        primaryUrl: String,
        fallbackUrl: String,
    ): List<String> {
        if (item.type != ContentType.VOD) return emptyList()
        val versions = _state.value.versionsByItemKey[
            Taste.itemKey(item)
        ].orEmpty()
        if (versions.size < 2) return emptyList()
        return versions.asSequence()
            .filter { it.id != item.id }
            .map { streamUrlFor(it) }
            .filter {
                it.isNotBlank() && it != primaryUrl && it != fallbackUrl
            }
            .distinct()
            .take(4)
            .toList()
    }

    private fun streamUrlOn(
        serverProfile: Profile,
        accountProfile: Profile,
        item: StreamItem,
    ): String {
        val password = passwordFor(accountProfile)
        return when (item.type) {
            ContentType.LIVE -> XtreamApi.liveUrl(
                serverProfile, password, item.id,
                _state.value.settings.streamFormat,
            )
            ContentType.VOD -> XtreamApi.movieUrl(
                serverProfile, password, item.id, item.ext,
            )
            ContentType.SERIES -> ""
        }
    }

    private fun episodeUrls(
        episode: Episode,
    ): Pair<String, String> {
        val profile = _state.value.activeProfile ?: return "" to ""
        val password = passwordFor(profile)
        val primary = XtreamApi.episodeUrl(
            effectiveProfile(profile), password, episode.id, episode.ext,
        )
        val fallback = fallbackProfile(profile)?.let {
            XtreamApi.episodeUrl(it, password, episode.id, episode.ext)
        } ?: ""
        return primary to fallback
    }

    /** Warm DNS/TCP/TLS to the stream origin while on the detail screen. */
    fun preconnectPlayback(item: StreamItem) {
        val url = streamUrlFor(item).ifBlank {
            _state.value.activeProfile?.server ?: ""
        }
        if (url.isNotBlank()) com.neo.novastream.data.PlaybackNet.preconnect(url)
    }

    private fun playableDownload(itemId: String, type: ContentType, episodeId: String = ""): DownloadEntry? =
        _downloadsState.value.downloads.firstOrNull { entry ->
            entry.profileId == _state.value.activeProfileId && entry.itemId == itemId && entry.type == type &&
                (episodeId.isBlank() || entry.episodeId == episodeId) && downloadPlayableUri(entry) != null
        }

    fun playRequestFor(item: StreamItem, siblings: List<StreamItem> = emptyList()): PlayRequest {
        if (item.type == ContentType.VOD) {
            playableDownload(item.id, item.type)?.let { entry ->
                downloadPlayRequest(entry)?.let { return it }
            }
        }
        val resume = _progressState.value.continueWatching.firstOrNull {
            it.profileId == _state.value.activeProfileId &&
                it.type == item.type && it.itemId == item.id
        }?.positionMs ?: 0L
        // Zapping must never land on adult/hidden channels, even
        // when the caller passed the whole live catalog.
        val visibleSiblings = if (item.type == ContentType.LIVE) {
            siblings.filter {
                Visibility.isVisible(it, adultHiddenNow(), hiddenKeysNow())
            }
        } else {
            emptyList()
        }
        val primaryUrl = streamUrlFor(item)
        val fallbackUrl = fallbackStreamUrlFor(item)
        return PlayRequest(
            title = item.name,
            url = primaryUrl,
            type = item.type,
            itemId = item.id,
            icon = item.icon,
            ext = item.ext,
            directUrl = item.directUrl,
            resumePositionMs = if (item.type == ContentType.VOD) resume else 0L,
            fallbackUrl = fallbackUrl,
            alternateUrls = alternateVersionUrls(
                item, primaryUrl, fallbackUrl,
            ),
            liveSiblings = visibleSiblings,
            channelNumber = if (item.type == ContentType.LIVE) {
                visibleSiblings.indexOfFirst { it.id == item.id } + 1
            } else 0,
            categoryId = item.categoryId,
            isAdult = AdultFilter.isAdult(item),
            httpHeaders = item.httpHeaders,
            canonicalId = item.canonicalId,
            releaseYear = CatalogQuery.yearOf(item) ?: 0,
        ).also {
            if (item.type == ContentType.LIVE) {
                viewModelScope.launch {
                    store.setLastLiveKey(
                        "${_state.value.activeProfileId}|" +
                            "${_state.value.activeViewerId}|${item.id}",
                    )
                }
            }
        }
    }

    /**
     * Featured hero Play (v1.2.62 root-cause fix): a SERIES hero item
     * has no direct stream URL — playRequestFor returns url="" for
     * series, so Featured series always showed "Playback failed".
     * Resolve exactly like title details: fetch episodes, pick the
     * SeriesPlay target (resume / first unwatched / S1E1), play that
     * episode. Movies/live play directly. onFallback opens detail
     * if episodes cannot be resolved.
     */
    fun playFeatured(
        item: StreamItem,
        siblings: List<StreamItem>,
        onPlay: (PlayRequest) -> Unit,
        onFallback: (StreamItem) -> Unit,
    ) {
        // Validate against the current catalog at tap time too:
        // publish reconciliation normally swaps the hero first,
        // but a tap landing before it must play the re-upload,
        // never the removed copy (v1.2.225).
        val exact = _state.value.itemIndex["${item.type}_${item.id}"]
        val catalogReady = _state.value.catalog != null &&
            _state.value.itemIndex.isNotEmpty()
        if (catalogReady &&
            !CatalogReconcile.isExactCurrent(
                CatalogReconcile.ref(item), exact,
            )
        ) {
            viewModelScope.launch {
                val current = resolveCurrentItem(item)
                if (current == null) {
                    // Gone with no replacement: republish so the
                    // hero purges/rematches instead of playing dead.
                    refreshDerived()
                } else {
                    playFeatured(current, siblings, onPlay, onFallback)
                }
            }
            return
        }
        val currentItem = exact ?: item
        if (currentItem.type != ContentType.SERIES) {
            onPlay(playRequestFor(currentItem, siblings))
            return
        }
        viewModelScope.launch {
            val sd = fetchSeriesDetail(currentItem).getOrNull()
            val target = sd?.let {
                SeriesPlay.target(
                    seriesId = currentItem.id,
                    profileId = _state.value.activeProfileId,
                    episodes = it.episodes,
                    continueWatching = _progressState.value.continueWatching,
                    history = _progressState.value.history,
                )
            }
            if (sd != null && target != null) {
                onPlay(playRequestForEpisode(sd.item, target.episode, sd.episodes, target.resumePositionMs))
            } else {
                onFallback(sd?.item ?: currentItem)
            }
        }
    }

    fun playRequestForEpisode(
        series: StreamItem,
        episode: Episode,
        episodes: List<Episode>,
        resumeOverrideMs: Long? = null,
    ): PlayRequest {
        playableDownload(series.id, ContentType.SERIES, episode.id)?.let { entry ->
            val siblings = _downloadsState.value.downloads.filter {
                it.profileId == _state.value.activeProfileId && it.itemId == series.id && it.type == ContentType.SERIES
            }
            downloadPlayRequest(entry, siblings)?.let { local ->
                return if (resumeOverrideMs != null) local.copy(resumePositionMs = resumeOverrideMs) else local
            }
        }
        val (url, fallbackUrl) = episodeUrls(episode)
        val resume = resumeOverrideMs ?: _progressState.value.continueWatching.firstOrNull {
            it.profileId == _state.value.activeProfileId && it.episodeId == episode.id
        }?.positionMs ?: 0L
        return PlayRequest(
            title = "${series.name} — S${episode.season} E${episode.episodeNum} ${episode.title}",
            url = url,
            type = ContentType.SERIES,
            itemId = series.id,
            icon = episode.icon.ifBlank { series.icon },
            ext = episode.ext,
            resumePositionMs = resume,
            episodes = episodes,
            episodeIndex = episodes.indexOfFirst { it.id == episode.id },
            seriesId = series.id,
            seriesName = series.name,
            seriesReleaseDate = series.releaseDate,
            categoryId = series.categoryId,
            isAdult = AdultFilter.isAdult(series),
            httpHeaders = series.httpHeaders,
            fallbackUrl = fallbackUrl,
            canonicalId = series.canonicalId,
            releaseYear = CatalogQuery.yearOf(series) ?: 0,
        )
    }

    /**
     * Watch Together joiner resolution (v1.2.63): play the matched
     * title from THIS profile's own catalog/account. Series resolve
     * to the host's exact season/episode when available.
     */
    suspend fun playRequestForWatchTogether(
        item: StreamItem,
        season: Int?,
        episode: Int?,
        resumePositionMs: Long = 0L,
        exactEpisode: Boolean = false,
    ): PlayRequest? {
        if (item.type != ContentType.SERIES) {
            return playRequestFor(item).copy(
                resumePositionMs = resumePositionMs,
            )
        }
        val detail = fetchSeriesDetail(item).getOrNull() ?: return null
        val target = detail.episodes.firstOrNull {
            it.season == season && it.episodeNum == episode
        } ?: if (exactEpisode) {
            // Auto-switch must never silently play the wrong episode.
            return null
        } else {
            detail.episodes.firstOrNull() ?: return null
        }
        return playRequestForEpisode(
            detail.item, target, detail.episodes, resumePositionMs,
        )
    }

    /**
     * Watch Together guest auto-switch: the host moved to another
     * title/episode, so resolve that title in THIS profile's own
     * catalog/account (the room never carries URLs/credentials)
     * and return a request to switch to, resuming at the host
     * position. Safety rules: an episode change inside the series
     * already playing resolves directly; a new title auto-switches
     * only on an unambiguous match; the exact season/episode must
     * exist. Ambiguous/missing returns null — the guest stays put
     * and is told, instead of silently watching the wrong title.
     * No speed correction: sync after the switch is the existing
     * scheduled-resume / >0.5s hard-seek path.
     */
    suspend fun resolveWatchTogetherSwitch(
        identity: WatchTogether.Identity,
        current: PlayRequest,
        hostPositionMs: Long,
    ): PlayRequest? {
        val catalog = _state.value.catalog ?: return null
        // Episode change within the series already playing.
        if (identity.type == "SERIES" &&
            current.type == ContentType.SERIES &&
            current.seriesId.isNotBlank()
        ) {
            val currentItem = _state.value.itemIndex[
                "SERIES_${current.seriesId}"
            ] ?: StreamItem(
                id = current.seriesId,
                name = current.seriesName.ifBlank {
                    current.title.substringBefore(" —")
                },
                icon = current.icon,
                type = ContentType.SERIES,
                releaseDate = current.seriesReleaseDate,
            )
            val sameSeries = WatchTogether.sameTitle(
                WatchTogether.Identity(
                    title = currentItem.name,
                    canonicalTitle = currentItem.name,
                    type = "SERIES",
                    season = identity.season,
                    episode = identity.episode,
                ),
                identity,
            )
            if (sameSeries) {
                return playRequestForWatchTogether(
                    currentItem, identity.season, identity.episode,
                    resumePositionMs = hostPositionMs,
                    exactEpisode = true,
                )
            }
        }
        val candidates = withContext(Dispatchers.Default) {
            WatchTogether.matchCandidates(
                identity, catalog, adultHiddenNow(),
            )
        }
        if (!WatchTogether.isUnambiguous(candidates)) return null
        return playRequestForWatchTogether(
            candidates.first().item, identity.season, identity.episode,
            resumePositionMs = hostPositionMs,
            exactEpisode = identity.type == "SERIES",
        )
    }

    fun playRequestForContinue(item: ContinueItem): PlayRequest? {
        val profile = _state.value.activeProfile ?: return null
        val password = passwordFor(profile)
        val effective = effectiveProfile(profile)
        val fallback = fallbackProfile(profile)
        val url: String
        val fallbackUrl: String
        when {
            item.directUrl.isNotBlank() -> {
                url = item.directUrl
                fallbackUrl = ""
            }
            item.type == ContentType.SERIES &&
                item.episodeId.isNotBlank() &&
                !item.episodeId.startsWith("dl_") -> {
                url = XtreamApi.episodeUrl(
                    effective, password, item.episodeId, item.ext,
                )
                fallbackUrl = fallback?.let {
                    XtreamApi.episodeUrl(
                        it, password, item.episodeId, item.ext,
                    )
                } ?: ""
            }
            item.type == ContentType.VOD -> {
                url = XtreamApi.movieUrl(
                    effective, password, item.itemId, item.ext,
                )
                fallbackUrl = fallback?.let {
                    XtreamApi.movieUrl(it, password, item.itemId, item.ext)
                } ?: ""
            }
            else -> return null
        }
        return PlayRequest(
            title = item.title,
            url = url,
            type = item.type,
            itemId = item.itemId,
            icon = item.icon,
            ext = item.ext,
            directUrl = item.directUrl,
            resumePositionMs = item.positionMs,
            seriesId = if (item.type == ContentType.SERIES) item.itemId else "",
            categoryId = item.categoryId,
            isAdult = item.isAdult,
            httpHeaders = _state.value.itemIndex["${item.type}_${item.itemId}"]
                ?.httpHeaders ?: emptyMap(),
            seriesName = if (item.type == ContentType.SERIES) {
                item.title.substringBefore(" —")
            } else {
                ""
            },
            fallbackUrl = fallbackUrl,
            alternateUrls = if (item.type == ContentType.VOD) {
                _state.value.itemIndex["${item.type}_${item.itemId}"]
                    ?.let {
                        alternateVersionUrls(it, url, fallbackUrl)
                    }
                    .orEmpty()
            } else {
                emptyList()
            },
            canonicalId = item.canonicalId.ifBlank {
                _state.value.itemIndex["${item.type}_${item.itemId}"]
                    ?.canonicalId.orEmpty()
            },
            releaseYear = item.releaseYear.takeIf { it > 0 }
                ?: _state.value.itemIndex["${item.type}_${item.itemId}"]
                    ?.let { CatalogQuery.yearOf(it) } ?: 0,
        )
    }

    /**
     * Continue Watching tap: series entries resolve the full
     * episode list first (so next/previous episode and auto-next
     * work from Continue, exactly like opening from the series
     * page), resuming the saved episode/position. Falls back to
     * the direct episode request if the detail fetch fails, so
     * playback is never blocked by the list lookup.
     */
    fun playContinue(rawItem: ContinueItem, onPlay: (PlayRequest) -> Unit) {
        playableDownload(rawItem.itemId, rawItem.type, rawItem.episodeId)?.let { entry ->
            val siblings = _downloadsState.value.downloads.filter {
                it.profileId == _state.value.activeProfileId && it.itemId == rawItem.itemId && it.type == rawItem.type
            }
            downloadPlayRequest(entry, siblings)?.let { onPlay(it); return }
        }
        // Validate/remap at tap time as well as publish: a stale
        // Continue id must play the re-uploaded copy, never the
        // removed one (v1.2.225).
        val exact = _state.value.itemIndex[
            "${rawItem.type}_${rawItem.itemId}"
        ]
        val catalogReady = _state.value.catalog != null &&
            _state.value.itemIndex.isNotEmpty() &&
            !rawItem.directUrl.startsWith("file://") &&
            !rawItem.directUrl.startsWith("content://")
        if (catalogReady &&
            !CatalogReconcile.isExactCurrent(
                CatalogReconcile.ref(rawItem), exact,
            )
        ) {
            viewModelScope.launch {
                val current = resolveCurrentContinue(rawItem)
                if (current == null) {
                    refreshDerived()
                } else {
                    playContinue(current, onPlay)
                }
            }
            return
        }
        val item = rawItem
        if (item.type != ContentType.SERIES || item.directUrl.isNotBlank()) {
            playRequestForContinue(item)?.let(onPlay)
            return
        }
        viewModelScope.launch {
            val seriesItem = _state.value.itemIndex[
                "SERIES_${item.itemId}"
            ] ?: StreamItem(
                id = item.itemId,
                name = item.title.substringBefore(" —"),
                icon = item.icon,
                type = ContentType.SERIES,
                canonicalId = item.canonicalId,
                releaseDate = item.releaseYear.takeIf { it > 0 }
                    ?.toString().orEmpty(),
            )
            val detail = fetchSeriesDetail(seriesItem).getOrNull()
            val code = Regex("""S(\d+)\s*E(\d+)""").find(item.title)
            val episode = detail?.episodes?.firstOrNull {
                it.id == item.episodeId
            } ?: code?.let { match ->
                detail?.episodes?.firstOrNull {
                    it.season == match.groupValues[1].toInt() &&
                        it.episodeNum == match.groupValues[2].toInt()
                }
            }
            val request = if (detail != null && episode != null) {
                playRequestForEpisode(
                    detail.item, episode, detail.episodes,
                    resumeOverrideMs = item.positionMs,
                )
            } else {
                playRequestForContinue(item)
            }
            request?.let(onPlay)
        }
    }

    /**
     * Next/previous episode request for the player. Downloaded
     * episodes play their local file (offline, no connection
     * burned); streamed episodes build fresh primary+fallback
     * URLs. Null at either end of the list.
     */
    fun episodeNavRequest(current: PlayRequest, delta: Int): PlayRequest? {
        val nextIdx = current.episodeIndex + delta
        val episode = current.episodes.getOrNull(nextIdx) ?: return null
        val localUrl = current.localEpisodeUrls[episode.id]
        if (!localUrl.isNullOrBlank()) {
            val entry = _downloadsState.value.downloads.firstOrNull {
                it.downloadId == current.localEpisodeDownloadIds[episode.id]
            } ?: _downloadsState.value.downloads.firstOrNull {
                it.profileId == _state.value.activeProfileId && it.itemId == current.seriesId &&
                    ((episode.id.isNotBlank() && it.episodeId == episode.id) ||
                        (it.season == episode.season && it.episodeNum == episode.episodeNum))
            }
            val resume = entry?.let { DownloadPacks.resumeFor(it, 0L, 0L) } ?: 0L
            return current.copy(
                title = "${current.seriesName} — S${episode.season} " +
                    "E${episode.episodeNum} ${episode.title}",
                url = localUrl,
                icon = episode.icon.ifBlank { current.icon },
                ext = episode.ext,
                resumePositionMs = resume,
                episodeIndex = nextIdx,
                fallbackUrl = "",
                alternateUrls = emptyList(),
                downloadId = entry?.downloadId ?: 0L,
                bundledSubtitleUri = entry?.subtitles?.firstOrNull()?.let { sub ->
                    sub.storageUri.ifBlank { sub.fileName.takeIf { it.isNotBlank() }?.let { name ->
                        java.io.File(getApplication<Application>().getExternalFilesDir(Environment.DIRECTORY_MOVIES), "subtitles/$name").let { f -> if (f.exists()) Uri.fromFile(f).toString() else "" }
                    } ?: "" }
                } ?: "",
                bundledSubtitleLanguage = entry?.subtitles?.firstOrNull()?.language ?: "",
            )
        }
        val seriesStub = StreamItem(
            id = current.seriesId,
            name = current.seriesName.ifBlank {
                current.title.substringBefore(" —")
            },
            icon = current.icon,
            type = ContentType.SERIES,
            releaseDate = current.seriesReleaseDate,
        )
        return playRequestForEpisode(seriesStub, episode, current.episodes)
    }

    /**
     * Catch-up request for one programme (past = archive replay,
     * on-air = Start Over). Xtream builds the panel timeshift
     * address; M3U builds from the playlist's catchup mode/source
     * template (Batch B — previously M3U catch-up returned null
     * and the programme simply was not playable). Null when the
     * channel has no archive, the programme is in the future or
     * older than the archive window, or no URL can be built.
     * Siblings default to every visible live channel so the
     * drawer/zap keep working from catch-up; selecting one goes
     * live again. One stream at a time: this replaces the current
     * request, it never opens a second connection.
     */
    fun catchupRequest(
        item: StreamItem,
        program: EpgProgram,
        siblings: List<StreamItem> = emptyList(),
    ): PlayRequest? {
        val profile = _state.value.activeProfile ?: return null
        val nowSec = System.currentTimeMillis() / 1000
        when (Catchup.programmeState(item, program, nowSec)) {
            Catchup.ProgrammeState.PAST_PLAYABLE,
            Catchup.ProgrammeState.NOW -> Unit
            else -> return null
        }
        val visibleSiblings = siblings.ifEmpty { visibleLiveChannels() }
            .filter {
                Visibility.isVisible(it, adultHiddenNow(), hiddenKeysNow())
            }
        val channelNumber =
            visibleSiblings.indexOfFirst { it.id == item.id } + 1
        val title = "${item.name} — ${program.title}"
        if (profile.type == ProfileType.M3U) {
            val url = Catchup.m3uUrl(item, program, nowSec) ?: return null
            return PlayRequest(
                title = title,
                url = url,
                type = ContentType.LIVE,
                itemId = item.id,
                icon = item.icon,
                ext = url.substringBefore('?')
                    .substringAfterLast('.', ""),
                directUrl = item.directUrl,
                liveSiblings = visibleSiblings,
                isCatchup = true,
                catchupProgramTitle = program.title,
                catchupStartEpochSec = program.start,
                catchupEndEpochSec = program.end,
                channelNumber = channelNumber,
                categoryId = item.categoryId,
                isAdult = AdultFilter.isAdult(item),
                httpHeaders = item.httpHeaders,
            )
        }
        if (profile.type != ProfileType.XTREAM) return null
        val durationMin = Catchup.xtreamDurationMinutes(program, nowSec)
        return PlayRequest(
            title = title,
            url = XtreamApi.timeshiftUrl(
                effectiveProfile(profile), passwordFor(profile),
                item.id, program.start, durationMin,
            ),
            type = ContentType.LIVE,
            itemId = item.id,
            icon = item.icon,
            ext = "ts",
            liveSiblings = visibleSiblings,
            isCatchup = true,
            catchupProgramTitle = program.title,
            catchupStartEpochSec = program.start,
            catchupEndEpochSec = program.end,
            channelNumber = channelNumber,
            categoryId = item.categoryId,
            isAdult = AdultFilter.isAdult(item),
            httpHeaders = item.httpHeaders,
            fallbackUrl = fallbackProfile(profile)?.let {
                XtreamApi.timeshiftUrl(
                    it, passwordFor(profile), item.id,
                    program.start, durationMin,
                )
            } ?: "",
        )
    }

    /**
     * Start Over: replay the programme on air now from its start.
     * With no guide entry for now, falls back to a two-hour
     * timeshift window ending now (archive channels only).
     */
    fun startOverRequest(
        item: StreamItem,
        programs: List<EpgProgram>,
        siblings: List<StreamItem> = emptyList(),
    ): PlayRequest? {
        if (!item.tvArchive) return null
        val nowSec = System.currentTimeMillis() / 1000
        val program = Catchup.nowProgramme(programs, nowSec)
            ?: EpgProgram(
                title = L10n.t("Start Over"),
                start = nowSec - 2L * 3600L,
                end = nowSec,
            )
        return catchupRequest(item, program, siblings)
    }

    /** Go Live: leave catch-up and rejoin the live edge. */
    fun goLiveRequest(current: PlayRequest): PlayRequest? {
        val item = liveItemFor(current) ?: return null
        val siblings = visibleLiveChannels()
            .ifEmpty { current.liveSiblings }
        return playRequestFor(item, siblings)
    }

    // ---- Favorites / history / continue ----

    fun isFavorite(item: StreamItem): Boolean =
        "${item.type}_${item.id}" in _state.value.favoriteKeys


    /**
     * List mutations apply to state SYNCHRONOUSLY, then persist
     * (audit v1.2.83, same fix updateFavGroups already had). The
     * old launch-then-read-state shape let two rapid mutations
     * (double-tap heart, toggle + remove, ticker save + exit save)
     * read the same stale list while DataStore caught up; the
     * second save silently undid the first. All callers are on the
     * main thread, so synchronous compute+apply serializes them,
     * and persist launches enqueue DataStore edits in call order.
     */
    private fun favKeys(list: List<FavItem>, profileId: String): Set<String> =
        list.asSequence()
            .filter { it.profileId == profileId }
            .map { "${it.type}_${it.itemId}" }
            .toSet()

    private fun updateFavorites(transform: (List<FavItem>) -> List<FavItem>) {
        val next = transform(_state.value.favorites)
        if (next == _state.value.favorites) return
        // Merge the slice back: other viewers'/servers' rows
        // are preserved exactly, whatever the transform did.
        allFavorites = ViewerProfiles.replaceSlice(
            allFavorites, _state.value.activeProfileId, currentViewer(),
            { it.profileId }, { it.viewerId }, next,
        )
        _state.update {
            it.copy(
                favorites = next, watchlist = next,
                favoriteKeys = favKeys(next, it.activeProfileId),
                watchlistKeys = favKeys(next, it.activeProfileId),
            )
        }
        val full = allFavorites
        viewModelScope.launch { store.saveFavorites(full) }
        sync.schedule()
    }

    private fun updateWatched(transform: (List<FavItem>) -> List<FavItem>) {
        val next = transform(_state.value.watched)
        if (next == _state.value.watched) return
        allWatched = ViewerProfiles.replaceSlice(
            allWatched, _state.value.activeProfileId, currentViewer(),
            { it.profileId }, { it.viewerId }, next,
        )
        _state.update {
            it.copy(
                watched = next,
                watchedKeys = favKeys(next, it.activeProfileId),
            )
        }
        val full = allWatched
        viewModelScope.launch { store.saveWatched(full) }
    }

    private fun updateHistory(transform: (List<HistoryItem>) -> List<HistoryItem>) {
        val next = transform(_progressState.value.history)
        if (next == _progressState.value.history) return
        allHistory = ViewerProfiles.replaceSlice(
            allHistory, _state.value.activeProfileId, currentViewer(),
            { it.profileId }, { it.viewerId }, next,
        )
        _progressState.update { it.copy(history = next) }
        // Explicit mutation (remove/restore/clear): flush now.
        queueContinueHistoryPersist(immediate = true)
        sync.schedule()
    }

    private fun updateContinue(
        transform: (List<ContinueItem>) -> List<ContinueItem>,
    ) {
        // One card per series, latest episode wins — every
        // mutation (remove/restore/clear-undo) converges storage
        // to that, so a hidden older episode never resurrects.
        val next = CatalogQuery.dedupeContinueLatest(
            transform(_progressState.value.continueWatching),
        )
        if (next == _progressState.value.continueWatching) return
        allContinue = ViewerProfiles.replaceSlice(
            allContinue, _state.value.activeProfileId, currentViewer(),
            { it.profileId }, { it.viewerId }, next,
        )
        _progressState.update { it.copy(continueWatching = next) }
        // Explicit mutation (remove/restore/clear): flush now.
        queueContinueHistoryPersist(immediate = true)
        sync.schedule()
    }

    private fun updateHiddenCategories(
        transform: (List<HiddenCategory>) -> List<HiddenCategory>,
    ) {
        val next = transform(_state.value.hiddenCategories)
        if (next == _state.value.hiddenCategories) return
        _state.update { it.copy(hiddenCategories = next) }
        viewModelScope.launch { store.saveHiddenCategories(next) }
        if (_state.value.catalog != null) refreshDerived()
    }

    private fun updateSearchHistory(transform: (List<String>) -> List<String>) {
        val next = transform(_state.value.searchHistory)
        if (next == _state.value.searchHistory) return
        _state.update { it.copy(searchHistory = next) }
        viewModelScope.launch { store.saveSearchHistory(next) }
    }

    private fun updateReminders(
        transform: (List<EpgReminder>) -> List<EpgReminder>,
    ) {
        val next = transform(_state.value.reminders)
        if (next == _state.value.reminders) return
        _state.update { it.copy(reminders = next) }
        viewModelScope.launch { store.saveReminders(next) }
    }

    private fun updateDownloads(
        transform: (List<DownloadEntry>) -> List<DownloadEntry>,
    ) {
        val next = transform(_downloadsState.value.downloads)
        if (next == _downloadsState.value.downloads) return
        _downloadsState.update { it.copy(downloads = next) }
        viewModelScope.launch { downloadsRepository.saveEntries(next) }
        // Downloads are local-only; never trigger Bridge sync.
    }

    fun toggleFavorite(item: StreamItem) {
        val pid = _state.value.activeProfileId
        updateFavorites { favorites ->
            val current = favorites.toMutableList()
            val existing = current.indexOfFirst {
                it.profileId == pid && it.type == item.type && it.itemId == item.id
            }
            if (existing >= 0) current.removeAt(existing) else current.add(
                FavItem(
                    profileId = pid, type = item.type, itemId = item.id,
                    name = item.name, icon = item.icon, ext = item.ext,
                    directUrl = item.directUrl, addedAt = System.currentTimeMillis(),
                    categoryId = item.categoryId,
                    isAdult = AdultFilter.isAdult(item),
                    viewerId = _state.value.activeViewerId,
                    canonicalId = item.canonicalId,
                    releaseYear = CatalogQuery.yearOf(item) ?: 0,
                )
            )
            current
        }
    }

    fun recordHistory(request: PlayRequest) {
        // Batch C: playing a NEW-badged episode clears the badge.
        if (request.type == ContentType.SERIES &&
            request.episodeIndex in request.episodes.indices
        ) {
            clearNewEpisodeBadge(
                request.seriesId.ifBlank { request.itemId },
                request.episodes[request.episodeIndex].id,
            )
        }
        // Synchronous (see updateFavorites): a saveContinue landing
        // in the same frame must see this entry, and vice versa.
        run {
            val pid = _state.value.activeProfileId
            // Preserve progress a saveContinue may have already
            // written for this title (the two race at playback
            // start); starting playback must not erase it or mark
            // the episode watched (v1.2.40 resume fix).
            val existing = _progressState.value.history.firstOrNull {
                it.profileId == pid && it.type == request.type &&
                    it.itemId == request.itemId && it.name == request.title
            }
            val entry = HistoryItem(
                profileId = pid, type = request.type, itemId = request.itemId,
                name = request.title, icon = request.icon, ext = request.ext,
                directUrl = request.directUrl, watchedAt = System.currentTimeMillis(),
                finished = if (request.type == ContentType.LIVE) null else false,
                positionMs = maxOf(existing?.positionMs ?: 0L, request.resumePositionMs),
                durationMs = existing?.durationMs ?: 0L,
                categoryId = request.categoryId, isAdult = request.isAdult,
                viewerId = _state.value.activeViewerId,
                canonicalId = request.canonicalId.ifBlank {
                    existing?.canonicalId.orEmpty()
                },
                releaseYear = request.releaseYear.takeIf { it > 0 }
                    ?: existing?.releaseYear ?: 0,
            )
            // Cap is per viewer now: this slice's 100 never
            // evict another viewer's history.
            val updated = (listOf(entry) + _progressState.value.history.filterNot {
                it.profileId == pid && it.type == entry.type &&
                    it.itemId == entry.itemId && it.name == entry.name
            }).take(100)
            allHistory = ViewerProfiles.replaceSlice(
                allHistory, pid, currentViewer(),
                { it.profileId }, { it.viewerId }, updated,
            )
            _progressState.update { it.copy(history = updated) }
            queueContinueHistoryPersist(immediate = true)
        }
        sync.schedule()
    }

    fun saveContinue(request: PlayRequest, episodeId: String, positionMs: Long, durationMs: Long) {
        if (request.type == ContentType.LIVE && !request.isCatchup) return
        if (positionMs < 0L) return
        // Synchronous compute+apply (see updateFavorites): the 5s
        // ticker, exit save and dispose save can all fire together;
        // launch-then-read let the last writer persist a stale list
        // over a remove/restore that happened in between.
        run {
            val pid = _state.value.activeProfileId
            val key = "${request.type}_${request.itemId}_$episodeId"
            val fraction0 = if (durationMs > 0L) {
                positionMs.toFloat() / durationMs.toFloat()
            } else 0f
            val finished0 = durationMs > 0L && fraction0 > 0.95f
            val front = _progressState.value.continueWatching.firstOrNull()
            val historyEntry = _progressState.value.history.firstOrNull {
                it.profileId == pid && it.type == request.type &&
                    it.itemId == request.itemId && it.name == request.title
            }
            if (ContinuePersistPolicy.isUnchangedTick(
                    continueFrontKey = front?.key,
                    continueFrontPositionMs = front?.positionMs ?: -1L,
                    continueFrontDurationMs = front?.durationMs ?: -1L,
                    historyMatches = historyEntry != null,
                    historyPositionMs = historyEntry?.positionMs ?: -1L,
                    historyDurationMs = historyEntry?.durationMs ?: -1L,
                    historyFinished = historyEntry?.finished,
                    key = key,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    finished = finished0,
                )
            ) {
                return
            }
            val current = _progressState.value.continueWatching.toMutableList()
            current.removeAll { it.profileId == pid && it.key == key }
            // One Continue card per series (v1.2.156): inserting
            // this episode (or finishing it) prunes older-episode
            // siblings of the same show. Merely starting an
            // episode and backing out before 5s must NOT delete
            // the previous episode's resume, so siblings are only
            // pruned on insert/finish.
            val willInsert = positionMs >= 5_000L && !finished0
            if ((willInsert || finished0) &&
                request.type == ContentType.SERIES &&
                request.itemId.isNotBlank()
            ) {
                current.removeAll {
                    it.profileId == pid &&
                        it.type == ContentType.SERIES &&
                        it.itemId == request.itemId
                }
            }
            // Keep the entry from 5s in — even when the stream
            // reports no duration, and even under the old 2%
            // floor (a long episode left at 9:08 could fall under
            // it) — so going back shows Resume at the saved spot.
            // Only a finished title (>95%) drops off.
            val fraction = if (durationMs > 0L) {
                positionMs.toFloat() / durationMs.toFloat()
            } else 0f
            val finished = durationMs > 0L && fraction > 0.95f
            if (positionMs >= 5_000L && !finished) {
                current.add(
                    0,
                    ContinueItem(
                        profileId = pid, key = key, title = request.title,
                        icon = request.icon, type = request.type,
                        itemId = request.itemId, episodeId = episodeId,
                        ext = request.ext, directUrl = request.directUrl,
                        positionMs = positionMs, durationMs = durationMs,
                        updatedAt = System.currentTimeMillis(),
                        categoryId = request.categoryId,
                        isAdult = request.isAdult,
                        viewerId = _state.value.activeViewerId,
                        canonicalId = request.canonicalId,
                        releaseYear = request.releaseYear,
                    )
                )
            }
            val continueList = current.take(50)
            // Mirror progress into history so SeriesPlay can resume
            // the same episode even if the Continue entry is gone,
            // and only counts it watched once actually finished.
            val history = _progressState.value.history.toMutableList()
            val hIdx = history.indexOfFirst {
                it.profileId == pid && it.type == request.type &&
                    it.itemId == request.itemId && it.name == request.title
            }
            val progress = HistoryItem(
                profileId = pid, type = request.type, itemId = request.itemId,
                name = request.title, icon = request.icon, ext = request.ext,
                directUrl = request.directUrl,
                watchedAt = System.currentTimeMillis(),
                finished = finished,
                positionMs = positionMs, durationMs = durationMs,
                categoryId = request.categoryId, isAdult = request.isAdult,
                viewerId = _state.value.activeViewerId,
                canonicalId = request.canonicalId.ifBlank {
                    historyEntry?.canonicalId.orEmpty()
                },
                releaseYear = request.releaseYear.takeIf { it > 0 }
                    ?: historyEntry?.releaseYear ?: 0,
            )
            if (hIdx >= 0) history[hIdx] = progress else history.add(0, progress)
            val historyList = history.take(100)
            // Optimistic state: returning to the detail screen shows
            // Resume immediately, not after a DataStore round-trip.
            allContinue = ViewerProfiles.replaceSlice(
                allContinue, pid, currentViewer(),
                { it.profileId }, { it.viewerId }, continueList,
            )
            allHistory = ViewerProfiles.replaceSlice(
                allHistory, pid, currentViewer(),
                { it.profileId }, { it.viewerId }, historyList,
            )
            _progressState.update {
                it.copy(continueWatching = continueList, history = historyList)
            }
            // Steady ticks coalesce; the finished transition
            // flushes immediately so a completed title can
            // never resurrect after a kill.
            queueContinueHistoryPersist(immediate = finished)
            if (request.downloadId != 0L || request.url.startsWith("file://") || request.url.startsWith("content://")) {
                val exactPosition = if (finished) 0L else positionMs
                updateDownloads { downloads ->
                    downloads.map { entry ->
                        val exact = if (request.downloadId != 0L) entry.downloadId == request.downloadId else (
                            entry.profileId == pid && entry.itemId == request.itemId &&
                                (episodeId.isBlank() || entry.episodeId == episodeId)
                            )
                        if (exact) entry.copy(resumePositionMs = exactPosition, resumeDurationMs = durationMs, resumeUpdatedAt = System.currentTimeMillis()) else entry
                    }
                }
                if (finished && _state.value.settings.autoDeleteWatchedDownloads && request.downloadId != 0L) {
                    _downloadsState.value.downloads.firstOrNull { it.downloadId == request.downloadId }?.let { removeDownload(it) }
                }
            }
        }
        // Pending only while watching; runs after player exit.
        sync.schedule()
    }

    /**
     * Live Now card X (same dismiss as Continue Watching):
     * hide this channel from Home Live Now for the active
     * viewer on this server profile, persisted in the viewer
     * settings subset. The channel itself is untouched — it
     * stays in Live, My List and history. Undo restores it.
     */
    fun dismissLiveNow(channel: StreamItem) {
        val pid = _state.value.activeProfileId
        updateSettings {
            it.copy(
                liveNowDismissedKeys = LiveNowDismissals.dismiss(
                    it.liveNowDismissedKeys, pid, channel.id,
                ),
            )
        }
    }

    fun restoreLiveNow(channel: StreamItem) {
        val pid = _state.value.activeProfileId
        updateSettings {
            it.copy(
                liveNowDismissedKeys = LiveNowDismissals.restore(
                    it.liveNowDismissedKeys, pid, channel.id,
                ),
            )
        }
    }

    fun removeContinue(item: ContinueItem) {
        updateContinue { CatalogQuery.removeContinueEntry(it, item) }
    }

    fun restoreContinue(item: ContinueItem) {
        updateContinue { current ->
            if (current.none {
                    it.profileId == item.profileId && it.key == item.key
                }
            ) {
                listOf(item) + current
            } else {
                current
            }
        }
    }

    /** Remove one Recently Watched entry (persists; rewatch re-adds). */
    fun removeHistory(item: HistoryItem) {
        updateHistory { CatalogQuery.removeHistoryEntry(it, item) }
    }

    fun restoreHistory(item: HistoryItem) {
        updateHistory { current ->
            if (current.none {
                    it.profileId == item.profileId && it.type == item.type &&
                        it.itemId == item.itemId && it.watchedAt == item.watchedAt
                }
            ) {
                (listOf(item) + current).sortedByDescending { it.watchedAt }
            } else {
                current
            }
        }
    }

    /** Clear Recently Watched for the active profile only. */
    fun clearRecentWatched() {
        val pid = _state.value.activeProfileId
        updateHistory { CatalogQuery.clearHistoryForProfile(it, pid) }
    }

    fun restoreRecentWatched(items: List<HistoryItem>) {
        updateHistory { current ->
            (items + current)
                .distinctBy { "${it.profileId}|${it.type}|${it.itemId}|${it.watchedAt}" }
                .sortedByDescending { it.watchedAt }
        }
    }

    /** Clear Continue Watching for the active profile only. */
    fun clearContinueWatching() {
        val pid = _state.value.activeProfileId
        updateContinue { CatalogQuery.clearContinueForProfile(it, pid) }
    }

    fun restoreContinueWatching(items: List<ContinueItem>) {
        updateContinue { current ->
            (items + current).distinctBy { "${it.profileId}|${it.key}" }
        }
    }

    // ---- Downloads ----

    private val downloadIdCounter = java.util.concurrent.atomic.AtomicLong(0)

    /**
     * Download a whole season: queues every episode not already
     * downloaded. The download service runs them one at a time, so
     * the server never sees a burst of parallel connections.
     * Returns how many episodes were queued.
     */
    fun downloadSeason(requests: List<PlayRequest>, packId: String = "pack-${System.currentTimeMillis()}"): Int {
        var started = 0
        requests.forEachIndexed { index, request ->
            val episode = request.episodes.getOrNull(request.episodeIndex)
            val identity = DownloadPacks.identity(_state.value.activeProfileId, request.itemId, episode?.id ?: "", episode?.season ?: 0, episode?.episodeNum ?: 0)
            val existing = _downloadsState.value.downloads.firstOrNull { DownloadPacks.entryIdentity(it) == identity }
            when {
                existing == null -> if (startDownload(request, null, packId, index.toLong())) started++
                downloadPlayableUri(existing) == null -> { retryDownload(existing); started++ }
            }
        }
        return started
    }

    fun downloadPack(requests: List<PlayRequest>): Int = downloadSeason(requests)

    fun pauseDownloadPack(packId: String) {
        val entries = _downloadsState.value.downloads.filter { it.packId == packId }
        stopDownloads(entries)
        updateDownloads { list -> list.map { if (it.packId == packId) it.copy(paused = true) else it } }
    }
    fun resumeDownloadPack(packId: String) {
        _downloadsState.value.downloads.filter { it.packId == packId && downloadPlayableUri(it) == null }
            .sortedBy { it.queueOrder }.forEach { retryDownload(it) }
    }

    /**
     * Account connection limit for download parallelism. Unknown
     * (0) means 1: a max-1 account must never see parallel
     * segment connections, and downloads are serialized anyway.
     */
    private fun downloadMaxConnections(): Int =
        (_state.value.catalog?.account?.maxConnections
            ?: _state.value.homeAccount?.maxConnections ?: 0)
            .coerceAtLeast(1)

    fun download(request: PlayRequest): Boolean =
        startDownload(request, reuseEntry = null)

    /**
     * Retry/resume a failed download: re-resolve the title from
     * THIS profile's catalog (URLs/credentials are never persisted
     * with the entry), then restart under the SAME entry id and
     * file name so the existing .part resumes instead of a fresh
     * "(2)" copy starting from zero. False when the title/episode
     * is no longer in the catalog.
     */
    fun retryDownload(
        entry: DownloadEntry,
        onResult: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val item = _state.value.itemIndex[
                "${entry.type}_${entry.itemId}"
            ]
            val request = when {
                item == null -> null
                entry.type == ContentType.SERIES -> {
                    val detail = fetchSeriesDetail(item).getOrNull()
                    val (season, episodeNum) =
                        DownloadGroups.seasonEpisode(entry)
                    val episode = detail?.episodes?.firstOrNull {
                        entry.episodeId.isNotBlank() &&
                            it.id == entry.episodeId
                    } ?: detail?.episodes?.firstOrNull {
                        it.season == season && it.episodeNum == episodeNum
                    }
                    if (detail != null && episode != null) {
                        playRequestForEpisode(
                            detail.item, episode, detail.episodes,
                        )
                    } else {
                        null
                    }
                }
                entry.type == ContentType.VOD -> playRequestFor(item)
                else -> null
            }
            onResult(
                request != null && startDownload(request, reuseEntry = entry)
            )
        }
    }

    private fun startDownload(
        request: PlayRequest,
        reuseEntry: DownloadEntry?,
        packId: String = "",
        queueOrder: Long = 0L,
    ): Boolean {
        val url = request.url
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            return false
        }
        if (url.contains(".m3u8", ignoreCase = true)) return false // playlist, not a file
        val context = getApplication<Application>()
        // Batch D free-space pre-check: with essentially no room
        // even the .part cannot start. The service re-checks
        // exactly once the total size is known (NO_SPACE).
        val limitMb = _state.value.settings.downloadStorageLimitMb
        if (limitMb > 0 && _downloadsState.value.downloads.sumOf { it.sizeBytes + it.subtitles.sumOf { s -> s.sizeBytes } } >= limitMb * 1024L * 1024L) return false
        val free = DownloadStorage.freeBytes(context)
        if (free in 0 until DownloadStorage.SPACE_MARGIN_BYTES) {
            return false
        }
        val ext = XtreamApi.safeExt(request.ext)
        val safeTitle = request.title.replace(Regex("[\\/:*?\"<>|]"), "").trim()
            .take(80).ifBlank { "Streamora download" }
        val moviesDir =
            context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
        var fileName = reuseEntry?.fileName ?: "$safeTitle.$ext"
        if (reuseEntry == null) {
            var suffix = 2
            while (moviesDir != null &&
                (java.io.File(moviesDir, fileName).exists() ||
                    java.io.File(moviesDir, "$fileName.part").exists())
            ) {
                fileName = "$safeTitle ($suffix).$ext"
                suffix++
            }
        }
        // Streamora's own downloader in a foreground service,
        // serialized through one gate and capped at the account's
        // max connections (default 1). The system DownloadManager
        // is only the fallback when the service cannot start.
        // Negative id = in-app download; positive = DownloadManager.
        val episode = request.episodes.getOrNull(request.episodeIndex)
        val ownId = reuseEntry?.downloadId?.takeIf { it < 0 }
            ?: -(System.currentTimeMillis() * 1000L +
                downloadIdCounter.incrementAndGet() % 1000L)
        if (MediaDownloadService.start(
                context, ownId, request.url, request.title, fileName,
                _state.value.settings.effectiveUserAgent(),
                headers = request.httpHeaders,
                fallbackUrl = request.fallbackUrl,
                maxConnections = downloadMaxConnections(),
            )
        ) {
            if (reuseEntry != null &&
                reuseEntry.downloadId != ownId
            ) {
                // Legacy DownloadManager entry retried in-app:
                // point the entry at the new in-app download id so
                // progress/status track the retry.
                val updated = _downloadsState.value.downloads.map {
                    if (it.downloadId == reuseEntry.downloadId) {
                        it.copy(downloadId = ownId)
                    } else {
                        it
                    }
                }
                _downloadsState.update { it.copy(downloads = updated) }
                viewModelScope.launch(Dispatchers.IO) {
                    downloadsRepository.saveEntries(updated)
                }
            }
            if (reuseEntry == null) {
                val updated = (listOf(
                    DownloadEntry(
                        ownId, request.title, fileName,
                        System.currentTimeMillis(),
                        poster = request.icon, itemId = request.itemId,
                        type = request.type,
                        profileId = _state.value.activeProfileId,
                        categoryId = request.categoryId,
                        isAdult = request.isAdult,
                        episodeId = episode?.id ?: "",
                        season = episode?.season ?: 0,
                        episodeNum = episode?.episodeNum ?: 0,
                        packId = packId, queueOrder = queueOrder,
                        canonicalId = request.canonicalId, releaseYear = request.releaseYear,
                    )
                ) + _downloadsState.value.downloads).take(1000)
                _downloadsState.update { it.copy(downloads = updated) }
                viewModelScope.launch(Dispatchers.IO) {
                    downloadsRepository.saveEntries(updated)
                }
                bundleDownloadSubtitle(ownId, request)
            }
            return true
        }
        if (reuseEntry != null) return false
        // Batch D: the system DownloadManager cannot honour
        // Wi-Fi-only / schedule / speed cap / metered Data saver
        // / the SAF folder, so it is not a fallback while any of
        // those is active — failing visibly beats silently
        // downloading over metered data.
        val settings = _state.value.settings
        if (settings.downloadWifiOnly ||
            settings.downloadScheduleEnabled ||
            settings.downloadSpeedLimitKbps > 0 ||
            settings.downloadFolderUri.isNotBlank() ||
            !gateAllowed(GateAction.DOWNLOAD)
        ) {
            return false
        }
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val dmRequest = DownloadManager.Request(Uri.parse(request.url))
            .setTitle(request.title)
            .setDescription("Streamora download")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_MOVIES, fileName)
            .addRequestHeader("User-Agent", _state.value.settings.effectiveUserAgent())
        request.httpHeaders.forEach { (name, value) ->
            if (value.isNotBlank()) dmRequest.addRequestHeader(name, value)
        }
        val id = runCatching { dm.enqueue(dmRequest) }.getOrElse { return false }
        val updated = (listOf(
            DownloadEntry(
                id, request.title, fileName, System.currentTimeMillis(),
                poster = request.icon, itemId = request.itemId,
                type = request.type,
                profileId = _state.value.activeProfileId,
                categoryId = request.categoryId,
                isAdult = request.isAdult,
                episodeId = episode?.id ?: "",
                season = episode?.season ?: 0,
                episodeNum = episode?.episodeNum ?: 0,
                packId = packId, queueOrder = queueOrder,
                canonicalId = request.canonicalId, releaseYear = request.releaseYear,
            )
        ) + _downloadsState.value.downloads).take(1000)
        _downloadsState.update { it.copy(downloads = updated) }
        viewModelScope.launch(Dispatchers.IO) { downloadsRepository.saveEntries(updated) }
        return true
    }

    private fun bundleDownloadSubtitle(downloadId: Long, request: PlayRequest) {
        val language = _state.value.settings.downloadSubtitleLanguage.ifBlank { return }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val episode = request.episodes.getOrNull(request.episodeIndex)
                val item = _state.value.itemIndex["${request.type}_${request.itemId}"]
                val imdbId = item?.let { runCatching { ImdbRatings.ensureImdbId(it) }.getOrNull() }
                val title = request.seriesName.ifBlank { request.title.substringBefore(" —") }
                val result = SubtitleSearch.search(title, language, imdbId, episode?.season, episode?.episodeNum).firstOrNull() ?: return@runCatching
                val context = getApplication<Application>()
                val downloaded = SubtitleSearch.download(result, context.cacheDir, 0L)
                val dir = java.io.File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "subtitles").apply { mkdirs() }
                val fileName = "${downloadId}_${language}.srt"
                val target = java.io.File(dir, fileName)
                val srt = SubtitleSearch.toSrt(downloaded.readBytes(), result.format)
                if (srt.isBlank()) return@runCatching
                target.writeText(srt, Charsets.UTF_8)
                updateDownloads { list -> list.map { entry ->
                    if (entry.downloadId == downloadId) entry.copy(subtitles = listOf(DownloadSubtitle(language, result.label, fileName, "", target.length()))) else entry
                } }
            }
        }
    }

    /**
     * Local file for a download, or null when missing/incomplete.
     * Completeness matters: a partial file must never be handed to
     * the player as if it were the finished episode.
     */
    fun downloadFile(entry: DownloadEntry): java.io.File? {
        // Batch D: SAF-folder downloads have no app-folder file;
        // use downloadPlayableUri for those.
        if (entry.storageUri.isNotBlank()) return null
        val context = getApplication<Application>()
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
        val file = dir?.let { java.io.File(it, java.io.File(entry.fileName).name) }
            ?.takeIf { it.exists() && it.length() > 0 } ?: return null
        if (entry.downloadId < 0) {
            // In-app download: the destination only appears once the
            // segmented download completes and renames .part -> file,
            // but a failed/running state for this entry wins.
            val own = downloadsRepository.progress.value[entry.downloadId]
            if (own != null && own.state != "done") return null
            if (own != null && own.totalBytes > 0 &&
                file.length() < own.totalBytes
            ) {
                return null
            }
            return file
        }
        // Legacy DownloadManager entry: require a successful, complete
        // record when one still exists.
        val dm = context.getSystemService(
            Context.DOWNLOAD_SERVICE
        ) as DownloadManager
        val cursor = runCatching {
            dm.query(DownloadManager.Query().setFilterById(entry.downloadId))
        }.getOrNull() ?: return file
        cursor.use {
            if (!it.moveToFirst()) return file
            val status = it.getInt(
                it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            )
            if (status != DownloadManager.STATUS_SUCCESSFUL) return null
            val total = it.getLong(
                it.getColumnIndexOrThrow(
                    DownloadManager.COLUMN_TOTAL_SIZE_BYTES
                )
            )
            if (total > 0 && file.length() < total) return null
        }
        return file
    }

    /**
     * Playable URI for a finished download: the SAF document URI
     * when it lives in the user's folder, else the app file.
     * Null when missing/incomplete (same completeness rules as
     * [downloadFile]).
     */
    fun downloadPlayableUri(entry: DownloadEntry): Uri? {
        if (entry.storageUri.isNotBlank()) {
            val own = downloadsRepository.progress.value[entry.downloadId]
            if (own != null && own.state != "done") return null
            return Uri.parse(entry.storageUri).takeIf {
                DownloadStorage.documentExists(
                    getApplication<Application>(), entry.storageUri,
                )
            }
        }
        return downloadFile(entry)?.let { Uri.fromFile(it) }
    }

    /** Finished size for totals/UI (0 unknown). Call off-main:
     *  SAF entries may query the provider. */
    fun downloadSizeBytes(entry: DownloadEntry): Long {
        if (entry.sizeBytes > 0) return entry.sizeBytes
        if (entry.storageUri.isNotBlank()) {
            return DownloadStorage.documentSize(
                getApplication<Application>(), entry.storageUri,
            ).coerceAtLeast(0L)
        }
        return downloadFile(entry)?.length() ?: 0L
    }

    // ---- Batch D download controls ----

    fun pauseDownload(entry: DownloadEntry) {
        if (entry.downloadId < 0) {
            downloadsRepository.pause(entry.downloadId)
            updateDownloads {
                DownloadsViewModel.markPaused(it, entry.downloadId, true)
            }
        }
    }

    fun resumeDownload(entry: DownloadEntry) {
        if (entry.downloadId >= 0) return
        updateDownloads {
            DownloadsViewModel.markPaused(it, entry.downloadId, false)
        }
        if (downloadsRepository.isActive(entry.downloadId)) {
            downloadsRepository.resume(entry.downloadId)
        } else {
            // Process-death restore: no live job, re-resolve from
            // the catalog and continue the same .part file.
            downloadsRepository.resume(entry.downloadId)
            retryDownload(entry.copy(paused = false))
        }
    }


    /**
     * Share a finished download through the system chooser.
     * SAF documents share directly; app files go through the
     * FileProvider with a read grant. False when not playable.
     */
    fun shareDownload(entry: DownloadEntry): Boolean {
        val context = getApplication<Application>()
        val uri = if (entry.storageUri.isNotBlank()) {
            downloadPlayableUri(entry) ?: return false
        } else {
            val file = downloadFile(entry) ?: return false
            runCatching {
                androidx.core.content.FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", file,
                )
            }.getOrNull() ?: return false
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = DownloadStorage.mimeFor(entry.fileName)
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, entry.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(
                Intent.createChooser(intent, "Share download")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        }.getOrDefault(false)
    }

    /** Export a finished download to a user-picked document. */
    suspend fun exportDownload(entry: DownloadEntry, destination: Uri): Boolean =
        withContext(Dispatchers.IO) {
            DownloadStorage.exportTo(
                getApplication<Application>(), entry, destination,
            )
        }


    /** Choose/clear the SAF download folder (persistable grant
     *  is taken by the UI before calling this). */
    fun setDownloadFolder(uri: String, name: String) {
        updateSettings {
            it.copy(downloadFolderUri = uri, downloadFolderName = name)
        }
    }

    fun clearDownloadFolder() {
        val context = getApplication<Application>()
        val current = _state.value.settings.downloadFolderUri
        if (current.isNotBlank()) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(current),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        updateSettings {
            it.copy(downloadFolderUri = "", downloadFolderName = "")
        }
    }

    /**
     * Storage totals for the Downloads header + Settings:
     * finished bytes, partial bytes, free space and orphan
     * count. Off-main (folder scan + SAF size queries).
     */
    suspend fun downloadStorageSummary(): DownloadStorage.StorageSummary =
        withContext(Dispatchers.IO) {
            val context = getApplication<Application>()
            val entries = _downloadsState.value.downloads
            val finished = entries.sumOf { downloadSizeBytes(it) }
            val files = DownloadStorage.scanAppFolder(context)
            val partial = files
                .filter { it.name.endsWith(".part") }
                .sumOf { it.sizeBytes }
            val orphans = orphanFiles()
            DownloadStorage.StorageSummary(
                downloadCount = entries.size,
                finishedBytes = finished,
                partialBytes = partial,
                freeBytes = DownloadStorage.freeBytes(context),
                orphanCount = orphans.size,
                orphanBytes = orphans.sumOf { it.sizeBytes },
            )
        }

    /** App-folder files no entry owns (see DownloadStorage). */
    private fun orphanFiles(): List<DownloadStorage.FolderFile> {
        val context = getApplication<Application>()
        val entries = _downloadsState.value.downloads
        val activeNames = entries
            .filter { downloadsRepository.isActive(it.downloadId) }
            .flatMap {
                val base = java.io.File(it.fileName).name
                listOf(base, "$base.part", "$base.part.meta")
            }
            .toSet()
        return DownloadStorage.planOrphans(
            files = DownloadStorage.scanAppFolder(context),
            entries = entries,
            activeFileNames = activeNames,
            nowMs = System.currentTimeMillis(),
        )
    }

    /** Delete orphaned app-folder files; returns bytes freed. */
    suspend fun cleanUpOrphans(): Long = withContext(Dispatchers.IO) {
        DownloadStorage.deleteOrphans(
            getApplication<Application>(), orphanFiles(),
        )
    }

    /**
     * Play a downloaded title INSIDE the app with our player, offline
     * from the local file. Null when the file is missing.
     */
    fun downloadPlayRequest(
        entry: DownloadEntry,
        siblings: List<DownloadEntry> = emptyList(),
    ): PlayRequest? {
        val playableUri = downloadPlayableUri(entry) ?: return null
        val continueItem = _progressState.value.continueWatching.firstOrNull {
            it.profileId == _state.value.activeProfileId &&
                it.itemId == entry.itemId && entry.itemId.isNotBlank() &&
                (entry.episodeId.isBlank() || it.episodeId == entry.episodeId)
        }
        val resume = DownloadPacks.resumeFor(entry, continueItem?.positionMs ?: 0L, continueItem?.updatedAt ?: 0L)
        val bundled = entry.subtitles.firstOrNull()
        val bundledUri = bundled?.let { sub -> sub.storageUri.ifBlank {
            sub.fileName.takeIf { it.isNotBlank() }?.let { name ->
                java.io.File(getApplication<Application>().getExternalFilesDir(Environment.DIRECTORY_MOVIES), "subtitles/$name")
                    .takeIf { it.exists() }?.let { Uri.fromFile(it).toString() }
            } ?: ""
        } } ?: ""
        if (entry.type != ContentType.SERIES) {
            return PlayRequest(
                title = entry.title,
                url = playableUri.toString(),
                type = ContentType.VOD,
                itemId = entry.itemId,
                icon = entry.poster,
                ext = entry.fileName.substringAfterLast('.', ""),
                resumePositionMs = resume,
                downloadId = entry.downloadId,
                bundledSubtitleUri = bundledUri,
                bundledSubtitleLanguage = bundled?.language ?: "",
                canonicalId = entry.canonicalId, releaseYear = entry.releaseYear,
            )
        }
        // Series: build the episode list from the downloaded
        // siblings (playable files only, S/E order) so next /
        // previous / auto-next work offline exactly like streaming.
        val pool = (siblings.ifEmpty { listOf(entry) })
            .filter { it.type == ContentType.SERIES }
            .mapNotNull { sibling ->
                downloadPlayableUri(sibling)?.let { sibling to it }
            }
            .sortedWith(
                compareBy<Pair<DownloadEntry, Uri>> {
                    DownloadGroups.seasonEpisode(it.first).first
                }.thenBy {
                    DownloadGroups.seasonEpisode(it.first).second
                }
            )
        val episodes = pool.map { (sibling, _) ->
            val (season, episodeNum) = DownloadGroups.seasonEpisode(sibling)
            Episode(
                id = sibling.episodeId.ifBlank {
                    "dl_${sibling.downloadId}"
                },
                title = DownloadGroups.episodeName(sibling),
                season = season,
                episodeNum = episodeNum,
                ext = sibling.fileName.substringAfterLast('.', "mp4"),
                icon = sibling.poster,
            )
        }
        val localUrls = pool.zip(episodes).associate { (pair, episode) ->
            episode.id to pair.second.toString()
        }
        val index = pool.indexOfFirst {
            it.first.downloadId == entry.downloadId
        }
        return PlayRequest(
            title = entry.title,
            url = playableUri.toString(),
            type = ContentType.SERIES,
            itemId = entry.itemId,
            icon = entry.poster,
            ext = entry.fileName.substringAfterLast('.', ""),
            resumePositionMs = resume,
            categoryId = entry.categoryId,
            isAdult = entry.isAdult,
            episodes = episodes,
            episodeIndex = index,
            seriesId = entry.itemId,
            seriesName = DownloadGroups.baseTitle(entry),
            localEpisodeUrls = localUrls,
            downloadId = entry.downloadId,
            bundledSubtitleUri = bundledUri,
            bundledSubtitleLanguage = bundled?.language ?: "",
            localEpisodeDownloadIds = pool.zip(episodes).associate { (pair, ep) -> ep.id to pair.first.downloadId },
            canonicalId = entry.canonicalId, releaseYear = entry.releaseYear,
        )
    }

    fun removeDownload(entry: DownloadEntry) {
        deleteDownloadFiles(entry)
        updateDownloads { downloads ->
            downloads.filterNot { it.downloadId == entry.downloadId }
        }
    }

    /**
     * Stop all queued/active downloads in [entries] at once
     * (season episode queues especially). Completed downloads
     * are preserved; stopped in-app downloads keep their entry
     * and .part file so Retry resumes where they left off.
     * Returns how many were actually stopped.
     */
    fun stopDownloads(entries: List<DownloadEntry>): Int {
        val distinct = entries.distinctBy { it.downloadId }
        var stopped = downloadsRepository.stopAll(
            distinct.filter { it.downloadId < 0 }.map { it.downloadId },
        )
        // Legacy system-DownloadManager downloads: remove only
        // pending/running/paused ones. dm.remove deletes the
        // partial file, so its entry goes too; a successful
        // legacy download is never touched.
        val legacyStoppedIds = mutableSetOf<Long>()
        val dm = getApplication<Application>().getSystemService(
            Context.DOWNLOAD_SERVICE,
        ) as DownloadManager
        distinct.filter { it.downloadId > 0 }.forEach { entry ->
            val cursor = runCatching {
                dm.query(DownloadManager.Query().setFilterById(entry.downloadId))
            }.getOrNull()
            val status = cursor?.use {
                if (it.moveToFirst()) {
                    it.getInt(
                        it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS),
                    )
                } else {
                    -1
                }
            } ?: -1
            if (status == DownloadManager.STATUS_PENDING ||
                status == DownloadManager.STATUS_RUNNING ||
                status == DownloadManager.STATUS_PAUSED
            ) {
                runCatching { dm.remove(entry.downloadId) }
                legacyStoppedIds += entry.downloadId
                stopped++
            }
        }
        if (legacyStoppedIds.isNotEmpty()) {
            updateDownloads { downloads ->
                downloads.filterNot { it.downloadId in legacyStoppedIds }
            }
        }
        return stopped
    }

    /**
     * Delete every download in [entries] — completed, queued
     * and active alike. Active writers are cancelled and given
     * a moment to unwind before files are removed, so a segment
     * cannot recreate a .part after deletion. Returns the count
     * queued for deletion; the list updates immediately.
     */
    fun deleteDownloads(entries: List<DownloadEntry>): Int {
        val distinct = entries.distinctBy { it.downloadId }
        if (distinct.isEmpty()) return 0
        val ids = distinct.map { it.downloadId }.toSet()
        updateDownloads { downloads ->
            downloads.filterNot { it.downloadId in ids }
        }
        viewModelScope.launch(Dispatchers.IO) {
            downloadsRepository.cancelAndAwait(
                distinct.filter { it.downloadId < 0 }.map { it.downloadId },
            )
            distinct.forEach { deleteDownloadFiles(it) }
        }
        return distinct.size
    }

    // ---- Settings / parental ----

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        // Optimistic synchronous apply: rapid taps (accent then pack)
        // must transform the latest settings, not stale pre-save state.
        // The transform sees EFFECTIVE settings (global + active
        // viewer's subset); on save the subset is captured back
        // into the viewer and stripped from the persisted global
        // settings, so accent/subtitles/home rows/My List prefs
        // follow the viewer while locks/device settings stay global.
        val before = _state.value.settings.parentalEnabled
        val kidsBefore = _state.value.settings.kidsMode
        val next = transform(_state.value.settings)
        val viewer = currentViewer()
        if (viewer != null) {
            allViewers = allViewers.map {
                if (it.id == viewer.id) {
                    it.copy(settings = ViewerSettings.from(next))
                } else {
                    it
                }
            }
        }
        val nextGlobal = if (viewer != null) {
            ViewerSettings.stripFrom(next, globalSettings)
        } else {
            next
        }
        globalSettings = nextGlobal
        Diagnostics.setEnabled(next.diagnosticsEnabled)
        if (!next.diagnosticsEnabled) Diagnostics.clear()
        _state.update {
            it.copy(
                settings = next,
                viewerProfiles = ViewerProfiles.forServer(
                    allViewers, it.activeProfileId,
                ),
                // Entering kids mode re-locks adult content: exiting
                // kids with the PIN unlocks adult globally, so the
                // next kids session must not inherit that unlock.
                adultUnlocked = if (next.kidsMode && !kidsBefore) {
                    false
                } else {
                    it.adultUnlocked
                },
            )
        }
        val viewersToSave = allViewers
        sync.schedule()
        viewModelScope.launch {
            store.saveSettings(nextGlobal)
            if (viewer != null) store.saveViewerProfiles(viewersToSave)
            if (next.parentalEnabled != before) refreshDerived()
        }
    }

    /**
     * Serializes PIN verify/set: PBKDF2 (120k iterations) runs on
     * Dispatchers.Default, never the UI thread (audit v1.2.83 — it
     * used to freeze the dialog for the whole derivation), and
     * attempt counters are read-modify-written under the mutex so
     * a double submit cannot lose a failure count.
     */
    private val pinMutex = Mutex()

    suspend fun setParentalPin(pin: String) {
        val hash = withContext(Dispatchers.Default) {
            PinSecurity.hashPin(pin)
        }
        updateSettings {
            it.copy(
                parentalEnabled = true,
                parentalPinHash = hash,
                parentalPinFailCount = 0,
                parentalPinLockUntilMs = 0L,
            )
        }
        _state.update { it.copy(adultUnlocked = false) }
        refreshDerived()
    }

    fun disableParental() {
        updateSettings {
            it.copy(
                parentalEnabled = false, parentalPinHash = "",
                kidsMode = false,
                parentalPinFailCount = 0, parentalPinLockUntilMs = 0L,
            )
        }
        _state.update { it.copy(adultUnlocked = false) }
        // Settings save is async; recompute once it lands via updateSettings hook.
    }

    /** Lockout message for the parental PIN dialog ("" = not locked). */
    fun parentalPinLockMessage(): String {
        val settings = _state.value.settings
        return PinSecurity.lockMessage(
            PinSecurity.AttemptState(
                settings.parentalPinFailCount, settings.parentalPinLockUntilMs,
            ),
            System.currentTimeMillis(),
        )
    }

    fun appLockPinLockMessage(): String {
        val settings = _state.value.settings
        return PinSecurity.lockMessage(
            PinSecurity.AttemptState(
                settings.appLockPinFailCount, settings.appLockPinLockUntilMs,
            ),
            System.currentTimeMillis(),
        )
    }

    suspend fun tryUnlockAdult(pin: String): Boolean = pinMutex.withLock {
        val settings = _state.value.settings
        val now = System.currentTimeMillis()
        val attempts = PinSecurity.AttemptState(
            settings.parentalPinFailCount, settings.parentalPinLockUntilMs,
        )
        if (attempts.isLocked(now)) return@withLock false
        val (ok, upgradedHash) = withContext(Dispatchers.Default) {
            val verified = PinSecurity.verify(
                pin, settings.parentalPinHash, "novastream",
            )
            val upgraded = if (
                verified && PinSecurity.needsUpgrade(settings.parentalPinHash)
            ) {
                PinSecurity.hashPin(pin)
            } else {
                null
            }
            verified to upgraded
        }
        if (ok) {
            // Reset attempts; upgrade a legacy hash to PBKDF2.
            updateSettings {
                it.copy(
                    parentalPinHash = upgradedHash ?: it.parentalPinHash,
                    parentalPinFailCount = 0,
                    parentalPinLockUntilMs = 0L,
                )
            }
            _state.update { it.copy(adultUnlocked = true) }
            refreshDerived()
        } else {
            val next = PinSecurity.onFailure(attempts, now)
            updateSettings {
                it.copy(
                    parentalPinFailCount = next.failCount,
                    parentalPinLockUntilMs = next.lockUntilMs,
                )
            }
        }
        ok
    }

    fun lockAdult() {
        _state.update { it.copy(adultUnlocked = false) }
        refreshDerived()
    }

    fun clearCache() {
        // Invalidate + cancel first so an in-flight load cannot
        // re-save the cache we are about to clear.
        catalogVm.invalidate()
        catalogJob?.cancel()
        catalogRepository.clearCatalogCaches()
        clearSearchIndex()
        _catalogLoadState.update { it.copy(loadStep = "") }
        _state.update {
            it.copy(
                catalog = null, itemIndex = emptyMap(), titleIndex = null,
                catalogLoading = false, showLoadingScreen = false,
                catalogUpdating = false,
            )
        }
        refreshCatalog()
    }

    /** Catalog-cache bytes only; Settings uses [cacheBreakdown]. */
    fun cacheSizeBytes(): Long = store.cacheSizeBytes()

    /** Honest cache sizes, measured off-main (Batch A). */
    suspend fun cacheBreakdown(): com.neo.novastream.data.CacheBudget.Breakdown =
        store.cacheBreakdown()

    /**
     * Clear poster (Coil), trailer (SimpleCache) and
     * subtitle/update caches through their owners. Catalog,
     * downloads, settings and profiles are untouched. Returns
     * the fresh breakdown so the UI shows real remaining sizes.
     */
        suspend fun clearMediaCaches(): com.neo.novastream.data.CacheBudget.Breakdown {
        val context = getApplication<Application>()
        withContext(Dispatchers.IO) {
            runCatching {
                val loader = coil3.SingletonImageLoader.get(context)
                loader.diskCache?.clear()
                loader.memoryCache?.clear()
            }
            runCatching {
                com.neo.novastream.data.TrailerMediaCache.clear(context)
            }
            runCatching {
                com.neo.novastream.data.PlaybackMediaCache.clear(context)
            }
        }
        store.clearSubtitleAndUpdateCaches()
        return store.cacheBreakdown()
    }

    fun clearHistory() {
        updateHistory { emptyList() }
    }

    fun clearFavorites() {
        updateFavorites { emptyList() }
    }

    fun clearContinue() {
        updateContinue { emptyList() }
    }


    // ---- v1.2.0 features ----

    private fun favItemOf(item: StreamItem) = FavItem(
        profileId = _state.value.activeProfileId, type = item.type, itemId = item.id,
        name = item.name, icon = item.icon, ext = item.ext,
        directUrl = item.directUrl, addedAt = System.currentTimeMillis(),
        categoryId = item.categoryId, isAdult = AdultFilter.isAdult(item),
        viewerId = _state.value.activeViewerId,
        canonicalId = item.canonicalId,
        releaseYear = CatalogQuery.yearOf(item) ?: 0,
    )

    // Heart = My List (merged v1.2.8): one list, one toggle.

    fun toggleWatchlist(item: StreamItem) = toggleFavorite(item)

    fun isWatched(item: StreamItem): Boolean =
        "${item.type}_${item.id}" in _state.value.watchedKeys

    fun toggleWatched(item: StreamItem) {
        val pid = _state.value.activeProfileId
        updateWatched { watched ->
            val current = watched.toMutableList()
            val idx = current.indexOfFirst {
                it.profileId == pid && it.type == item.type && it.itemId == item.id
            }
            if (idx >= 0) current.removeAt(idx) else current.add(favItemOf(item))
            current
        }
    }

    // ---- Batch C taste signals ----


    /**
     * Like / Not for me / Hide. Same synchronous-apply-then-persist
     * pattern as favorites; tapping the active signal clears it.
     * Home/browse/recs/similar read tasteByKey, so the change is
     * visible immediately without recomputing the catalog.
     */
    fun setTasteSignal(item: StreamItem, signal: TasteSignal) {
        val pid = _state.value.activeProfileId
        if (pid.isBlank() || item.type == ContentType.LIVE) return
        val next = Taste.apply(
            _state.value.tasteSignals, pid, item, signal,
            System.currentTimeMillis(),
            viewerId = _state.value.activeViewerId,
        ).takeLast(2000)
        if (next == _state.value.tasteSignals) return
        allTaste = ViewerProfiles.replaceSlice(
            allTaste, pid, currentViewer(),
            { it.profileId }, { it.viewerId }, next,
        )
        _state.update {
            it.copy(
                tasteSignals = next,
                tasteByKey = Taste.byKey(next, pid),
            )
        }
        synchronized(similarCache) { similarCache.clear() }
        val full = allTaste
        viewModelScope.launch { store.saveTasteSignals(full) }
    }

    /**
     * Group mutations apply to state synchronously, then persist.
     * The old launch-then-read-state shape let two rapid toggles
     * read the same stale list and overwrite each other (the second
     * save silently undid the first) while DataStore caught up.
     */
    private fun updateFavGroups(transform: (List<FavGroup>) -> List<FavGroup>) {
        val next = transform(_state.value.favGroups)
        if (next == _state.value.favGroups) return
        allFavGroups = ViewerProfiles.replaceSlice(
            allFavGroups, _state.value.activeProfileId, currentViewer(),
            { it.profileId }, { it.viewerId }, next,
        )
        _state.update { it.copy(favGroups = next) }
        val full = allFavGroups
        viewModelScope.launch { store.saveFavGroups(full) }
    }

    fun createFavGroup(name: String) {
        val profileId = _state.value.activeProfileId
        if (CatalogQuery.groupNameTaken(
                _state.value.favGroups, profileId, name,
            )
        ) return
        updateFavGroups { groups ->
            groups + FavGroup(
                id = UUID.randomUUID().toString(),
                profileId = profileId,
                name = name.trim(),
                viewerId = _state.value.activeViewerId,
            )
        }
    }

    fun renameFavGroup(id: String, name: String) {
        val group = _state.value.favGroups.firstOrNull { it.id == id }
            ?: return
        if (CatalogQuery.groupNameTaken(
                _state.value.favGroups, group.profileId, name, exceptId = id,
            )
        ) return
        updateFavGroups { groups ->
            groups.map {
                if (it.id == id) it.copy(name = name.trim()) else it
            }
        }
    }

    fun deleteFavGroup(id: String) {
        updateFavGroups { groups -> groups.filterNot { it.id == id } }
    }

    fun toggleItemInGroup(groupId: String, item: StreamItem) {
        updateFavGroups { groups ->
            CatalogQuery.toggleGroupItem(
                groups, groupId, "${item.type}_${item.id}",
            )
        }
    }

    fun isCategoryHidden(type: ContentType, categoryId: String): Boolean =
        _state.value.hiddenCategories.any {
            it.profileId == _state.value.activeProfileId &&
                it.type == type && it.categoryId == categoryId
        }

    fun toggleCategoryHidden(type: ContentType, categoryId: String) {
        val pid = _state.value.activeProfileId
        updateHiddenCategories { hidden ->
            val current = hidden.toMutableList()
            val idx = current.indexOfFirst {
                it.profileId == pid && it.type == type && it.categoryId == categoryId
            }
            if (idx >= 0) current.removeAt(idx)
            else current.add(HiddenCategory(pid, type, categoryId))
            current
        }
    }

    fun recordSearch(query: String) {
        updateSearchHistory { CatalogQuery.updatedSearchHistory(it, query) }
    }

    fun clearSearchHistory() {
        updateSearchHistory { emptyList() }
    }

    /** Remove one recent/saved search (Search redesign row X). */
    fun removeSearchHistory(query: String) {
        updateSearchHistory { history ->
            history.filterNot { it.equals(query.trim(), ignoreCase = true) }
        }
    }

    /** Schedule an EPG reminder 5 minutes before the programme. False if too late. */
    fun addReminder(channel: StreamItem, program: EpgProgram): Boolean {
        CatalogQuery.reminderTriggerMs(
            program.start, System.currentTimeMillis()
        ) ?: return false
        val reminder = EpgReminder(
            id = UUID.randomUUID().toString(),
            profileId = _state.value.activeProfileId,
            channelId = channel.id,
            channelName = channel.name,
            programTitle = program.title,
            startEpochSec = program.start,
        )
        // One scheduler for add / boot re-arm / backup restore,
        // so the alarm PendingIntent (with Watch deep link)
        // always matches what cancel/re-arm expect.
        ReminderScheduler.schedule(getApplication<Application>(), reminder)
        updateReminders { reminders ->
            (reminders + reminder)
                .filter { it.startEpochSec * 1000 > System.currentTimeMillis() }
        }
        return true
    }

    fun removeReminder(reminder: EpgReminder) {
        removeReminderAlarm(reminder)
        updateReminders { reminders ->
            reminders.filterNot { it.id == reminder.id }
        }
    }

    /** Server health: latency + account status for the active profile. */
    suspend fun serverHealth(): Result<String> {
        val profile = _state.value.activeProfile
            ?: return Result.failure(Exception("No active profile"))
        return try {
            val started = System.currentTimeMillis()
            val account = when (profile.type) {
                ProfileType.XTREAM -> api().authenticate(profile, passwordFor(profile))
                ProfileType.M3U -> {
                    api().fetchM3u(profile.m3uUrl)
                    null
                }
            }
            val ms = System.currentTimeMillis() - started
            Result.success(
                buildString {
                    append("Server responded in ${ms} ms")
                    if (account != null) {
                        append(" · Status: ${account.status.ifBlank { "Unknown" }}")
                        append(" · Connections: ${account.activeConnections}/${account.maxConnections}")
                    }
                }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun surprisePick(type: ContentType? = null): StreamItem? {
        val catalog = _state.value.catalog ?: return null
        return CatalogQuery.shufflePick(
            catalog, adultHiddenNow(), System.nanoTime(), type,
            hiddenKeys = hiddenKeysNow(),
        )
    }

    /**
     * Surprise Me v2: filtered random pick (type/genre/rating/
     * unwatched/runtime). Pool filter runs off-main; [avoidKey]
     * prevents an immediate repeat on re-roll.
     */
    suspend fun surprisePickFiltered(
        filters: MediumLater.SurpriseFilters,
        avoidKey: String = "",
    ): StreamItem? {
        val catalog = _state.value.catalog ?: return null
        val watched = _state.value.watchedKeys
        val hideAdult = adultHiddenNow()
        val hidden = hiddenKeysNow()
        return withContext(Dispatchers.Default) {
            MediumLater.surprisePick(
                pool = catalog.vod + catalog.series,
                filters = filters,
                watchedKeys = watched,
                hideAdult = hideAdult,
                seed = System.nanoTime(),
                hiddenKeys = hidden,
                avoidKey = avoidKey,
            )
        }
    }

    /** Reorder profiles (persisted list order is display order). */
    fun moveProfile(id: String, delta: Int) {
        val current = _state.value.profiles.toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, current.lastIndex)
        if (target == index) return
        val moved = current.removeAt(index)
        current.add(target, moved)
        _state.update { it.copy(profiles = current) }
        viewModelScope.launch { store.saveProfiles(current) }
    }

    /** Mark/unmark one episode watched (detail episode rows). */
    fun toggleEpisodeWatched(series: StreamItem, episode: Episode) {
        val pid = _state.value.activeProfileId
        updateHistory { history ->
            MediumLater.toggleEpisodeWatched(
                history, pid, series, episode,
                System.currentTimeMillis(),
            )
        }
    }

    // ---- Private Bridge (opt-in encrypted sync) ----

    private fun bridgeSnapshot(): BridgeSync.Snapshot {
        // Stable sync UUIDs: assign once, persist, rename-proof.
        val (profilesWithIds, viewersWithIds) = BridgeSync.ensureSyncIds(
            _state.value.profiles, allViewers,
        ) { UUID.randomUUID().toString() }
        if (profilesWithIds != _state.value.profiles) {
            _state.update { it.copy(profiles = profilesWithIds) }
            viewModelScope.launch { store.saveProfiles(profilesWithIds) }
        }
        if (viewersWithIds != allViewers) {
            allViewers = viewersWithIds
            viewModelScope.launch { store.saveViewerProfiles(viewersWithIds) }
        }
        return BridgeSync.Snapshot(
            profiles = profilesWithIds,
            viewers = viewersWithIds,
            activeProfileId = _state.value.activeProfileId,
            favorites = allFavorites,
            history = allHistory,
            continueWatching = allContinue,
            downloads = emptyList(), // local-only, excluded from Bridge
            globalSettings = globalSettings,
            deviceId = sync.ensureDeviceId(),
            deviceName = sync.local.deviceName.ifBlank { sync.deviceName() },
        )
    }

    private fun bridgeDataReady(): Boolean =
        coreReady && viewersReady && activeViewersReady &&
            bridgeContinueReady && sync.ready

    private suspend fun applyBridgeApplied(applied: BridgeSync.Applied) {
        sync.applying = true
        try {
            allFavorites = applied.favorites
            allHistory = applied.history
            allContinue = applied.continueWatching
            allViewers = applied.viewers
            if (applied.profiles.isNotEmpty() &&
                applied.profiles != _state.value.profiles
            ) {
                _state.update { it.copy(profiles = applied.profiles) }
                store.saveProfiles(applied.profiles)
            }
            globalSettings = applied.globalSettings
            invalidateContinueHistoryPersist(
                applied.continueWatching, applied.history,
            )
            publishViewerState()
            store.saveFavorites(applied.favorites)
            store.saveContinueAndHistory(
                applied.continueWatching, applied.history,
            )
            store.saveSettings(applied.globalSettings)
            store.saveViewerProfiles(applied.viewers)
        } finally {
            sync.applying = false
        }
    }

    /** Safe Bridge debug report (no credentials, URLs or pairing code). */
    fun bridgeDebugExport(): String {
        val st = _state.value
        return BridgeSync.debugExport(
            BridgeSync.DebugInput(
                appVersion = installedVersion(),
                androidSdk = android.os.Build.VERSION.SDK_INT,
                deviceModel = "${android.os.Build.MANUFACTURER} " +
                    android.os.Build.MODEL,
                catalogCounts = st.visibleCounts,
                catalogFetchedAtMs = st.catalog?.fetchedAt ?: 0L,
                catalogLoading = st.catalogLoading,
                catalogUpdating = st.catalogUpdating,
                pendingAutoRefresh = st.pendingAutoRefresh,
                catalogRefreshPrompt = st.catalogRefreshPrompt,
                autoRefresh = st.settings.autoRefresh,
                catalogDiff = st.catalogDiff,
                newEpisodeIds = st.newEpisodeIds,
                snapshot = bridgeSnapshot(),
                bridge = sync.local,
                nowMs = System.currentTimeMillis(),
            ),
        )
    }

    /** Shareable diagnostics (no credentials/URLs/titles). */
    fun diagnosticsExport(): String {
        val st = _state.value
        val context = getApplication<Application>()
        val version = runCatching {
            context.packageManager
                .getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
        val s = st.settings
        return MediumLater.diagnosticsReport(
            appVersion = version,
            androidSdk = android.os.Build.VERSION.SDK_INT,
            deviceModel = "${android.os.Build.MANUFACTURER} " +
                android.os.Build.MODEL,
            profileCount = st.profiles.size,
            activeProfileType = st.activeProfile?.type?.name.orEmpty(),
            catalogCounts = st.visibleCounts,
            catalogFetchedAtMs = st.catalog?.fetchedAt ?: 0L,
            settingsSummary = mapOf(
                "designTheme" to s.designTheme,
                "themePack" to s.themePack,
                "accent" to s.accent,
                "streamFormat" to s.streamFormat.name,
                "bufferProfile" to s.bufferProfile.name,
                "refreshRate" to s.refreshRate,
                "matchFrameRate" to s.matchFrameRate.toString(),
                "autoPip" to s.autoPip.toString(),
                "dataSaver" to s.dataSaver.toString(),
                "reduceMotion" to s.reduceMotion.toString(),
                "highContrast" to s.highContrast.toString(),
                "appLanguage" to s.appLanguage.ifBlank { "system" },
                "autoRefresh" to s.autoRefresh,
            ),
            cacheBytes = cacheSizeBytes(),
            nowMs = System.currentTimeMillis(),
        ) + if (s.diagnosticsEnabled) "\n" + Diagnostics.snapshotText() else "\nDiagnostics collection is off (opt-in)."
    }

    fun clearDiagnostics() = Diagnostics.clear()
    fun diagnosticsPreview(): String =
        if (_state.value.settings.diagnosticsEnabled) Diagnostics.snapshotText()
        else "Diagnostics collection is off. Turn it on to record local, redacted events."

    suspend fun setAppLockPin(pin: String) {
        val hash = withContext(Dispatchers.Default) {
            PinSecurity.hashPin(pin)
        }
        updateSettings {
            it.copy(
                appLockEnabled = true,
                appLockPinHash = hash,
                appLockPinFailCount = 0,
                appLockPinLockUntilMs = 0L,
            )
        }
    }

    fun disableAppLock() {
        updateSettings {
            it.copy(
                appLockEnabled = false, appLockPinHash = "",
                appLockPinFailCount = 0, appLockPinLockUntilMs = 0L,
            )
        }
    }

    suspend fun tryAppLock(pin: String): Boolean = pinMutex.withLock {
        val settings = _state.value.settings
        val now = System.currentTimeMillis()
        val attempts = PinSecurity.AttemptState(
            settings.appLockPinFailCount, settings.appLockPinLockUntilMs,
        )
        if (attempts.isLocked(now)) return@withLock false
        val (ok, upgradedHash) = withContext(Dispatchers.Default) {
            val verified = PinSecurity.verify(
                pin, settings.appLockPinHash, "novastream-lock",
            )
            val upgraded = if (
                verified && PinSecurity.needsUpgrade(settings.appLockPinHash)
            ) {
                PinSecurity.hashPin(pin)
            } else {
                null
            }
            verified to upgraded
        }
        if (ok) {
            updateSettings {
                it.copy(
                    appLockPinHash = upgradedHash ?: it.appLockPinHash,
                    appLockPinFailCount = 0,
                    appLockPinLockUntilMs = 0L,
                )
            }
        } else {
            val next = PinSecurity.onFailure(attempts, now)
            updateSettings {
                it.copy(
                    appLockPinFailCount = next.failCount,
                    appLockPinLockUntilMs = next.lockUntilMs,
                )
            }
        }
        ok
    }

    fun lastLiveItem(): StreamItem? {
        val key = _state.value.lastLiveKey
        // "serverId|viewerId|channelId"; legacy "serverId|channelId"
        // belongs to the default viewer, like every legacy row.
        val parts = key.split("|")
        val channelId = when {
            parts.size == 3 &&
                parts[0] == _state.value.activeProfileId &&
                parts[1] == _state.value.activeViewerId -> parts[2]
            parts.size == 2 &&
                parts[0] == _state.value.activeProfileId &&
                currentViewer()?.isDefault == true -> parts[1]
            else -> return null
        }
        val item = _state.value.itemIndex["${ContentType.LIVE}_$channelId"]
            ?: return null
        return item.takeIf {
            Visibility.isVisible(it, adultHiddenNow(), hiddenKeysNow())
        }
    }

    // ---- Backup (complete; Batch D) ----
    // Plain export: passwords stripped, credential URLs redacted.
    // Encrypted export (passphrase): complete, passwords included.
    // Import always goes through a preview first in the UI.

    /** Strip credential query params / userinfo from URLs before export. */
    private fun redactUrl(value: String): String =
        com.neo.novastream.data.CredentialUrls.redact(value)

    /**
     * Build the complete backup payload. [includeSecrets] is
     * only true for the encrypted flavour: profile passwords
     * are decrypted from the device keystore into the payload
     * (which is then passphrase-encrypted before it touches
     * disk) and URLs stay unredacted. PIN/kids/app-lock state
     * and the SAF folder grant are device-local and stripped
     * either way.
     */
    private fun buildBackup(includeSecrets: Boolean): BackupData {
        val s = _state.value
        fun url(value: String): String =
            if (includeSecrets) value else redactUrl(value)
        return BackupData(
            exportedAtMs = System.currentTimeMillis(),
            appVersion = installedVersion(),
            includesPasswords = includeSecrets,
            profiles = s.profiles.map { profile ->
                profile.copy(
                    passwordEnc = if (includeSecrets) {
                        // Plain password inside the encrypted
                        // envelope; re-encrypted with the new
                        // device's keystore on import. The stored
                        // keystore ciphertext would be useless on
                        // another device.
                        passwordFor(profile)
                    } else {
                        ""
                    },
                    server = url(profile.server),
                    m3uUrl = url(profile.m3uUrl),
                    backupServer = url(profile.backupServer),
                )
            },
            activeProfileId = s.activeProfileId,
            // Global base settings: each viewer's subset travels
            // inside viewerProfiles below, not flattened here.
            settings = globalSettings.copy(
                parentalPinHash = "", parentalEnabled = false,
                parentalPinFailCount = 0, parentalPinLockUntilMs = 0L,
                appLockPinHash = "", appLockEnabled = false,
                appLockPinFailCount = 0, appLockPinLockUntilMs = 0L,
                kidsMode = false,
                downloadFolderUri = "", downloadFolderName = "",
            ),
            // Full lists (every viewer, every server), with
            // their viewerId stamps intact.
            favorites = allFavorites.map {
                it.copy(directUrl = url(it.directUrl))
            },
            history = allHistory.map {
                it.copy(directUrl = url(it.directUrl))
            },
            continueWatching = allContinue.map {
                it.copy(directUrl = url(it.directUrl))
            },
            watched = allWatched.map {
                it.copy(directUrl = url(it.directUrl))
            },
            favGroups = allFavGroups,
            viewerProfiles = allViewers,
            activeViewers = rememberedViewers,
            tasteSignals = allTaste,
            hiddenCategories = s.hiddenCategories,
            searchHistory = s.searchHistory,
            reminders = s.reminders,
            // Metadata only: files do not travel, and the SAF
            // document URI is meaningless on another device.
            downloads = _downloadsState.value.downloads.map { it.copy(storageUri = "") },
        )
    }

    /** Plain complete backup (no passwords, redacted URLs). */
    fun exportBackup(): String =
        JsonUtil.json.encodeToString(
            BackupData.serializer(), buildBackup(includeSecrets = false),
        )

    /**
     * Passphrase-encrypted complete backup (passwords included).
     * PBKDF2 runs off-main; returns the envelope JSON to write.
     */
    suspend fun exportBackupEncrypted(passphrase: String): String =
        withContext(Dispatchers.Default) {
            val plain = JsonUtil.json.encodeToString(
                BackupData.serializer(),
                buildBackup(includeSecrets = true),
            )
            JsonUtil.json.encodeToString(
                EncryptedBackup.serializer(),
                BackupCrypto.encrypt(plain, passphrase),
            )
        }

    fun isEncryptedBackup(text: String): Boolean =
        BackupCrypto.isEncrypted(text)

    /**
     * Parse (and decrypt when needed) a backup WITHOUT merging
     * anything, for the import preview. Failure messages are
     * user-safe: wrong passphrase is distinguished from a file
     * that is not a backup at all.
     */
    suspend fun previewBackup(
        text: String,
        passphrase: String = "",
    ): Result<BackupPreview> = withContext(Dispatchers.Default) {
        try {
            require(text.length <= BackupLimits.MAX_TEXT_CHARS) {
                "backup too large"
            }
            val encrypted = BackupCrypto.isEncrypted(text)
            val plain = if (encrypted) {
                val envelope = JsonUtil.json.decodeFromString(
                    EncryptedBackup.serializer(), text,
                )
                BackupCrypto.decrypt(envelope, passphrase)
                    ?: return@withContext Result.failure(
                        Exception(
                            "Wrong passphrase for this encrypted backup",
                        ),
                    )
            } else {
                require(
                    "\"profiles\"" in text || "\"settings\"" in text,
                ) { "not a backup" }
                text
            }
            require(plain.length <= BackupLimits.MAX_TEXT_CHARS) {
                "backup too large"
            }
            val backup = JsonUtil.json.decodeFromString(
                BackupData.serializer(), plain,
            )
            BackupLimits.validate(backup)?.let { reason ->
                return@withContext Result.failure(
                    Exception("That backup is too large: $reason"),
                )
            }
            // A plain file claiming to include passwords is not
            // trusted: only the encrypted envelope proves it.
            val trusted = if (encrypted) {
                backup
            } else {
                backup.copy(includesPasswords = false)
            }
            Result.success(BackupPreview.of(trusted, encrypted))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                Exception("That file is not a Streamora backup"),
            )
        }
    }

    private val importMutex = Mutex()

    /** Back-compat entry: parse + import without a preview. */
    suspend fun importBackup(text: String): Result<Int> {
        val preview = previewBackup(text).getOrElse {
            return Result.failure(it)
        }
        return importBackup(preview)
    }

    /**
     * Import a previewed backup and AWAIT every save before
     * reporting the result (audit v1.2.83). Every profile-scoped
     * row is remapped to its final profile id; rows for unknown
     * profiles are dropped instead of orphaned. Returns how
     * many profiles were ADDED.
     */
    suspend fun importBackup(preview: BackupPreview): Result<Int> =
        importMutex.withLock {
            try {
                val backup = preview.backup
                val current = _state.value
                // Encrypted backups carry plain passwords: encrypt
                // them with THIS device's keystore before merge.
                // Plain backups have passwords stripped by merge.
                val importProfiles = if (preview.encrypted &&
                    backup.includesPasswords
                ) {
                    withContext(Dispatchers.Default) {
                        backup.profiles.map { profile ->
                            profile.copy(
                                passwordEnc = if (
                                    profile.passwordEnc.isBlank()
                                ) {
                                    ""
                                } else {
                                    Crypto.encrypt(profile.passwordEnc)
                                        ?: ""
                                },
                            )
                        }
                    }
                } else {
                    backup.profiles
                }
                val merge = BackupMerge.mergeProfiles(
                    current.profiles, importProfiles,
                    keepPasswords = preview.encrypted &&
                        backup.includesPasswords,
                )
                val existingIds = current.profiles.mapTo(HashSet()) { it.id }
                // Viewers merge first: row stamps remap through
                // the result, and legacy unstamped rows are
                // stamped to the backup's default viewer.
                val viewerMerge = BackupMerge.mergeViewers(
                    allViewers, backup.viewerProfiles,
                    merge.idMap, existingIds,
                )
                val viewerRemap = viewerMerge.remap
                fun <T> merged(
                    currentRows: List<T>,
                    importedRows: List<T>,
                    key: (T) -> Any,
                ): List<T> =
                    (currentRows + importedRows).distinctBy(key)

                // Full current lists (every viewer), identity
                // includes the viewer: the same title hearted by
                // two viewers is two rows, never a collision.
                val mergedFavorites = merged(
                    allFavorites,
                    BackupMerge.remapFavorites(
                        backup.favorites, merge.idMap, existingIds,
                        viewerRemap,
                    ),
                ) { listOf(it.profileId, it.viewerId, it.type, it.itemId) }
                val mergedHistory = ViewerProfiles.capPerViewer(
                    merged(
                        allHistory,
                        BackupMerge.remapHistory(
                            backup.history, merge.idMap, existingIds,
                            viewerRemap,
                        ),
                    ) {
                        listOf(it.profileId, it.viewerId, it.type, it.itemId)
                    },
                    cap = 100,
                    rowServerId = { it.profileId },
                    rowViewerId = { it.viewerId },
                )
                val mergedContinue = merged(
                    allContinue,
                    BackupMerge.remapContinue(
                        backup.continueWatching, merge.idMap,
                        existingIds, viewerRemap,
                    ),
                ) { Triple(it.profileId, it.viewerId, it.key) }
                val mergedWatched = merged(
                    allWatched,
                    BackupMerge.remapFavorites(
                        backup.watched, merge.idMap, existingIds,
                        viewerRemap,
                    ),
                ) { listOf(it.profileId, it.viewerId, it.type, it.itemId) }
                val mergedGroups = merged(
                    allFavGroups,
                    BackupMerge.remapGroups(
                        backup.favGroups, merge.idMap, existingIds,
                        viewerRemap,
                    ),
                ) { it.profileId to it.id }
                val mergedTaste = ViewerProfiles.capPerViewer(
                    merged(
                        allTaste,
                        BackupMerge.remapTaste(
                            backup.tasteSignals, merge.idMap,
                            existingIds, viewerRemap,
                        ),
                    ) {
                        listOf(it.profileId, it.viewerId, it.type, it.itemId)
                    },
                    cap = 2000,
                    rowServerId = { it.profileId },
                    rowViewerId = { it.viewerId },
                )
                val mergedHidden = merged(
                    current.hiddenCategories,
                    BackupMerge.remapHidden(
                        backup.hiddenCategories, merge.idMap, existingIds,
                    ),
                ) { Triple(it.profileId, it.type, it.categoryId) }
                val mergedSearch = (backup.searchHistory +
                    current.searchHistory)
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase() }
                    .take(30)
                val nowMs = System.currentTimeMillis()
                val mergedReminders = ReminderScheduler.futureReminders(
                    merged(
                        current.reminders,
                        BackupMerge.remapReminders(
                            backup.reminders, merge.idMap, existingIds,
                        ),
                    ) { it.id },
                    nowMs,
                )
                val mergedDownloads = merged(
                    _downloadsState.value.downloads,
                    BackupMerge.remapDownloads(
                        backup.downloads, merge.idMap, existingIds,
                    ) {
                        -(System.currentTimeMillis() * 1000L +
                            downloadIdCounter.incrementAndGet() % 1000L)
                    },
                ) {
                    listOf(
                        it.profileId, it.type, it.itemId,
                        it.episodeId, it.fileName,
                    )
                }.take(100)
                val mergedSettings = backup.settings.copy(
                    gridColumns = backup.settings.gridColumns.coerceIn(2, 6),
                    fontScale = backup.settings.fontScale.coerceIn(0.85f, 1.6f),
                    skipIntroSeconds =
                        backup.settings.skipIntroSeconds.coerceIn(10, 180),
                    subtitleSizeSp =
                        backup.settings.subtitleSizeSp.coerceIn(12, 32),
                    themePack = backup.settings.themePack
                        .takeIf { it in AppSettings.THEME_PACKS } ?: "Nova",
                    accent = backup.settings.accent
                        .takeIf { it in AppSettings.ACCENTS } ?: "indigo",
                    designTheme = backup.settings.designTheme
                        .takeIf { it in AppSettings.DESIGN_THEMES }
                        ?: "Nebula Silk",
                    autoRefresh = backup.settings.autoRefresh
                        .takeIf { it in AppSettings.AUTO_REFRESH_OPTIONS }
                        ?: "Daily",
                    downloadScheduleStartHour =
                        backup.settings.downloadScheduleStartHour
                            .coerceIn(0, 23),
                    downloadScheduleEndHour =
                        backup.settings.downloadScheduleEndHour
                            .coerceIn(0, 23),
                    downloadSpeedLimitKbps =
                        backup.settings.downloadSpeedLimitKbps
                            .takeIf {
                                it in AppSettings
                                    .DOWNLOAD_SPEED_OPTIONS_KBPS
                            } ?: 0,
                    // Device-local state never travels: PINs, kids
                    // mode and the SAF folder grant stay as-is.
                    parentalPinHash = globalSettings.parentalPinHash,
                    parentalEnabled = globalSettings.parentalEnabled,
                    parentalPinFailCount =
                        globalSettings.parentalPinFailCount,
                    parentalPinLockUntilMs =
                        globalSettings.parentalPinLockUntilMs,
                    appLockPinHash = globalSettings.appLockPinHash,
                    appLockEnabled = globalSettings.appLockEnabled,
                    appLockPinFailCount =
                        globalSettings.appLockPinFailCount,
                    appLockPinLockUntilMs =
                        globalSettings.appLockPinLockUntilMs,
                    kidsMode = globalSettings.kidsMode,
                    downloadFolderUri = globalSettings.downloadFolderUri,
                    downloadFolderName =
                        globalSettings.downloadFolderName,
                )
                // Activate the backup's profile only on a fresh
                // setup; merging into an existing one never
                // hijacks the active profile.
                val restoredActiveId = if (
                    current.profiles.isEmpty()
                ) {
                    BackupMerge.remapProfileId(
                        backup.activeProfileId, merge.idMap, existingIds,
                    ) ?: merge.profiles.firstOrNull()?.id.orEmpty()
                } else {
                    current.activeProfileId
                }
                // Adopt merged full lists, then publish only the
                // active viewer's slice + effective settings.
                allFavorites = mergedFavorites
                allHistory = mergedHistory
                allContinue = mergedContinue
                allWatched = mergedWatched
                allFavGroups = mergedGroups
                allTaste = mergedTaste
                allViewers = viewerMerge.viewers
                globalSettings = mergedSettings
                // Remembered active viewers: this device's choice
                // wins; the backup fills servers it has none for
                // (fresh restore brings the active viewer back).
                val mergedRemembered = rememberedViewers.toMutableMap()
                for ((serverId, viewerId) in backup.activeViewers) {
                    val finalServer = BackupMerge.remapProfileId(
                        serverId, merge.idMap, existingIds,
                    ) ?: continue
                    if (finalServer in mergedRemembered) continue
                    val finalViewer =
                        viewerRemap.viewerIdMap[viewerId] ?: viewerId
                    if (allViewers.any {
                            it.id == finalViewer &&
                                it.serverProfileId == finalServer
                        }
                    ) {
                        mergedRemembered[finalServer] = finalViewer
                    }
                }
                rememberedViewers = mergedRemembered
                _state.update {
                    it.copy(
                        profiles = merge.profiles,
                        activeProfileId = restoredActiveId,
                        hiddenCategories = mergedHidden,
                        searchHistory = mergedSearch,
                        reminders = mergedReminders,
                    )
                }
                _downloadsState.update {
                    it.copy(downloads = mergedDownloads)
                }
                ensureViewerDefaults()
                publishViewerState()
                if (_state.value.catalog != null) refreshDerived()
                invalidateContinueHistoryPersist(
                    mergedContinue, mergedHistory,
                )
                // One atomic edit for the whole import: a failure
                // or process death mid-import can no longer leave
                // half the backup applied (structural phase).
                store.saveImportBatch(
                    profiles = merge.profiles,
                    activeProfileId = restoredActiveId.takeIf {
                        it != current.activeProfileId && it.isNotBlank()
                    },
                    settings = mergedSettings,
                    viewerProfiles = allViewers,
                    activeViewers = rememberedViewers,
                    tasteSignals = mergedTaste,
                    favorites = mergedFavorites,
                    continueWatching = mergedContinue,
                    history = mergedHistory,
                    watched = mergedWatched,
                    favGroups = mergedGroups,
                    hiddenCategories = mergedHidden,
                    searchHistory = mergedSearch,
                    reminders = mergedReminders,
                    downloads = mergedDownloads,
                )
                // Restored reminders need their alarms armed now,
                // not after the next reboot.
                ReminderScheduler.rearmAll(
                    getApplication<Application>(), mergedReminders,
                )
                sync.schedule()
                Result.success(merge.added)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(Exception("That file is not a Streamora backup"))
            }
        }
}

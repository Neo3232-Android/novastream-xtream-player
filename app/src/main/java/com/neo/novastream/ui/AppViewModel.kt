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
import com.neo.novastream.data.DiscoverySnapshotRow
import com.neo.novastream.data.DiscoverySnapshotItem
import com.neo.novastream.data.IdentityMetadata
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
import com.neo.novastream.data.WatchTogetherSession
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

/** Staged cold-start cache-load delays (audit item 2). */
private object StartupStage {
    const val CHANNEL_LOGOS_MS = 1_800L
    const val BACKDROP_ART_MS = 2_400L
    const val CAST_INDEX_MS = 3_000L
    const val PERSON_PHOTOS_MS = 3_600L
    const val TMDB_CAST_MS = 4_200L
    const val FILMOGRAPHY_MS = 4_800L
    const val TRAILER_CACHE_MS = 5_400L
    const val SKIP_SEGMENTS_MS = 6_000L
    const val WIKIDATA_MS = 6_600L
}

/**
 * Catalog-refresh routing (engine routing batch): a manual
 * tap / profile edit is an explicit urgent exemption
 * (counted, never delayed); a first load with no cache is
 * the loading screen Mohammed is waiting on (also urgent,
 * never admission-gated); only an automatic/background
 * refresh with a usable cache already painting waits for
 * CATALOG admission before starting. Pure for tests; the
 * caller is loadCatalog, the one funnel every refresh
 * entry point uses.
 */
internal object CatalogRouting {
    enum class Decision {
        URGENT_MANUAL, URGENT_FIRST_LOAD, AWAIT_ADMISSION,
    }

    fun decide(
        manualRefresh: Boolean,
        profileEdited: Boolean,
        autoRefresh: Boolean,
        hasCache: Boolean,
    ): Decision = when {
        manualRefresh || profileEdited ->
            Decision.URGENT_MANUAL
        !hasCache -> Decision.URGENT_FIRST_LOAD
        else -> Decision.AWAIT_ADMISSION
    }

    /**
     * v1.2.415 startup jump fix: never replace an already
     * painted Home with the full loading screen seconds
     * after open. A due automatic refresh with a usable
     * cache painting runs behind the existing Updating
     * catalog pill; the exact sequential loading screen
     * remains for manual Refresh now, profile edits, and
     * no-cache first load (Mohammed's settled refresh
     * design for explicit refresh is unchanged).
     */
    fun showLoadingScreen(
        manualRefresh: Boolean,
        profileEdited: Boolean,
        background: Boolean,
        hasCache: Boolean,
        homePainting: Boolean,
    ): Boolean = when {
        background -> false
        manualRefresh || profileEdited -> true
        !hasCache -> true
        homePainting -> false
        else -> true
    }
}

class AppViewModel(application: Application) : AndroidViewModel(application) {

    internal val container = com.neo.novastream.di.AppContainer(application)
    internal val store get() = container.store
    internal val catalogRepository get() = container.catalogRepository
    internal val metadataRepository get() = container.metadataRepository
    internal val downloadsRepository get() = container.downloadsRepository
    private val syncRepository get() = container.syncRepository
    internal val castDb get() = container.castDb
    internal val _state = MutableStateFlow(UiState())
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
    internal val _catalogLoadState = MutableStateFlow(CatalogLoadState())
    val catalogLoadState: StateFlow<CatalogLoadState> =
        _catalogLoadState.asStateFlow()
    internal val _updateState = MutableStateFlow(UpdateState())
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()
    internal val _metadataState = MutableStateFlow(MetadataState())
    val metadataState: StateFlow<MetadataState> =
        _metadataState.asStateFlow()
    internal val _downloadsState = MutableStateFlow(DownloadsState())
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
    internal val _progressState = MutableStateFlow(ProgressState())
    val progressState: StateFlow<ProgressState> =
        _progressState.asStateFlow()

    /** Home-only progress: 5s playback ticks inside the same
     *  1% Continue bucket never recompose Home (see
     *  [ProgressState.sameForHome]). Detail/LiveNow keep the
     *  exact [progressState]. */
    val homeProgressState: StateFlow<ProgressState> =
        _progressState
            .distinctUntilChanged { a, b -> a.sameForHome(b) }
            .stateIn(
                viewModelScope, SharingStarted.Eagerly, ProgressState(),
            )
    // ---- Private Bridge (opt-in encrypted sync) ----
    // Extracted to SyncViewModel (audit batch); this host supplies
    // snapshots/readiness/persistence, behaviour unchanged.
    internal val sync = SyncViewModel(object : SyncViewModel.Host {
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
    // Downloads interrupted by process death (not user-paused):
    // auto-resumed once a full catalog can re-resolve them.
    internal var pendingAutoResumeIds: Set<Long> = emptySet()
    internal var autoResumeRunning = false
    internal var subtitleRetryStarted = false
    internal var bridgeContinueReady = false

    fun setBridgeEnabled(enabled: Boolean) = sync.setEnabled(enabled)
    fun generateBridgeCode(): Boolean = sync.generateCode()
    fun joinBridge(codeInput: String): Boolean = sync.join(codeInput)
    fun syncBridgeNow() = sync.syncNow()

    // Trailer/filmography caches have no UI readers: private
    // vars (searchIndex precedent), never state, so resolving a
    // trailer recomposes nothing.
    @Volatile
    internal var filmographyCache: Map<String, FilmographyCacheEntry> =
        emptyMap()

    @Volatile
    internal var trailerCache: Map<String, String> = emptyMap()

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
    /** Audit2 #4: publish generation; async adult-marking of an
     *  older catalog/profile must never overwrite a newer one. */
    private var catalogPublishSeq = 0L
    // Audit2 #5: last collector-accepted value per collection.
    // A local mutation not yet echoed makes current != accepted;
    // a differing incoming value then is a stale echo, dropped.
    private var acceptedFavorites: List<FavItem>? = null
    private var acceptedSettings: AppSettings? = null
    private var acceptedFavGroups: List<FavGroup>? = null
    private var acceptedHidden: List<HiddenCategory>? = null
    private var acceptedSearchHistory: List<String>? = null
    private var acceptedWatched: List<FavItem>? = null
    private var acceptedTaste: List<TasteEntry>? = null
    private var acceptedReminders: List<EpgReminder>? = null

    private fun <T> echoAcceptable(
        incoming: T,
        current: T,
        lastAccepted: T?,
    ): Boolean =
        lastAccepted == null || current == lastAccepted ||
            incoming == current
    internal var catalogJob: Job? = null
    /** Generation guard: stale loads never touch state/cache again. */
    internal val catalogVm = container.catalogViewModel()
    internal val metadataVm = MetadataViewModel(keyOf = { detailKey(it) })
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
    // Batch 5/6 one-time migration: persisted legacy
    // BackdropArt 600-entry map, seeded into ArtRecords on
    // the first catalog publish, then cleared.
    private var legacyBackdropArt: Map<String, String> =
        emptyMap()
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

    internal fun clearSearchIndex() {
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
    internal var allFavorites: List<FavItem> = emptyList()
    internal var allHistory: List<HistoryItem> = emptyList()
    internal var allContinue: List<ContinueItem> = emptyList()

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
    // Audit2 #36: generation + write mutex. invalidate* bumps
    // the generation; a drain that started before a replacement
    // (delete/import/sync apply) can never write its stale
    // snapshot after the replacement lands.
    @Volatile private var continuePersistGeneration = 0L
    private val continueWriteMutex =
        kotlinx.coroutines.sync.Mutex()

    /** Replacement paths write Continue/History under the same
     *  mutex as the coalesced drain (audit2 #36). */
    internal suspend fun <T> withContinuePersistLock(
        block: suspend () -> T,
    ): T = continueWriteMutex.withLock { block() }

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
    internal fun queueContinueHistoryPersist(immediate: Boolean = false) {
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
            val generation = continuePersistGeneration
            try {
                continueWriteMutex.withLock {
                    if (generation == continuePersistGeneration) {
                        store.saveContinueAndHistory(
                            latest.first, latest.second,
                        )
                    }
                }
                if (generation == continuePersistGeneration) {
                    lastPersistedContinueHistory = latest
                    lastContinuePersistMs =
                        System.currentTimeMillis()
                }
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
    internal fun invalidateContinueHistoryPersist(
        continueWatching: List<ContinueItem>,
        history: List<HistoryItem>,
    ) {
        continuePersistGeneration++
        continuePersistJob?.cancel()
        continuePersistJob = null
        pendingContinueHistory = null
        inFlightContinueHistory = null
        continueDirtySinceMs = 0L
        lastPersistedContinueHistory = continueWatching to history
        lastContinuePersistMs = System.currentTimeMillis()
    }
    internal var allWatched: List<FavItem> = emptyList()
    internal var allFavGroups: List<FavGroup> = emptyList()
    internal var allTaste: List<TasteEntry> = emptyList()
    internal var allViewers: List<ViewerProfile> = emptyList()
    internal var rememberedViewers: Map<String, String> = emptyMap()
    /** Settings as persisted (viewer subset stripped out). */
    internal var globalSettings: AppSettings = AppSettings()
    internal var coreReady = false
    internal var viewersReady = false
    internal var activeViewersReady = false

    internal fun currentViewer(): ViewerProfile? =
        ViewerProfiles.resolveActive(
            allViewers, _state.value.activeProfileId,
            rememberedViewers[_state.value.activeProfileId],
        )

    internal fun viewerKey(): String = currentViewer()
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
    internal fun ensureViewerDefaults() {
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
        // Audit2 #36: an in-flight drain snapshot is just as
        // exact as a pending one; clearing must not drop it.
        (pendingContinueHistory ?: inFlightContinueHistory)
            ?.let { snapshot ->
                pendingContinueHistory = null
                inFlightContinueHistory = null
                kotlinx.coroutines.CoroutineScope(
                    kotlinx.coroutines.SupervisorJob() +
                        Dispatchers.IO,
                ).launch {
                    runCatching {
                        store.saveContinueAndHistory(
                            snapshot.first, snapshot.second,
                        )
                    }.onFailure {
                        AppLog.w("continue-persist") {
                            "onCleared save failed"
                        }
                    }
                }
            }
        networkListener?.let { NetworkMonitor.removeListener(it) }
        networkListener = null
        RatingPrefetch.gateOpen = { true }
        ChannelLogos.persist = null
        ImdbRatings.persist = null
        TmdbRatings.persist = null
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
    internal fun publishViewerState() {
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
            withContinuePersistLock {
                store.saveContinueAndHistory(
                    continueWatching, history,
                )
            }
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

    /**
     * Join a Watch Together room from pasted invite text, a
     * streamora://watch deep link, or a bare room code
     * (audit C invite paste). Legacy 8-char codes never join.
     * Returns the grouped code joined, or null when the text
     * holds no joinable code. Credentials never enter the
     * room; the guest streams from their own account.
     */
    fun joinWatchTogetherInvite(text: String): String? {
        val invite = WatchTogether.parseInviteDetails(text)
            ?: return null
        com.neo.novastream.data.WatchTogetherSession.start(
            code = invite.code,
            isHost = false,
            memberName = _state.value.activeViewer?.name
                ?: _state.value.activeProfile?.name ?: "Guest",
            expectedHostFingerprint = invite.hostFingerprint,
        )
        return invite.code
    }

    /** Shareable invite text for [code] (audit C share). */
    fun watchTogetherInviteText(
        code: String,
        title: String = "",
    ): String = WatchTogether.inviteText(
        code, title,
        com.neo.novastream.data.WatchTogetherSession
            .inviteHostFingerprint(),
    )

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
    internal var watchingNow: Boolean = false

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
        // Signal-driven strict gate (v1.2.308): was a 250ms
        // poll on Main per catalog pass, and the bounded
        // gate could release passes into a long scroll.
        while (true) {
            while (watchingNow) delay(1_000)
            // Discovery/catalog-pass class offset 300.
            com.neo.novastream.data.BackgroundWorkGate
                .awaitIdleStrict(staggerMs = 300L)
            // Coordinator admission (v1.2.385): catalog
            // passes also yield to critical sections and
            // jank degradation, not just the poster gate.
            // Signal wait (engine routing batch): was a
            // 500ms admit() poll; awaitAdmission suspends
            // on the engine admission signal and re-checks
            // the poster gate itself. The bounded recheck
            // below only covers breaker-open, whose expiry
            // no event announces (awaitAdmission returns
            // at once then, by design).
            com.neo.novastream.data.PerformanceEngine
                .awaitAdmission(
                    com.neo.novastream.data
                        .PerformanceEngine.Lane.CATALOG,
                    staggerMs = 300L,
                )
            while (!com.neo.novastream.data.PerformanceEngine
                    .admit(
                        com.neo.novastream.data
                            .PerformanceEngine.Lane.CATALOG,
                        countDeferred = false,
                    )
            ) {
                delay(500)
                com.neo.novastream.data.PerformanceEngine
                    .awaitAdmission(
                        com.neo.novastream.data
                            .PerformanceEngine.Lane.CATALOG,
                        staggerMs = 300L,
                    )
            }
            if (!watchingNow) return
        }
    }

    /**
     * Watch Together persistence (integration K): restore a
     * room saved before process death (24h expiry in
     * decodePersistedSession), then mirror the live session
     * to encrypted storage. Leaving from ANY surface (player
     * sheet, Home dialog) stops the session, and the mirror
     * clears the persisted room — a left room never rejoins
     * itself on next launch.
     */
    private fun watchTogetherPersistence() {
        // One-time removal of the old plaintext room-code file;
        // encrypted mirror below is the only persistence now.
        getApplication<Application>().deleteSharedPreferences("watch_together")
        viewModelScope.launch {
            val stored = store.watchTogetherSession.first()
            if (stored.isNotBlank() &&
                !WatchTogetherSession.active
            ) {
                val plain = Crypto.decrypt(stored)
                val persisted =
                    WatchTogether.decodePersistedSession(plain)
                if (persisted != null) {
                    WatchTogetherSession.restoreSession(persisted)
                } else {
                    store.saveWatchTogetherSession("")
                }
            }
            var lastSaved = ""
            WatchTogetherSession.state.collect { session ->
                val snapshot = WatchTogetherSession.snapshot()
                val encoded = snapshot?.let {
                    WatchTogether.encodePersistedSession(
                        it.copy(savedAtMs = 0L),
                    )
                }.orEmpty()
                // savedAtMs excluded from the change key so
                // chat/member ticks do not rewrite storage.
                if (encoded == lastSaved) return@collect
                lastSaved = encoded
                if (snapshot == null) {
                    // Leave (or a failed join) ends persistence:
                    // no room may resurrect on next launch.
                    store.saveWatchTogetherSession("")
                } else {
                    val encrypted = Crypto.encrypt(
                        WatchTogether.encodePersistedSession(
                            snapshot,
                        ),
                    )
                    if (encrypted != null) {
                        store.saveWatchTogetherSession(encrypted)
                    }
                }
            }
        }
    }

    internal fun cancelTrailerPreloads() {
        val jobs = synchronized(trailerPreloadInFlight) {
            trailerPreloadJobs.values.toList()
        }
        jobs.forEach { it.cancel() }
    }

    init {
        // Current updater UA from the real installed version.
        Updater.noteInstalledVersion(installedVersion())
        Updater.initPersistence(getApplication())
        // Learned lane multipliers survive process death
        // (engine routing batch): restore before any
        // background lane admits work.
        com.neo.novastream.data.PerformanceEngine
            .initLearningPersistence(getApplication())
        watchTogetherPersistence()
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
        // In-app updater: NO init check here (audit item 2).
        // MainActivity.onResume forwards the single auto-check
        // (idle-staged + coalesced) and fires on cold launch
        // too; the old init delay(1500) duplicate raced it and
        // only the 60s de-dupe hid the double GitHub request.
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
        // Ambiguous rating identity: provider detail signals
        // only for visible ambiguous titles, never guessing.
        IdentityMetadata.providerDetail = { item ->
            val profile = _state.value.activeProfile
            if (profile == null ||
                profile.type != ProfileType.XTREAM ||
                item.type == ContentType.LIVE
            ) {
                null
            } else {
                runCatching {
                    when (item.type) {
                        ContentType.VOD -> api().vodInfo(
                            effectiveProfile(profile),
                            passwordFor(profile), item,
                        )
                        ContentType.SERIES -> api().seriesInfo(
                            effectiveProfile(profile),
                            passwordFor(profile), item,
                        ).item
                        ContentType.LIVE -> null
                    }
                }.recoverCatching {
                    val fallback = fallbackProfile(profile)
                        ?: throw it
                    when (item.type) {
                        ContentType.VOD -> api().vodInfo(
                            fallback, passwordFor(profile), item,
                        )
                        ContentType.SERIES -> api().seriesInfo(
                            fallback, passwordFor(profile), item,
                        ).item
                        ContentType.LIVE -> null
                    }
                }.getOrNull()
            }
        }
        // v1.2.188: a deferred auto-refresh never fires by
        // itself mid-session; while browsing it prompts
        // Refresh now / Later, never while playing.
        val listener: (NetSnapshot) -> Unit = { snap ->
            // Event-driven network input for the engine
            // (metered defers trailer warming).
            com.neo.novastream.data.PerformanceEngine
                .noteEnvironment(meteredNetwork = snap.metered)
        }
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
                if (echoAcceptable(q.d, allFavorites, acceptedFavorites)) {
                    allFavorites = q.d
                    acceptedFavorites = q.d
                }
                allHistory = authoritativeHistory(q.e)
                if (echoAcceptable(q.c, globalSettings, acceptedSettings)) {
                    globalSettings = q.c
                    acceptedSettings = q.c
                }
                Diagnostics.setEnabled(globalSettings.diagnosticsEnabled)
                LocaleSupport.apply(globalSettings.appLanguage)
                coreReady = true
                // Art-record provider keys need the active
                // profile before Home snapshot paints.
                // setProfile also evicts other profiles'
                // provider records from memory (#35).
                com.neo.novastream.data.ArtRecordSnapshot
                    .setProfile(q.b)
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
                                homeDiscovery = Discovery.HomeDiscovery(),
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
                            homeDiscovery = Discovery.HomeDiscovery(),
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
                    // Interrupted-but-not-user-paused entries
                    // auto-resume once the catalog lands (see
                    // maybeAutoResumeDownloads); they stay
                    // marked paused in storage until then.
                    pendingAutoResumeIds = DownloadsViewModel
                        .autoResumeEntries(
                            list, activeIds, completedIds,
                        ).map { it.downloadId }.toSet()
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
                maybeAutoResumeDownloads()
                maybeRetryMissingDownloadSubtitles()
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
                if (!echoAcceptable(list, allFavGroups, acceptedFavGroups)) {
                    return@collect
                }
                allFavGroups = list
                acceptedFavGroups = list
                publishViewerState()
            }
        }
        viewModelScope.launch {
            store.hiddenCategories.collect { list ->
                if (!echoAcceptable(
                        list, _state.value.hiddenCategories, acceptedHidden,
                    )
                ) return@collect
                acceptedHidden = list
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
            store.searchHistory.collect { list ->
                if (!echoAcceptable(
                        list, _state.value.searchHistory,
                        acceptedSearchHistory,
                    )
                ) return@collect
                acceptedSearchHistory = list
                _state.update { it.copy(searchHistory = list) }
            }
        }
        viewModelScope.launch {
            store.watched.collect { list ->
                if (!echoAcceptable(list, allWatched, acceptedWatched)) {
                    return@collect
                }
                allWatched = list
                acceptedWatched = list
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
                if (list == allTaste) {
                    acceptedTaste = list
                    return@collect
                }
                if (!echoAcceptable(list, allTaste, acceptedTaste)) {
                    return@collect
                }
                allTaste = list
                acceptedTaste = list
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
            store.reminders.collect { list ->
                if (!echoAcceptable(
                        list, _state.value.reminders, acceptedReminders,
                    )
                ) return@collect
                acceptedReminders = list
                _state.update { it.copy(reminders = list) }
            }
        }
        viewModelScope.launch {
            store.lastLiveKey.collect { key -> _state.update { it.copy(lastLiveKey = key) } }
        }
        viewModelScope.launch {
            // Staged cold start (audit item 2): metadata caches
            // land one by one after Home/posters, not in one
            // delay(900) burst. Ratings + series episodes stay
            // immediate (visible chips / instant episode paint).
            delay(StartupStage.CAST_INDEX_MS)
            com.neo.novastream.data.PerformanceEngine.awaitAdmission(
                com.neo.novastream.data.PerformanceEngine.Lane.METADATA,
                staggerMs = 200L,
            )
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
            delay(StartupStage.PERSON_PHOTOS_MS)
            com.neo.novastream.data.PerformanceEngine.awaitAdmission(
                com.neo.novastream.data.PerformanceEngine.Lane.METADATA,
                staggerMs = 350L,
            )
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
            delay(StartupStage.TMDB_CAST_MS)
            com.neo.novastream.data.PerformanceEngine.awaitAdmission(
                com.neo.novastream.data.PerformanceEngine.Lane.METADATA,
                staggerMs = 500L,
            )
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
            delay(StartupStage.FILMOGRAPHY_MS)
            com.neo.novastream.data.PerformanceEngine.awaitAdmission(
                com.neo.novastream.data.PerformanceEngine.Lane.METADATA,
                staggerMs = 650L,
            )
            val map = metadataRepository.filmography.first()
            filmographyCache = map + filmographyCache
        }
        viewModelScope.launch {
            delay(StartupStage.TRAILER_CACHE_MS)
            com.neo.novastream.data.PerformanceEngine.awaitAdmission(
                com.neo.novastream.data.PerformanceEngine.Lane.METADATA,
                staggerMs = 800L,
            )
            val map = metadataRepository.trailerCache.first()
            trailerCache = map + trailerCache
        }
        ChannelLogos.init(application, emptyMap())
        // Debounced cache persistence (v1.2.57): every rating/logo
        // resolution used to copy + DataStore-write the WHOLE map.
        // Coalesce to one write per burst. Extracted to
        // DebouncedPersist (audit1 #48 / audit2 #36): generation-
        // stamped, mutex-serialized, older save never lands after
        // a newer one. Lazy variant snapshots at write time
        // (5s debounce / 60s max wait, v1.2.123).
        fun debouncedPersist(
            save: suspend (Map<String, String>) -> Unit,
        ): (Map<String, String>) -> Unit {
            val persist = com.neo.novastream.data.DebouncedPersist(
                viewModelScope, debounceMs = 2_000L, save = save,
            )
            return { map -> persist(map) }
        }
        fun debouncedPersistLazy(
            save: suspend () -> Unit,
        ): () -> Unit {
            val persist =
                com.neo.novastream.data.DebouncedPersistLazy(
                    viewModelScope, save = save,
                )
            return { persist() }
        }
        ChannelLogos.persist = debouncedPersistLazy {
            metadataRepository.saveChannelLogos(
                ChannelLogos.resolved.snapshotMap(),
            )
        }
        // Title-card colours load immediately (like
        // ratings) so cached cards paint exact colour
        // first frame on reopen, never neutral->colour.
        com.neo.novastream.data.TitleCardColors.persist =
            debouncedPersistLazy {
                metadataRepository.saveTitleCardColors(
                    com.neo.novastream.data.TitleCardColors
                        .resolved.snapshotMap(),
                )
            }
        viewModelScope.launch {
            com.neo.novastream.data.TitleCardColors.loadCached(
                metadataRepository.titleCardColors.first(),
            )
        }
        ImdbRatings.persist = debouncedPersistLazy {
            kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.IO,
            ) {
                metadataRepository.saveImdbRatings(
                    ImdbRatings.resolved.snapshotMap(),
                )
            }
        }
        viewModelScope.launch {
            delay(StartupStage.CHANNEL_LOGOS_MS)
            com.neo.novastream.data.PerformanceEngine.awaitAdmission(
                com.neo.novastream.data.PerformanceEngine.Lane.METADATA,
                staggerMs = 950L,
            )
            ChannelLogos.loadCached(metadataRepository.channelLogos.first())
        }
        // Rating caches load IMMEDIATELY (v1.2.122): the old 900ms
        // delay meant even cached chips popped in after launch.
        viewModelScope.launch(
            kotlinx.coroutines.Dispatchers.IO,
        ) {
            ImdbRatings.loadCached(metadataRepository.imdbRatings.first())
        }
        TmdbRatings.persist = debouncedPersistLazy {
            kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.IO,
            ) {
                metadataRepository.saveTmdbRatings(
                    TmdbRatings.resolved.snapshotMap(),
                )
            }
        }
        viewModelScope.launch(
            kotlinx.coroutines.Dispatchers.IO,
        ) {
            TmdbRatings.loadCached(metadataRepository.tmdbRatings.first())
        }
        viewModelScope.launch {
            delay(StartupStage.BACKDROP_ART_MS)
            com.neo.novastream.data.PerformanceEngine.awaitAdmission(
                com.neo.novastream.data.PerformanceEngine.Lane.METADATA,
                staggerMs = 1100L,
            )
            // Batch 5/6: the BackdropArt 600-entry cache is
            // retired. Read its persisted map once so the
            // first ArtRecord drain can seed records from it
            // (no art loss), after which it is cleared and
            // never written again.
            legacyBackdropArt =
                metadataRepository.backdropArt.first()
        }
        SkipSegments.persist = debouncedPersist { metadataRepository.saveSkipSegments(it) }
        viewModelScope.launch {
            delay(StartupStage.SKIP_SEGMENTS_MS)
            com.neo.novastream.data.PerformanceEngine.awaitAdmission(
                com.neo.novastream.data.PerformanceEngine.Lane.METADATA,
                staggerMs = 1250L,
            )
            SkipSegments.loadCached(metadataRepository.skipSegments.first())
        }
        com.neo.novastream.data.WikidataFranchise.persist =
            debouncedPersist { metadataRepository.saveFranchiseMembers(it) }
        viewModelScope.launch {
            // Last in the staged cache sequence (was immediate,
            // competing with first Home paint).
            delay(StartupStage.WIKIDATA_MS)
            com.neo.novastream.data.PerformanceEngine.awaitAdmission(
                com.neo.novastream.data.PerformanceEngine.Lane.METADATA,
                staggerMs = 1400L,
            )
            com.neo.novastream.data.WikidataFranchise.loadCached(
                metadataRepository.franchiseMembers.first(),
            )
        }
    }

    /** Persisted personalized rows, re-filtered with current
     *  adult/hidden rules. Viewer must match: taste rows are
     *  personal and another viewer must never paint them. */
    private fun snapshotDiscovery(
        snapshot: HomeSnapshot,
        hideAdult: Boolean,
        hiddenKeys: Set<String>,
        exactCurrent: (List<StreamItem>) -> List<StreamItem> =
            { it },
    ): Discovery.HomeDiscovery {
        if (!snapshotViewerMatches(snapshot)) {
            return Discovery.HomeDiscovery()
        }
        fun clean(
            items: List<DiscoverySnapshotItem>,
        ): List<ExplainedItem> {
            val current = exactCurrent(items.map { it.item })
                .associateBy { "${it.type}_${it.id}" }
            val explained = items.mapNotNull { entry ->
                current["${entry.item.type}_${entry.item.id}"]
                    ?.takeIf {
                        Visibility.isVisible(
                            it, hideAdult, hiddenKeys,
                        )
                    }?.let { ExplainedItem(it, entry.reason) }
            }
            val kept = CatalogQuery.dedupeSeeAll(
                explained.map { it.item },
            ).map { "${it.type}_${it.id}" }.toSet()
            return explained.filter {
                "${it.item.type}_${it.item.id}" in kept
            }
        }
        return Discovery.HomeDiscovery(
            recommendations = clean(
                snapshot.discoveryRecommendations,
            ).filter { explained ->
                // Persisted recommendations predate seed
                // exclusion; reason names its seed.
                val seedName = explained.reason
                    .substringBefore(" ·")
                    .removePrefix("Because you liked ")
                    .removePrefix("Because you watched ")
                seedName == explained.reason.substringBefore(" ·") ||
                    CatalogQuery.visibleTitleKey(
                        explained.item.name,
                    ) != CatalogQuery.visibleTitleKey(seedName)
            },
            personalizedRows = snapshot.discoveryRows.mapNotNull {
                row ->
                // Rows persisted before seed exclusion may
                // contain the seed title itself; never paint
                // it (Mohammed: Because liked Rings showed
                // Rings). Seed name is in the row title.
                val seedName = row.title
                    .removePrefix("Because you liked ")
                    .removePrefix("Because you watched ")
                val seedKey = if (seedName != row.title) {
                    CatalogQuery.visibleTitleKey(seedName)
                } else {
                    ""
                }
                clean(row.items).filter {
                    seedKey.isBlank() ||
                        CatalogQuery.visibleTitleKey(it.item.name) !=
                            seedKey
                }.takeIf { it.size >= 3 }
                    ?.let { row.title to it }
            },
        )
    }

    /** Fresh discovery computed in HomeScreen: publish for
     *  instant return and persist for first-frame paint on
     *  the next launch / after refresh. */
    fun saveHomeDiscovery(computed: Discovery.HomeDiscovery) {
        if (computed.recommendations.isEmpty() &&
            computed.personalizedRows.isEmpty()
        ) {
            return
        }
        val st = _state.value
        if (st.activeProfileId.isBlank()) return
        _state.update { it.copy(homeDiscovery = computed) }
        val snapshot = lastHomeSnapshot?.takeIf {
            it.profileId == st.activeProfileId &&
                snapshotViewerMatches(it)
        } ?: return
        val updated = snapshot.copy(
            discoveryRecommendations = computed.recommendations
                .take(18).map {
                    DiscoverySnapshotItem(it.item, it.reason)
                },
            discoveryRows = computed.personalizedRows.take(4)
                .map { (title, items) ->
                    DiscoverySnapshotRow(
                        title,
                        items.take(18).map {
                            DiscoverySnapshotItem(
                                it.item, it.reason,
                            )
                        },
                    )
                },
        )
        lastHomeSnapshot = updated
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { store.saveHomeSnapshot(updated) }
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
            if (st.homeDiscovery.recommendations.isEmpty() &&
                st.homeDiscovery.personalizedRows.isEmpty() &&
                snapshot.catalogFetchedAt == st.catalog.fetchedAt
            ) {
                val discovery = snapshotDiscovery(
                    snapshot, hideNow, hiddenNow, ::exactCurrent,
                )
                if (discovery.recommendations.isNotEmpty() ||
                    discovery.personalizedRows.isNotEmpty()
                ) {
                    _state.update {
                        it.copy(homeDiscovery = discovery)
                    }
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
                homeDiscovery = snapshotDiscovery(
                    snapshot, hideNow, hiddenNow,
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
    internal suspend fun resolveCurrentItem(item: StreamItem): StreamItem? {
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

    internal suspend fun resolveCurrentContinue(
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
    internal fun api(): XtreamApi =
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
                ProfileType.STALKER -> {
                    // plainPassword carries the MAC from the
                    // editor when unsaved; saved profiles use
                    // the encrypted MAC.
                    val mac = plainPassword.ifBlank {
                        StalkerIntegration.macFor(profile)
                    }
                    val portal = StalkerIntegration.testProfile(
                        profile.server, mac,
                    ) ?: throw StalkerException(
                        "The portal did not accept this MAC address.",
                    )
                    Result.success(
                        TestProfileResult(
                            account = AccountInfo(
                                status = portal.status.ifBlank {
                                    "Active"
                                },
                                expDate = portal.expiryEpochSec,
                            ),
                            userAgentPreset = preset,
                        ),
                    )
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
                // instead of silently wiping it. For a MAG portal
                // the secret is the MAC, stored in stalkerMacEnc.
                val encrypted = Crypto.encrypt(plainPassword)
                when {
                    encrypted == null -> profile
                    profile.type == ProfileType.STALKER ->
                        profile.copy(stalkerMacEnc = encrypted)
                    else -> profile.copy(passwordEnc = encrypted)
                }
            } else profile
            if (toSave.type == ProfileType.STALKER) {
                StalkerIntegration.forgetSession(toSave.id)
            }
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
        StalkerIntegration.forgetSession(id)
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
                    smartCollectionsKey = "",
                    homeDiscovery = Discovery.HomeDiscovery(),
                    itemIndex = emptyMap(),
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
                // Local-only (excluded from Bridge) but NOT empty:
                // passing emptyList() here and saving the result
                // wiped every download entry on profile delete
                // (audit v1.2.226 P0). Other profiles' and legacy
                // unstamped downloads must survive.
                downloads = _downloadsState.value.downloads,
                lastLiveKey = st.lastLiveKey,
                homeSnapshotProfileId = lastHomeSnapshot?.profileId ?: "",
            )
            // Cancel reminder alarms + delete owned download files.
            cleaned.removedReminders.forEach { removeReminderAlarm(it) }
            cleaned.removedDownloads.forEach {
                cancelAndDeleteDownloadFiles(it)
            }
            store.saveProfiles(remaining)
            store.saveFavorites(cleaned.favorites)
            store.saveWatchlist(cleaned.watchlist)
            store.saveWatched(cleaned.watched)
            invalidateContinueHistoryPersist(
                cleaned.continueWatching, cleaned.history,
            )
            withContinuePersistLock {
                store.saveContinueAndHistory(
                    cleaned.continueWatching, cleaned.history,
                )
            }
            store.saveFavGroups(cleaned.groups)
            store.saveHiddenCategories(cleaned.hiddenCategories)
            store.saveReminders(cleaned.reminders)
            metadataRepository.saveCastIndex(cleaned.castIndex)
            downloadsRepository.saveEntries(cleaned.downloads)
            _downloadsState.update {
                it.copy(downloads = cleaned.downloads)
            }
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
            // Audit1 #35: the deleted profile's provider
            // art records leave snapshot + DB too.
            com.neo.novastream.data.ArtRecordResolver
                .evictProfile(getApplication<Application>(), id)
            _metadataState.update {
                it.copy(externalActorTitles = emptyMap())
            }
            synchronized(similarCache) { similarCache.clear() }
            if (st.activeProfileId == id) {
                store.setActiveProfile(remaining.firstOrNull()?.id ?: "")
            }
        }
    }

    internal fun removeReminderAlarm(reminder: EpgReminder) {
        ReminderScheduler.cancel(getApplication<Application>(), reminder)
    }

    internal fun deleteDownloadFiles(entry: DownloadEntry) {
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
        if (entry.downloadId >= 0) {
            val dm = context.getSystemService(
                Context.DOWNLOAD_SERVICE
            ) as DownloadManager
            runCatching { dm.remove(entry.downloadId) }
        } else {
            downloadsRepository.cancel(entry.downloadId)
        }
        // Every owned app-folder variant (Phase 5): finished
        // file, primary + fallback parts/metas, .old/.new.
        // Legacy DM entries clean variants too — a retry may
        // have left in-app parts beside the DM file.
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
        if (dir != null) {
            DownloadStorage.ownedFileNames(entry.fileName).forEach {
                runCatching { java.io.File(dir, it).delete() }
            }
        }
    }

    /**
     * Cancel the writer and WAIT for it to unwind before
     * deleting files (Phase 5): single removal used to cancel
     * without awaiting, so a segment could recreate its .part
     * after deletion (orphan) or keep writing a file the user
     * just removed. Bulk delete already awaited; every removal
     * path goes through here or that same await now.
     */
    internal suspend fun cancelAndDeleteDownloadFiles(
        entry: DownloadEntry,
    ) {
        DownloadRemoval.cancelWriterThenDelete(
            cancelAndAwaitWriter = {
                if (entry.downloadId < 0) {
                    downloadsRepository.cancelAndAwait(
                        listOf(entry.downloadId),
                    )
                }
            },
            deleteFiles = { deleteDownloadFiles(entry) },
        )
    }

    fun switchProfile(id: String) {
        // Parental re-lock (audit v1.2.83): an adult unlock must
        // not carry into another profile's catalog.
        if (id != _state.value.activeProfileId) lockAdult()
        viewModelScope.launch { store.setActiveProfile(id) }
    }

    /** Adult hidden by parental lock OR a restricted viewer. */
    internal fun adultHiddenNow(): Boolean =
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

    internal fun effectiveProfile(profile: Profile): Profile =
        XtreamApi.effectiveProfile(profile, catalogViaBackup(profile))

    internal fun fallbackProfile(profile: Profile): Profile? =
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
    internal fun seriesStampScope(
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
        /**
         * First-load partial (audit F onPartial): sections so
         * far only, fetchedAt == 0. Paints Home/browse early
         * but must never reconcile/purge saved rows, persist
         * a Home snapshot, seed baselines/diff, build indexes
         * or fetch Featured against an incomplete catalog —
         * the full publish that follows does all of that.
         */
        partial: Boolean = false,
    ) {
        val publishSeq = ++catalogPublishSeq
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
                if (!it.isAdult && it.allCategoryIds().any { cat ->
                        "${it.type}_$cat" in adultCats
                    }
                )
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
                // Drop if a newer catalog/profile published
                // while marking ran (Audit2 #4).
                if (publishSeq == catalogPublishSeq &&
                    (profileId == _state.value.activeProfileId ||
                        _state.value.activeProfileId.isBlank() ||
                        profileId == catalogProfileId)
                ) {
                    publishCatalog(
                        marked, profileId, adultMarked = true,
                        catalogRefresh = catalogRefresh,
                        partial = partial,
                    )
                }
            }
            return
        }
        val catalog = rawCatalog
        if (searchIndexCatalog !== catalog) clearSearchIndex()
        catalogProfileId = profileId
        val baselineJob = if (partial) null else
            ensureVisitBaseline(profileId, catalog)
        val hiddenKeys = hiddenKeysNow()
        _state.update { it.copy(catalog = catalog, catalogError = null) }
        // Post-publish settle (v1.2.405): deferred herd waits
        // out a fresh settle window from publish, not from
        // whenever the refresh/loading screen went idle.
        if (!partial) {
            com.neo.novastream.data.BackgroundWorkGate
                .noteCatalogPublished()
        }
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
            val retainedSmart = if (partial) null else
                _state.value.smartCollections
                .takeIf { _state.value.smartCollectionsKey == key && it.isNotEmpty() }
                ?: lastHomeSnapshot?.takeIf {
                    // No exact hideAdult/hiddenKey match: rows are
                    // reconciled + visibility-filtered below, and
                    // the exact gate blanked Home on return after
                    // the background adult re-lock (2026-12-28).
                    it.profileId == profileId &&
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
            val snapshotAtPublish = if (partial) null else
                lastHomeSnapshot?.takeIf {
                // Same no-exact-match rule as cachedHero: the
                // resolver enforces current adult/hidden rules;
                // exact matching emptied Featured on return.
                it.profileId == profileId &&
                    snapshotViewerMatches(it)
            }
            val stateAtPublish = _state.value
            val rawFeatured = if (partial) emptyList() else when {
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
            // Home Phase A on a dedicated 2-thread lane
            // (v1.2.384): derivation and item index run in
            // parallel instead of queueing behind every other
            // Default job (art/colour/index work), and rating
            // caches are plain HashMap snapshots — 98k
            // SnapshotStateMap gets + cache.isEmpty() summing
            // 512 shards per title fed the 5.4s Phase A in
            // Mohammed's diagnostics. Copying <=40k entries
            // once is far cheaper than per-title snapshot reads.
            // Critical section (v1.2.385): while Home derives,
            // art/rating/index background work yields instead
            // of competing for the same cores and landing in
            // scroll frames (home_derived 3.3s diagnostics).
            com.neo.novastream.data.PerformanceEngine.beginCritical()
            val derivedAll = try {
                coroutineScope {
                val homeLane = Dispatchers.Default.limitedParallelism(2)
                val derivedDeferred = async(homeLane) {
                    val t0 = System.nanoTime()
                    // Exact-snapshot short-circuit (v1.2.393):
                    // same catalog generation + same adult/
                    // hidden/viewer rules means the persisted
                    // rows ARE this derivation; rescanning
                    // ~49k titles (visibility + rating key
                    // per title) still cost home_derived
                    // 2.5s in Mohammed's diagnostics while
                    // keepRows discarded the result anyway.
                    val snapExact = snapshotAtPublish?.takeIf {
                        !partial &&
                            it.catalogFetchedAt ==
                                catalog.fetchedAt &&
                            it.hideAdult == hideAdult &&
                            it.hiddenKey ==
                                Visibility.hiddenKey(hiddenKeys) &&
                            it.counts.size == 3 &&
                            it.recentlyAdded.isNotEmpty() &&
                            it.topRated.isNotEmpty()
                    }
                    val raw = if (snapExact != null) {
                        CatalogQuery.HomeDerived(
                            heroItems = snapExact.hero,
                            visibleCounts = Triple(
                                snapExact.counts[0],
                                snapExact.counts[1],
                                snapExact.counts[2],
                            ),
                            recentlyAdded =
                                snapExact.recentlyAdded,
                            topRated = snapExact.topRated,
                            spotlightTitle =
                                snapExact.spotlightTitle,
                            spotlightItems = snapExact.spotlight,
                        )
                    } else CatalogQuery.homeDerived(
                        catalog, hideAdult,
                        java.util.Calendar.getInstance()
                            .get(java.util.Calendar.DAY_OF_YEAR),
                        imdbCache = ImdbRatings.resolved.snapshotMap(),
                        tmdbCache = TmdbRatings.resolved.snapshotMap(),
                        hiddenKeys = hiddenKeys,
                    )
                    com.neo.novastream.data.PerformanceEngine
                        .notePhase(
                            "home_derived",
                            (System.nanoTime() - t0) / 1_000_000,
                        )
                    raw
                }
                val indexDeferred = async(homeLane) {
                    CatalogQuery.itemIndex(catalog)
                }
                withContext(homeLane) {
                val derivedRaw = derivedDeferred.await()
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
                val itemIndex = indexDeferred.await()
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
                }
            } finally {
                com.neo.novastream.data.PerformanceEngine
                    .endCritical()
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
            // Phase-deferral audit (v1.2.381): Phase A derives
            // and publishes the Featured top card + Home rows
            // here; Phase B indexes only start after this
            // publish (buildIndexesAsync below, delay + idle
            // gated), so the top card is never deferred
            // behind index work. Recorded in diagnostics.
            com.neo.novastream.data.PerformanceEngine.notePhase(
                "home_phase_a_top_card",
                (System.nanoTime() - startNs) / 1_000_000,
            )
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
            val keepRows = !partial && snapshot != null &&
                snapshot.catalogFetchedAt == catalog.fetchedAt &&
                st.recentlyAdded.isNotEmpty()
            // Partial: hero comes from this partial catalog's
            // own derivation below, never reconciled rows.
            val displayedFeatured = if (partial) {
                home.heroItems
            } else {
                rec.featured.items
            }
            val displayedFeaturedDay = if (displayedFeatured.isEmpty()) {
                -1
            } else {
                snapshot?.featuredDay ?: -1
            }
            val featuredNeedsRepair = !partial && (
                rec.featured.purged > 0 ||
                    (rec.rawFeaturedCount > 0 &&
                        displayedFeatured.size < 3) ||
                    // Rating floor (Mohammed 2026-12-28): a
                    // cached selection containing a below-6.0 or
                    // unproven-rating title (War of the Worlds
                    // 2.5) rematches today instead of waiting
                    // for tomorrow's rotation.
                    displayedFeatured.any {
                        val rating =
                            CatalogQuery.knownRating(it)
                        rating > 0.0 && rating <
                            com.neo.novastream.data.Featured.MIN_RATING
                    })
            _state.update {
                // Never blank a painted Featured (Mohammed
                // 2026-12-28): a publish whose derivation came
                // back empty (partial first-load, adult re-lock
                // mismatch, repair pending) used to swap the
                // carousel for the blank skeleton for ~1s on
                // return, shifting every row below. Keep the
                // current selection, re-filtered by CURRENT
                // adult/hidden rules, until a real replacement
                // lands. Profile switch clears hero first, so
                // keeping can never leak another profile.
                val keptHero = if (
                    it.heroItems.isNotEmpty() &&
                    it.heroProfileId == profileId &&
                    it.heroItems.all { item ->
                        Visibility.isVisible(
                            item, hideAdult, hiddenKeys,
                        )
                    }
                ) {
                    // Session freeze (Mohammed 2027-01-02):
                    // visible Featured never swaps on
                    // catalog publish/reconcile/repair;
                    // next selection persists for next
                    // launch. Dead copy resolves on tap.
                    it.heroItems
                } else if (displayedFeatured.isEmpty() &&
                    it.heroProfileId == profileId
                ) {
                    it.heroItems.filter { item ->
                        Visibility.isVisible(item, hideAdult, hiddenKeys)
                    }
                } else {
                    displayedFeatured
                }
                // Spotlight title+items are ONE choice
                // (v1.2.316): title and items were picked by
                // separate when-branches, so a partial/keep
                // publish could paint the new category name
                // over the previous category's row (stale
                // spotlight on return).
                val spotlightPair = when {
                    partial ->
                        if (home.spotlightItems.isNotEmpty()) {
                            home.spotlightTitle to
                                home.spotlightItems
                        } else {
                            it.spotlightTitle to
                                it.spotlightItems
                        }
                    keepRows -> when {
                        rec.snapshotSpotlight.isNotEmpty() ->
                            (snapshot?.spotlightTitle
                                ?.takeIf { t -> t.isNotBlank() }
                                ?: it.spotlightTitle) to
                                rec.snapshotSpotlight
                        rec.stateSpotlight.isNotEmpty() ->
                            it.spotlightTitle to
                                rec.stateSpotlight
                        else -> "" to emptyList<StreamItem>()
                    }
                    home.spotlightItems.isEmpty() &&
                        it.spotlightItems.isNotEmpty() ->
                        it.spotlightTitle to rec.stateSpotlight
                    else -> home.spotlightTitle to
                        home.spotlightItems
                }
                it.copy(
                    heroItems = keptHero,
                    heroIsFeatured = if (
                        keptHero === it.heroItems ||
                        displayedFeatured.isEmpty()
                    ) {
                        it.heroIsFeatured && keptHero.isNotEmpty()
                    } else {
                        !partial
                    },
                    heroProfileId = profileId,
                    visibleCounts = home.visibleCounts,
                    homeAccount = catalog.account ?: it.homeAccount,
                    itemIndex = itemIndex,
                    // Empty derivation never blanks a painted Home,
                    // but retained rows are the RECONCILED ones.
                    recentlyAdded = when {
                        // Partial derivation empty (section not
                        // landed yet) never blanks painted rows.
                        partial -> home.recentlyAdded
                            .ifEmpty { it.recentlyAdded }
                        keepRows -> rec.snapshotRecent
                            .ifEmpty { rec.stateRecent }
                        home.recentlyAdded.isEmpty() &&
                            it.recentlyAdded.isNotEmpty() -> rec.stateRecent
                        else -> home.recentlyAdded
                    },
                    topRated = when {
                        partial -> home.topRated
                            .ifEmpty { it.topRated }
                        keepRows -> rec.snapshotTop.ifEmpty { rec.stateTop }
                        home.topRated.isEmpty() &&
                            it.topRated.isNotEmpty() -> rec.stateTop
                        else -> home.topRated
                    },
                    spotlightTitle = spotlightPair.first,
                    spotlightItems = spotlightPair.second,
                    smartCollections = if (partial) {
                        // Keep painted smart rows through a
                        // partial publish; emptying them shifted
                        // Home for a second on restore.
                        it.smartCollections
                    } else {
                        smartCollections
                    },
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
            if (!partial) {
                applyPublishReconcile(
                    catalog, profileId, hideAdult, hiddenKeys, rec,
                )
                // Catalog can re-resolve interrupted downloads now.
                maybeAutoResumeDownloads()
                maybeRetryMissingDownloadSubtitles()
            }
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
                // Paired (v1.2.316): never persist one
                // category's title over another's items.
                spotlightTitle =
                    if (home.spotlightItems.isNotEmpty()) {
                        home.spotlightTitle
                    } else {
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
                discoveryRecommendations =
                    _state.value.homeDiscovery.recommendations
                        .take(18).map {
                            DiscoverySnapshotItem(
                                it.item, it.reason,
                            )
                        }.ifEmpty {
                            snapshot?.discoveryRecommendations
                                ?: emptyList()
                        },
                discoveryRows =
                    _state.value.homeDiscovery.personalizedRows
                        .take(4).map { (title, items) ->
                            DiscoverySnapshotRow(
                                title,
                                items.take(18).map {
                                    DiscoverySnapshotItem(
                                        it.item, it.reason,
                                    )
                                },
                            )
                        }.ifEmpty {
                            snapshot?.discoveryRows ?: emptyList()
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
                partial -> Unit // never persist a partial snapshot
                displayedFeatured.isNotEmpty() -> persistSnapshot(
                    snapshotWith(
                        displayedFeatured, true, displayedFeaturedDay,
                    ),
                )
                featuredNeedsRepair &&
                    displayedFeatured.isNotEmpty() ->
                    persistSnapshot(
                        snapshotWith(
                            displayedFeatured, true,
                            displayedFeaturedDay,
                        ),
                    )
                smartCollections.isNotEmpty() && snapshot != null &&
                    displayedFeatured.isNotEmpty() ->
                    persistSnapshot(
                        snapshotWith(
                            displayedFeatured, true,
                            displayedFeaturedDay,
                        ),
                    )
            }
            // Featured refresh: famous/popular only (TMDB trending+
            // popular matched to his catalog). Full catalog only.
            if (!partial) launch {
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
                    featured.isNotEmpty() &&
                        (featured.size >= 3 || featuredNeedsRepair) -> {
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
                    displayedFeatured.isEmpty() &&
                        home.heroItems.isNotEmpty() -> {
                        // Offline / no match, or cached selection
                        // failed the 6.0 proof: rating hero (itself
                        // 6.0+ only), once only.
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
            if (!partial) buildIndexesAsync(catalog)
            // Deferred catalog work (polish audit): diff, versions
            // index, rating-prefetch plan and similar-warm used to
            // fire in parallel with Home derivation at publish —
            // six full-catalog passes saturating Default exactly
            // when scrolling starts. Now serialized after Home
            // paints, gated on scroll-idle + poster-quiet.
            // Full catalog only: diff/baseline/smart/rating work
            // against a partial would seed wrong state.
            if (!partial) launch {
                var effectiveSmart = smartCollections
                suspend fun buildSmartIfNeeded() {
                    if (effectiveSmart.isEmpty()) {
                        effectiveSmart =
                            com.neo.novastream.data.PerformanceEngine
                                .withLease(
                                    com.neo.novastream.data
                                        .PerformanceEngine.Lane.CATALOG,
                                    label = "smart-collections",
                                ) {
                                    withContext(Dispatchers.Default) { SmartCollections.build(
                                            catalog, hideAdult,
                                            hiddenKeys,
                                            alreadyShown =
                                                SmartCollections
                                                    .shownCounts(
                                                        listOf(
                                                            home.recentlyAdded,
                                                            home.topRated,
                                                            home.spotlightItems,
                                                        )
                                                    ),
                                        ).mapNotNull { row ->
                                            val items =
                                                if (tasteHiddenKeys
                                                        .isEmpty()
                                                ) {
                                                    row.items
                                                } else {
                                                    row.items.filter {
                                                        Taste.itemKey(it) !in
                                                            tasteHiddenKeys
                                                    }
                                                }
                                            if (items.isEmpty()) null
                                            else SmartCollections
                                                .Collection(
                                                    row.title, items,
                                                )
                                        }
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
                    // Followed-actor alerts (B My List Badge):
                    // genuinely-new titles only (diff newTitleKeys
                    // = identity unknown to the baseline, so
                    // re-uploads/remaps/copies never alert),
                    // matched against followed cast off-main.
                    val detectedAlerts = if (
                        profileId == stateAtPublish.activeProfileId &&
                        mergedDiff.newTitleKeys.isNotEmpty()
                    ) {
                        val followed = MediumLater.decodeFollowed(
                            stateAtPublish.settings.followedActors,
                        )
                        if (followed.isEmpty()) emptyList() else {
                            val newItems = (catalog.vod +
                                catalog.series).filter {
                                Taste.itemKey(it) in
                                    mergedDiff.newTitleKeys
                            }
                            MediumLater.detectFollowedAlerts(
                                profileId, followed, newItems,
                                stateAtPublish.settings
                                    .followedActorAlerts,
                                System.currentTimeMillis(),
                                hideAdult, hiddenKeys,
                            )
                        }
                    } else emptyList()
                    Triple(mergedDiff, stampUpdate.baseline,
                        detectedAlerts)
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
                if (deferred.third.isNotEmpty() &&
                    _state.value.activeProfileId == profileId
                ) {
                    updateSettings {
                        it.copy(
                            followedActorAlerts =
                                MediumLater.mergeFollowedAlerts(
                                    it.followedActorAlerts,
                                    deferred.third,
                                ),
                        )
                    }
                }
                // Versions index is warmth, not badge
                // correctness: defer behind idle + serialize
                // on the CATALOG lease (v1.2.405 herd fix).
                // Retained versions keep painting meanwhile.
                awaitBackgroundIdle()
                val versions =
                    com.neo.novastream.data.PerformanceEngine
                        .withLease(
                            com.neo.novastream.data
                                .PerformanceEngine.Lane.CATALOG,
                            label = "versions-index",
                        ) {
                            withContext(Dispatchers.Default) { Discovery.versionsByItemKey(catalog) }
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
                    val plan =
                        com.neo.novastream.data.PerformanceEngine
                            .withLease(
                                com.neo.novastream.data
                                    .PerformanceEngine.Lane.CATALOG,
                                label = "rating-plan",
                            ) {
                                withContext(Dispatchers.Default) { RatingPrefetch.plan(
                            priority = priority,
                            vod = catalog.vod,
                            series = catalog.series,
                                        visible = {
                                            Visibility.isVisible(
                                                it, hideAdult,
                                                hiddenKeys,
                                            )
                                        },
                                    )
                                }
                            }
                    if (_state.value.catalog === catalog) {
                        RatingPrefetch.enqueue(
                            plan,
                            profileId = profileId,
                            replace = true,
                        )
                    }
                    // Canonical Art Record resolver: priority
                    // = Featured/Home rows, then Continue/My
                    // List resolved to their exact catalog
                    // copies, then catalog order. Same idle +
                    // Data-saver gates as rating prefetch; the
                    // unified IdentityMetadata fetch fills
                    // both queues from one fetch per identity.
                    val artPlan =
                        com.neo.novastream.data.PerformanceEngine
                            .withLease(
                                com.neo.novastream.data
                                    .PerformanceEngine.Lane.CATALOG,
                                label = "art-plan",
                            ) {
                                withContext(Dispatchers.Default) { val wanted = HashSet<String>()
                        allContinue.filter {
                            it.profileId == profileId &&
                                it.itemId.isNotBlank()
                        }.forEach {
                            wanted += "${it.type}_${it.itemId}"
                        }
                        allFavorites.filter {
                            it.profileId == profileId &&
                                it.itemId.isNotBlank()
                        }.forEach {
                            wanted += "${it.type}_${it.itemId}"
                        }
                        val saved = if (wanted.isEmpty()) {
                            emptyList()
                        } else {
                            (catalog.vod + catalog.series).filter {
                                "${it.type}_${it.id}" in wanted
                            }
                        }
                                    com.neo.novastream.data.ArtRecords
                                        .plan(
                                            priority = priority + saved,
                                            vod = catalog.vod,
                                            series = catalog.series,
                                            profileId = profileId,
                                        )
                                }
                            }
                    if (_state.value.catalog === catalog) {
                        val legacy = legacyBackdropArt
                        legacyBackdropArt = emptyMap()
                        com.neo.novastream.data.ArtRecordResolver
                            .enqueue(
                                getApplication<Application>(),
                                profileId,
                                artPlan,
                                legacyArt = legacy,
                                onLegacySeeded = {
                                    viewModelScope.launch(
                                        Dispatchers.IO,
                                    ) {
                                        metadataRepository
                                            .saveBackdropArt(
                                                emptyMap(),
                                            )
                                    }
                                },
                            )
                    }
                    // Cold-scroll poster prewarm (v1.2.221):
                    // first Movies/Series screenfuls decode
                    // into Coil memory cache while idle, so
                    // the first scroll after opening does not
                    // pay decode+JIT on entering cards. Gated
                    // on the same idle/scroll gate; enqueue
                    // only, never blocks a frame.
                    // Poster prewarm is browse-order now
                    // (Screens/ArtPrefetch, batch 6/6): the old
                    // raw-catalog-order prewarmFirstPosters here
                    // warmed titles the grid may never show
                    // first (sort/dedupe/hidden), so it is gone.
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

    /**
     * Phase B — people/title/search indexes, built after Home has
     * painted, chunked with yields so they never starve the UI or the
     * first frame. Actor pages/search work (slower) before these land;
     * they publish atomically when ready.
     */
    private fun buildIndexesAsync(catalog: Catalog) {
        indexJob?.cancel()
        indexJob = viewModelScope.launch {
            // Phase B stays deferred behind the Phase A top
            // card publish + idle (v1.2.381 audit).
            com.neo.novastream.data.PerformanceEngine.notePhase(
                "home_phase_b_indexes_deferred", 250L,
            )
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
            // Each index pass holds the CATALOG lease
            // (v1.2.405): indexes serialize against smart/
            // rating/art/versions passes instead of all
            // landing parallel right after a refresh.
            com.neo.novastream.data.PerformanceEngine.withLease(
                com.neo.novastream.data.PerformanceEngine.Lane.CATALOG,
                label = "cast-index",
                watchdogMs = 180_000L,
            ) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        if (!castDb.isBuiltFor(
                                profileId, catalog.fetchedAt,
                            )
                        ) {
                            castDb.build(profileId, catalog)
                        }
                    }
                }
            }
            awaitBackgroundIdle()
            val title =
                com.neo.novastream.data.PerformanceEngine.withLease(
                    com.neo.novastream.data.PerformanceEngine
                        .Lane.CATALOG,
                    label = "title-index",
                ) {
                    withContext(Dispatchers.Default) { CatalogQuery.buildTitleIndex(catalog) }
                }
            awaitBackgroundIdle()
            val search =
                com.neo.novastream.data.PerformanceEngine.withLease(
                    com.neo.novastream.data.PerformanceEngine
                        .Lane.CATALOG,
                    label = "search-index",
                ) {
                    withContext(Dispatchers.Default) { CatalogQuery.buildSearchIndex(catalog) }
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
    internal fun refreshDerived() {
        val catalog = _state.value.catalog ?: return
        // Filter retained rows by CURRENT visibility instead
        // of blanking Home while recomputation runs: newly
        // hidden/adult titles still never flash, but return
        // paints Featured + rows on the first frame
        // (Mohammed 2026-12-28: blank/gone ~2s).
        val hideAdult = adultHiddenNow()
        val hiddenKeys = hiddenKeysNow()
        fun List<StreamItem>.visibleNow() = filter {
            Visibility.isVisible(it, hideAdult, hiddenKeys)
        }
        _state.update { state ->
            val hero = state.heroItems.visibleNow()
            // Retain the diff, visibility-filtered
            // (v1.2.316): blanking it here made the NEW
            // row + badges flicker out until the deferred
            // publish pass restored them. Counts recount
            // from retained row items; the deferred pass
            // replaces all of it.
            val retainedDiffItems =
                state.catalogDiff.items.visibleNow()
            val retainedDiff = state.catalogDiff.copy(
                items = retainedDiffItems,
                newTitleCount = retainedDiffItems.count { item ->
                    Taste.itemKey(item) in
                        state.catalogDiff.newTitleKeys
                },
                updatedSeriesCount =
                    retainedDiffItems.count { item ->
                        val k = Taste.itemKey(item)
                        k in state.catalogDiff
                            .newEpisodeSeriesKeys &&
                            k !in state.catalogDiff.newTitleKeys
                    },
                suppressedBadgeKeys =
                    if (refreshTapAckProfileId ==
                        _state.value.activeProfileId
                    ) {
                        Discovery.refreshTapSuppressedKeys(
                            refreshTapAck, catalog,
                        )
                    } else {
                        state.catalogDiff.suppressedBadgeKeys
                    },
            )
            state.copy(
                heroItems = hero,
                heroIsFeatured = state.heroIsFeatured && hero.isNotEmpty(),
                recentlyAdded = state.recentlyAdded.visibleNow(),
                topRated = state.topRated.visibleNow(),
                spotlightItems = state.spotlightItems.visibleNow(),
                smartCollections = state.smartCollections.mapNotNull { row ->
                    val items = row.items.visibleNow()
                    if (items.isEmpty()) null else row.copy(items = items)
                },
                catalogDiff = retainedDiff,
            )
        }
        _metadataState.update { it.copy(externalActorTitles = emptyMap()) }
        synchronized(similarCache) { similarCache.clear() }
        publishCatalog(catalog)
    }


    /** In-flight update download, so "Later" can cancel it. */
    internal var updateDownloadJob: Job? = null
    internal var catalogRefreshPromptDeferredUntilMs: Long = 0L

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

    internal fun loadCatalog(
        profile: Profile,
        manualRefresh: Boolean = false,
        profileEdited: Boolean = false,
        background: Boolean = false,
        /** Batch D: this fetch is automatic (due-check / deferred),
         *  so metered Data saver may defer it. First loads (no
         *  cache), manual refresh and profile edits never defer. */
        autoRefresh: Boolean = false,
    ) {
        if (manualRefresh || profileEdited) {
            // Explicit tap/edit: urgent exemption, counted
            // in CATALOG diagnostics, never admission-gated
            // or delayed (engine routing batch).
            com.neo.novastream.data.PerformanceEngine
                .noteUrgent(
                    com.neo.novastream.data
                        .PerformanceEngine.Lane.CATALOG,
                )
        }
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
            // Engine routing (CatalogRouting): automatic/
            // background refresh with a usable cache
            // painting waits for CATALOG admission (scroll/
            // player/critical/degraded) before starting —
            // through the one admission door.
            // Manual/profile-edit already counted urgent at
            // entry; a no-cache first load is the loading
            // screen itself, counted urgent here and never
            // gated. The fetch below already runs inside
            // beginCritical(), kept as-is.
            when (CatalogRouting.decide(
                manualRefresh = manualRefresh,
                profileEdited = profileEdited,
                autoRefresh = autoRefresh,
                hasCache = cached != null,
            )) {
                CatalogRouting.Decision.AWAIT_ADMISSION -> {
                    // No registration held across this wait:
                    // a legitimate long admission wait would
                    // read as stale routed work in the
                    // heartbeat audit. awaitAdmission is the
                    // routing; beginCritical bounds the herd
                    // during the fetch itself.
                    com.neo.novastream.data.PerformanceEngine
                        .awaitAdmission(
                            com.neo.novastream.data
                                .PerformanceEngine.Lane.CATALOG,
                            staggerMs = 300L,
                        )
                    if (!isCurrent()) return@launch
                }
                CatalogRouting.Decision.URGENT_FIRST_LOAD ->
                    com.neo.novastream.data.PerformanceEngine
                        .noteUrgent(
                            com.neo.novastream.data
                                .PerformanceEngine.Lane.CATALOG,
                        )
                CatalogRouting.Decision.URGENT_MANUAL -> Unit
            }
            _catalogLoadState.value = CatalogLoadState(loadStep = "account")
            val loadingScreen = CatalogRouting.showLoadingScreen(
                manualRefresh = manualRefresh,
                profileEdited = profileEdited,
                background = background,
                hasCache = cached != null,
                homePainting = _state.value.catalog != null ||
                    _state.value.heroItems.isNotEmpty(),
            )
            _state.update {
                it.copy(
                    catalogLoading = true,
                    showLoadingScreen = loadingScreen,
                    catalogUpdating = !loadingScreen,
                    serverNotice = null,
                    // Keep old indexes alive until replacements swap
                    // in at publish (polish audit): clearing them made
                    // Home/search/actor rows recompute degraded, then
                    // again when indexes returned.
                    derivedReady = it.derivedReady &&
                        (it.heroItems.isNotEmpty() || it.recentlyAdded.isNotEmpty()),
                )
            }
            // Live percentages (v1.2.385): every unit has a
            // denominator from the start — header total,
            // previous exact wire total ("wire2:"), previous
            // catalog item count (streaming JSON count), or
            // previous decompressed total ("decomp:" / legacy
            // unprefixed keys). v1.2.384 excluded chunked
            // unknown-total units from the denominator, so
            // finished sections pinned the bar at 99% for
            // the whole Series download (Mohammed screenshot).
            val persistedBytes = runCatching {
                catalogRepository.catalogSectionBytes(profile.id)
            }.getOrDefault(emptyMap())
            val previousTotals = persistedBytes.entries
                .filter { it.key.startsWith("wire2:") }
                .associate { it.key.removePrefix("wire2:") to it.value }
            val previousDecompressed = persistedBytes.entries
                .filter { !it.key.startsWith("wire2:") }
                .associate {
                    it.key.removePrefix("decomp:") to it.value
                }
            val previousCounts = cached?.let { c ->
                mapOf(
                    "liveCats" to c.liveCategories.size.toLong(),
                    "live" to c.live.size.toLong(),
                    "vodCats" to c.vodCategories.size.toLong(),
                    "vod" to c.vod.size.toLong(),
                    "seriesCats" to c.seriesCategories.size.toLong(),
                    "series" to c.series.size.toLong(),
                )
            } ?: emptyMap()
            val bytePlan = CatalogProgress.BytePlan(
                CatalogProgress.Previous(
                    wireTotals = previousTotals,
                    decompressedTotals = previousDecompressed,
                    itemCounts = previousCounts,
                )
            )
            // Honest percents (Phase 7): -1 = unknown
            // total (first-ever chunked load), rendered
            // indeterminate. Normal refresh (previous
            // signals) publishes exactly as before.
            fun overallShown(): Int =
                if (bytePlan.overallKnown()) {
                    bytePlan.percent()
                } else {
                    -1
                }
            val shownPercent =
                java.util.concurrent.ConcurrentHashMap<String, Int>()
            val sectionBytes =
                java.util.concurrent.ConcurrentHashMap<String, Long>()
            val sectionDecompressed =
                java.util.concurrent.ConcurrentHashMap<String, Long>()
            val pendingCounts =
                java.util.concurrent.ConcurrentHashMap<String, Int>()
            // Progress callback throttle (v1.2.388): byte /
            // item / decompressed signals are cumulative, so
            // skipping intermediate ones loses nothing; the
            // next signal carries the full count. Publishing
            // at ~25Hz instead of per-chunk keeps BytePlan
            // recompute + loading-screen recomposition off
            // the download's critical path. Completion
            // (onProgress) is never throttled.
            val lastProgressPublishMs =
                java.util.concurrent.ConcurrentHashMap<String, Long>()
            fun progressThrottled(step: String): Boolean {
                val now = System.currentTimeMillis()
                val last = lastProgressPublishMs[step] ?: 0L
                if (now - last < 40L) return true
                lastProgressPublishMs[step] = now
                return false
            }
            fun sectionOf(step: String): String? = when (step) {
                "live", "liveCats" -> "live"
                "vod", "vodCats", "enrichVod" -> "vod"
                "series", "seriesCats", "enrichSeries" -> "series"
                else -> null
            }
            val onProgress: (String, Int) -> Unit = progress@{ step, count ->
                if (!isCurrent()) return@progress
                // Download unit finished: record its exact
                // wire bytes so overall/section denominators
                // become actuals, not previous totals.
                if (step in listOf(
                        "liveCats", "vodCats", "seriesCats",
                        "live", "vod", "series",
                    ) && count >= 0
                ) {
                    bytePlan.complete(step, sectionBytes[step] ?: 0L)
                }
                val overall = overallShown()
                when {
                    step == "vod" || step == "series" -> {
                        // Streams downloaded; enrich still runs
                        // before this section is done. Row holds
                        // at 99, count lands after enrich.
                        pendingCounts[step] = count
                        shownPercent[step] =
                            if (bytePlan.sectionKnown(step)) {
                                99
                            } else {
                                -1
                            }
                        _catalogLoadState.update { st ->
                            st.copy(
                                loadStep = if (step == "vod") {
                                    "enrichVod"
                                } else {
                                    "enrichSeries"
                                },
                                loadVodPercent = if (step == "vod") {
                                    shownPercent[step] ?: -1
                                } else {
                                    st.loadVodPercent
                                },
                                loadSeriesPercent =
                                    if (step == "series") {
                                        shownPercent[step] ?: -1
                                    } else {
                                        st.loadSeriesPercent
                                    },
                                loadOverallPercent = overall,
                            )
                        }
                    }
                    step == "enrichVod" || step == "enrichSeries" -> {
                        if (count < 0) {
                            _catalogLoadState.update {
                                it.copy(
                                    loadStep = step,
                                    loadOverallPercent = overall,
                                )
                            }
                        } else {
                            val section = sectionOf(step)!!
                            shownPercent[section] = 100
                            _catalogLoadState.update { st ->
                                st.copy(
                                    loadStep = if (section == "vod") {
                                        "series"
                                    } else {
                                        "done"
                                    },
                                    loadedVodCount = if (section == "vod") {
                                        pendingCounts[section] ?: count
                                    } else {
                                        st.loadedVodCount
                                    },
                                    loadedSeriesCount =
                                        if (section == "series") {
                                            pendingCounts[section] ?: count
                                        } else {
                                            st.loadedSeriesCount
                                        },
                                    loadVodPercent = if (section == "vod") {
                                        100
                                    } else {
                                        st.loadVodPercent
                                    },
                                    loadSeriesPercent =
                                        if (section == "series") {
                                            100
                                        } else {
                                            st.loadSeriesPercent
                                        },
                                    loadOverallPercent = overall,
                                )
                            }
                        }
                    }
                    step == "live" -> {
                        shownPercent[step] = 100
                        // Movies categories may already be
                        // prefetched: publish their real share
                        // the moment Movies becomes active.
                        if (bytePlan.sectionKnown("vod")) {
                            shownPercent["vod"] =
                                bytePlan.sectionPercent("vod")
                        }
                        _catalogLoadState.update { st ->
                            st.copy(
                                loadStep = "vod",
                                loadedLiveCount = count,
                                loadLivePercent = 100,
                                loadVodPercent = shownPercent["vod"]
                                    ?: st.loadVodPercent,
                                loadOverallPercent = overall,
                            )
                        }
                    }
                    else -> _catalogLoadState.update { st ->
                        // Prefetched next-section categories
                        // finish in the background; they must
                        // not steal the active row/step. Their
                        // bytes still count in overall.
                        if (CatalogProgress.isFutureSection(
                                step, st.loadStep,
                            )
                        ) {
                            st.copy(loadOverallPercent = overall)
                        } else {
                            st.copy(
                                loadStep = step,
                                loadOverallPercent = overall,
                            )
                        }
                    }
                }
            }
            val onBytes: (String, Long, Long) -> Unit =
                bytes@{ step, received, total ->
                    if (!isCurrent()) return@bytes
                    // Enrich reports items processed/total; it
                    // is not download bytes and never moves the
                    // byte bar. Row already holds at 99.
                    if (step == "enrichVod" || step == "enrichSeries") {
                        return@bytes
                    }
                    if (progressThrottled(step)) return@bytes
                    bytePlan.update(step, received, total)
                    val overall = overallShown()
                    val section = sectionOf(step)
                    var changed = false
                    if (section != null &&
                        bytePlan.sectionKnown(section) &&
                        !CatalogProgress.isFutureSection(
                            section,
                            _catalogLoadState.value.loadStep,
                        )
                    ) {
                        val percent = bytePlan.sectionPercent(section)
                        val prev = shownPercent[section] ?: -1
                        // Background refresh: 5% steps only.
                        val stepOk = !background || percent >= 99 ||
                            percent - prev >= 5
                        if (percent > prev && stepOk) {
                            shownPercent[section] = percent
                            changed = true
                        }
                    } else if (step == "all" &&
                        (total > 0 ||
                            (previousTotals["all"] ?: 0L) > 0)
                    ) {
                        // M3U: one download, exact bytes/total.
                        // Unknown total + no previous: stay
                        // indeterminate (-1), no fake 0%.
                        val percent = CatalogProgress.percent(
                            received, total,
                            previousTotals["all"] ?: 0L,
                        )
                        for (section2 in listOf("live", "vod", "series")) {
                            if (percent > (shownPercent[section2] ?: 0)) {
                                shownPercent[section2] = percent
                                changed = true
                            }
                        }
                    }
                    if (changed || overall !=
                        _catalogLoadState.value.loadOverallPercent
                    ) {
                        _catalogLoadState.update { st ->
                            st.copy(
                                loadStep = section?.takeUnless {
                                    CatalogProgress.isFutureSection(
                                        it, st.loadStep,
                                    )
                                } ?: st.loadStep,
                                loadLivePercent = shownPercent["live"]
                                    ?: st.loadLivePercent,
                                loadVodPercent = shownPercent["vod"]
                                    ?: st.loadVodPercent,
                                loadSeriesPercent = shownPercent["series"]
                                    ?: st.loadSeriesPercent,
                                loadOverallPercent = overall,
                            )
                        }
                    }
                }
            // Shared section/overall publish for byte, item
            // and decompressed progress signals.
            fun publishSectionPercent(section: String, overall: Int) {
                if (CatalogProgress.isFutureSection(
                        section, _catalogLoadState.value.loadStep,
                    )
                ) {
                    // Prefetch bytes/items count toward the
                    // honest overall bar only; the row stays
                    // Waiting until its sequential turn.
                    if (overall !=
                        _catalogLoadState.value.loadOverallPercent
                    ) {
                        _catalogLoadState.update {
                            it.copy(loadOverallPercent = overall)
                        }
                    }
                    return
                }
                val percent =
                    if (bytePlan.sectionKnown(section)) {
                        bytePlan.sectionPercent(section)
                    } else {
                        -1
                    }
                val prev = shownPercent[section] ?: -1
                val stepOk = !background || percent >= 99 ||
                    percent - prev >= 5
                var changed = false
                if (percent > prev && stepOk) {
                    shownPercent[section] = percent
                    changed = true
                }
                if (changed || overall !=
                    _catalogLoadState.value.loadOverallPercent
                ) {
                    _catalogLoadState.update { st ->
                        st.copy(
                            loadStep = section,
                            loadLivePercent = shownPercent["live"]
                                ?: st.loadLivePercent,
                            loadVodPercent = shownPercent["vod"]
                                ?: st.loadVodPercent,
                            loadSeriesPercent = shownPercent["series"]
                                ?: st.loadSeriesPercent,
                            loadOverallPercent = overall,
                        )
                    }
                }
            }
            val onItems: (String, Int) -> Unit = items@{ step, count ->
                if (!isCurrent()) return@items
                if (progressThrottled(step + "|items")) return@items
                bytePlan.updateItems(step, count.toLong())
                sectionOf(step)?.let {
                    publishSectionPercent(it, overallShown())
                }
            }
            val onDecompressed: (String, Long) -> Unit =
                decomp@{ step, bytes ->
                    if (!isCurrent()) return@decomp
                    if (progressThrottled(step + "|decomp")) {
                        return@decomp
                    }
                    bytePlan.updateDecompressed(step, bytes)
                    sectionOf(step)?.let {
                        publishSectionPercent(it, overallShown())
                    }
                }
            val onWarning: (String) -> Unit = { message ->
                if (isCurrent()) {
                    _catalogLoadState.update {
                        it.copy(loadWarning = message)
                    }
                    _state.update { it.copy(serverNotice = message) }
                }
            }
            // First-load incremental publish (audit F): with no
            // usable cache, Live (then Movies) paint as soon as
            // their section lands instead of the loading screen
            // holding for Series. XtreamApi already gates
            // onPartial to previous == null/empty; the partial
            // publish path never reconciles/persists (see
            // publishCatalog partial), and the full catalog
            // publish below replaces it atomically. A refresh
            // with a cache never partial-publishes.
            val onPartial: (Catalog) -> Unit = partial@{ partialCatalog ->
                if (!isCurrent() ||
                    _state.value.activeProfileId != profile.id ||
                    !XtreamApi.shouldPublishPartial(cached)
                ) {
                    return@partial
                }
                if (partialCatalog.live.isEmpty() &&
                    partialCatalog.vod.isEmpty() &&
                    partialCatalog.series.isEmpty()
                ) {
                    return@partial
                }
                publishCatalog(
                    partialCatalog, profile.id, partial = true,
                )
                // Browse what landed; the updating pill (not the
                // full loading screen) covers the rest.
                _state.update {
                    it.copy(
                        showLoadingScreen = false,
                        catalogUpdating = true,
                    )
                }
            }
            suspend fun fetch(p: Profile): Catalog = when (p.type) {
                ProfileType.XTREAM -> api().fetchCatalog(
                    p, passwordFor(p),
                    previous = cached,
                    onProgress = onProgress,
                    onBytes = onBytes,
                    onItems = onItems,
                    onDecompressed = onDecompressed,
                    onSectionBytes = { step, bytes -> sectionBytes[step] = bytes },
                    onSectionDecompressed = { step, bytes ->
                        sectionDecompressed[step] = bytes
                    },
                    onWarning = onWarning,
                    onPartial = onPartial,
                )
                ProfileType.M3U -> api().fetchM3u(p.m3uUrl) { received, total ->
                    sectionBytes["all"] = received
                    onBytes("all", received, total)
                }.also { c ->
                    listOf(
                        "account", "liveCats", "vodCats",
                        "seriesCats", "enrichVod", "enrichSeries",
                    ).forEach { onProgress(it, 0) }
                    onProgress("live", c.live.size)
                    onProgress("vod", c.vod.size)
                    onProgress("series", c.series.size)
                }
                ProfileType.STALKER ->
                    StalkerIntegration.fetchCatalog(p).also { c ->
                        listOf(
                            "account", "liveCats", "vodCats",
                            "seriesCats", "enrichVod", "enrichSeries",
                        ).forEach { onProgress(it, 0) }
                        onProgress("live", c.live.size)
                        onProgress("vod", c.vod.size)
                        onProgress("series", c.series.size)
                    }
            }
            // Critical section: refresh download/parse holds
            // background herds so percentages climb on a
            // quiet device and scroll stays smooth after.
            com.neo.novastream.data.PerformanceEngine.beginCritical()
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
                    catalogRepository.saveCatalogSectionBytes(
                        profile.id,
                        sectionBytes.entries.associate {
                            "wire2:${it.key}" to it.value
                        } + sectionDecompressed.entries.associate {
                            "decomp:${it.key}" to it.value
                        },
                    )
                }
                if (isCurrent() && _state.value.activeProfileId == profile.id) {
                    // Publish first; encoding/writing a 60k-title
                    // cache delayed the visible result (audit).
                    _catalogLoadState.update {
                        it.copy(
                            loadStep = "publish",
                            loadOverallPercent = overallShown(),
                        )
                    }
                    publishCatalog(
                        fresh, profile.id, catalogRefresh = true,
                    )
                    // Verified swap: publishCatalog may adult-mark
                    // off-main and publish a copy, so identity is
                    // not proof. Wait for the live state to carry
                    // this generation with exact section counts.
                    var liveCatalog = _state.value.catalog
                    var waitedMs = 0L
                    while (isCurrent() && waitedMs < 15_000L &&
                        !(liveCatalog != null &&
                            liveCatalog.fetchedAt == fresh.fetchedAt &&
                            liveCatalog.live.size == fresh.live.size &&
                            liveCatalog.vod.size == fresh.vod.size &&
                            liveCatalog.series.size == fresh.series.size)
                    ) {
                        delay(50)
                        waitedMs += 50
                        liveCatalog = _state.value.catalog
                    }
                    val swapVerified = liveCatalog != null &&
                        liveCatalog.fetchedAt == fresh.fetchedAt &&
                        liveCatalog.live.size == fresh.live.size &&
                        liveCatalog.vod.size == fresh.vod.size &&
                        liveCatalog.series.size == fresh.series.size
                    if (swapVerified) {
                        _catalogLoadState.update {
                            it.copy(
                                loadStep = "prepare",
                                loadOverallPercent = bytePlan.percent(),
                            )
                        }
                    } else {
                        onWarning(
                            "Refresh downloaded, but the new catalog " +
                                "could not be verified as live."
                        )
                    }
                    // Prepared-index exit gate (v1.2.379): a
                    // foreground manual refresh stays on the
                    // refresh screen until Movies+Series default
                    // lists are verified-prepared for the new
                    // catalog, so returning to Movies is instant
                    // with no "Loading titles…" state. Background
                    // refresh never blocks browsing (stale paint
                    // covers it). Foreground refresh does not
                    // exit until both lists verify.
                    var prepareVerified = background
                    if (!background && swapVerified) {
                        // The gate retries until both lists are
                        // verified for the live catalog object:
                        // a prewarm snapshot paint adopted by
                        // the gate, a generation race with the
                        // adult-marked copy, or a cancelled
                        // shared compute used to fail the gate
                        // once and refresh exited anyway with a
                        // warning banner on Home. No warning
                        // sentence exists anymore; refresh
                        // simply stays until the lists are
                        // ready (or this load is superseded).
                        while (isCurrent() && !prepareVerified) {
                            val latest = _state.value.catalog
                                ?.takeIf {
                                    it.fetchedAt == fresh.fetchedAt &&
                                        it.live.size == fresh.live.size &&
                                        it.vod.size == fresh.vod.size &&
                                        it.series.size ==
                                        fresh.series.size
                                }
                            if (latest == null) {
                                delay(100)
                                continue
                            }
                            BrowseResultCache.evictStale(latest)
                            val st = _state.value
                            val tasteHidden = st.tasteByKey.entries
                                .filter {
                                    it.value ==
                                        com.neo.novastream.data.TasteSignal.HIDDEN
                                }
                                .map { it.key }.toSet()
                            val hideAdult = adultHiddenNow()
                            val hiddenKeys = hiddenKeysNow()
                            try {
                                coroutineScope {
                                    listOf(
                                        ContentType.VOD,
                                        ContentType.SERIES,
                                    ).map { type ->
                                        async(Dispatchers.Default) {
                                            val sort = sortFor(type)
                                            val prepared =
                                                prepareDefaultBrowse(
                                                    vm = this@AppViewModel,
                                                    catalog = latest,
                                                    type = type,
                                                    profileId = profile.id,
                                                    viewerId =
                                                        st.activeViewerId,
                                                    sort = sort,
                                                    hideAdult = hideAdult,
                                                    hiddenKeys = hiddenKeys,
                                                    hiddenCategoryIds =
                                                        st.hiddenCategories
                                                            .filter {
                                                                it.profileId ==
                                                                    profile.id &&
                                                                    it.type ==
                                                                    type
                                                            }
                                                            .map {
                                                                it.categoryId
                                                            }.toSet(),
                                                    tasteHiddenKeys =
                                                        tasteHidden,
                                                    priority = 10,
                                                    forceCompute = true,
                                                )
                                            val source = if (
                                                type == ContentType.VOD
                                            ) {
                                                latest.vod
                                            } else {
                                                latest.series
                                            }
                                            val sourceIds = source.mapTo(
                                                HashSet()
                                            ) { it.id }
                                            val idsOk = prepared.items
                                                .all { it.id in sourceIds }
                                            val verifiedOk =
                                                isDefaultBrowseVerified(
                                                    catalog = latest,
                                                    type = type,
                                                    profileId = profile.id,
                                                    viewerId =
                                                        st.activeViewerId,
                                                    sort = sort,
                                                    hideAdult = hideAdult,
                                                    hiddenKeys = hiddenKeys,
                                                    tasteHiddenKeys =
                                                        tasteHidden,
                                                )
                                            if (!idsOk || !verifiedOk) {
                                                invalidateDefaultBrowse(
                                                    type = type,
                                                    profileId = profile.id,
                                                    viewerId =
                                                        st.activeViewerId,
                                                    sort = sort,
                                                    hideAdult = hideAdult,
                                                    hiddenKeys = hiddenKeys,
                                                    tasteHiddenKeys =
                                                        tasteHidden,
                                                )
                                                error(
                                                    "prepared list not " +
                                                        "verified yet"
                                                )
                                            }
                                            _catalogLoadState.update {
                                                it.copy(
                                                    loadStep = "prepare",
                                                    loadOverallPercent =
                                                        bytePlan.percent(),
                                                )
                                            }
                                        }
                                    }.forEach { it.await() }
                                }
                                prepareVerified = true
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                // Not ready yet: stay on the
                                // refresh screen and retry the
                                // verified prepare. No banner.
                                delay(300)
                            }
                        }
                    }
                    if (swapVerified && prepareVerified) {
                        _catalogLoadState.update {
                            it.copy(
                                loadStep = "done",
                                loadOverallPercent =
                                    bytePlan.verified(),
                            )
                        }
                        // Let Mohammed actually see honest 100%
                        // before the refresh screen leaves.
                        if (!background) delay(350)
                    }
                    if (!isCurrent()) return@launch
                    _catalogLoadState.update { it.copy(loadStep = "") }
                    _state.update {
                        it.copy(catalogLoading = false, showLoadingScreen = false, catalogUpdating = false)
                    }
                    // Settle runs from refresh EXIT (v1.2.405),
                    // so the deferred herd cannot release into
                    // the first scroll/tap after returning.
                    com.neo.novastream.data.BackgroundWorkGate
                        .noteCatalogPublished()
                    viewModelScope.launch(Dispatchers.IO) {
                        delay(2_000)
                        // Encoding/writing the 60k-title cache
                        // is warmth: wait for idle+settle so it
                        // never competes with first scroll.
                        com.neo.novastream.data.BackgroundWorkGate
                            .awaitIdleStrict(staggerMs = 2_000L)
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
            } finally {
                com.neo.novastream.data.PerformanceEngine
                    .endCritical()
            }
        }
    }

    // ---- Detail / EPG (suspend, called from UI) ----

    internal val castIndexMutex = Mutex()
    internal val photoFetchInFlight = java.util.Collections.synchronizedSet(HashSet<String>())
    // v1.2.318: dwell-attempted series keys this session;
    // back-return must not re-dwell same screenful (failed
    // fetches have no cache entry to dedupe against).
    internal val dwellAttempted =
        java.util.Collections.synchronizedSet(HashSet<String>())

    // Coalesced person-photo persistence (v1.2.133 stutter fix):
    // cast photos resolve one by one during title entry and each
    // used to DataStore-write the WHOLE photo map immediately.
    // One write 2s after the burst settles instead.
    internal var personPhotosSaveJob: kotlinx.coroutines.Job? = null
    // Batched person-photo STATE updates (v1.2.135): each photo
    // landing used to copy the whole map + update UiState, which
    // recomposed the entire detail screen (whole-state collect)
    // once per cast member during entry/scroll. Flush at most
    // every 300ms as one update; photos still appear promptly.
    internal val pendingPersonPhotos = HashMap<String, String>()

    internal val tmdbCastInFlight =
        java.util.Collections.synchronizedSet(HashSet<String>())

    internal val filmographyInFlight =
        java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * Ranked official-trailer candidates for a title, cached choice
     * first. Search/ranking in TrailerSearch; never leaves the app.
     */
    internal val trailerPreloadInFlight = mutableSetOf<String>()
    internal val trailerPreloadJobs = mutableMapOf<String, Job>()

    // ---- Instant detail (v1.2.34): description must not say
    // "Loading" for 2s. Catalog items carry no plot (memory), so
    // fetched details are cached in-memory (LRU) and prefetched
    // when a card is pressed / stays visible. Reopening a title,
    // or opening a prefetched one, shows the plot instantly.
    internal val detailCache = object : LinkedHashMap<String, StreamItem>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, StreamItem>) = size > 200
    }
    internal val seriesCache = object : LinkedHashMap<String, SeriesDetail>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, SeriesDetail>) = size > 100
    }
    // When each cached series detail was fetched (v1.2.133):
    // persisted episodes paint instantly on reopen/relaunch and
    // refresh in the background once older than the TTL, so Play
    // is coloured and tappable from the first frame instead of
    // grey until the panel answers.
    internal val seriesCacheAt = HashMap<String, Long>()
    // Last open/access per cached series (v1.2.134): the persisted
    // 40 are chosen by access, not fetch time, so dwell-prefetch
    // of a screenful cannot evict the series he actually opens.
    internal val seriesCacheAccessAt = HashMap<String, Long>()
    internal val SERIES_DETAIL_TTL_MS = 6L * 60 * 60 * 1000
    // Latest listener only: reopening a title replaces the stale
    // screen callback instead of accumulating leaked listeners.
    internal val seriesDetailListeners =
        HashMap<String, (SeriesDetail) -> Unit>()
    internal var seriesCacheSaveJob: kotlinx.coroutines.Job? = null
    internal val seriesEncodedCache =
        HashMap<String, Pair<SeriesDetail, String>>()

    internal var lastCatalogBrowsedMarkMs = 0L
    @Volatile internal var lastCatalogBrowsedScope: String? = null
    @Volatile internal var lastCatalogBrowsedSecs: Long = 0L
    @Volatile internal var lastCatalogBrowsedCatalogFetchedAt: Long = 0L
    internal val browsedSinceRefreshScopes =
        java.util.Collections.synchronizedSet(HashSet<String>())
    @Volatile internal var cachedStampBaselineScope: String? = null
    @Volatile internal var cachedStampBaseline:
        Discovery.SeriesStampBaseline? = null
    /** Refresh-tap NEW acknowledgement (v1.2.178): key -> stamp
     *  at tap. Session suppression survives derivedJob
     *  cancellation/republish and primary<->backup scope change;
     *  a stamp moving forward in the refresh earns fresh. */
    @Volatile private var refreshTapAckProfileId: String = ""
    @Volatile private var refreshTapAck: Map<String, Long> =
        emptyMap()

    internal val detailInFlight = mutableSetOf<String>()

    // In-flight detail fetches shared by press-prefetch and the
    // detail screen (audit v1.2.83): opening a title whose plot
    // was already loading used to start a SECOND request and wait
    // for that one, so the description popped in late even though
    // the preload was nearly done. The shared fetch runs in
    // viewModelScope: leaving the screen doesn't cancel it, it
    // lands in the cache for the next open.
    internal val vodDetailInFlight = mutableMapOf<String, Deferred<StreamItem>>()
    internal val seriesDetailInFlight =
        mutableMapOf<String, Deferred<Result<SeriesDetail>>>()

    // ---- More Like This (v1.2.52, revived Batch C): nothing runs
    // until a title opens (or idle warm): Discovery.similarExplained
    // on Default — fast matcher first, honest fallbacks so the row
    // never sits empty, taste signals applied, reason per title.
    // Result LRU-cached; no index, no network, no queue.
    internal val similarCache =
        object : LinkedHashMap<String, List<ExplainedItem>>(64, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, List<ExplainedItem>>,
            ) = size > 100
        }

    // ---- Franchise row (v1.2.143): complete same-franchise
    // titles from the whole catalog, not just the similar list.
    // One prefiltered off-main pass (MediumLater.franchiseTitles),
    // LRU-cached per catalog/profile/viewer so reopening a title
    // paints the row instantly.
    internal val franchiseCache =
        object : LinkedHashMap<String, List<StreamItem>>(64, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, List<StreamItem>>,
            ) = size > 100
        }

    internal val epgCache = mutableMapOf<String, EpgCacheEntry>()
    internal val epgSemaphore = Semaphore(3)
    internal val m3uGuideMutex = Mutex()
    internal var m3uGuideCache:
        Triple<String, Long, Map<String, List<EpgProgram>>>? = null
    internal var m3uGuideInFlight:
        Pair<String, Deferred<Map<String, List<EpgProgram>>>>? = null
    internal var visibleLiveCache: Pair<String, List<StreamItem>>? = null

    internal val downloadIdCounter = java.util.concurrent.atomic.AtomicLong(0)

    internal val pinMutex = Mutex()

}

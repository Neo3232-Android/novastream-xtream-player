package com.neo.novastream.ui

import android.app.Application
import android.app.AlarmManager
import android.app.DownloadManager
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.neo.novastream.data.AccountInfo
import com.neo.novastream.data.AdultFilter
import com.neo.novastream.data.AppSettings
import com.neo.novastream.data.BackupMerge
import com.neo.novastream.data.Catalog
import com.neo.novastream.data.ContinueItem
import com.neo.novastream.data.ContentType
import com.neo.novastream.data.CastIndexEntry
import com.neo.novastream.data.CastIndexDb
import com.neo.novastream.data.CatalogProgress
import com.neo.novastream.data.CatalogQuery
import com.neo.novastream.data.ChannelLogos
import com.neo.novastream.data.HistoryItem
import com.neo.novastream.data.HomeSnapshot
import com.neo.novastream.data.ImdbRatings
import com.neo.novastream.data.RatingPrefetch
import com.neo.novastream.data.TmdbRatings
import com.neo.novastream.data.Crypto
import com.neo.novastream.data.DownloadEntry
import com.neo.novastream.data.Episode
import com.neo.novastream.data.EpisodeTitles
import com.neo.novastream.data.EpgProgram
import com.neo.novastream.data.FavItem
import com.neo.novastream.data.ReminderReceiver
import com.neo.novastream.data.EpgReminder
import com.neo.novastream.data.FilmographyCacheEntry
import com.neo.novastream.data.HiddenCategory
import com.neo.novastream.data.FavGroup
import com.neo.novastream.data.JsonUtil
import com.neo.novastream.data.LoginDiagnostics
import com.neo.novastream.data.MediaDownloadService
import com.neo.novastream.data.MediaDownloads
import com.neo.novastream.data.PersonPhoto
import com.neo.novastream.data.PinSecurity
import com.neo.novastream.data.ProfileCleanup
import com.neo.novastream.data.Visibility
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
import com.neo.novastream.data.CastMember
import com.neo.novastream.data.StreamItem
import com.neo.novastream.data.TrailerCandidate
import com.neo.novastream.data.ReleaseInfo
import com.neo.novastream.data.TrailerSearch
import com.neo.novastream.data.Updater
import com.neo.novastream.data.WatchTogether
import com.neo.novastream.data.DownloadGroups
import com.neo.novastream.data.XtreamApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.util.UUID

data class TestProfileResult(
    val account: AccountInfo?,
    val viaBackup: Boolean = false,
    val userAgentPreset: String = "",
    val primaryErrorMessage: String? = null,
)

data class UiState(
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String = "",
    val settings: AppSettings = AppSettings(),
    val catalog: Catalog? = null,
    val catalogLoading: Boolean = false,
    val catalogError: String? = null,
    val favorites: List<FavItem> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
    val continueWatching: List<ContinueItem> = emptyList(),
    val downloads: List<DownloadEntry> = emptyList(),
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
    val loadStep: String = "",
    val loadedLiveCount: Int = -1,
    val loadedVodCount: Int = -1,
    val loadedSeriesCount: Int = -1,
    /** Per-section download percent 0..100 (v1.2.60). */
    val loadLivePercent: Int = 0,
    val loadVodPercent: Int = 0,
    val loadSeriesPercent: Int = 0,
    val catalogUpdating: Boolean = false,
    val pendingAutoRefresh: Boolean = false,
    val castIndex: List<CastIndexEntry> = emptyList(),
    /** Inverted actor/director index, built off-main per catalog load. */
    val peopleIndex: CatalogQuery.PeopleIndex? = null,
    /** personKey -> Wikipedia/Wikidata photo URL (cached misses prefixed "!"). */
    val personPhotos: Map<String, String> = emptyMap(),
    /** itemKey -> TMDB cast with photos (one request per title). */
    val tmdbCast: Map<String, List<CastMember>> = emptyMap(),
    /** Catalog title index for instant filmography matching, off-main. */
    val titleIndex: CatalogQuery.TitleIndex? = null,
    /** personKey -> cached external filmography credits. */
    val filmographyCache: Map<String, FilmographyCacheEntry> = emptyMap(),
    /** personKey -> catalog titles matched from external filmography. */
    val externalActorTitles: Map<String, List<StreamItem>> = emptyMap(),
    /** personKeys whose external filmography is currently loading. */
    val filmographyLoading: Set<String> = emptySet(),
    /** "titleKey|year" -> chosen trailer "videoId|title|channel". */
    val trailerCache: Map<String, String> = emptyMap(),
    // ---- In-app updater ----
    /** All releases newer than installed, newest first (skipped included). */
    val availableUpdates: List<ReleaseInfo> = emptyList(),
    val showUpdateDialog: Boolean = false,
    val updateChecking: Boolean = false,
    /** Download progress 0..100, -1 = not downloading / unknown. */
    val updateProgress: Int = -1,
    val updateStatus: String = "",
) {
    val updateAvailable: Boolean get() = availableUpdates.isNotEmpty()
    val activeProfile: Profile? get() = profiles.firstOrNull { it.id == activeProfileId }
}

@Serializable
private data class BackupData(
    val app: String = "Streamora",
    val version: Int = 1,
    val profiles: List<Profile> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val favorites: List<FavItem> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val store = Store(application)
    private val castDb by lazy { CastIndexDb(application) }
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var loadedProfileId: String = ""
    /** Per-section sort chosen this session; fresh launch uses defaults. */
    private val sessionSorts = mutableMapOf<ContentType, SortMode>()

    fun sortFor(type: ContentType): SortMode =
        sessionSorts[type] ?: CatalogQuery.defaultSortFor(type)

    fun setSessionSort(type: ContentType, mode: SortMode) {
        sessionSorts[type] = mode
    }
    /** Profile whose catalog is currently published in state. */
    private var catalogProfileId: String = ""
    private var catalogJob: Job? = null
    /** Generation guard: stale loads never touch state/cache again. */
    private val catalogLoadGuard = CatalogQuery.CatalogLoadGuard()
    private var catalogLoadProfileId: String = ""
    private var derivedJob: Job? = null
    private var featuredCache: Pair<Int, List<Featured.PopularTitle>>? = null
    private var indexJob: Job? = null
    private var lastHomeSnapshot: HomeSnapshot? = null
    private var cachedApi: Pair<String, XtreamApi>? = null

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
                _state.update {
                    it.copy(
                        profiles = q.a,
                        activeProfileId = q.b,
                        settings = q.c,
                        favorites = q.d,
                        watchlist = q.d,
                        favoriteKeys = q.d.asSequence()
                            .filter { it.profileId == q.b }
                            .map { "${it.type}_${it.itemId}" }
                            .toSet(),
                        history = q.e,
                        watchlistKeys = q.d.asSequence()
                            .filter { w -> w.profileId == q.b }
                            .map { w -> "${w.type}_${w.itemId}" }.toSet(),
                        watchedKeys = it.watched.asSequence()
                            .filter { w -> w.profileId == q.b }
                            .map { w -> "${w.type}_${w.itemId}" }.toSet(),
                        ready = true,
                    )
                }
                tryApplyHomeSnapshot()
                val active = q.a.firstOrNull { it.id == q.b }
                if (active != null && active.id != loadedProfileId) {
                    val switching = loadedProfileId.isNotEmpty()
                    loadedProfileId = active.id
                    if (switching) {
                        // Never show/play previous profile's catalog.
                        _state.update {
                            it.copy(
                                catalog = null, catalogError = null,
                                heroItems = emptyList(), recentlyAdded = emptyList(),
                                topRated = emptyList(), spotlightItems = emptyList(), spotlightTitle = "",
                                smartCollections = emptyList(), smartCollectionsKey = "",
                                itemIndex = emptyMap(), titleIndex = null,
                            )
                        }
                    }
                    loadCatalog(active)
                } else if (active == null) {
                    loadedProfileId = ""
                    catalogLoadGuard.invalidate()
                    catalogJob?.cancel()
                    _state.update {
                        it.copy(
                            catalog = null, catalogError = null,
                            catalogLoading = false, showLoadingScreen = false,
                            catalogUpdating = false, loadStep = "",
                            smartCollections = emptyList(),
                            smartCollectionsKey = "",
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            store.continueWatching.collect { list ->
                _state.update { it.copy(continueWatching = list) }
            }
        }
        viewModelScope.launch {
            store.downloads.collect { list ->
                _state.update { it.copy(downloads = list) }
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
                            "${it.profileId}|${it.type}_${it.itemId}"
                        }.toSet()
                        val missing = list.filter {
                            "${it.profileId}|${it.type}_${it.itemId}" !in favKeys
                        }
                        if (missing.isNotEmpty()) store.saveFavorites(favs + missing)
                        store.saveWatchlist(emptyList())
                    }
                }
        }
        viewModelScope.launch {
            store.favGroups.collect { list -> _state.update { it.copy(favGroups = list) } }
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
                _state.update { st ->
                    st.copy(
                        watched = list,
                        watchedKeys = list.asSequence()
                            .filter { it.profileId == st.activeProfileId }
                            .map { "${it.type}_${it.itemId}" }.toSet(),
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
            val list = store.castIndex.first()
            // Merge under the same mutex recordCastIndex uses:
            // a record landing before this load must not be
            // overwritten, and persisted entries must not be lost.
            castIndexMutex.withLock {
                val current = _state.value.castIndex
                val merged = if (current.isEmpty()) list
                else withContext(Dispatchers.Default) {
                    CatalogQuery.mergeCastIndex(list, current)
                }
                _state.update { it.copy(castIndex = merged) }
            }
        }
        viewModelScope.launch {
            delay(900)
            // One-shot: resolvePersonPhoto/loadTmdbCast own state
            // after this; collecting overwrote newer photos with
            // the just-saved map and recomposed the whole UI.
            val map = store.personPhotos.first()
            _state.update {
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
            val map = store.seriesDetailCache.first()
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
            val map = store.tmdbCast.first()
            val decoded = withContext(Dispatchers.Default) {
                map.mapValues { (_, raw) ->
                    runCatching {
                        JsonUtil.json.decodeFromString(
                            kotlinx.serialization.builtins.ListSerializer(CastMember.serializer()), raw,
                        )
                    }.getOrDefault(emptyList())
                }.filterValues { it.isNotEmpty() }
            }
            _state.update { it.copy(tmdbCast = decoded + it.tmdbCast) }
        }
        viewModelScope.launch {
            delay(900)
            val map = store.filmography.first()
            _state.update { it.copy(filmographyCache = map + it.filmographyCache) }
        }
        viewModelScope.launch {
            delay(900)
            val map = store.trailerCache.first()
            _state.update { it.copy(trailerCache = map + it.trailerCache) }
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
        ChannelLogos.persist = debouncedPersist { store.saveChannelLogos(it) }
        ImdbRatings.persist = debouncedPersistLazy {
            store.saveImdbRatings(ImdbRatings.resolved.toMap())
        }
        viewModelScope.launch {
            delay(900)
            ChannelLogos.loadCached(store.channelLogos.first())
        }
        // Rating caches load IMMEDIATELY (v1.2.122): the old 900ms
        // delay meant even cached chips popped in after launch.
        viewModelScope.launch {
            // One-shot: collecting re-decoded the 20k-entry map
            // and re-iterated it on Main after every persist.
            ImdbRatings.loadCached(store.imdbRatings.first())
        }
        TmdbRatings.persist = debouncedPersistLazy {
            store.saveTmdbRatings(TmdbRatings.resolved.toMap())
        }
        viewModelScope.launch {
            TmdbRatings.loadCached(store.tmdbRatings.first())
        }
        com.neo.novastream.data.BackdropArt.persist =
            debouncedPersist { store.saveBackdropArt(it) }
        viewModelScope.launch {
            delay(900)
            // One-shot: collecting forever re-decoded the whole map
            // on every DataStore emission (any pref change).
            com.neo.novastream.data.BackdropArt.loadCached(
                store.backdropArt.first()
            )
        }
        SkipSegments.persist = debouncedPersist { store.saveSkipSegments(it) }
        viewModelScope.launch {
            delay(900)
            SkipSegments.loadCached(store.skipSegments.first())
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
        if (snapshot.profileId.isBlank() ||
            snapshot.profileId != st.activeProfileId ||
            snapshot.hideAdult != adultHiddenNow() ||
            snapshot.hiddenKey != Visibility.hiddenKey(hiddenKeysNow())
        ) {
            return
        }
        // Cached Featured paints instantly, even if stale/day-old and
        // even if the catalog already published (v1.2.10: previously
        // a catalog!=null gate here plus a catalog-gated hero slot in
        // the UI hid the cached Featured for seconds on open).
        val cachedHero = Featured.cachedHero(
            snapshot, st.activeProfileId, adultHiddenNow(), hiddenKeysNow(),
        )
        if (st.catalog != null) {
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
                                    row.items.filter {
                                        Visibility.isVisible(
                                            it, snapshot.hideAdult, hiddenKeysNow(),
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
            if (st.heroItems.isEmpty() && cachedHero.isNotEmpty()) {
                _state.update {
                    it.copy(
                        heroItems = cachedHero,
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
        Log.d("StreamoraPerf", "home snapshot applied (pre-catalog paint)")
        // Rows persisted by older versions can hold quality-copy
        // dupes (Breaking Bad + 4K in Top Rated) and one title
        // repeated across rows; clean before first paint (v1.2.125).
        val snapRecent = CatalogQuery.dedupeByTitle(
            snapshot.recentlyAdded.filter {
                Visibility.isVisible(it, snapshot.hideAdult, hiddenKeysNow())
            }
        )
        val snapTop = CatalogQuery.dedupeByTitle(
            snapshot.topRated.filter {
                Visibility.isVisible(it, snapshot.hideAdult, hiddenKeysNow())
            }
        )
        val snapSpot = CatalogQuery.dedupeByTitle(
            snapshot.spotlight.filter {
                Visibility.isVisible(it, snapshot.hideAdult, hiddenKeysNow())
            }
        )
        val snapSmart = SmartCollections.limitRepeats(
            snapshot.smartCollections.map { row ->
                SmartCollections.Collection(
                    row.title,
                    row.items.filter {
                        Visibility.isVisible(
                            it, snapshot.hideAdult, hiddenKeysNow(),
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
        "$profileId|$fetchedAt|$hideAdult|${Visibility.hiddenKey(hiddenKeysNow())}"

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

    /** One shared client (connection pool) per user-agent, not one per call. */
    private fun api(): XtreamApi {
        val ua = _state.value.settings.effectiveUserAgent()
        val cached = cachedApi
        if (cached != null && cached.first == ua) return cached.second
        return XtreamApi(ua).also { cachedApi = ua to it }
    }

    private fun apiForPreset(preset: String): XtreamApi =
        XtreamApi(_state.value.settings.copy(userAgentPreset = preset).effectiveUserAgent())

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
            catalogLoadGuard.invalidate()
            catalogJob?.cancel()
        }
        if (_state.value.activeProfileId == id) {
            _state.update {
                it.copy(
                    catalog = null, catalogError = null,
                    catalogLoading = false, showLoadingScreen = false,
                    catalogUpdating = false, loadStep = "",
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
            val cleaned = ProfileCleanup.clean(
                profileId = id,
                favorites = st.favorites,
                watchlist = st.watchlist,
                watched = st.watched,
                history = st.history,
                continueWatching = st.continueWatching,
                groups = st.favGroups,
                hiddenCategories = st.hiddenCategories,
                reminders = st.reminders,
                castIndex = st.castIndex,
                downloads = st.downloads,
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
            store.saveHistory(cleaned.history)
            store.saveContinue(cleaned.continueWatching)
            store.saveFavGroups(cleaned.groups)
            store.saveHiddenCategories(cleaned.hiddenCategories)
            store.saveReminders(cleaned.reminders)
            store.saveCastIndex(cleaned.castIndex)
            store.saveDownloads(cleaned.downloads)
            if (cleaned.lastLiveKey != st.lastLiveKey) {
                store.setLastLiveKey(cleaned.lastLiveKey)
            }
            if (cleaned.clearHomeSnapshot) {
                lastHomeSnapshot = null
                store.saveHomeSnapshot(HomeSnapshot())
            }
            store.deleteCatalogCache(id)
            runCatching { castDb.deleteProfile(id) }
            _state.update {
                it.copy(
                    externalActorTitles = emptyMap(),
                )
            }
            synchronized(similarCache) { similarCache.clear() }
            if (st.activeProfileId == id) {
                store.setActiveProfile(remaining.firstOrNull()?.id ?: "")
            }
        }
    }

    private fun removeReminderAlarm(reminder: EpgReminder) {
        val context = getApplication<Application>()
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context, reminder.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        runCatching { alarm.cancel(pending) }
    }

    private fun deleteDownloadFiles(entry: DownloadEntry) {
        val context = getApplication<Application>()
        if (entry.downloadId < 0) {
            MediaDownloads.cancel(entry.downloadId)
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

    private fun adultHiddenNow(): Boolean =
        _state.value.settings.parentalEnabled && !_state.value.adultUnlocked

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
    private fun publishCatalog(
        rawCatalog: Catalog,
        profileId: String = catalogProfileId,
        adultMarked: Boolean = false,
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
                publishCatalog(marked, profileId, adultMarked = true)
            }
            return
        }
        val catalog = rawCatalog
        catalogProfileId = profileId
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
                        it.catalogFetchedAt == catalog.fetchedAt &&
                        it.smartCollections.isNotEmpty()
                }?.smartCollections?.map { row ->
                    SmartCollections.Collection(row.title, row.items)
                }
            val (home, itemIndex, smartCollections) =
                withContext(Dispatchers.Default) {
                val derived = CatalogQuery.homeDerived(
                    catalog, hideAdult,
                    java.util.Calendar.getInstance()
                        .get(java.util.Calendar.DAY_OF_YEAR),
                    imdbCache = ImdbRatings.resolved.toMap(),
                    tmdbCache = TmdbRatings.resolved.toMap(),
                    hiddenKeys = hiddenKeys,
                )
                Triple(
                    derived,
                    CatalogQuery.itemIndex(catalog),
                    // Precompute with the other Home rows during catalog
                    // load; reuse retained/disk rows for same catalog.
                    // Repeat cap counts the main rows too, so a title
                    // already in Recently Added + Top Rated does not
                    // also fill every smart row (v1.2.125).
                    retainedSmart?.let { rows ->
                        SmartCollections.limitRepeats(
                            rows,
                            SmartCollections.shownCounts(
                                listOf(
                                    derived.recentlyAdded, derived.topRated,
                                    derived.spotlightItems,
                                )
                            ),
                        )
                    } ?: SmartCollections.build(
                        catalog, hideAdult, hiddenKeys,
                        alreadyShown = SmartCollections.shownCounts(
                            listOf(
                                derived.recentlyAdded, derived.topRated,
                                derived.spotlightItems,
                            )
                        ),
                    ),
                )
            }
            Log.d(
                "StreamoraPerf",
                "home derived in ${(System.nanoTime() - startNs) / 1_000_000}ms " +
                    "(${catalog.live.size}/${catalog.vod.size}/${catalog.series.size})",
            )
            if (_state.value.catalog !== catalog) return@launch
            // ---- Home stability (v1.2.9) ----
            // Mohammed: Home changed 3 times — snapshot rows, then old
            // rating hero, then TMDB Featured. Now Home paints ONCE:
            //  * Rows: if the snapshot already painted rows for this
            //    exact catalog, keep them (no visible reshuffle).
            //  * Hero: a displayed Featured selection NEVER swaps
            //    mid-session. Background refresh only seeds the
            //    persisted snapshot for the NEXT launch. With no cached
            //    Featured, the slot stays a reserved skeleton until
            //    TMDB answers, then swaps in ONCE (crossfade); the
            //    rating hero is only a one-time offline fallback.
            val snapshot = lastHomeSnapshot?.takeIf {
                it.profileId == profileId && it.hideAdult == hideAdult &&
                    it.hiddenKey == Visibility.hiddenKey(hiddenKeys)
            }
            val st = _state.value
            val keepRows = snapshot != null &&
                snapshot.catalogFetchedAt == catalog.fetchedAt &&
                st.recentlyAdded.isNotEmpty()
            val displayedFeatured = when {
                st.heroIsFeatured && st.heroProfileId == profileId &&
                    st.heroItems.isNotEmpty() -> st.heroItems
                else -> Featured.cachedHero(snapshot, profileId, hideAdult, hiddenKeys)
            }
            val displayedFeaturedDay = when {
                displayedFeatured.isEmpty() -> -1
                snapshot?.heroIsFeatured == true &&
                    displayedFeatured === snapshot.hero ->
                    snapshot.featuredDay
                else -> snapshot?.featuredDay ?: -1
            }
            _state.update {
                it.copy(
                    heroItems = displayedFeatured,
                    heroIsFeatured = displayedFeatured.isNotEmpty(),
                    heroProfileId = profileId,
                    visibleCounts = home.visibleCounts,
                    homeAccount = catalog.account ?: it.homeAccount,
                    itemIndex = itemIndex,
                    recentlyAdded = if (keepRows) it.recentlyAdded
                        else home.recentlyAdded,
                    topRated = if (keepRows) it.topRated
                        else home.topRated,
                    spotlightTitle = if (keepRows) it.spotlightTitle
                        else home.spotlightTitle,
                    spotlightItems = if (keepRows) it.spotlightItems
                        else home.spotlightItems,
                    smartCollections = smartCollections,
                    smartCollectionsKey = key,
                    derivedReady = true,
                )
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
                hero = hero,
                recentlyAdded = home.recentlyAdded,
                topRated = home.topRated,
                spotlightTitle = home.spotlightTitle,
                spotlight = home.spotlightItems,
                smartCollections = smartCollections.map { row ->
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
            // Persist rows + displayed Featured for instant stable
            // paint on next launch. NEVER persist an empty hero here:
            // if the snapshot flow simply hasn't emitted yet, that
            // would overwrite the cached Featured on disk with
            // nothing and the next open would sit empty (v1.2.10).
            // Rows/hero persist when Featured/fallback resolves below.
            if (displayedFeatured.isEmpty() && smartCollections.isNotEmpty() &&
                lastHomeSnapshot != null
            ) {
                // Persist smart rows for instant next launch without
                // touching a cached Featured hero.
                val prev = lastHomeSnapshot
                store.saveHomeSnapshot(
                    snapshotWith(
                        prev?.hero ?: emptyList(),
                        prev?.heroIsFeatured ?: false,
                        prev?.featuredDay ?: -1,
                    )
                )
            }
            if (displayedFeatured.isNotEmpty()) {
                store.saveHomeSnapshot(
                    snapshotWith(
                        displayedFeatured,
                        true,
                        displayedFeaturedDay,
                    )
                )
            }
            // Featured refresh: famous/popular only (TMDB trending+
            // popular matched to his catalog).
            launch {
                val day = java.util.Calendar.getInstance()
                    .get(java.util.Calendar.DAY_OF_YEAR)
                // Today's Featured already on screen: nothing to do.
                if (displayedFeatured.isNotEmpty() &&
                    displayedFeaturedDay == day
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
                        store.saveHomeSnapshot(
                            snapshotWith(featured, true, day)
                        )
                        if (displayedFeatured.isEmpty()) {
                            // No cache: swap in ONCE (UI crossfades).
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
                        _state.update {
                            it.copy(
                                heroItems = home.heroItems,
                                heroIsFeatured = false,
                                heroProfileId = profileId,
                            )
                        }
                        // Don't overwrite a possibly-unread cached
                        // Featured with the rating fallback.
                        if (lastHomeSnapshot != null &&
                            Featured.cachedHero(
                                lastHomeSnapshot, profileId, hideAdult,
                                hiddenKeys,
                            ).isEmpty()
                        ) {
                            store.saveHomeSnapshot(
                                snapshotWith(home.heroItems, false, -1)
                            )
                        }
                    }
                    // Else keep displayed Featured; retry next launch.
                }
            }
            // Rating prefetch (v1.2.122): Home rows first, then
            // most-recent catalog titles, so poster chips are
            // already cached when Mohammed scrolls to them
            // instead of loading on the poster. Background,
            // deduped, capped per session; visible posters win.
            launch {
                val priority = displayedFeatured + home.recentlyAdded +
                    home.topRated + home.spotlightItems +
                    smartCollections.flatMap { it.items }
                val plan = withContext(Dispatchers.Default) {
                    RatingPrefetch.plan(
                        priority = priority,
                        vod = catalog.vod,
                        series = catalog.series,
                        visible = {
                            Visibility.isVisible(it, hideAdult, hiddenKeys)
                        },
                    )
                }
                if (_state.value.catalog === catalog) {
                    RatingPrefetch.enqueue(plan)
                }
            }
            buildIndexesAsync(catalog)
            // Idle warm (v1.2.83): precompute More Like This for
            // Home-visible titles so first entry is instant, not
            // deferred. Bounded, sequential, off-main, yields
            // between titles; cancelled with derivedJob.
            launch {
                delay(1_500)
                val warm = (home.heroItems + home.recentlyAdded +
                    smartCollections.flatMap { it.items.take(4) })
                    .distinctBy { "${it.type}_${it.id}" }
                    .take(30)
                for (warmItem in warm) {
                    if (_state.value.catalog !== catalog) break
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
            delay(250)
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
            val title = withContext(Dispatchers.Default) {
                CatalogQuery.buildTitleIndex(catalog)
            }
            if (_state.value.catalog !== catalog) return@launch
            _state.update { it.copy(titleIndex = title) }
            Log.d(
                "StreamoraPerf",
                "cast-db+title indexes in " +
                    "${(System.nanoTime() - startNs) / 1_000_000}ms",
            )
            // No eager search-token warming (v1.2.136): tokens
            // compute lazily on first search; warming 60k names
            // competed with first scroll after publish.
            Log.d(
                "StreamoraPerf",
                "indexes ready in " +
                    "${(System.nanoTime() - startNs) / 1_000_000}ms total",
            )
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
                externalActorTitles = emptyMap(),
            )
        }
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
        if (_state.value.updateChecking) return
        val now = System.currentTimeMillis()
        if (!manual && now - lastAutoUpdateCheckMs < 60_000L) return
        if (!manual) lastAutoUpdateCheckMs = now
        _state.update { it.copy(updateChecking = true) }
        try {
            val releases = Updater.fetchReleases()
            store.setUpdateLastCheck(now)
            val newer = Updater.newerReleases(releases, installedVersion())
            if (newer.isEmpty()) {
                _state.update {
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
            _state.update {
                it.copy(
                    availableUpdates = newer,
                    showUpdateDialog = !suppressed,
                    updateStatus = "Update available: " +
                        "v" + newer.first().versionName,
                )
            }
        } finally {
            _state.update { it.copy(updateChecking = false) }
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
        if (_state.value.availableUpdates.isNotEmpty()) {
            _state.update { it.copy(showUpdateDialog = true) }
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
        val latest = _state.value.availableUpdates.firstOrNull()
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _state.update {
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
        val latest = _state.value.availableUpdates.firstOrNull() ?: return
        if (_state.value.updateProgress >= 0) return
        val app = getApplication<Application>()
        updateDownloadJob = viewModelScope.launch {
            _state.update {
                it.copy(updateProgress = 0, updateStatus = "Downloading…")
            }
            val file = try {
                Updater.downloadApk(app, latest) { percent ->
                    _state.update { it.copy(updateProgress = percent) }
                }
            } catch (e: CancellationException) {
                // "Later" cancelled us; dismissUpdate already reset UI.
                throw e
            }
            if (file == null) {
                _state.update {
                    it.copy(
                        updateProgress = -1,
                        updateStatus = "Download failed — check connection " +
                            "and try again",
                    )
                }
                return@launch
            }
            when (Updater.installApk(app, file)) {
                Updater.InstallResult.Launched -> _state.update {
                    it.copy(
                        updateProgress = -1,
                        showUpdateDialog = false,
                        updateStatus = "Installer opened",
                    )
                }
                Updater.InstallResult.NeedsPermission -> {
                    _state.update {
                        it.copy(
                            updateProgress = -1,
                            updateStatus = "Allow Streamora to install " +
                                "updates, then tap Update again",
                        )
                    }
                    Updater.openInstallPermissionSettings(app)
                }
                Updater.InstallResult.Failed -> _state.update {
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
        loadCatalog(profile, manualRefresh = true)
    }

    /**
     * Periodic due-check while the app is open. Watching -> defer until the
     * player exits; browsing -> quiet background update with indicator.
     */
    fun checkAutoRefresh(watching: Boolean) {
        val st = _state.value
        val profile = st.activeProfile ?: return
        if (st.catalogLoading || st.showLoadingScreen) return
        val due = CatalogQuery.shouldFetchCatalog(
            hasCache = st.catalog != null,
            manualRefresh = false,
            profileEdited = false,
            autoRefreshOption = st.settings.autoRefresh,
            cacheFetchedAtMs = st.catalog?.fetchedAt ?: 0L,
        )
        when (CatalogQuery.refreshAction(due, watching, manual = false, atLaunch = false)) {
            CatalogQuery.RefreshAction.DEFER_UNTIL_PLAYER_EXIT ->
                _state.update { it.copy(pendingAutoRefresh = true) }
            CatalogQuery.RefreshAction.BACKGROUND ->
                loadCatalog(profile, manualRefresh = true, background = true)
            else -> Unit
        }
    }

    fun onPlayerExited() {
        if (_state.value.pendingAutoRefresh) {
            _state.update { it.copy(pendingAutoRefresh = false) }
            val profile = _state.value.activeProfile ?: return
            loadCatalog(profile, manualRefresh = true, background = true)
        }
    }

    fun cancelRefresh() {
        // Invalidate first: the cancelled job's own handler, progress
        // callbacks and any pending cache commit become no-ops, so
        // they cannot clear a newer load's state or save over it.
        catalogLoadGuard.invalidate()
        catalogJob?.cancel()
        _state.update {
            it.copy(catalogLoading = false, showLoadingScreen = false, catalogUpdating = false, loadStep = "")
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

    private fun loadCatalog(
        profile: Profile,
        manualRefresh: Boolean = false,
        profileEdited: Boolean = false,
        background: Boolean = false,
    ) {
        val generation = catalogLoadGuard.begin()
        catalogLoadProfileId = profile.id
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            fun isCurrent() = catalogLoadGuard.isCurrent(generation)
            // Reuse the catalog already in memory for this profile instead
            // of stream-decoding a second ~60k-item copy from disk on every
            // refresh (that duplicate was part of the Series OOM spike).
            val inMemory = _state.value.catalog
                ?.takeIf { catalogProfileId == profile.id }
            val cacheStartNs = System.nanoTime()
            val cached = inMemory ?: store.loadCatalogCache(profile.id)
            if (!isCurrent()) return@launch
            if (inMemory == null) {
                Log.d(
                    "StreamoraPerf",
                    "catalog cache decode in " +
                        "${(System.nanoTime() - cacheStartNs) / 1_000_000}ms " +
                        "(hit=${cached != null})",
                )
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
            if (!isCurrent()) return@launch
            _state.update {
                it.copy(
                    catalogLoading = true,
                    showLoadingScreen = !background,
                    catalogUpdating = background,
                    loadStep = "account",
                    loadedLiveCount = -1,
                    loadedVodCount = -1,
                    loadedSeriesCount = -1,
                    loadLivePercent = 0,
                    loadVodPercent = 0,
                    loadSeriesPercent = 0,
                    serverNotice = null,
                    // Free heavy derived indexes (60k-entry maps) while
                    // the fresh catalog streams in; rebuilt on publish.
                    // Home rows are tiny — keep them painted during the
                    // refresh instead of dropping back to skeletons.
                    itemIndex = emptyMap(),
                    peopleIndex = null,
                    titleIndex = null,
                    externalActorTitles = emptyMap(),
                    derivedReady = it.derivedReady &&
                        (it.heroItems.isNotEmpty() || it.recentlyAdded.isNotEmpty()),
                )
            }
            // Percentage per section: Content-Length when usable, else
            // last successful section size (persisted), else estimate
            // from previous counts. Monotonic, capped 99 until done.
            val persistedBytes = runCatching {
                store.catalogSectionBytes(profile.id)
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
                _state.update { st ->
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
                    if (percent > prev) {
                        shownPercent[s2] = percent
                        changed = true
                    }
                }
                if (changed) {
                    _state.update { st ->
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
                    store.saveCatalogSectionBytes(profile.id, sectionBytes.toMap())
                }
                // Commit-time guard: cancel/delete/clear during the
                // encode must not resurrect this cache afterwards.
                store.saveCatalogCache(profile.id, fresh) { isCurrent() }
                if (isCurrent() && _state.value.activeProfileId == profile.id) {
                    _state.update {
                        it.copy(catalogLoading = false, showLoadingScreen = false, catalogUpdating = false, loadStep = "")
                    }
                    publishCatalog(fresh, profile.id)
                }
            } catch (e: CancellationException) {
                // Only the current generation may touch UI state: a
                // superseded load's handler used to clear the new
                // load's loading flags and republish the old catalog.
                if (isCurrent()) {
                    _state.update {
                        it.copy(catalogLoading = false, showLoadingScreen = false, catalogUpdating = false, loadStep = "")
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
                    _state.update {
                        it.copy(
                            catalogLoading = false,
                            showLoadingScreen = false,
                            catalogUpdating = false,
                            loadStep = "",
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
                        _state.update {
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
            store.savePersonPhotos(_state.value.personPhotos)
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
        val hideAdult = st.settings.parentalEnabled && !st.adultUnlocked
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
                val fromCastIndex = st.castIndex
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
                        index = st.castIndex,
                        profileId = st.activeProfileId,
                        personName = personName,
                        catalogItems = catalog.vod + catalog.series,
                        hideAdult = hideAdult,
                        peopleIndex = st.peopleIndex,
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
        val hideAdult = st.settings.parentalEnabled && !st.adultUnlocked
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
                val photoByKey = st.castIndex
                    .filter { it.photoUrl.isNotBlank() }
                    .associate { it.personKey to it.photoUrl }
                fromDb.map { hit ->
                    hit.copy(
                        photoUrl = photoByKey[
                            CatalogQuery.personKey(hit.name)
                        ] ?: st.personPhotos[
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
                st.castIndex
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
        val cached = _state.value.personPhotos[key]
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

    /** Cached photo URL for a person, "" when unknown/miss. */
    fun personPhotoUrl(name: String): String =
        _state.value.personPhotos[CatalogQuery.personKey(name)]
            ?.takeUnless { it.startsWith("!") || it.startsWith("~") }.orEmpty()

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
        if (_state.value.tmdbCast.containsKey(itemKey)) return
        if (!tmdbCastInFlight.add(itemKey)) return
        viewModelScope.launch {
            try {
                val imdbId = ImdbRatings.ensureImdbId(item)
                val cast = TmdbCast.fetchCast(item, imdbId)
                if (cast.isEmpty()) return@launch
                val photos = _state.value.personPhotos.toMutableMap()
                for (member in cast) {
                    if (member.photoUrl.isNotBlank()) {
                        photos[CatalogQuery.personKey(member.name)] = member.photoUrl
                    }
                }
                val updatedCast = _state.value.tmdbCast + (itemKey to cast)
                _state.update { it.copy(tmdbCast = updatedCast, personPhotos = photos) }
                // Encode+persist off-main (v1.2.135): re-encoding
                // EVERY cached cast list ran on Main (viewModelScope
                // default) each time a title's cast landed.
                val castSnapshot = _state.value.tmdbCast
                withContext(Dispatchers.IO) {
                    store.savePersonPhotos(photos)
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
                    store.saveTmdbCast(persisted)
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
        _state.update { it.copy(filmographyLoading = it.filmographyLoading + key) }
        viewModelScope.launch {
            try {
                val cached = _state.value.filmographyCache[key]
                val freshMs = 30L * 86_400_000L
                val entry = if (cached != null && cached.entries.isNotEmpty() &&
                    System.currentTimeMillis() - cached.fetchedAt < freshMs
                ) {
                    cached
                } else {
                    val fetched = PersonPhoto.fetchFilmography(name)
                    if (fetched.entries.isNotEmpty()) {
                        val updated = _state.value.filmographyCache + (key to fetched)
                        _state.update { it.copy(filmographyCache = updated) }
                        store.saveFilmography(updated)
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
                    _state.update {
                        it.copy(
                            externalActorTitles =
                                it.externalActorTitles + (key to matched),
                        )
                    }
                }
            } finally {
                filmographyInFlight.remove(key)
                _state.update {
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

    /**
     * v1.2.102: warm the trailer (search + stream resolve) in the
     * background while the detail page is open, so tapping Trailer
     * starts instantly instead of searching/extracting then.
     */
    @androidx.media3.common.util.UnstableApi
    fun preloadTrailer(item: StreamItem) {
        if (item.type == ContentType.LIVE) return
        val key = trailerCacheKey(item)
        synchronized(trailerPreloadInFlight) {
            if (!trailerPreloadInFlight.add(key)) return
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val candidates = fetchTrailers(item)
                candidates.firstOrNull()?.let { candidate ->
                    val attempts =
                        TrailerSearch.resolveStream(candidate.videoId)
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
                                com.neo.novastream.data.TrailerMediaCache.warm(
                                    app, candidate.videoId, first,
                                    audio = false, bytes = 3L * 1024 * 1024,
                                )
                            }
                            launch(Dispatchers.IO) {
                                com.neo.novastream.data.TrailerMediaCache.warm(
                                    app, candidate.videoId, first,
                                    audio = true, bytes = 1024L * 1024,
                                )
                            }
                        }
                    }
                }
            }
            synchronized(trailerPreloadInFlight) {
                trailerPreloadInFlight.remove(key)
            }
        }
    }

    suspend fun fetchTrailers(item: StreamItem): List<TrailerCandidate> {
        // Cache-first: a previously chosen official trailer starts
        // resolving immediately; no search round-trip on tap.
        val cachedRaw = _state.value.trailerCache[trailerCacheKey(item)]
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
        val cachedId = _state.value.trailerCache[trailerCacheKey(item)]
            ?.substringBefore('|').orEmpty()
        if (cachedId.isBlank()) {
            ranked.firstOrNull()?.let { cacheTrailerChoice(item, it) }
            return ranked
        }
        val cached = ranked.firstOrNull { it.videoId == cachedId }
            ?: _state.value.trailerCache[trailerCacheKey(item)]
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
        val updated = _state.value.trailerCache + (key to value)
        _state.update { it.copy(trailerCache = updated) }
        viewModelScope.launch(Dispatchers.IO) { store.saveTrailerCache(updated) }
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
    private val seriesDetailListeners =
        HashMap<String, MutableList<(SeriesDetail) -> Unit>>()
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
        synchronized(seriesCache) {
            seriesCache[key] = detail
            seriesCacheAt[key] = fetchedAt
            if (key !in seriesCacheAccessAt) {
                seriesCacheAccessAt[key] = fetchedAt
            }
        }
        synchronized(detailCache) { detailCache[key] = detail.item }
        if (persist) scheduleSeriesCacheSave()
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
            runCatching { store.saveSeriesDetailCache(encoded) }
        }
    }

    private fun notifySeriesDetail(key: String, detail: SeriesDetail) {
        val listeners = synchronized(seriesDetailListeners) {
            seriesDetailListeners.remove(key).orEmpty()
        }
        listeners.forEach { runCatching { it(detail) } }
    }

    private val detailInFlight = mutableSetOf<String>()
    private val detailSemaphore = kotlinx.coroutines.sync.Semaphore(2)
    private fun detailKey(item: StreamItem) =
        "${_state.value.activeProfileId}_${item.type}_${item.id}"

    fun cachedDetail(item: StreamItem): StreamItem? =
        synchronized(detailCache) { detailCache[detailKey(item)] }
    fun cachedSeriesDetail(item: StreamItem): SeriesDetail? =
        synchronized(seriesCache) { seriesCache[detailKey(item)] }

    // Dwell episode prefetch queue (v1.2.134): series cards that
    // stay on screen 500ms enqueue here; 3 workers fetch in
    // parallel, newest screenful first, queue capped at 30 with
    // the oldest (scrolled-past) dropped. Episodes only — no
    // cast/similar work holding a slot. Press/open bypasses the
    // queue and shares the same in-flight fetch.
    private val episodePrefetchQueue = ArrayDeque<StreamItem>()
    private val episodePrefetchQueuedKeys = mutableSetOf<String>()
    private var episodePrefetchWorkers = 0

    fun prefetchEpisodes(item: StreamItem) {
        if (item.type != ContentType.SERIES) return
        if (cachedSeriesDetail(item) != null) return
        val key = detailKey(item)
        synchronized(episodePrefetchQueue) {
            if (key in episodePrefetchQueuedKeys) return
            if (synchronized(seriesDetailInFlight) {
                    key in seriesDetailInFlight
                }
            ) return
            while (episodePrefetchQueue.size >= 30) {
                val dropped = episodePrefetchQueue.removeFirst()
                episodePrefetchQueuedKeys.remove(detailKey(dropped))
            }
            episodePrefetchQueue.addLast(item)
            episodePrefetchQueuedKeys += key
            if (episodePrefetchWorkers < 2) {
                episodePrefetchWorkers++
                viewModelScope.launch { episodePrefetchWorker() }
            }
        }
    }

    private suspend fun episodePrefetchWorker() {
        while (true) {
            val item = synchronized(episodePrefetchQueue) {
                val next = episodePrefetchQueue.removeLastOrNull()
                if (next == null) episodePrefetchWorkers--
                else episodePrefetchQueuedKeys.remove(detailKey(next))
                next
            } ?: return
            if (cachedSeriesDetail(item) != null) continue
            // Yield to scroll + posters (v1.2.135): dwell fetches
            // are background warmth, never a reason to miss a
            // frame. Press/open bypasses this queue entirely.
            while (ScrollGate.scrolling ||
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
        // Series prefetch even when the catalog carries a plot
        // (v1.2.133): episodes are the slow part, and skipping
        // prefetch left Play grey until the panel answered.
        if (item.type == ContentType.LIVE) return
        if (item.type == ContentType.VOD && item.plot.isNotBlank()) return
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

    suspend fun fetchVodDetail(item: StreamItem): StreamItem {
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
        item: StreamItem,
        onRefreshed: ((SeriesDetail) -> Unit)? = null,
        hedge: Boolean = true,
    ): Result<SeriesDetail> {
        val key = detailKey(item)
        if (onRefreshed != null) {
            synchronized(seriesDetailListeners) {
                seriesDetailListeners.getOrPut(key) { mutableListOf() }
                    .add(onRefreshed)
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
            ) return@launch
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

    // ---- More Like This (v1.2.52): v1.2.50/51 prefetch + index
    // prebuild competed with detail opening/scrolling and made it
    // slower. Now nothing runs until a title opens: one cheap
    // bounded pass (CatalogQuery.similarFast) on Default, result
    // LRU-cached. No prefetch, no index, no network, no queue.
    private val similarCache =
        object : LinkedHashMap<String, List<StreamItem>>(64, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, List<StreamItem>>,
            ) = size > 100
        }

    private fun similarKey(item: StreamItem, hideAdult: Boolean): String {
        val catalog = _state.value.catalog
        return "${_state.value.activeProfileId}|${catalog?.fetchedAt ?: 0L}|" +
            "${item.type}|${item.id}|$hideAdult|" +
            "${Visibility.hiddenKey(hiddenKeysNow())}|" +
            "${item.genre.hashCode()}|${item.cast.hashCode()}"
    }

    fun cachedSimilar(item: StreamItem): List<StreamItem>? {
        if (item.type == ContentType.LIVE) return null
        return synchronized(similarCache) {
            similarCache[similarKey(item, adultHiddenNow())]
        }
    }

    suspend fun similarFor(item: StreamItem): List<StreamItem> {
        if (item.type == ContentType.LIVE) return emptyList()
        cachedSimilar(item)?.let { return it }
        val catalog = _state.value.catalog ?: return emptyList()
        val hideAdult = adultHiddenNow()
        val pool = when (item.type) {
            ContentType.VOD -> catalog.vod
            ContentType.SERIES -> catalog.series
            ContentType.LIVE -> return emptyList()
        }
        val result = withContext(Dispatchers.Default) {
            CatalogQuery.similarFast(item, pool, hideAdult = hideAdult, hiddenKeys = hiddenKeysNow())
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
                        _state.value.castIndex, entries,
                    )
                }
                _state.update { it.copy(castIndex = merged) }
                withContext(Dispatchers.IO) {
                    store.saveCastIndex(merged)
                }
            }
        }
    }

    suspend fun fetchShortEpg(streamId: String): List<EpgProgram> {
        val profile = _state.value.activeProfile ?: return emptyList()
        if (profile.type == ProfileType.M3U) {
            val item = _state.value.itemIndex["${ContentType.LIVE}_$streamId"]
            return fetchM3uEpg(item, limit = 12)
        }
        if (profile.type != ProfileType.XTREAM) return emptyList()
        return runCatching {
            api().shortEpg(effectiveProfile(profile), passwordFor(profile), streamId)
        }.recoverCatching {
            if (it is CancellationException) throw it
            val fallback = fallbackProfile(profile) ?: throw it
            api().shortEpg(fallback, passwordFor(profile), streamId)
        }
            .getOrDefault(emptyList())
    }

    suspend fun fetchFullEpg(streamId: String): List<EpgProgram> {
        val profile = _state.value.activeProfile ?: return emptyList()
        if (profile.type == ProfileType.M3U) {
            val item = _state.value.itemIndex["${ContentType.LIVE}_$streamId"]
            return fetchM3uEpg(item, limit = 48)
        }
        if (profile.type != ProfileType.XTREAM) return emptyList()
        return runCatching {
            api().fullEpg(effectiveProfile(profile), passwordFor(profile), streamId)
        }.recoverCatching {
            if (it is CancellationException) throw it
            val fallback = fallbackProfile(profile) ?: throw it
            api().fullEpg(fallback, passwordFor(profile), streamId)
        }
            .getOrDefault(emptyList())
    }

    private suspend fun fetchM3uEpg(
        item: StreamItem?,
        limit: Int,
    ): List<EpgProgram> {
        val epgUrl = _state.value.catalog?.epgUrl.orEmpty()
        val channelId = item?.epgChannelId.orEmpty()
        if (epgUrl.isBlank() || channelId.isBlank()) return emptyList()
        return api().fetchXmltvEpg(epgUrl, channelId, limit)
    }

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

    fun playRequestFor(item: StreamItem, siblings: List<StreamItem> = emptyList()): PlayRequest {
        val resume = _state.value.continueWatching.firstOrNull {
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
        return PlayRequest(
            title = item.name,
            url = streamUrlFor(item),
            type = item.type,
            itemId = item.id,
            icon = item.icon,
            ext = item.ext,
            directUrl = item.directUrl,
            resumePositionMs = if (item.type == ContentType.VOD) resume else 0L,
            fallbackUrl = fallbackStreamUrlFor(item),
            liveSiblings = visibleSiblings,
            channelNumber = if (item.type == ContentType.LIVE) {
                visibleSiblings.indexOfFirst { it.id == item.id } + 1
            } else 0,
            categoryId = item.categoryId,
            isAdult = AdultFilter.isAdult(item),
            httpHeaders = item.httpHeaders,
        ).also {
            if (item.type == ContentType.LIVE) {
                viewModelScope.launch {
                    store.setLastLiveKey("${_state.value.activeProfileId}|${item.id}")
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
        if (item.type != ContentType.SERIES) {
            onPlay(playRequestFor(item, siblings))
            return
        }
        viewModelScope.launch {
            val sd = fetchSeriesDetail(item).getOrNull()
            val target = sd?.let {
                SeriesPlay.target(
                    seriesId = item.id,
                    profileId = _state.value.activeProfileId,
                    episodes = it.episodes,
                    continueWatching = _state.value.continueWatching,
                    history = _state.value.history,
                )
            }
            if (sd != null && target != null) {
                onPlay(playRequestForEpisode(item, target.episode, sd.episodes, target.resumePositionMs))
            } else {
                onFallback(item)
            }
        }
    }

    fun playRequestForEpisode(
        series: StreamItem,
        episode: Episode,
        episodes: List<Episode>,
        resumeOverrideMs: Long? = null,
    ): PlayRequest {
        val (url, fallbackUrl) = episodeUrls(episode)
        val resume = resumeOverrideMs ?: _state.value.continueWatching.firstOrNull {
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
    fun playContinue(item: ContinueItem, onPlay: (PlayRequest) -> Unit) {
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
            val resume = _state.value.downloads.firstOrNull {
                it.title.startsWith(
                    "${current.seriesName} — S${episode.season} " +
                        "E${episode.episodeNum}"
                ) || (it.episodeId == episode.id && episode.id.isNotBlank())
            }?.resumePositionMs ?: 0L
            return current.copy(
                title = "${current.seriesName} — S${episode.season} " +
                    "E${episode.episodeNum} ${episode.title}",
                url = localUrl,
                icon = episode.icon.ifBlank { current.icon },
                ext = episode.ext,
                resumePositionMs = resume,
                episodeIndex = nextIdx,
                fallbackUrl = "",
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

    fun catchupRequest(item: StreamItem, program: EpgProgram): PlayRequest? {
        val profile = _state.value.activeProfile ?: return null
        if (profile.type != ProfileType.XTREAM) return null
        val durationMin = ((program.end - program.start) / 60).toInt().coerceIn(1, 720)
        return PlayRequest(
            title = "${item.name} — ${program.title}",
            url = XtreamApi.timeshiftUrl(
                effectiveProfile(profile), passwordFor(profile),
                item.id, program.start, durationMin,
            ),
            type = ContentType.LIVE,
            itemId = item.id,
            icon = item.icon,
            isCatchup = true,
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
        _state.update {
            it.copy(
                favorites = next, watchlist = next,
                favoriteKeys = favKeys(next, it.activeProfileId),
                watchlistKeys = favKeys(next, it.activeProfileId),
            )
        }
        viewModelScope.launch { store.saveFavorites(next) }
    }

    private fun updateWatched(transform: (List<FavItem>) -> List<FavItem>) {
        val next = transform(_state.value.watched)
        if (next == _state.value.watched) return
        _state.update {
            it.copy(
                watched = next,
                watchedKeys = favKeys(next, it.activeProfileId),
            )
        }
        viewModelScope.launch { store.saveWatched(next) }
    }

    private fun updateHistory(transform: (List<HistoryItem>) -> List<HistoryItem>) {
        val next = transform(_state.value.history)
        if (next == _state.value.history) return
        _state.update { it.copy(history = next) }
        viewModelScope.launch { store.saveHistory(next) }
    }

    private fun updateContinue(
        transform: (List<ContinueItem>) -> List<ContinueItem>,
    ) {
        val next = transform(_state.value.continueWatching)
        if (next == _state.value.continueWatching) return
        _state.update { it.copy(continueWatching = next) }
        viewModelScope.launch { store.saveContinue(next) }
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
        val next = transform(_state.value.downloads)
        if (next == _state.value.downloads) return
        _state.update { it.copy(downloads = next) }
        viewModelScope.launch { store.saveDownloads(next) }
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
                )
            )
            current
        }
    }

    fun recordHistory(request: PlayRequest) {
        // Synchronous (see updateFavorites): a saveContinue landing
        // in the same frame must see this entry, and vice versa.
        run {
            val pid = _state.value.activeProfileId
            // Preserve progress a saveContinue may have already
            // written for this title (the two race at playback
            // start); starting playback must not erase it or mark
            // the episode watched (v1.2.40 resume fix).
            val existing = _state.value.history.firstOrNull {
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
            )
            val updated = (listOf(entry) + _state.value.history.filterNot {
                it.profileId == pid && it.type == entry.type &&
                    it.itemId == entry.itemId && it.name == entry.name
            }).take(100)
            _state.update { it.copy(history = updated) }
            viewModelScope.launch { store.saveHistory(updated) }
        }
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
            val current = _state.value.continueWatching.toMutableList()
            current.removeAll { it.profileId == pid && it.key == key }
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
                    )
                )
            }
            val continueList = current.take(50)
            // Mirror progress into history so SeriesPlay can resume
            // the same episode even if the Continue entry is gone,
            // and only counts it watched once actually finished.
            val history = _state.value.history.toMutableList()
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
            )
            if (hIdx >= 0) history[hIdx] = progress else history.add(0, progress)
            val historyList = history.take(100)
            // Optimistic state: returning to the detail screen shows
            // Resume immediately, not after a DataStore round-trip.
            _state.update {
                it.copy(continueWatching = continueList, history = historyList)
            }
            viewModelScope.launch {
                store.saveContinue(continueList)
                store.saveHistory(historyList)
            }
            if (request.url.startsWith("file://")) {
                updateDownloads { downloads ->
                    downloads.map { entry ->
                        if (entry.title == request.title &&
                            (entry.itemId == request.itemId || entry.itemId.isBlank())
                        ) entry.copy(resumePositionMs = positionMs) else entry
                    }
                }
            }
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
    fun downloadSeason(requests: List<PlayRequest>): Int {
        val existingTitles = _state.value.downloads.map { it.title }.toSet()
        var started = 0
        requests.forEach { request ->
            if (request.title !in existingTitles && download(request)) {
                started++
            }
        }
        return started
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
    ): Boolean {
        val url = request.url
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            return false
        }
        if (url.contains(".m3u8", ignoreCase = true)) return false // playlist, not a file
        val context = getApplication<Application>()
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
                val updated = _state.value.downloads.map {
                    if (it.downloadId == reuseEntry.downloadId) {
                        it.copy(downloadId = ownId)
                    } else {
                        it
                    }
                }
                _state.update { it.copy(downloads = updated) }
                viewModelScope.launch(Dispatchers.IO) {
                    store.saveDownloads(updated)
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
                    )
                ) + _state.value.downloads).take(100)
                _state.update { it.copy(downloads = updated) }
                viewModelScope.launch(Dispatchers.IO) {
                    store.saveDownloads(updated)
                }
            }
            return true
        }
        if (reuseEntry != null) return false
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
            )
        ) + _state.value.downloads).take(100)
        _state.update { it.copy(downloads = updated) }
        viewModelScope.launch(Dispatchers.IO) { store.saveDownloads(updated) }
        return true
    }

    /**
     * Local file for a download, or null when missing/incomplete.
     * Completeness matters: a partial file must never be handed to
     * the player as if it were the finished episode.
     */
    fun downloadFile(entry: DownloadEntry): java.io.File? {
        val context = getApplication<Application>()
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
        val file = dir?.let { java.io.File(it, java.io.File(entry.fileName).name) }
            ?.takeIf { it.exists() && it.length() > 0 } ?: return null
        if (entry.downloadId < 0) {
            // In-app download: the destination only appears once the
            // segmented download completes and renames .part -> file,
            // but a failed/running state for this entry wins.
            val own = MediaDownloads.progress.value[entry.downloadId]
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
     * Play a downloaded title INSIDE the app with our player, offline
     * from the local file. Null when the file is missing.
     */
    fun downloadPlayRequest(
        entry: DownloadEntry,
        siblings: List<DownloadEntry> = emptyList(),
    ): PlayRequest? {
        val file = downloadFile(entry) ?: return null
        val resume = entry.resumePositionMs.takeIf { it > 0 }
            ?: _state.value.continueWatching.firstOrNull {
                it.profileId == _state.value.activeProfileId &&
                    it.itemId == entry.itemId && entry.itemId.isNotBlank() &&
                    (entry.episodeId.isBlank() ||
                        it.episodeId == entry.episodeId)
            }?.positionMs ?: 0L
        if (entry.type != ContentType.SERIES) {
            return PlayRequest(
                title = entry.title,
                url = Uri.fromFile(file).toString(),
                type = ContentType.VOD,
                itemId = entry.itemId,
                icon = entry.poster,
                ext = entry.fileName.substringAfterLast('.', ""),
                resumePositionMs = resume,
            )
        }
        // Series: build the episode list from the downloaded
        // siblings (playable files only, S/E order) so next /
        // previous / auto-next work offline exactly like streaming.
        val pool = (siblings.ifEmpty { listOf(entry) })
            .filter { it.type == ContentType.SERIES }
            .mapNotNull { sibling ->
                downloadFile(sibling)?.let { sibling to it }
            }
            .sortedWith(
                compareBy<Pair<DownloadEntry, java.io.File>> {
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
            episode.id to Uri.fromFile(pair.second).toString()
        }
        val index = pool.indexOfFirst {
            it.first.downloadId == entry.downloadId
        }
        return PlayRequest(
            title = entry.title,
            url = Uri.fromFile(file).toString(),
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
        var stopped = MediaDownloads.stopAll(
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
            MediaDownloads.cancelAndAwait(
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
        val before = _state.value.settings.parentalEnabled
        val kidsBefore = _state.value.settings.kidsMode
        val next = transform(_state.value.settings)
        _state.update {
            it.copy(
                settings = next,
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
        viewModelScope.launch {
            store.saveSettings(next)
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
        catalogLoadGuard.invalidate()
        catalogJob?.cancel()
        store.clearCatalogCaches()
        _state.update {
            it.copy(
                catalog = null, itemIndex = emptyMap(), titleIndex = null,
                catalogLoading = false, showLoadingScreen = false,
                catalogUpdating = false, loadStep = "",
            )
        }
        refreshCatalog()
    }

    fun cacheSizeBytes(): Long = store.cacheSizeBytes()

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
    )

    // Heart = My List (merged v1.2.8): one list, one toggle.
    fun isInWatchlist(item: StreamItem): Boolean = isFavorite(item)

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

    /**
     * Group mutations apply to state synchronously, then persist.
     * The old launch-then-read-state shape let two rapid toggles
     * read the same stale list and overwrite each other (the second
     * save silently undid the first) while DataStore caught up.
     */
    private fun updateFavGroups(transform: (List<FavGroup>) -> List<FavGroup>) {
        val next = transform(_state.value.favGroups)
        if (next == _state.value.favGroups) return
        _state.update { it.copy(favGroups = next) }
        viewModelScope.launch { store.saveFavGroups(next) }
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
        val trigger = CatalogQuery.reminderTriggerMs(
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
        val context = getApplication<Application>()
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(ReminderReceiver.EXTRA_CHANNEL, channel.name)
            putExtra(ReminderReceiver.EXTRA_TITLE, program.title)
        }
        val pending = PendingIntent.getBroadcast(
            context, reminder.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        runCatching {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
        }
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
        val parts = key.split("|", limit = 2)
        if (parts.size != 2 || parts[0] != _state.value.activeProfileId) return null
        val item = _state.value.itemIndex["${ContentType.LIVE}_${parts[1]}"]
            ?: return null
        return item.takeIf {
            Visibility.isVisible(it, adultHiddenNow(), hiddenKeysNow())
        }
    }

    // ---- Backup (passwords are NEVER exported) ----

    /** Strip credential query params / userinfo from URLs before export. */
    private fun redactUrl(url: String): String {
        if (url.isBlank()) return url
        var out = url.replace(Regex("^(https?://)[^/@]+@"), "$1")
        // Xtream path credentials: /live/USER/PASS/id.ts etc.
        out = out.replace(
            Regex("(?i)(/(?:live|movie|series)/)[^/]+/[^/]+/"), "$1REDACTED/REDACTED/",
        )
        // Strip every query value (allowlist-free): tokens hide under
        // many names (access_token, pass, auth, key, ...).
        out = out.replace(Regex("([?&][^=&#]+)=[^&#]*"), "$1=REDACTED")
        return out
    }

    fun exportBackup(): String {
        val s = _state.value
        val backup = BackupData(
            profiles = s.profiles.map {
                it.copy(passwordEnc = "", m3uUrl = redactUrl(it.m3uUrl))
            },
            settings = s.settings.copy(
                parentalPinHash = "", parentalEnabled = false,
                parentalPinFailCount = 0, parentalPinLockUntilMs = 0L,
                appLockPinHash = "", appLockEnabled = false,
                appLockPinFailCount = 0, appLockPinLockUntilMs = 0L,
                kidsMode = false,
            ),
            favorites = s.favorites.map { it.copy(directUrl = redactUrl(it.directUrl)) },
            history = s.history.map { it.copy(directUrl = redactUrl(it.directUrl)) },
        )
        return JsonUtil.json.encodeToString(BackupData.serializer(), backup)
    }

    private val importMutex = Mutex()

    /**
     * Import a backup and AWAIT every save before reporting the
     * result (audit v1.2.83). The old shape launched the work and
     * immediately returned success with the backup's total profile
     * count: the UI toasted "Backup imported" even when the async
     * saves later failed, and favorites/history kept pointing at
     * pre-remap profile IDs (orphaned whenever an imported ID had
     * to be replaced). Returns how many profiles were ADDED.
     * Parsing/merging runs off-main; state is applied optimistically
     * on the caller's (main) context before the saves are awaited,
     * so a list mutation during the import builds on merged state
     * and its DataStore edit queues after the import's.
     */
    suspend fun importBackup(text: String): Result<Int> =
        importMutex.withLock {
            try {
                require("\"profiles\"" in text || "\"settings\"" in text) {
                    "not a backup"
                }
                val backup = withContext(Dispatchers.Default) {
                    JsonUtil.json.decodeFromString(BackupData.serializer(), text)
                }
                val current = _state.value
                val merge = BackupMerge.mergeProfiles(
                    current.profiles, backup.profiles,
                )
                val existingIds = current.profiles.mapTo(HashSet()) { it.id }
                val importedFavorites = BackupMerge.remapFavorites(
                    backup.favorites, merge.idMap, existingIds,
                )
                val importedHistory = BackupMerge.remapHistory(
                    backup.history, merge.idMap, existingIds,
                )
                val mergedFavorites =
                    (current.favorites + importedFavorites)
                        .distinctBy { Triple(it.profileId, it.type, it.itemId) }
                val mergedHistory =
                    (current.history + importedHistory)
                        .distinctBy { Triple(it.profileId, it.type, it.itemId) }
                        .take(100)
                val mergedSettings = backup.settings.copy(
                    gridColumns = backup.settings.gridColumns.coerceIn(2, 6),
                    fontScale = backup.settings.fontScale.coerceIn(0.85f, 1.3f),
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
                    // PINs/kids mode are device-local security state:
                    // a backup never changes them.
                    parentalPinHash = current.settings.parentalPinHash,
                    parentalEnabled = current.settings.parentalEnabled,
                    parentalPinFailCount =
                        current.settings.parentalPinFailCount,
                    parentalPinLockUntilMs =
                        current.settings.parentalPinLockUntilMs,
                    appLockPinHash = current.settings.appLockPinHash,
                    appLockEnabled = current.settings.appLockEnabled,
                    appLockPinFailCount =
                        current.settings.appLockPinFailCount,
                    appLockPinLockUntilMs =
                        current.settings.appLockPinLockUntilMs,
                    kidsMode = current.settings.kidsMode,
                )
                _state.update {
                    it.copy(
                        profiles = merge.profiles,
                        settings = mergedSettings,
                        favorites = mergedFavorites,
                        watchlist = mergedFavorites,
                        favoriteKeys = favKeys(
                            mergedFavorites, it.activeProfileId,
                        ),
                        watchlistKeys = favKeys(
                            mergedFavorites, it.activeProfileId,
                        ),
                        history = mergedHistory,
                    )
                }
                store.saveProfiles(merge.profiles)
                store.saveSettings(mergedSettings)
                if (importedFavorites.isNotEmpty()) {
                    store.saveFavorites(mergedFavorites)
                }
                if (importedHistory.isNotEmpty()) {
                    store.saveHistory(mergedHistory)
                }
                Result.success(merge.added)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(Exception("That file is not a Streamora backup"))
            }
        }
}

package com.neo.novastream.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Repository layer (v1.2.212, audit batch 2).
 *
 * Interfaces over the existing Store / XtreamApi / metadata /
 * download / sync code so ViewModels depend on a narrow,
 * testable surface instead of reaching into every singleton.
 * Implementations are thin delegations: no behaviour, timing,
 * caching or threading change versus the direct calls they
 * replace. AppContainer is the one construction site.
 *
 * Boundary contract (audit E): no Room, DataStore, SQLite or
 * OkHttp type appears in any repository interface -- persistence
 * and transport stay inside :data, behind Store/XtreamApi. The
 * one deliberate exception is PagingData in
 * [CatalogRepository.orderedPagingFlow], because the browse grid
 * consumes it directly. V227AuditETest enforces this by
 * reflection so the boundary cannot silently leak again.
 */

// ---------------------------------------------------------------- catalog

interface CatalogRepository {
    /** One shared Xtream client (connection pool) per user-agent. */
    fun api(userAgent: String): XtreamApi

    /** Uncached client for a one-off alternate user-agent probe. */
    fun apiForUserAgent(userAgent: String): XtreamApi

    suspend fun loadCachedCatalog(profileId: String): Catalog?

    suspend fun saveCatalogCache(
        profileId: String,
        catalog: Catalog,
        shouldCommit: () -> Boolean = { true },
    )

    fun deleteCatalogCache(profileId: String)
    fun clearCatalogCaches()

    suspend fun catalogSectionBytes(profileId: String): Map<String, Long>
    suspend fun saveCatalogSectionBytes(
        profileId: String,
        bytes: Map<String, Long>,
    )

    suspend fun loadBrowseSnapshot(
        profileId: String,
        viewerId: String,
        type: ContentType,
    ): BrowseSnapshot?

    suspend fun saveBrowseSnapshot(
        profileId: String,
        viewerId: String,
        snapshot: BrowseSnapshot,
    )

    /** Room mirror is exactly this catalog generation. */
    suspend fun roomCatalogAvailable(
        profileId: String,
        catalog: Catalog,
    ): Boolean

    /**
     * Paging 3 flow whose pages are read from Room in the exact
     * [ordered] browse/search order. Ordering stays with the
     * existing pipeline (see [OrderedCatalogPagingSource]).
     */
    fun orderedPagingFlow(
        profileId: String,
        type: ContentType,
        ordered: List<StreamItem>,
        pageSize: Int,
    ): Flow<PagingData<StreamItem>>
}

class DefaultCatalogRepository(
    private val store: Store,
) : CatalogRepository {
    @Volatile
    private var cachedApi: Pair<String, XtreamApi>? = null

    // Synchronized so the interface contract ("one shared client
    // per user-agent") actually holds under concurrent first
    // calls: the previous check-then-act could build two clients
    // (two connection pools) and keep whichever wrote last.
    @Synchronized
    override fun api(userAgent: String): XtreamApi {
        val cached = cachedApi
        if (cached != null && cached.first == userAgent) {
            return cached.second
        }
        return XtreamApi(userAgent).also { cachedApi = userAgent to it }
    }

    override fun apiForUserAgent(userAgent: String): XtreamApi =
        XtreamApi(userAgent)

    override suspend fun loadCachedCatalog(profileId: String): Catalog? =
        store.loadCatalogCache(profileId)

    override suspend fun saveCatalogCache(
        profileId: String,
        catalog: Catalog,
        shouldCommit: () -> Boolean,
    ) = store.saveCatalogCache(profileId, catalog, shouldCommit)

    override fun deleteCatalogCache(profileId: String) =
        store.deleteCatalogCache(profileId)

    override fun clearCatalogCaches() = store.clearCatalogCaches()

    override suspend fun catalogSectionBytes(
        profileId: String,
    ): Map<String, Long> = store.catalogSectionBytes(profileId)

    override suspend fun saveCatalogSectionBytes(
        profileId: String,
        bytes: Map<String, Long>,
    ) = store.saveCatalogSectionBytes(profileId, bytes)

    override suspend fun loadBrowseSnapshot(
        profileId: String,
        viewerId: String,
        type: ContentType,
    ): BrowseSnapshot? = store.loadBrowseSnapshot(profileId, viewerId, type)

    override suspend fun saveBrowseSnapshot(
        profileId: String,
        viewerId: String,
        snapshot: BrowseSnapshot,
    ) = store.saveBrowseSnapshot(profileId, viewerId, snapshot)

    override suspend fun roomCatalogAvailable(
        profileId: String,
        catalog: Catalog,
    ): Boolean = store.roomCatalogAvailable(profileId, catalog)

    override fun orderedPagingFlow(
        profileId: String,
        type: ContentType,
        ordered: List<StreamItem>,
        pageSize: Int,
    ): Flow<PagingData<StreamItem>> {
        require(pageSize > 0) { "pageSize must be positive" }
        return Pager(
            config = PagingConfig(
                pageSize = pageSize,
                initialLoadSize = minOf(pageSize, 90),
                // Load well ahead of the viewport so an append never
                // lands mid-fling; placeholders stay off so the grid
                // never shows a placeholder card of the wrong height
                // (masonry natural-aspect posters). The UI keeps the
                // in-memory grid painted until the first Room page
                // is ready, then swaps by identical item keys.
                prefetchDistance = 60,
                enablePlaceholders = false,
            ),
            pagingSourceFactory = {
                OrderedCatalogPagingSource(ordered) { ids ->
                    store.catalogItemsByIds(profileId, type, ids)
                }
            },
        ).flow
    }
}

/**
 * Room-backed paging over an already-ordered result list.
 *
 * Why not pure SQL ORDER BY/WHERE: the browse order is the
 * product of dedupe-into-one-card-per-title with representative
 * choice (FHD over 4K, year-compatible grouping), version
 * counts, adult/hidden-category/viewer-maturity visibility,
 * taste-hidden, genre/year/decade/quality/watched/downloaded
 * filters, smart fuzzy query ranking, and external IMDb/TMDB
 * rating sort. None of that is expressible over the Room
 * columns without changing what Mohammed sees. So the existing
 * exact pipeline decides the order (it already runs off-main
 * and is snapshot-cached), and each page's payloads are read
 * from Room by item id through Paging 3. Any missing/duplicate
 * row is a load error, and the UI falls back to the identical
 * in-memory list rather than showing a shifted grid.
 */
class OrderedCatalogPagingSource(
    private val ordered: List<StreamItem>,
    private val loadPage: suspend (List<String>) -> List<StreamItem>,
) : PagingSource<Int, StreamItem>() {

    override fun getRefreshKey(state: PagingState<Int, StreamItem>): Int? {
        // Refresh always restarts at the top of the (possibly
        // re-ordered) list; the UI swaps in the fallback grid
        // while the first page reloads, preserving scroll state
        // and item keys, so no anchor jump is visible.
        return null
    }

    override suspend fun load(
        params: LoadParams<Int>,
    ): LoadResult<Int, StreamItem> {
        val start = params.key ?: 0
        if (start < 0) {
            // Paging never sends a negative key, but a bad key must
            // be a load error (UI falls back to the in-memory grid),
            // never a subList crash escaping load().
            return LoadResult.Error(
                IllegalStateException("Negative paging key: $start"),
            )
        }
        if (start >= ordered.size) {
            return LoadResult.Page(
                data = emptyList(),
                prevKey = null,
                nextKey = null,
            )
        }
        val end = minOf(start + params.loadSize, ordered.size)
        val ids = ordered.subList(start, end).map { it.id }
        return try {
            val items = loadPage(ids)
            if (items.size != ids.size ||
                items.map { it.id } != ids
            ) {
                // Stale/partial Room mirror: never present a
                // page that differs from the ordered result.
                LoadResult.Error(
                    IllegalStateException(
                        "Room catalog page mismatch",
                    ),
                )
            } else {
                LoadResult.Page(
                    data = items,
                    prevKey = null,
                    nextKey = if (end >= ordered.size) null else end,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }
}

// --------------------------------------------------------------- metadata

interface MetadataRepository {
    val personPhotos: Flow<Map<String, String>>
    val filmography: Flow<Map<String, FilmographyCacheEntry>>
    val trailerCache: Flow<Map<String, String>>
    val channelLogos: Flow<Map<String, String>>
    val titleCardColors: Flow<Map<String, String>>
    val imdbRatings: Flow<Map<String, String>>
    val tmdbRatings: Flow<Map<String, String>>
    val skipSegments: Flow<Map<String, String>>
    val tmdbCast: Flow<Map<String, String>>
    val seriesDetailCache: Flow<Map<String, String>>
    val backdropArt: Flow<Map<String, String>>
    val franchiseMembers: Flow<Map<String, String>>
    val castIndex: Flow<List<CastIndexEntry>>

    suspend fun savePersonPhotos(map: Map<String, String>)
    suspend fun saveFilmography(map: Map<String, FilmographyCacheEntry>)
    suspend fun saveTrailerCache(map: Map<String, String>)
    suspend fun saveChannelLogos(map: Map<String, String>)
    suspend fun saveTitleCardColors(map: Map<String, String>)
    suspend fun saveImdbRatings(map: Map<String, String>)
    suspend fun saveTmdbRatings(map: Map<String, String>)
    suspend fun saveSkipSegments(map: Map<String, String>)
    suspend fun saveTmdbCast(map: Map<String, String>)
    suspend fun saveSeriesDetailCache(map: Map<String, String>)
    suspend fun saveBackdropArt(map: Map<String, String>)
    suspend fun saveFranchiseMembers(map: Map<String, String>)
    suspend fun saveCastIndex(list: List<CastIndexEntry>)

    /** Fire-and-forget external rating resolution (existing gates). */
    fun resolveRatings(item: StreamItem)
}

class DefaultMetadataRepository(
    private val store: Store,
) : MetadataRepository {
    override val personPhotos: Flow<Map<String, String>>
        get() = store.personPhotos
    override val filmography: Flow<Map<String, FilmographyCacheEntry>>
        get() = store.filmography
    override val trailerCache: Flow<Map<String, String>>
        get() = store.trailerCache
    override val channelLogos: Flow<Map<String, String>>
        get() = store.channelLogos
    override val titleCardColors: Flow<Map<String, String>>
        get() = store.titleCardColors
    override val imdbRatings: Flow<Map<String, String>>
        get() = store.imdbRatings
    override val tmdbRatings: Flow<Map<String, String>>
        get() = store.tmdbRatings
    override val skipSegments: Flow<Map<String, String>>
        get() = store.skipSegments
    override val tmdbCast: Flow<Map<String, String>>
        get() = store.tmdbCast
    override val seriesDetailCache: Flow<Map<String, String>>
        get() = store.seriesDetailCache
    override val backdropArt: Flow<Map<String, String>>
        get() = store.backdropArt
    override val franchiseMembers: Flow<Map<String, String>>
        get() = store.franchiseMembers
    override val castIndex: Flow<List<CastIndexEntry>>
        get() = store.castIndex

    override suspend fun savePersonPhotos(map: Map<String, String>) =
        store.savePersonPhotos(map)

    override suspend fun saveFilmography(
        map: Map<String, FilmographyCacheEntry>,
    ) = store.saveFilmography(map)

    override suspend fun saveTrailerCache(map: Map<String, String>) =
        store.saveTrailerCache(map)

    override suspend fun saveChannelLogos(map: Map<String, String>) =
        store.saveChannelLogos(map)

    override suspend fun saveTitleCardColors(map: Map<String, String>) =
        store.saveTitleCardColors(map)

    override suspend fun saveImdbRatings(map: Map<String, String>) =
        store.saveImdbRatings(map)

    override suspend fun saveTmdbRatings(map: Map<String, String>) =
        store.saveTmdbRatings(map)

    override suspend fun saveSkipSegments(map: Map<String, String>) =
        store.saveSkipSegments(map)

    override suspend fun saveTmdbCast(map: Map<String, String>) =
        store.saveTmdbCast(map)

    override suspend fun saveSeriesDetailCache(map: Map<String, String>) =
        store.saveSeriesDetailCache(map)

    override suspend fun saveBackdropArt(map: Map<String, String>) =
        store.saveBackdropArt(map)

    override suspend fun saveFranchiseMembers(map: Map<String, String>) =
        store.saveFranchiseMembers(map)

    override suspend fun saveCastIndex(list: List<CastIndexEntry>) =
        store.saveCastIndex(list)

    override fun resolveRatings(item: StreamItem) {
        ImdbRatings.resolve(item)
        TmdbRatings.resolve(item)
    }
}

// -------------------------------------------------------------- downloads

interface DownloadsRepository {
    val entries: Flow<List<DownloadEntry>>
    val progress: StateFlow<Map<Long, MediaDownloadProgress>>
    val completions: StateFlow<Map<Long, CompletedDownload>>
    val pausedIds: StateFlow<Set<Long>>

    suspend fun saveEntries(list: List<DownloadEntry>)
    fun isActive(id: Long): Boolean
    fun isPaused(id: Long): Boolean
    fun pause(id: Long)
    fun resume(id: Long)
    fun restorePaused(ids: Set<Long>)
    fun cancel(id: Long)
    suspend fun cancelAndAwait(ids: Collection<Long>)
    fun stopAll(ids: Collection<Long>): Int
}

class DefaultDownloadsRepository(
    private val store: Store,
) : DownloadsRepository {
    override val entries: Flow<List<DownloadEntry>>
        get() = store.downloads
    override val progress: StateFlow<Map<Long, MediaDownloadProgress>>
        get() = MediaDownloads.progress
    override val completions: StateFlow<Map<Long, CompletedDownload>>
        get() = MediaDownloads.completions
    override val pausedIds: StateFlow<Set<Long>>
        get() = MediaDownloads.pausedIds

    override suspend fun saveEntries(list: List<DownloadEntry>) =
        store.saveDownloads(list)

    override fun isActive(id: Long): Boolean = MediaDownloads.isActive(id)
    override fun isPaused(id: Long): Boolean = MediaDownloads.isPaused(id)
    override fun pause(id: Long) = MediaDownloads.pause(id)
    override fun resume(id: Long) = MediaDownloads.resume(id)
    override fun restorePaused(ids: Set<Long>) =
        MediaDownloads.restorePaused(ids)

    override fun cancel(id: Long) = MediaDownloads.cancel(id)

    override suspend fun cancelAndAwait(ids: Collection<Long>) =
        MediaDownloads.cancelAndAwait(ids)

    override fun stopAll(ids: Collection<Long>): Int =
        MediaDownloads.stopAll(ids)
}

// ------------------------------------------------------------------- sync

interface SyncRepository {
    val storedState: Flow<BridgeLocalState>
    suspend fun saveLocal(state: BridgeLocalState)

    /** Ciphertext-only vault round-trip (existing BridgeClient). */
    suspend fun syncNow(
        code: String,
        localState: BridgeState,
        requireExisting: Boolean = false,
    ): BridgeSyncResult
}

class DefaultSyncRepository(
    private val store: Store,
    private val client: BridgeClient = BridgeClient(),
) : SyncRepository {
    override val storedState: Flow<BridgeLocalState>
        get() = store.bridgeState

    override suspend fun saveLocal(state: BridgeLocalState) =
        store.saveBridgeState(state)

    override suspend fun syncNow(
        code: String,
        localState: BridgeState,
        requireExisting: Boolean,
    ): BridgeSyncResult = client.syncNow(
        code, localState, requireExisting = requireExisting,
    )
}

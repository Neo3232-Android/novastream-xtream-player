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

// Detail/metadata domain (structure batch): verbatim move
// from AppViewModel as extension functions; state stays in
// the class, zero behaviour change.

private var personPhotosFlushJob: kotlinx.coroutines.Job? = null
internal fun AppViewModel.queuePersonPhoto(key: String, stored: String) {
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
internal fun AppViewModel.schedulePersonPhotosSave() {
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
suspend fun AppViewModel.actorTitlesFor(personName: String): List<StreamItem> {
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
suspend fun AppViewModel.searchPeople(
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


fun AppViewModel.resolvePersonPhoto(name: String) {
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



/**
 * TMDB cast photos for a detail title — ONE request for all cast.
 * Chain: IMDb-ID meta -> TMDB title search (not on IMDb) -> server
 * photos -> per-person TVmaze/Wikidata/Openverse -> initials.
 * Photos also populate personPhotos so actor pages reuse them.
 */
fun AppViewModel.loadTmdbCast(item: StreamItem) {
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
fun AppViewModel.loadActorFilmography(name: String) {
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


internal fun AppViewModel.trailerCacheKey(item: StreamItem): String =
    CatalogQuery.titleKey(item.name) + "|" +
        (CatalogQuery.yearOf(item)?.toString() ?: "")


/**
 * v1.2.102: warm the trailer (search + stream resolve) in the
 * background while the detail page is open, so tapping Trailer
 * starts instantly instead of searching/extracting then.
 */
@androidx.media3.common.util.UnstableApi
fun AppViewModel.preloadTrailer(item: StreamItem) {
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
            // Phase 3 one door: trailer warming is TRAILER
            // lane background work (defers in player/SeeAll/
            // degraded/metered); tapping Trailer itself
            // stays the urgent on-demand path.
            com.neo.novastream.data.PerformanceEngine.run(
                com.neo.novastream.data.PerformanceEngine
                    .Lane.TRAILER,
            ) {
            if (watchingNow) return@run
            val candidates = fetchTrailers(item)
            if (watchingNow) return@run
            candidates.firstOrNull()?.let { candidate ->
                val attempts =
                    TrailerSearch.resolveStream(candidate.videoId)
                if (watchingNow) return@run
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
suspend fun AppViewModel.fetchTrailers(item: StreamItem): List<TrailerCandidate> {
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


fun AppViewModel.cacheTrailerChoice(item: StreamItem, candidate: TrailerCandidate) {
    val key = trailerCacheKey(item)
    val value = listOf(candidate.videoId, candidate.title, candidate.channel)
        .joinToString("|") { it.replace('|', ' ') }
    trailerCache = trailerCache + (key to value)
    viewModelScope.launch(Dispatchers.IO) { metadataRepository.saveTrailerCache(trailerCache) }
}


/** Quarantine provider movie-franchise episode lists at every
 *  entry point (cache, primary, twin) so films can never paint
 *  as a season, even from an old persisted cache. */
internal fun AppViewModel.sanitizedSeriesDetail(
    detail: SeriesDetail,
): SeriesDetail = CatalogQuery.sanitizeSeriesDetail(
    detail,
    _state.value.catalog?.vod.orEmpty(),
)

internal fun AppViewModel.cacheSeriesDetail(
    key: String,
    rawDetail: SeriesDetail,
    fetchedAt: Long = System.currentTimeMillis(),
    persist: Boolean = true,
) {
    val detail = sanitizedSeriesDetail(rawDetail)
    if (detail.episodes.isEmpty()) {
        // Evict any older cached film list for this title.
        synchronized(seriesCache) {
            seriesCache.remove(key)
            seriesCacheAt.remove(key)
            seriesCacheAccessAt.remove(key)
        }
        synchronized(detailCache) { detailCache[key] = detail.item }
        return
    }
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


internal fun AppViewModel.persistNewEpisodes(map: Map<String, Set<String>>) {
    val raw = map.filterValues { it.isNotEmpty() }
        .mapValues { (_, ids) -> ids.joinToString(",") }
    viewModelScope.launch(Dispatchers.IO) {
        runCatching { store.saveNewEpisodes(raw) }
    }
}


/**
 * Mohammed browsed poster surfaces (Home/Movies/Series/
 * Search). Persisted so a NEW badge clears at the next
 * catalog refresh after browsing — and so a background
 * refresh before browsing cannot clear an unseen NEW.
 * Throttled; called periodically while a browse screen shows.
 */
fun AppViewModel.markCatalogBrowsed() {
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
fun AppViewModel.acknowledgeNewEpisodePoster(item: StreamItem) {
    if (item.type != ContentType.SERIES) return
    val catalog = _state.value.catalog ?: return
    val profileId = _state.value.activeProfileId
    if (profileId.isBlank()) return
    val scope = seriesStampScope(profileId, catalog.viaBackupServer)
    // Suppress synchronously so open/back never repaints
    // NEW EP while persistence runs; quality copies expand
    // asynchronously below.
    val openedKey = com.neo.novastream.data.Taste.itemKey(item)
    // v1.2.319: no-op when nothing badged/suppressed yet:
    // unconditional copy recomposed whole Detail every entry.
    val diff0 = _state.value.catalogDiff
    if (openedKey !in diff0.newEpisodeSeriesKeys &&
        openedKey in diff0.suppressedBadgeKeys
    ) return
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
fun AppViewModel.clearNewEpisodeBadge(seriesItemId: String, episodeId: String) {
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


internal fun AppViewModel.scheduleSeriesCacheSave() {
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


internal fun AppViewModel.notifySeriesDetail(key: String, detail: SeriesDetail) {
    val listener = synchronized(seriesDetailListeners) {
        seriesDetailListeners.remove(key)
    }
    listener?.let {
        runCatching { it(sanitizedSeriesDetail(detail)) }
    }
}

private val detailSemaphore = kotlinx.coroutines.sync.Semaphore(2)
internal fun AppViewModel.detailKey(item: StreamItem) =
    detailKey(item, _state.value.activeProfileId)

/**
 * Detail cache key for a CAPTURED profile (audit2 #40):
 * keying by whoever is active at store time filed one
 * profile's detail under another after a mid-fetch switch.
 */
internal fun AppViewModel.detailKey(
    item: StreamItem,
    profileId: String,
) = "${profileId}_${item.type}_${item.id}"


fun AppViewModel.cachedDetail(item: StreamItem): StreamItem? =

    synchronized(detailCache) { detailCache[detailKey(item)] }
fun AppViewModel.cachedSeriesDetail(item: StreamItem): SeriesDetail? =
    synchronized(seriesCache) { seriesCache[detailKey(item)] }
        ?.let { sanitizedSeriesDetail(it) }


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
fun AppViewModel.warmVersions(current: StreamItem, versions: List<StreamItem>) {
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
fun AppViewModel.prefetchEpisodes(item: StreamItem) {
    if (item.type != ContentType.SERIES) return
    // Batch D: dwell prefetch is background work — metered
    // Data saver blocks it. Opening the title still fetches.
    if (!gateAllowed(GateAction.PREFETCH)) return
    if (cachedSeriesDetail(item) != null) return
    val key = detailKey(item)
    if (!dwellAttempted.add(key)) return
    if (dwellAttempted.size > 400) dwellAttempted.clear()
    val inFlight = synchronized(seriesDetailInFlight) {
        key in seriesDetailInFlight
    }
    if (metadataVm.enqueue(item, inFlight)) {
        viewModelScope.launch { episodePrefetchWorker() }
    }
}


internal suspend fun AppViewModel.episodePrefetchWorker() {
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


/**
 * Batch 6/6 detail-hero tier: enqueue the exact
 * POSTER_DETAIL request the detail header paints, on
 * press-down (every card) and dwell (series cards +
 * Featured). No posters-first wait — press intent means
 * the hero is about to be the visible poster; the grid
 * bitmap already paints as its placeholder, this warms
 * the sharper hero over it. Metered Data-saver gate
 * shared with the rest of prefetch; opening the title
 * still loads the hero itself either way.
 */
fun AppViewModel.prefetchDetailHero(item: StreamItem) {
    if (item.type == ContentType.LIVE) return
    if (!gateAllowed(GateAction.PREFETCH)) return
    prefetchArt(
        getApplication<Application>(),
        listOf(item),
        com.neo.novastream.data.ArtSlot.POSTER_DETAIL,
    )
}

/** Fire-and-forget prefetch; deduped, max 2 concurrent, drops
 *  excess so scrolling never queues a request storm. */
fun AppViewModel.prefetchDetail(item: StreamItem) {
    // Hero art first: the VOD-with-plot early return below
    // must not skip it (plot cached != hero decoded).
    prefetchDetailHero(item)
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


suspend fun AppViewModel.fetchVodDetail(rawItem: StreamItem): StreamItem {
    // Stale snapshot/detail id: resolve to the current copy
    // before cache/network so episodes/metadata/play all use
    // the re-uploaded id (v1.2.225).
    val item = resolveCurrentItem(rawItem) ?: rawItem
    val capturedProfile = _state.value.activeProfile
    val capturedKey = capturedProfile?.let {
        detailKey(item, it.id)
    }
    val cachedForProfile = capturedKey?.let { key ->
        synchronized(detailCache) { detailCache[key] }
    }
    cachedForProfile?.let { cached ->
        if (cached.plot.isNotBlank()) return cached
        // Blank-description cache must not stick forever:
        // canonical overview fills it (English fallback).
        val description = EpisodeTitles.fetchTitleDescription(
            cached, L10n.arabic,
        )
        if (description.isBlank()) return cached
        val enriched = cached.copy(plot = description)
        if (capturedKey != null) {
            synchronized(detailCache) {
                detailCache[capturedKey] = enriched
            }
        }
        return enriched
    }
    val profile = capturedProfile ?: return item
    if (profile.type != ProfileType.XTREAM) return item
    val key = detailKey(item, profile.id)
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
                    // Canonical overview when provider plot is
                    // blank or identity-suspect; provider plot is
                    // the fallback, never blank if TMDB has one.
                    val withDescription = if (
                        detail.plot.isBlank() ||
                        com.neo.novastream.data.CanonicalId
                            .typeMismatch(
                                detail.canonicalId, detail.type,
                            )
                    ) {
                        val description = EpisodeTitles
                            .fetchTitleDescription(
                                detail.copy(
                                    plot = if (
                                        com.neo.novastream.data
                                            .CanonicalId
                                            .typeMismatch(
                                                detail.canonicalId,
                                                detail.type,
                                            )
                                    ) "" else detail.plot,
                                ),
                                L10n.arabic,
                            )
                        if (description.isBlank()) detail
                        else detail.copy(plot = description)
                    } else detail
                    if (withDescription !== item) {
                        synchronized(detailCache) {
                            detailCache[key] = withDescription
                        }
                    }
                    recordCastIndex(withDescription)
                    withDescription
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
suspend fun AppViewModel.fetchSeriesDetail(
    rawItem: StreamItem,
    onRefreshed: ((SeriesDetail) -> Unit)? = null,
    hedge: Boolean = true,
): Result<SeriesDetail> {
    val item = resolveCurrentItem(rawItem) ?: rawItem
    // Capture the profile with the key: a switch during
    // the fetch must not refile this detail (audit2 #40).
    val capturedProfileId = _state.value.activeProfileId
    val key = detailKey(item, capturedProfileId)
    if (onRefreshed != null) {
        synchronized(seriesDetailListeners) {
            seriesDetailListeners[key] = onRefreshed
        }
    }
    synchronized(seriesCache) { seriesCache[key] }
        ?.let { sanitizedSeriesDetail(it) }
        ?.let { cached ->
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
        val fresh = cached.episodesBlockedReason.isBlank() &&
            System.currentTimeMillis() - fetchedAt <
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


internal suspend fun AppViewModel.fetchSeriesDetailNetwork(
    item: StreamItem,
    callerKey: String,
    hedge: Boolean = true,
): Result<SeriesDetail> {
    val profile = _state.value.activeProfile
        ?: return Result.failure(Exception("No active profile"))
    // The fetch runs against the CURRENT profile, so the
    // store key is derived from it — never from a stale
    // caller key captured before a switch.
    val key = detailKey(item, profile.id)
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
                                    primaryResult = it.map { detail ->
                                        sanitizedSeriesDetail(detail)
                                    }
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
                                primaryDeferred.await().onSuccess { raw ->
                                    val it = sanitizedSeriesDetail(raw)
                                    if (it.episodes.isNotEmpty()) {
                                        cacheSeriesDetail(key, it)
                                        notifySeriesDetail(key, it)
                                    }
                                }
                            }
                            Result.success(twinWin)
                        } else {
                            val result = primaryResult
                                ?: primaryDeferred.await().map { detail ->
                                    sanitizedSeriesDetail(detail)
                                }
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
                                                episodesBlockedReason = "",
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
                        // Listener may be registered under the
                        // pre-switch caller key.
                        if (callerKey != key) {
                            notifySeriesDetail(callerKey, detail)
                        }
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
internal suspend fun AppViewModel.seriesInfoFast(
    item: StreamItem,
    profile: Profile,
    hedge: Boolean = true,
): Result<SeriesDetail> {
    val primary = viewModelScope.async {
        runCatching {
            sanitizedSeriesDetail(
                api().seriesInfo(
                    effectiveProfile(profile),
                    passwordFor(profile), item,
                )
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
            sanitizedSeriesDetail(
                api().seriesInfo(fallback, passwordFor(profile), item)
            )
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


internal fun AppViewModel.enrichSeriesTitlesInBackground(
    item: StreamItem,
    key: String,
    detail: SeriesDetail,
) {
    viewModelScope.launch(Dispatchers.Default) {
        // needsTitle regex scan over all episodes off-main
        // (v1.2.135); it ran on Main on every cached open.
        // Blank series/episode descriptions also enrich, even
        // on a fresh cache hit — "No description available"
        // must never be the cached final state when a canonical
        // overview exists (Harry Potter, v1.2.260).
        val needsEnrich = detail.episodesBlockedReason
            .isNotBlank() || detail.item.plot.isBlank() ||
            detail.episodes.any {
                EpisodeTitles.needsTitle(it.title) ||
                    it.icon.isBlank() || it.plot.isBlank()
            }
        if (!needsEnrich) {
            // Nothing to enrich: drop listener so it cannot leak.
            synchronized(seriesDetailListeners) {
                seriesDetailListeners.remove(key)
            }
            return@launch
        }
        val enriched = runCatching {
            EpisodeTitles.enrich(detail, L10n.arabic)
        }.getOrDefault(detail)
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
internal suspend fun AppViewModel.seriesEpisodeFallback(
    item: StreamItem,
    profile: Profile,
    primary: SeriesDetail?,
): SeriesDetail? {
    if (profile.type != ProfileType.XTREAM) return null
    // Twin pool is the CURRENT catalog: after a profile
    // switch it belongs to someone else (audit2 #40).
    if (_state.value.activeProfileId != profile.id) return null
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
                episodesBlockedReason = "",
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
                ?.let { sanitizedSeriesDetail(it) }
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


internal fun AppViewModel.similarKey(item: StreamItem, hideAdult: Boolean): String {
    val catalog = _state.value.catalog
    return "${_state.value.activeProfileId}|${catalog?.fetchedAt ?: 0L}|" +
        "${item.type}|${item.id}|$hideAdult|" +
        "${Visibility.hiddenKey(hiddenKeysNow())}|${viewerKey()}|" +
        "${item.genre.hashCode()}|${item.cast.hashCode()}|" +
        // Taste change = new row (hidden/not-for-me/liked).
        "${_state.value.tasteByKey.hashCode()}"
}


fun AppViewModel.cachedSimilar(item: StreamItem): List<ExplainedItem>? {
    if (item.type == ContentType.LIVE) return null
    return synchronized(similarCache) {
        similarCache[similarKey(item, adultHiddenNow())]
    }
}


internal fun AppViewModel.franchiseKey(item: StreamItem, hideAdult: Boolean): String {
    val catalog = _state.value.catalog
    return "${_state.value.activeProfileId}|${catalog?.fetchedAt ?: 0L}|" +
        "${item.type}|${item.id}|$hideAdult|" +
        "${Visibility.hiddenKey(hiddenKeysNow())}|${viewerKey()}|" +
        // Cast arrival can confirm more siblings (F9 rescue).
        "${item.cast.hashCode()}"
}


fun AppViewModel.cachedFranchise(item: StreamItem): List<StreamItem>? {
    if (item.type == ContentType.LIVE) return null
    return synchronized(franchiseCache) {
        franchiseCache[franchiseKey(item, adultHiddenNow())]
    }
}


suspend fun AppViewModel.franchiseFor(item: StreamItem): List<StreamItem> {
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


suspend fun AppViewModel.similarFor(item: StreamItem): List<ExplainedItem> {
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
internal fun AppViewModel.recordCastIndex(item: StreamItem) {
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
internal data class EpgCacheEntry(
    val atMs: Long,
    val programs: List<EpgProgram>,
)


internal fun AppViewModel.cachedEpg(key: String): List<EpgProgram>? =
    synchronized(epgCache) {
        val entry = epgCache[key] ?: return null
        // Transient failures must not stick for 5 minutes
        // (audit2 #40): empty results expire in 60s, real
        // programmes keep the 5-minute cache.
        val ttlMs = if (entry.programs.isEmpty()) {
            60_000L
        } else {
            5 * 60_000L
        }
        if (System.currentTimeMillis() - entry.atMs > ttlMs) {
            epgCache.remove(key)
            null
        } else {
            entry.programs
        }
    }


internal fun AppViewModel.storeEpg(key: String, programs: List<EpgProgram>) {
    synchronized(epgCache) {
        if (epgCache.size > 512) epgCache.clear()
        epgCache[key] =
            EpgCacheEntry(System.currentTimeMillis(), programs)
    }
}


suspend fun AppViewModel.fetchShortEpg(streamId: String): List<EpgProgram> {
    val profile = _state.value.activeProfile ?: return emptyList()
    val key = "${profile.id}|short|$streamId"
    cachedEpg(key)?.let { return it }
    val programs = if (profile.type == ProfileType.STALKER) {
        val item = _state.value.itemIndex["${ContentType.LIVE}_$streamId"]
        if (item == null) {
            emptyList()
        } else {
            runCatching {
                StalkerIntegration.shortEpg(profile, item)
            }.recoverCatching {
                // P3: cancellation is not "no EPG"; never cache it.
                if (it is CancellationException) throw it
                emptyList()
            }.getOrDefault(emptyList())
        }
    } else if (profile.type == ProfileType.M3U) {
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


suspend fun AppViewModel.fetchFullEpg(streamId: String): List<EpgProgram> {
    val profile = _state.value.activeProfile ?: return emptyList()
    val key = "${profile.id}|full|$streamId"
    cachedEpg(key)?.let { return it }
    val programs = if (profile.type == ProfileType.STALKER) {
        // Portal short-EPG is the only guide a MAG portal
        // exposes here; same rows, no catch-up window.
        val item = _state.value.itemIndex["${ContentType.LIVE}_$streamId"]
        if (item == null) {
            emptyList()
        } else {
            runCatching {
                StalkerIntegration.shortEpg(profile, item)
            }.recoverCatching {
                // P3: cancellation is not "no EPG"; never cache it.
                if (it is CancellationException) throw it
                emptyList()
            }.getOrDefault(emptyList())
        }
    } else if (profile.type == ProfileType.M3U) {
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
internal suspend fun AppViewModel.fetchM3uGuidePrograms(
    item: StreamItem?,
): List<EpgProgram> {
    val epgUrl = _state.value.catalog?.epgUrl.orEmpty()
    val channelId = item?.epgChannelId.orEmpty()
    if (epgUrl.isBlank() || channelId.isBlank()) return emptyList()
    // Guide download runs OUTSIDE the mutex (audit2 #40):
    // holding it across a whole XMLTV fetch serialized
    // every channel row behind one slow download. Callers
    // share one in-flight Deferred instead.
    val deferred = m3uGuideMutex.withLock {
        val cached = m3uGuideCache
        val fresh = cached != null && cached.first == epgUrl &&
            System.currentTimeMillis() - cached.second <
            if (cached.third.isEmpty()) 2 * 60_000L else 30 * 60_000L
        if (fresh) {
            return cached.third[channelId].orEmpty()
        }
        val existing = m3uGuideInFlight
        if (existing != null && existing.first == epgUrl) {
            existing.second
        } else {
            val created = viewModelScope.async {
                val nowSec = System.currentTimeMillis() / 1000
                val fetched = api().fetchXmltvGuide(
                    epgUrl,
                    fromEpochSec = nowSec - 31L * 86_400L,
                    toEpochSec = nowSec + 2L * 86_400L,
                )
                m3uGuideMutex.withLock {
                    m3uGuideCache = Triple(
                        epgUrl, System.currentTimeMillis(), fetched,
                    )
                }
                fetched
            }
            m3uGuideInFlight = epgUrl to created
            created
        }
    }
    try {
        return deferred.await()[channelId].orEmpty()
    } finally {
        m3uGuideMutex.withLock {
            if (m3uGuideInFlight?.second === deferred) {
                m3uGuideInFlight = null
            }
        }
    }
}

// ---- Live drawer data (Batch B) ----



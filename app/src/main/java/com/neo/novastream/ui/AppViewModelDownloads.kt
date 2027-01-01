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
import com.neo.novastream.data.SegmentedDownloader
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
import kotlinx.coroutines.isActive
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

// Downloads domain (structure batch): verbatim move from
// AppViewModel as extension functions; zero behaviour change.

/**
 * Download routing (engine routing batch). Lane choice:
 * PREFETCH, not SYNC — auto-resume and subtitle bundling
 * are background fetches competing with posters/ratings
 * for bandwidth (the prefetch class), while SYNC is
 * scheduled state sync. A user-tapped start is an explicit
 * urgent exemption (counted via noteUrgent, registered
 * routed, never delayed); background entry points wait
 * for PREFETCH admission and hold a lease, and a refused
 * lease defers the work intact instead of running
 * unbounded. Pure for tests.
 */
internal object DownloadRouting {
    enum class StartDecision {
        URGENT_USER_TAP, BACKGROUND_ADMISSION,
    }

    enum class BackgroundDecision { RUN, DEFER }

    fun startDecision(userTapped: Boolean): StartDecision =
        if (userTapped) {
            StartDecision.URGENT_USER_TAP
        } else {
            StartDecision.BACKGROUND_ADMISSION
        }

    fun backgroundDecision(
        leaseAcquired: Boolean,
    ): BackgroundDecision =
        if (leaseAcquired) {
            BackgroundDecision.RUN
        } else {
            BackgroundDecision.DEFER
        }
}

fun AppViewModel.downloadSeason(requests: List<PlayRequest>, packId: String = "pack-${System.currentTimeMillis()}"): Int {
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

fun AppViewModel.downloadPack(requests: List<PlayRequest>): Int = downloadSeason(requests)

fun AppViewModel.pauseDownloadPack(packId: String) {
    val entries = _downloadsState.value.downloads.filter { it.packId == packId }
    stopDownloads(entries)
    updateDownloads { list -> list.map { if (it.packId == packId) it.copy(paused = true) else it } }
}
fun AppViewModel.resumeDownloadPack(packId: String) {
    _downloadsState.value.downloads.filter { it.packId == packId && downloadPlayableUri(it) == null }
        .sortedBy { it.queueOrder }.forEach { retryDownload(it) }
}

/**
 * Account connection limit for download parallelism. Unknown
 * (0) means 1: a max-1 account must never see parallel
 * segment connections, and downloads are serialized anyway.
 */
internal fun AppViewModel.downloadMaxConnections(): Int {
    val limit = _state.value.catalog?.account?.maxConnections
        ?: _state.value.homeAccount?.maxConnections
    // Feed the shared connection budget (audit slice 4).
    com.neo.novastream.data.ConnectionBudget
        .setProviderLimit(limit)
    return com.neo.novastream.data.ConnectionBudget
        .effectiveLimit(limit)
}

fun AppViewModel.download(request: PlayRequest): Boolean =
    startDownload(request, reuseEntry = null)

/**
 * Retry/resume a failed download: re-resolve the title from
 * THIS profile's catalog (URLs/credentials are never persisted
 * with the entry), then restart under the SAME entry id and
 * file name so the existing .part resumes instead of a fresh
 * "(2)" copy starting from zero. False when the title/episode
 * is no longer in the catalog.
 */
fun AppViewModel.retryDownload(
    entry: DownloadEntry,
    onResult: (Boolean) -> Unit = {},
) {
    viewModelScope.launch {
        onResult(retryDownloadSuspend(entry))
    }
}

internal suspend fun AppViewModel.retryDownloadSuspend(
    entry: DownloadEntry,
    // False only from maybeAutoResumeDownloads, which
    // already waited for PREFETCH admission and holds a
    // lease; every other caller is a user tap.
    userTapped: Boolean = true,
): Boolean {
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
        return request != null &&
            startDownload(
                request, reuseEntry = entry,
                userTapped = userTapped,
            )
}

/**
 * Auto-resume downloads interrupted by process death
 * (audit integration H): only entries that were running/
 * queued when the process died — never user-paused ones.
 * Runs once a full catalog is published (retry re-resolves
 * from the active profile's catalog, so other profiles'
 * entries wait for their profile), sequentially so series
 * detail fetches never burst the server. A failed
 * re-resolve re-marks the entry paused/resumable instead
 * of leaving it unpaused with no live job. The download
 * service gate still honours Wi-Fi-only/schedule/Data
 * saver, exactly like a manual resume.
 */
internal fun AppViewModel.maybeAutoResumeDownloads() {
    if (autoResumeRunning || pendingAutoResumeIds.isEmpty()) {
        return
    }
    val catalog = _state.value.catalog ?: return
    if (catalog.fetchedAt <= 0L) return // partial: wait full
    val activeProfileId = _state.value.activeProfileId
    val entries = _downloadsState.value.downloads.filter {
        it.downloadId in pendingAutoResumeIds &&
            (it.profileId.isBlank() ||
                it.profileId == activeProfileId) &&
            !downloadsRepository.isActive(it.downloadId)
    }
    if (entries.isEmpty()) return
    autoResumeRunning = true
    viewModelScope.launch {
        try {
            for ((index, entry) in entries.withIndex()) {
                // Engine routing: background resume waits
                // for PREFETCH admission and holds a lease
                // per entry (checkpoint between entries);
                // a refused lease defers this and the
                // remaining entries intact — their ids stay
                // pending for the next publish trigger —
                // instead of resuming unbounded mid-scroll/
                // playback. User-tapped resume never waits
                // (retryDownload path).
                if (index > 0) {
                    val admitted = try {
                        withTimeoutOrNull(10_000L) {
                            com.neo.novastream.data
                                .PerformanceEngine.checkpoint(
                                    com.neo.novastream.data
                                        .PerformanceEngine
                                        .Lane.PREFETCH,
                                )
                            true
                        }
                    } catch (e: CancellationException) {
                        if (!currentCoroutineContext()
                                .isActive
                        ) {
                            throw e
                        }
                        null
                    }
                    if (admitted != true) break
                }
                com.neo.novastream.data.PerformanceEngine
                    .awaitAdmission(
                        com.neo.novastream.data
                            .PerformanceEngine.Lane.PREFETCH,
                    )
                val registration =
                    com.neo.novastream.data.PerformanceEngine
                        .expectRouted(
                            com.neo.novastream.data
                                .PerformanceEngine
                                .Lane.PREFETCH,
                            label = "download-auto-resume",
                        )
                // Watchdog covers the series-detail
                // re-resolve network fetch.
                val lease = com.neo.novastream.data
                    .PerformanceEngine.tryAcquireLease(
                        com.neo.novastream.data
                            .PerformanceEngine.Lane.PREFETCH,
                        label = "download-auto-resume",
                        watchdogMs = 120_000L,
                    )
                if (DownloadRouting.backgroundDecision(
                        leaseAcquired = lease != null,
                    ) == DownloadRouting
                        .BackgroundDecision.DEFER
                ) {
                    registration.close()
                    break
                }
                registration.attach(lease!!)
                try {
                    pendingAutoResumeIds =
                        pendingAutoResumeIds - entry.downloadId
                    updateDownloads {
                        DownloadsViewModel.markPaused(
                            it, entry.downloadId, false,
                        )
                    }
                    downloadsRepository.resume(entry.downloadId)
                    val started = retryDownloadSuspend(
                        entry.copy(paused = false),
                        userTapped = false,
                    )
                    // Success = the resume work completed;
                    // a title gone from the catalog is not
                    // lane sickness for the breaker.
                    lease.close(success = true)
                    if (!started) {
                        updateDownloads {
                            DownloadsViewModel.markPaused(
                                it, entry.downloadId, true,
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    lease.closeCancelled()
                    throw e
                } finally {
                    registration.close()
                }
            }
        } finally {
            autoResumeRunning = false
        }
    }
}

/**
 * Retry the bundled subtitle for one download (audit
 * integration H surface for the Downloads UI): same
 * search/store path as the download-start bundle, for
 * entries whose first attempt found nothing or failed.
 * False when the subtitle language is off or no subtitle
 * was found/stored.
 */
fun AppViewModel.retryDownloadSubtitle(
    entry: DownloadEntry,
    onResult: (Boolean) -> Unit = {},
) {
    // User-tapped: urgent exemption counted, never delayed.
    com.neo.novastream.data.PerformanceEngine.noteUrgent(
        com.neo.novastream.data.PerformanceEngine
            .Lane.PREFETCH,
    )
    viewModelScope.launch(Dispatchers.IO) {
        val ok = bundleSubtitleForEntry(entry)
        withContext(Dispatchers.Main) { onResult(ok) }
    }
}

internal suspend fun AppViewModel.bundleSubtitleForEntry(
    entry: DownloadEntry,
): Boolean {
    val language = _state.value.settings
        .downloadSubtitleLanguage.ifBlank { return false }
    val item = _state.value.itemIndex[
        "${entry.type}_${entry.itemId}"
    ]
    val imdbId = item?.let {
        runCatching { ImdbRatings.ensureImdbId(it) }.getOrNull()
    }
    val (season, episodeNum) =
        if (entry.season > 0 && entry.episodeNum > 0) {
            entry.season to entry.episodeNum
        } else {
            DownloadGroups.seasonEpisode(entry)
        }
    return fetchAndStoreDownloadSubtitle(
        downloadId = entry.downloadId,
        title = entry.title.substringBefore(" —"),
        language = language,
        imdbId = imdbId,
        season = season.takeIf { it > 0 },
        episode = episodeNum.takeIf { it > 0 },
    )
}

/**
 * One bounded startup pass over downloads still missing
 * their bundled subtitle (newest first, sequential,
 * prefetch-gated so Data saver/metered never pays for
 * it). Manual retry stays available per entry via
 * [retryDownloadSubtitle].
 */
internal fun AppViewModel.maybeRetryMissingDownloadSubtitles() {
    // coreReady: settings (subtitle language) actually
    // loaded, never the AppSettings default.
    if (subtitleRetryStarted || !coreReady) return
    val language = _state.value.settings
        .downloadSubtitleLanguage.ifBlank { return }
    if (!gateAllowed(GateAction.PREFETCH)) return
    val entries = DownloadsViewModel.subtitleRetryEntries(
        _downloadsState.value.downloads, language,
    )
    subtitleRetryStarted = true
    if (entries.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
        for ((index, entry) in entries.withIndex()) {
            if (watchingNow) break
            // Engine routing: background subtitle search
            // waits for PREFETCH admission and holds a
            // lease per entry (checkpoint between
            // entries); a refused lease defers the rest
            // and re-arms the pass for the next trigger
            // instead of searching unbounded.
            if (index > 0) {
                val admitted = try {
                    withTimeoutOrNull(10_000L) {
                        com.neo.novastream.data
                            .PerformanceEngine.checkpoint(
                                com.neo.novastream.data
                                    .PerformanceEngine
                                    .Lane.PREFETCH,
                            )
                        true
                    }
                } catch (e: CancellationException) {
                    if (!currentCoroutineContext().isActive) {
                        throw e
                    }
                    null
                }
                if (admitted != true) {
                    subtitleRetryStarted = false
                    break
                }
            }
            com.neo.novastream.data.PerformanceEngine
                .awaitAdmission(
                    com.neo.novastream.data.PerformanceEngine
                        .Lane.PREFETCH,
                )
            val registration = com.neo.novastream.data
                .PerformanceEngine.expectRouted(
                    com.neo.novastream.data.PerformanceEngine
                        .Lane.PREFETCH,
                    label = "download-subtitle-retry",
                )
            val lease = com.neo.novastream.data
                .PerformanceEngine.tryAcquireLease(
                    com.neo.novastream.data.PerformanceEngine
                        .Lane.PREFETCH,
                    label = "download-subtitle-retry",
                    watchdogMs = 120_000L,
                )
            if (DownloadRouting.backgroundDecision(
                    leaseAcquired = lease != null,
                ) == DownloadRouting.BackgroundDecision.DEFER
            ) {
                registration.close()
                subtitleRetryStarted = false
                break
            }
            registration.attach(lease!!)
            try {
                // Success = the search completed; "no
                // subtitle found" is not lane sickness.
                runCatching { bundleSubtitleForEntry(entry) }
                lease.close(success = true)
            } catch (e: CancellationException) {
                lease.closeCancelled()
                throw e
            } finally {
                registration.close()
            }
            delay(250)
        }
    }
}

internal fun AppViewModel.startDownload(
    request: PlayRequest,
    reuseEntry: DownloadEntry?,
    packId: String = "",
    queueOrder: Long = 0L,
    // False only from auto-resume (already admission-
    // gated + leased by the caller); every other entry
    // is a user tap and is never delayed.
    userTapped: Boolean = true,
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
        // Reserve against disk AND existing entries (an entry
        // whose file is not on disk yet still owns its name).
        val taken = _downloadsState.value.downloads
            .map { it.fileName }.toSet()
        var suffix = 2
        while (fileName in taken ||
            (moviesDir != null &&
                DownloadStorage.ownedFileNames(fileName).any {
                    java.io.File(moviesDir, it).exists()
                })
        ) {
            fileName = "$safeTitle ($suffix).$ext"
            suffix++
        }
    }
    // Streamora's own downloader in a foreground service,
    // serialized through one gate and capped at the account's
    // max connections (default 1). No DownloadManager fallback
    // (Phase 5, see below).
    // Negative id = in-app download; positive = legacy DM.
    val episode = request.episodes.getOrNull(request.episodeIndex)
    val ownId = reuseEntry?.downloadId?.takeIf { it < 0 }
        ?: -(System.currentTimeMillis() * 1000L +
            downloadIdCounter.incrementAndGet() % 1000L)
    // Audit2 #23: entry first (state + persist + filename
    // reservation), then start the service. A service that
    // starts before its entry exists can complete/fail into a
    // void the UI never shows.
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
                canonicalId = request.canonicalId,
                releaseYear = request.releaseYear,
            )
        ) + _downloadsState.value.downloads).take(1000)
        _downloadsState.update { it.copy(downloads = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            downloadsRepository.saveEntries(updated)
        }
    }
    fun removeNewEntry() {
        if (reuseEntry != null) return
        val updated = _downloadsState.value.downloads
            .filterNot { it.downloadId == ownId }
        _downloadsState.update { it.copy(downloads = updated) }
        viewModelScope.launch(Dispatchers.IO) {
            downloadsRepository.saveEntries(updated)
        }
    }
    // Engine routing: a user-tapped start is an explicit
    // urgent exemption — counted via noteUrgent,
    // registered routed, and bounded by a PREFETCH lease
    // around the synchronous service start when a slot is
    // free. It is NEVER delayed or refused: no admission
    // wait, and a refused lease still starts immediately.
    // (The download itself then runs in the foreground
    // service under its own gate, outside this lease.)
    val serviceStarted = run {
        val urgent = DownloadRouting.startDecision(
            userTapped,
        ) == DownloadRouting.StartDecision.URGENT_USER_TAP
        val registration = if (urgent) {
            com.neo.novastream.data.PerformanceEngine
                .noteUrgent(
                    com.neo.novastream.data.PerformanceEngine
                        .Lane.PREFETCH,
                )
            com.neo.novastream.data.PerformanceEngine
                .expectRouted(
                    com.neo.novastream.data.PerformanceEngine
                        .Lane.PREFETCH,
                    label = "download-start",
                )
        } else {
            null
        }
        val lease = if (urgent) {
            com.neo.novastream.data.PerformanceEngine
                .tryAcquireLease(
                    com.neo.novastream.data.PerformanceEngine
                        .Lane.PREFETCH,
                    label = "download-start",
                )
        } else {
            null
        }
        if (lease != null) registration?.attach(lease)
        try {
            val started = MediaDownloadService.start(
                context, ownId, request.url, request.title,
                fileName,
                _state.value.settings.effectiveUserAgent(),
                headers = request.httpHeaders,
                fallbackUrl = request.fallbackUrl,
                maxConnections = downloadMaxConnections(),
            )
            lease?.close(success = started)
            started
        } finally {
            registration?.close()
        }
    }
    if (serviceStarted) {
        if (reuseEntry != null) {
            // A manual retry/resume clears the persisted
            // paused/stopped marker for this entry.
            updateDownloads { downloads ->
                DownloadsViewModel.markPaused(
                    downloads, reuseEntry.downloadId, false,
                )
            }
        }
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
            bundleDownloadSubtitle(ownId, request)
        }
        return true
    }
    // Phase 5: NO system-DownloadManager fallback. It handed
    // the credential-bearing stream URL and per-stream headers
    // to a system service that persists them outside the app,
    // and its status/size could not prove the saved file was
    // media (HTML block pages "succeed"). If our foreground
    // service cannot start, fail visibly and let the user
    // retry — credentials never leave the app process.
    if (reuseEntry == null) removeNewEntry()
    return false
}

internal fun AppViewModel.bundleDownloadSubtitle(downloadId: Long, request: PlayRequest) {
    val language = _state.value.settings.downloadSubtitleLanguage.ifBlank { return }
    viewModelScope.launch(Dispatchers.IO) {
        // Engine routing: the download start was the user
        // tap (urgent, already running); this subtitle
        // search is background work — PREFETCH admission
        // + lease before it runs. A refused lease skips
        // the bundle; the startup retry pass and manual
        // per-entry retry still cover it.
        com.neo.novastream.data.PerformanceEngine
            .awaitAdmission(
                com.neo.novastream.data.PerformanceEngine
                    .Lane.PREFETCH,
            )
        val registration = com.neo.novastream.data
            .PerformanceEngine.expectRouted(
                com.neo.novastream.data.PerformanceEngine
                    .Lane.PREFETCH,
                label = "download-subtitle-bundle",
            )
        val lease = com.neo.novastream.data.PerformanceEngine
            .tryAcquireLease(
                com.neo.novastream.data.PerformanceEngine
                    .Lane.PREFETCH,
                label = "download-subtitle-bundle",
                watchdogMs = 120_000L,
            )
        if (DownloadRouting.backgroundDecision(
                leaseAcquired = lease != null,
            ) == DownloadRouting.BackgroundDecision.DEFER
        ) {
            registration.close()
            return@launch
        }
        registration.attach(lease!!)
        try {
            val episode = request.episodes.getOrNull(request.episodeIndex)
            val item = _state.value.itemIndex["${request.type}_${request.itemId}"]
            val imdbId = item?.let { runCatching { ImdbRatings.ensureImdbId(it) }.getOrNull() }
            val title = request.seriesName.ifBlank { request.title.substringBefore(" —") }
            fetchAndStoreDownloadSubtitle(
                downloadId = downloadId,
                title = title,
                language = language,
                imdbId = imdbId,
                season = episode?.season,
                episode = episode?.episodeNum,
            )
            lease.close(success = true)
        } catch (e: CancellationException) {
            lease.closeCancelled()
            throw e
        } finally {
            registration.close()
        }
    }
}

/**
 * Search + store one bundled subtitle (download-start
 * bundle and [retryDownloadSubtitle] share this). Keeps
 * other languages already bundled; replaces only the
 * same-language entry. True only when a subtitle was
 * actually stored on the entry.
 */
internal suspend fun AppViewModel.fetchAndStoreDownloadSubtitle(
    downloadId: Long,
    title: String,
    language: String,
    imdbId: String?,
    season: Int?,
    episode: Int?,
): Boolean = runCatching {
    val result = SubtitleSearch.search(
        title, language, imdbId, season, episode,
    ).firstOrNull() ?: return@runCatching false
    val context = getApplication<Application>()
    val downloaded = SubtitleSearch.download(
        result, context.cacheDir, 0L,
    )
    val dir = java.io.File(
        context.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
        "subtitles",
    ).apply { mkdirs() }
    val fileName = "${downloadId}_${language}.srt"
    val target = java.io.File(dir, fileName)
    val srt = SubtitleSearch.toSrt(
        downloaded.readBytes(), result.format,
    )
    if (srt.isBlank()) return@runCatching false
    target.writeText(srt, Charsets.UTF_8)
    var stored = false
    updateDownloads { list -> list.map { entry ->
        if (entry.downloadId == downloadId) {
            stored = true
            entry.copy(
                subtitles = entry.subtitles.filterNot {
                    it.language.equals(
                        language, ignoreCase = true,
                    )
                } + DownloadSubtitle(
                    language, result.label, fileName, "",
                    target.length(),
                ),
            )
        } else {
            entry
        }
    } }
    stored
}.getOrDefault(false)

/**
 * Local file for a download, or null when missing/incomplete.
 * Completeness matters: a partial file must never be handed to
 * the player as if it were the finished episode.
 */
fun AppViewModel.downloadFile(entry: DownloadEntry): java.io.File? {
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
    // Legacy DownloadManager entry (Phase 5): status/size
    // alone never prove media. A missing DM record no longer
    // trusts mere file existence — the exact recorded size
    // plus a non-HTML head must prove it (see
    // DownloadStorage.legacyDownloadComplete).
    val dm = context.getSystemService(
        Context.DOWNLOAD_SERVICE
    ) as DownloadManager
    var statusSuccessful: Boolean? = null
    var total = -1L
    var downloaded = -1L
    runCatching {
        dm.query(DownloadManager.Query().setFilterById(entry.downloadId))
    }.getOrNull()?.use {
        if (it.moveToFirst()) {
            statusSuccessful = it.getInt(
                it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            ) == DownloadManager.STATUS_SUCCESSFUL
            total = it.getLong(
                it.getColumnIndexOrThrow(
                    DownloadManager.COLUMN_TOTAL_SIZE_BYTES
                )
            )
            downloaded = it.getLong(
                it.getColumnIndexOrThrow(
                    DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR
                )
            )
        }
    }
    val headLooksHtml = runCatching {
        file.inputStream().use { input ->
            val head = ByteArray(512)
            val read = input.read(head)
            read > 0 &&
                SegmentedDownloader.looksLikeHtml(head.copyOf(read))
        }
    }.getOrDefault(true)
    return file.takeIf {
        DownloadStorage.legacyDownloadComplete(
            statusSuccessful = statusSuccessful,
            totalBytes = total,
            downloadedBytes = downloaded,
            fileBytes = file.length(),
            knownSizeBytes = entry.sizeBytes,
            headLooksHtml = headLooksHtml,
        )
    }
}

/**
 * Playable URI for a finished download: the SAF document URI
 * when it lives in the user's folder, else the app file.
 * Null when missing/incomplete (same completeness rules as
 * [downloadFile]).
 */
fun AppViewModel.downloadPlayableUri(entry: DownloadEntry): Uri? {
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
fun AppViewModel.downloadSizeBytes(entry: DownloadEntry): Long {
    if (entry.sizeBytes > 0) return entry.sizeBytes
    if (entry.storageUri.isNotBlank()) {
        return DownloadStorage.documentSize(
            getApplication<Application>(), entry.storageUri,
        ).coerceAtLeast(0L)
    }
    return downloadFile(entry)?.length() ?: 0L
}

// ---- Batch D download controls ----

fun AppViewModel.pauseDownload(entry: DownloadEntry) {
    if (entry.downloadId < 0) {
        downloadsRepository.pause(entry.downloadId)
        updateDownloads {
            DownloadsViewModel.markPaused(it, entry.downloadId, true)
        }
    }
}

fun AppViewModel.resumeDownload(entry: DownloadEntry) {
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
fun AppViewModel.shareDownload(entry: DownloadEntry): Boolean {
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
suspend fun AppViewModel.exportDownload(entry: DownloadEntry, destination: Uri): Boolean =
    withContext(Dispatchers.IO) {
        DownloadStorage.exportTo(
            getApplication<Application>(), entry, destination,
        )
    }


/** Choose/clear the SAF download folder (persistable grant
 *  is taken by the UI before calling this). */
fun AppViewModel.setDownloadFolder(uri: String, name: String) {
    updateSettings {
        it.copy(downloadFolderUri = uri, downloadFolderName = name)
    }
}

fun AppViewModel.clearDownloadFolder() {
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
suspend fun AppViewModel.downloadStorageSummary(): DownloadStorage.StorageSummary =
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
internal fun AppViewModel.orphanFiles(): List<DownloadStorage.FolderFile> {
    val context = getApplication<Application>()
    val entries = _downloadsState.value.downloads
    val activeNames = entries
        .filter { downloadsRepository.isActive(it.downloadId) }
        .flatMap { DownloadStorage.ownedFileNames(it.fileName) }
        .toSet()
    return DownloadStorage.planOrphans(
        files = DownloadStorage.scanAppFolder(context),
        entries = entries,
        activeFileNames = activeNames,
        nowMs = System.currentTimeMillis(),
    )
}

/** Delete orphaned app-folder files; returns bytes freed. */
suspend fun AppViewModel.cleanUpOrphans(): Long = withContext(Dispatchers.IO) {
    DownloadStorage.deleteOrphans(
        getApplication<Application>(), orphanFiles(),
    )
}

/**
 * Play a downloaded title INSIDE the app with our player, offline
 * from the local file. Null when the file is missing.
 */
fun AppViewModel.downloadPlayRequest(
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

/**
 * Download-removal sequencing (phase5-download-remove-
 * awaits-writer): the writer is cancelled AND awaited to
 * completion BEFORE any file is deleted, so a segment can
 * never recreate its .part after deletion. Pure sequencing
 * so the ordering is unit-tested on this exact path;
 * AppViewModel.cancelAndDeleteDownloadFiles is the caller
 * every removal path funnels through.
 */
internal object DownloadRemoval {
    suspend fun cancelWriterThenDelete(
        cancelAndAwaitWriter: suspend () -> Unit,
        deleteFiles: () -> Unit,
    ) {
        cancelAndAwaitWriter()
        deleteFiles()
    }
}

fun AppViewModel.removeDownload(entry: DownloadEntry) {
    // Entry leaves the list immediately; files are deleted
    // only after the writer is cancelled AND awaited
    // (Phase 5 — single removal used to race the writer,
    // which could recreate its .part after deletion).
    updateDownloads { downloads ->
        downloads.filterNot { it.downloadId == entry.downloadId }
    }
    viewModelScope.launch(Dispatchers.IO) {
        cancelAndDeleteDownloadFiles(entry)
    }
}

/**
 * Stop all queued/active downloads in [entries] at once
 * (season episode queues especially). Completed downloads
 * are preserved; stopped in-app downloads keep their entry
 * and .part file so Retry resumes where they left off.
 * Returns how many were actually stopped.
 */
fun AppViewModel.stopDownloads(entries: List<DownloadEntry>): Int {
    val distinct = entries.distinctBy { it.downloadId }
    val inAppIds = distinct.filter { it.downloadId < 0 }
        .map { it.downloadId }
    var stopped = downloadsRepository.stopAll(inAppIds)
    if (inAppIds.isNotEmpty()) {
        // Persist the stop (audit slice 5): a stopped
        // download must not auto-resume after process
        // death. Paused is the persisted "user said no"
        // marker auto-resume already honours; Retry/Resume
        // clears it.
        val stoppedIds = inAppIds.toSet()
        updateDownloads { downloads ->
            downloads.map { entry ->
                if (entry.downloadId in stoppedIds &&
                    entry.storageUri.isBlank() &&
                    entry.sizeBytes <= 0L
                ) {
                    entry.copy(paused = true)
                } else {
                    entry
                }
            }
        }
    }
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
fun AppViewModel.deleteDownloads(entries: List<DownloadEntry>): Int {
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

fun AppViewModel.updateSettings(transform: (AppSettings) -> AppSettings) {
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

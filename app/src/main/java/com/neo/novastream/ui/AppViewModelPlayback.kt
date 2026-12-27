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

// Playback/library domain (structure batch): verbatim move
// from AppViewModel as extension functions; zero behaviour change.

/**
 * Every live channel the drawer may show: parental/hidden
 * rules applied, cached per catalog+visibility state so
 * opening the drawer never re-filters the catalog on the
 * main thread while video plays.
 */
fun AppViewModel.visibleLiveChannels(): List<StreamItem> {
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
fun AppViewModel.visibleLiveCategories(): List<Category> {
    val catalog = _state.value.catalog ?: return emptyList()
    return catalog.liveCategories.filter { category ->
        Visibility.isVisibleCategory(
            ContentType.LIVE, category.id, category.name,
            adultHiddenNow(), hiddenKeysNow(),
        )
    }
}

/** Favorite live channel ids for the active profile. */
fun AppViewModel.favoriteLiveIds(): Set<String> {
    val pid = _state.value.activeProfileId
    return _state.value.favorites.asSequence()
        .filter { it.profileId == pid && it.type == ContentType.LIVE }
        .map { it.itemId }
        .toSet()
}

/** Recently watched live channel ids, most recent first. */
fun AppViewModel.recentLiveIds(): List<String> {
    val pid = _state.value.activeProfileId
    return _progressState.value.history.asSequence()
        .filter { it.profileId == pid && it.type == ContentType.LIVE }
        .map { it.itemId }
        .distinct()
        .take(60)
        .toList()
}

/** Catalog item behind a live/catch-up play request, if known. */
fun AppViewModel.liveItemFor(request: PlayRequest): StreamItem? =
    _state.value.itemIndex["${ContentType.LIVE}_${request.itemId}"]
        ?: request.liveSiblings.firstOrNull { it.id == request.itemId }

// ---- Playback URL building ----

fun AppViewModel.streamUrlFor(item: StreamItem): String {
    if (item.directUrl.isNotBlank()) return item.directUrl
    val profile = _state.value.activeProfile ?: return ""
    // Stalker links are minted per play (create_link);
    // there is no synchronous URL and an Xtream-shaped
    // URL would be wrong. See resolvePlayRequest.
    if (profile.type == ProfileType.STALKER) return ""
    return streamUrlOn(effectiveProfile(profile), profile, item)
}

/**
 * Same title on the profile's other server (backup, or primary
 * when the catalog came from backup), for one-shot player
 * failover. Empty for M3U/direct URLs or no backup configured.
 */
fun AppViewModel.fallbackStreamUrlFor(item: StreamItem): String {
    if (item.directUrl.isNotBlank()) return ""
    val profile = _state.value.activeProfile ?: return ""
    if (profile.type == ProfileType.STALKER) return ""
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
internal fun AppViewModel.alternateVersionUrls(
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

internal fun AppViewModel.streamUrlOn(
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

internal fun AppViewModel.episodeUrls(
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
fun AppViewModel.preconnectPlayback(item: StreamItem) {
    val url = streamUrlFor(item).ifBlank {
        _state.value.activeProfile?.server ?: ""
    }
    if (url.isNotBlank()) com.neo.novastream.data.PlaybackNet.preconnect(url)
}

internal fun AppViewModel.playableDownload(itemId: String, type: ContentType, episodeId: String = ""): DownloadEntry? =
    _downloadsState.value.downloads.firstOrNull { entry ->
        entry.profileId == _state.value.activeProfileId && entry.itemId == itemId && entry.type == type &&
            (episodeId.isBlank() || entry.episodeId == episodeId) && downloadPlayableUri(entry) != null
    }

fun AppViewModel.playRequestFor(item: StreamItem, siblings: List<StreamItem> = emptyList()): PlayRequest {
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
 * Async play resolution (integration K): Stalker channels
 * mint a short-lived link via create_link; every other
 * profile resolves synchronously exactly as before.
 * Null = could not resolve (caller toasts, never plays a
 * blank/wrong URL).
 */
suspend fun AppViewModel.resolvePlayRequest(
    item: StreamItem,
    siblings: List<StreamItem> = emptyList(),
): PlayRequest? {
    val profile = _state.value.activeProfile
    if (profile?.type == ProfileType.STALKER &&
        item.type == ContentType.LIVE
    ) {
        val visibleSiblings = siblings.filter {
            Visibility.isVisible(
                it, adultHiddenNow(), hiddenKeysNow(),
            )
        }.ifEmpty { listOf(item) }
        val request = runCatching {
            StalkerIntegration.resolvePlayRequest(
                profile, item, visibleSiblings,
            )
        }.getOrNull() ?: return null
        viewModelScope.launch {
            store.setLastLiveKey(
                "${_state.value.activeProfileId}|" +
                    "${_state.value.activeViewerId}|${item.id}",
            )
        }
        return request
    }
    return playRequestFor(item, siblings)
}

/** Fire-and-forget [resolvePlayRequest] for tap handlers. */
fun AppViewModel.playItem(
    item: StreamItem,
    siblings: List<StreamItem> = emptyList(),
    onError: () -> Unit = {},
    onPlay: (PlayRequest) -> Unit,
) {
    val profile = _state.value.activeProfile
    if (profile?.type != ProfileType.STALKER) {
        onPlay(playRequestFor(item, siblings))
        return
    }
    viewModelScope.launch {
        val request = resolvePlayRequest(item, siblings)
        if (request != null) onPlay(request) else onError()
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
fun AppViewModel.playFeatured(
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
        playItem(
            currentItem, siblings,
            onError = { onFallback(currentItem) },
            onPlay = onPlay,
        )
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

fun AppViewModel.playRequestForEpisode(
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
suspend fun AppViewModel.playRequestForWatchTogether(
    item: StreamItem,
    season: Int?,
    episode: Int?,
    resumePositionMs: Long = 0L,
    exactEpisode: Boolean = false,
): PlayRequest? {
    if (item.type != ContentType.SERIES) {
        return resolvePlayRequest(item)?.copy(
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
suspend fun AppViewModel.resolveWatchTogetherSwitch(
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
    if (!WatchTogether.isUnambiguous(candidates, identity)) return null
    return playRequestForWatchTogether(
        candidates.first().item, identity.season, identity.episode,
        resumePositionMs = hostPositionMs,
        exactEpisode = identity.type == "SERIES",
    )
}

fun AppViewModel.playRequestForContinue(item: ContinueItem): PlayRequest? {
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
fun AppViewModel.playContinue(rawItem: ContinueItem, onPlay: (PlayRequest) -> Unit) {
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
fun AppViewModel.episodeNavRequest(current: PlayRequest, delta: Int): PlayRequest? {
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
fun AppViewModel.catchupRequest(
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
fun AppViewModel.startOverRequest(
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
fun AppViewModel.goLiveRequest(current: PlayRequest): PlayRequest? {
    // Stalker go-live goes through playItem (async
    // create_link); this sync path must not mint an
    // Xtream-shaped URL for a portal channel.
    if (_state.value.activeProfile?.type ==
        ProfileType.STALKER
    ) {
        return null
    }
    val item = liveItemFor(current) ?: return null
    val siblings = visibleLiveChannels()
        .ifEmpty { current.liveSiblings }
    return playRequestFor(item, siblings)
}

// ---- Favorites / history / continue ----

fun AppViewModel.isFavorite(item: StreamItem): Boolean =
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
internal fun AppViewModel.favKeys(list: List<FavItem>, profileId: String): Set<String> =
    list.asSequence()
        .filter { it.profileId == profileId }
        .map { "${it.type}_${it.itemId}" }
        .toSet()

internal fun AppViewModel.updateFavorites(transform: (List<FavItem>) -> List<FavItem>) {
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

internal fun AppViewModel.updateWatched(transform: (List<FavItem>) -> List<FavItem>) {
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
    sync.schedule()
}

internal fun AppViewModel.updateHistory(transform: (List<HistoryItem>) -> List<HistoryItem>) {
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

internal fun AppViewModel.updateContinue(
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

internal fun AppViewModel.updateHiddenCategories(
    transform: (List<HiddenCategory>) -> List<HiddenCategory>,
) {
    val next = transform(_state.value.hiddenCategories)
    if (next == _state.value.hiddenCategories) return
    _state.update { it.copy(hiddenCategories = next) }
    viewModelScope.launch { store.saveHiddenCategories(next) }
    sync.schedule()
    if (_state.value.catalog != null) refreshDerived()
}

internal fun AppViewModel.updateSearchHistory(transform: (List<String>) -> List<String>) {
    val next = transform(_state.value.searchHistory)
    if (next == _state.value.searchHistory) return
    _state.update { it.copy(searchHistory = next) }
    viewModelScope.launch { store.saveSearchHistory(next) }
}

internal fun AppViewModel.updateReminders(
    transform: (List<EpgReminder>) -> List<EpgReminder>,
) {
    val next = transform(_state.value.reminders)
    if (next == _state.value.reminders) return
    _state.update { it.copy(reminders = next) }
    viewModelScope.launch { store.saveReminders(next) }
}

internal fun AppViewModel.updateDownloads(
    transform: (List<DownloadEntry>) -> List<DownloadEntry>,
) {
    val next = transform(_downloadsState.value.downloads)
    if (next == _downloadsState.value.downloads) return
    _downloadsState.update { it.copy(downloads = next) }
    viewModelScope.launch { downloadsRepository.saveEntries(next) }
    // Downloads are local-only; never trigger Bridge sync.
}

fun AppViewModel.toggleFavorite(item: StreamItem) {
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

fun AppViewModel.recordHistory(request: PlayRequest) {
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

// Sequential compute+apply+persist; splitting risks
// reordering the synchronous save (see body comment).
@Suppress("LongMethod", "CyclomaticComplexMethod", "ReturnCount")
fun AppViewModel.saveContinue(request: PlayRequest, episodeId: String, positionMs: Long, durationMs: Long) {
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
        // Resume-zero guard (audit slice 5): a ticker /
        // stop / error save near zero must not delete the
        // saved Continue/history/download resume. The
        // entry removal below only runs for a real
        // position or a finished title.
        val existingContinue = _progressState.value
            .continueWatching.firstOrNull {
                it.profileId == pid && it.key == key
            }
        val existingDownloadResume = _downloadsState.value
            .downloads.firstOrNull { entry ->
                (request.downloadId != 0L &&
                    entry.downloadId == request.downloadId) ||
                    (entry.profileId == pid &&
                        entry.itemId == request.itemId &&
                        (episodeId.isBlank() ||
                            entry.episodeId == episodeId))
            }?.resumePositionMs ?: 0L
        if (ContinuePersistPolicy.shouldPreserveResume(
                positionMs = positionMs,
                finished = finished0,
                existingPositionsMs = listOf(
                    existingContinue?.positionMs ?: 0L,
                    historyEntry?.positionMs ?: 0L,
                    existingDownloadResume,
                ),
            )
        ) {
            return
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
fun AppViewModel.dismissLiveNow(channel: StreamItem) {
    val pid = _state.value.activeProfileId
    updateSettings {
        it.copy(
            liveNowDismissedKeys = LiveNowDismissals.dismiss(
                it.liveNowDismissedKeys, pid, channel.id,
            ),
        )
    }
}

fun AppViewModel.restoreLiveNow(channel: StreamItem) {
    val pid = _state.value.activeProfileId
    updateSettings {
        it.copy(
            liveNowDismissedKeys = LiveNowDismissals.restore(
                it.liveNowDismissedKeys, pid, channel.id,
            ),
        )
    }
}

fun AppViewModel.removeContinue(item: ContinueItem) {
    updateContinue { CatalogQuery.removeContinueEntry(it, item) }
}

fun AppViewModel.restoreContinue(item: ContinueItem) {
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
fun AppViewModel.removeHistory(item: HistoryItem) {
    updateHistory { CatalogQuery.removeHistoryEntry(it, item) }
}

fun AppViewModel.restoreHistory(item: HistoryItem) {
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
fun AppViewModel.clearRecentWatched() {
    val pid = _state.value.activeProfileId
    updateHistory { CatalogQuery.clearHistoryForProfile(it, pid) }
}

fun AppViewModel.restoreRecentWatched(items: List<HistoryItem>) {
    updateHistory { current ->
        (items + current)
            .distinctBy { "${it.profileId}|${it.type}|${it.itemId}|${it.watchedAt}" }
            .sortedByDescending { it.watchedAt }
    }
}

/** Clear Continue Watching for the active profile only. */
fun AppViewModel.clearContinueWatching() {
    val pid = _state.value.activeProfileId
    updateContinue { CatalogQuery.clearContinueForProfile(it, pid) }
}

fun AppViewModel.restoreContinueWatching(items: List<ContinueItem>) {
    updateContinue { current ->
        (items + current).distinctBy { "${it.profileId}|${it.key}" }
    }
}

// ---- Downloads ----


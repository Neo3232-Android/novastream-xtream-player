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

// Settings/library domain (structure batch): verbatim move
// from AppViewModel as extension functions; zero behaviour change.

suspend fun AppViewModel.setParentalPin(pin: String) {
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

fun AppViewModel.disableParental() {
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
fun AppViewModel.parentalPinLockMessage(): String {
    val settings = _state.value.settings
    return PinSecurity.lockMessage(
        PinSecurity.AttemptState(
            settings.parentalPinFailCount, settings.parentalPinLockUntilMs,
        ),
        System.currentTimeMillis(),
    )
}

fun AppViewModel.appLockPinLockMessage(): String {
    val settings = _state.value.settings
    return PinSecurity.lockMessage(
        PinSecurity.AttemptState(
            settings.appLockPinFailCount, settings.appLockPinLockUntilMs,
        ),
        System.currentTimeMillis(),
    )
}

suspend fun AppViewModel.tryUnlockAdult(pin: String): Boolean = pinMutex.withLock {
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

fun AppViewModel.lockAdult() {
    // ON_STOP fires on every minimize. If already locked,
    // visibility cannot change; refreshing here cleared
    // Featured + every Home row for ~2s on return
    // (Mohammed 2026-12-28).
    if (!_state.value.adultUnlocked) return
    // Visibility-unchanged no-op (v1.2.316): parental off
    // (adult visible either way) or a restricted viewer
    // (adult hidden either way) — re-locking changes no
    // visible title, so skip the derived recompute that
    // blanked/flickered Home on return. The unlock flag
    // still resets, so enabling parental later can never
    // inherit a stale unlock.
    val hiddenBefore = adultHiddenNow()
    _state.update { it.copy(adultUnlocked = false) }
    if (adultHiddenNow() == hiddenBefore) return
    refreshDerived()
}

fun AppViewModel.clearCache() {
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
fun AppViewModel.cacheSizeBytes(): Long = store.cacheSizeBytes()

/** Honest cache sizes, measured off-main (Batch A). */
suspend fun AppViewModel.cacheBreakdown(): com.neo.novastream.data.CacheBudget.Breakdown =
    store.cacheBreakdown()

/**
 * Clear poster (Coil), trailer (SimpleCache) and
 * subtitle/update caches through their owners. Catalog,
 * downloads, settings and profiles are untouched. Returns
 * the fresh breakdown so the UI shows real remaining sizes.
 */
suspend fun AppViewModel.clearMediaCaches(): com.neo.novastream.data.CacheBudget.Breakdown {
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

fun AppViewModel.clearHistory() {
    updateHistory { emptyList() }
}

fun AppViewModel.clearFavorites() {
    updateFavorites { emptyList() }
}

fun AppViewModel.clearContinue() {
    updateContinue { emptyList() }
}


// ---- v1.2.0 features ----

internal fun AppViewModel.favItemOf(item: StreamItem) = FavItem(
    profileId = _state.value.activeProfileId, type = item.type, itemId = item.id,
    name = item.name, icon = item.icon, ext = item.ext,
    directUrl = item.directUrl, addedAt = System.currentTimeMillis(),
    categoryId = item.categoryId, isAdult = AdultFilter.isAdult(item),
    viewerId = _state.value.activeViewerId,
    canonicalId = item.canonicalId,
    releaseYear = CatalogQuery.yearOf(item) ?: 0,
)

// Heart = My List (merged v1.2.8): one list, one toggle.

fun AppViewModel.toggleWatchlist(item: StreamItem) = toggleFavorite(item)

fun AppViewModel.isWatched(item: StreamItem): Boolean =
    "${item.type}_${item.id}" in _state.value.watchedKeys

fun AppViewModel.toggleWatched(item: StreamItem) {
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
fun AppViewModel.setTasteSignal(item: StreamItem, signal: TasteSignal) {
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
    sync.schedule()
}

/**
 * Group mutations apply to state synchronously, then persist.
 * The old launch-then-read-state shape let two rapid toggles
 * read the same stale list and overwrite each other (the second
 * save silently undid the first) while DataStore caught up.
 */
internal fun AppViewModel.updateFavGroups(transform: (List<FavGroup>) -> List<FavGroup>) {
    val next = transform(_state.value.favGroups)
    if (next == _state.value.favGroups) return
    allFavGroups = ViewerProfiles.replaceSlice(
        allFavGroups, _state.value.activeProfileId, currentViewer(),
        { it.profileId }, { it.viewerId }, next,
    )
    _state.update { it.copy(favGroups = next) }
    val full = allFavGroups
    viewModelScope.launch { store.saveFavGroups(full) }
    sync.schedule()
}

fun AppViewModel.createFavGroup(name: String) {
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

fun AppViewModel.renameFavGroup(id: String, name: String) {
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

fun AppViewModel.deleteFavGroup(id: String) {
    updateFavGroups { groups -> groups.filterNot { it.id == id } }
}

fun AppViewModel.toggleItemInGroup(groupId: String, item: StreamItem) {
    updateFavGroups { groups ->
        CatalogQuery.toggleGroupItem(
            groups, groupId, "${item.type}_${item.id}",
        )
    }
}

fun AppViewModel.isCategoryHidden(type: ContentType, categoryId: String): Boolean =
    _state.value.hiddenCategories.any {
        it.profileId == _state.value.activeProfileId &&
            it.type == type && it.categoryId == categoryId
    }

fun AppViewModel.toggleCategoryHidden(type: ContentType, categoryId: String) {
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

fun AppViewModel.recordSearch(query: String) {
    updateSearchHistory { CatalogQuery.updatedSearchHistory(it, query) }
}

fun AppViewModel.clearSearchHistory() {
    updateSearchHistory { emptyList() }
}

/** Remove one recent/saved search (Search redesign row X). */
fun AppViewModel.removeSearchHistory(query: String) {
    updateSearchHistory { history ->
        history.filterNot { it.equals(query.trim(), ignoreCase = true) }
    }
}

/** Schedule an EPG reminder 5 minutes before the programme. False if too late. */
fun AppViewModel.addReminder(channel: StreamItem, program: EpgProgram): Boolean {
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

fun AppViewModel.removeReminder(reminder: EpgReminder) {
    removeReminderAlarm(reminder)
    updateReminders { reminders ->
        reminders.filterNot { it.id == reminder.id }
    }
}

/** Server health: latency + account status for the active profile. */
suspend fun AppViewModel.serverHealth(): Result<String> {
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
            ProfileType.STALKER -> {
                val portal = StalkerIntegration.testProfile(
                    profile.server,
                    StalkerIntegration.macFor(profile),
                ) ?: throw StalkerException(
                    "The portal did not accept this MAC address.",
                )
                AccountInfo(
                    status = portal.status.ifBlank { "Active" },
                    expDate = portal.expiryEpochSec,
                )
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

fun AppViewModel.surprisePick(type: ContentType? = null): StreamItem? {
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
suspend fun AppViewModel.surprisePickFiltered(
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
fun AppViewModel.moveProfile(id: String, delta: Int) {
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
fun AppViewModel.toggleEpisodeWatched(series: StreamItem, episode: Episode) {
    val pid = _state.value.activeProfileId
    updateHistory { history ->
        MediumLater.toggleEpisodeWatched(
            history, pid, series, episode,
            System.currentTimeMillis(),
        )
    }
}


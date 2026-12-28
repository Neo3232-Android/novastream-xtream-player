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

// Bridge snapshot/apply + diagnostics + app-lock PIN
// (integration K god split): cohesive AppViewModel
// extension functions, verbatim from AppViewModel.kt,
// same package. Shared members are internal, not public.
// ---- Private Bridge (opt-in encrypted sync) ----

internal fun AppViewModel.bridgeSnapshot(): BridgeSync.Snapshot {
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
        appVersion = installedVersion(),
        watched = allWatched,
        favGroups = allFavGroups,
        hiddenCategories = _state.value.hiddenCategories,
        tasteSignals = allTaste,
    )
}

internal fun AppViewModel.bridgeDataReady(): Boolean =
    coreReady && viewersReady && activeViewersReady &&
        bridgeContinueReady && sync.ready

internal suspend fun AppViewModel.applyBridgeApplied(applied: BridgeSync.Applied) {
    sync.applying = true
    try {
        allFavorites = applied.favorites
        allHistory = applied.history
        allContinue = applied.continueWatching
        allWatched = applied.watched
        allFavGroups = applied.favGroups
        allTaste = applied.tasteSignals
        allViewers = applied.viewers
        val profilesChanged = applied.profiles.isNotEmpty() &&
            applied.profiles != _state.value.profiles
        if (profilesChanged) {
            _state.update { it.copy(profiles = applied.profiles) }
        }
        globalSettings = applied.globalSettings
        invalidateContinueHistoryPersist(
            applied.continueWatching, applied.history,
        )
        val hiddenChanged = applied.hiddenCategories !=
            _state.value.hiddenCategories
        if (hiddenChanged) {
            _state.update {
                it.copy(
                    hiddenCategories = applied.hiddenCategories,
                )
            }
        }
        publishViewerState()
        // Audit2 #9: one batch edit; if a local edit landed
        // while it saved, re-save current state (bounded), so
        // the apply never overwrites it on disk.
        var snapshot = applied
        for (attempt in 0 until 3) {
            withContinuePersistLock {
            store.saveBridgeBatch(
                profiles = if (profilesChanged) {
                    _state.value.profiles
                } else {
                    null
                },
                hiddenCategories = _state.value.hiddenCategories,
                watched = allWatched,
                favGroups = allFavGroups,
                tasteSignals = allTaste,
                favorites = allFavorites,
                continueWatching = allContinue,
                history = allHistory,
                settings = globalSettings,
                viewers = allViewers,
            )
            }
            val unchanged =
                allFavorites == snapshot.favorites &&
                    allHistory == snapshot.history &&
                    allContinue == snapshot.continueWatching &&
                    allWatched == snapshot.watched &&
                    allFavGroups == snapshot.favGroups &&
                    allTaste == snapshot.tasteSignals &&
                    allViewers == snapshot.viewers &&
                    globalSettings == snapshot.globalSettings &&
                    _state.value.hiddenCategories ==
                    snapshot.hiddenCategories
            if (unchanged) break
            snapshot = snapshot.copy(
                favorites = allFavorites,
                history = allHistory,
                continueWatching = allContinue,
                watched = allWatched,
                favGroups = allFavGroups,
                tasteSignals = allTaste,
                viewers = allViewers,
                globalSettings = globalSettings,
                hiddenCategories = _state.value.hiddenCategories,
            )
        }
        if (hiddenChanged && _state.value.catalog != null) {
            refreshDerived()
        }
    } finally {
        sync.applying = false
    }
}

/** Safe Bridge debug report (no credentials, URLs or pairing code). */
fun AppViewModel.bridgeDebugExport(): String {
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
fun AppViewModel.diagnosticsExport(): String {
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
            "featuredCardStyle" to s.featuredCardStyle.name,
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

fun AppViewModel.clearDiagnostics() = Diagnostics.clear()
fun AppViewModel.diagnosticsPreview(): String =
    if (_state.value.settings.diagnosticsEnabled) Diagnostics.snapshotText()
    else "Diagnostics collection is off. Turn it on to record local, redacted events."

suspend fun AppViewModel.setAppLockPin(pin: String) {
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

fun AppViewModel.disableAppLock() {
    updateSettings {
        it.copy(
            appLockEnabled = false, appLockPinHash = "",
            appLockPinFailCount = 0, appLockPinLockUntilMs = 0L,
        )
    }
}

suspend fun AppViewModel.tryAppLock(pin: String): Boolean = pinMutex.withLock {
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

fun AppViewModel.lastLiveItem(): StreamItem? {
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


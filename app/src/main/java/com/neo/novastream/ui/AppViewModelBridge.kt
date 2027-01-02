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
import com.neo.novastream.player.DlnaRelay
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
    // Phase 5 atomic apply: capture previous state first.
    // Disk is one DataStore batch edit, but in-memory used to
    // swap before it — a failed/cancelled save left memory
    // diverged from disk with no way back. On failure every
    // field still holding the applied value rolls back
    // (BridgeSync.rollbackApplied); a field edited live
    // during the apply is kept.
    val previous = BridgeSync.Applied(
        favorites = allFavorites,
        history = allHistory,
        continueWatching = allContinue,
        downloads = emptyList(),
        globalSettings = globalSettings,
        viewers = allViewers,
        profiles = _state.value.profiles,
        representedIds = emptyMap(),
        deviceNames = emptyList(),
        watched = allWatched,
        favGroups = allFavGroups,
        hiddenCategories = _state.value.hiddenCategories,
        tasteSignals = allTaste,
    )
    var snapshot = applied
    var hiddenChanged = false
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
        hiddenChanged = applied.hiddenCategories !=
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
    } catch (e: Exception) {
        val current = snapshot.copy(
            favorites = allFavorites,
            history = allHistory,
            continueWatching = allContinue,
            watched = allWatched,
            favGroups = allFavGroups,
            tasteSignals = allTaste,
            viewers = allViewers,
            profiles = _state.value.profiles,
            globalSettings = globalSettings,
            hiddenCategories = _state.value.hiddenCategories,
        )
        val rolled = BridgeSync.rollbackApplied(
            current, snapshot, previous,
        )
        allFavorites = rolled.favorites
        allHistory = rolled.history
        allContinue = rolled.continueWatching
        allWatched = rolled.watched
        allFavGroups = rolled.favGroups
        allTaste = rolled.tasteSignals
        allViewers = rolled.viewers
        globalSettings = rolled.globalSettings
        if (rolled.profiles.isNotEmpty() &&
            rolled.profiles != _state.value.profiles
        ) {
            _state.update { it.copy(profiles = rolled.profiles) }
        }
        if (rolled.hiddenCategories !=
            _state.value.hiddenCategories
        ) {
            _state.update {
                it.copy(hiddenCategories = rolled.hiddenCategories)
            }
        }
        invalidateContinueHistoryPersist(
            rolled.continueWatching, rolled.history,
        )
        publishViewerState()
        throw e
    } finally {
        sync.applying = false
    }
    if (hiddenChanged && _state.value.catalog != null) {
        refreshDerived()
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
            "titleCardStyle" to s.titleCardStyle.name,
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
    ) + "\n" + Diagnostics.snapshotText() +
        if (s.diagnosticsEnabled) "" else
            "\nFrame/event diagnostics collection is off (opt-in). " +
                "Crash recording is always on, local only."
}

/** Approved local-only report preview. The sheet and the
 *  shared/copied text are built from these same fields, so
 *  Mohammed checks exactly what would leave the phone. */
internal data class DiagnosticsReportPreview(
    val text: String,
    val collectionEnabled: Boolean,
    val frameTotal: Int,
    val frameJanky: Int,
    val frameP95Ms: Long,
    val recentFrameMs: List<Long>,
    val updaterLines: List<String>,
    val castLines: List<String>,
)

/** Re-redact relay diagnostics for the report. Relay events
 *  are already URL-free, but exception text / LAN addresses
 *  can appear; nothing address-like survives this pass. */
internal fun redactCastDiagnostics(raw: String): List<String> =
    raw.lines()
        .map { line ->
            AppLog.redact(line)
                .replace("[url]", "****")
                .replace("[host]", "****")
                .replace("[token]", "****")
                .replace("[credentials]", "****")
                .replace("[email]", "****")
                .replace(
                    Regex("""\b(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?\b"""),
                    "****",
                )
                .trim()
        }
        .filter { it.isNotBlank() }
        .takeLast(8)

internal suspend fun AppViewModel.diagnosticsReportPreview():
    DiagnosticsReportPreview {
    val context = getApplication<Application>()
    val enabled = _state.value.settings.diagnosticsEnabled
    val frames = if (enabled) {
        Diagnostics.frameStats()
    } else {
        Diagnostics.FrameStats(0, 0, 0L, emptyList())
    }
    val lastCheckMs = runCatching {
        store.updateLastCheck.first()
    }.getOrDefault(0L)
    val update = _updateState.value
    val installerPresent = withContext(Dispatchers.IO) {
        Updater.installerPresent(context)
    }
    val updaterLines = listOf(
        "Installed version: ${installedVersion().ifBlank { "unknown" }}",
        "Last update check: " + if (lastCheckMs > 0L) {
            com.neo.novastream.data.LocalTimestamp.format(lastCheckMs)
        } else {
            "never"
        },
        when {
            update.updateChecking -> "Update check: running"
            update.availableUpdates.isNotEmpty() ->
                "Update available: " +
                    update.availableUpdates.first().versionName
            else -> "Update available: none known"
        },
        "Installer file: " + if (installerPresent) {
            "present"
        } else {
            "not present / cleaned after update"
        },
    )
    val castLines = if (enabled) {
        redactCastDiagnostics(DlnaRelay.diagnostics())
    } else {
        emptyList()
    }
    val jankPercent = if (frames.total > 0) {
        frames.janky * 100.0 / frames.total
    } else {
        0.0
    }
    val text = buildString {
        append(diagnosticsExport())
        appendLine()
        appendLine("Jank frames")
        if (!enabled) {
            appendLine(
                "Diagnostics collection is off; no frame " +
                    "or cast samples were recorded.",
            )
        } else if (frames.total == 0) {
            appendLine(
                "No frame samples yet. Scroll Home or " +
                    "Series, then create the report again.",
            )
        } else {
            appendLine(
                "${frames.total} frames · ${frames.janky} " +
                    "janky over 16 ms (" +
                    String.format(
                        java.util.Locale.US, "%.1f", jankPercent,
                    ) + "%) · p95 frame ${frames.p95Ms} ms",
            )
        }
        appendLine()
        appendLine("Updater state")
        updaterLines.forEach { appendLine(it) }
        appendLine()
        appendLine("Cast log (redacted)")
        if (castLines.isEmpty()) {
            appendLine("No cast relay events recorded.")
        } else {
            castLines.forEach { appendLine(it) }
        }
        appendLine()
        appendLine(
            "Not included: passwords, server address, history.",
        )
        append(
            "Local only. Nothing was sent automatically.",
        )
    }
    return DiagnosticsReportPreview(
        text = text,
        collectionEnabled = enabled,
        frameTotal = frames.total,
        frameJanky = frames.janky,
        frameP95Ms = frames.p95Ms,
        recentFrameMs = frames.recentMs,
        updaterLines = updaterLines,
        castLines = castLines,
    )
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


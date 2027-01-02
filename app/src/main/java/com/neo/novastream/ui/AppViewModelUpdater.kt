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
import com.neo.novastream.data.InstallStatusStore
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

// Updater domain (structure batch): verbatim move from
// AppViewModel as extension functions; zero behaviour change.

// ---- In-app updater ----

fun AppViewModel.installedVersion(): String = runCatching {
    getApplication<Application>().packageManager
        .getPackageInfo(getApplication<Application>().packageName, 0)
        .versionName.orEmpty()
}.getOrDefault("")

/**
 * Self-update kills the process; the persisted install result
 * is reported on next launch/foreground instead of dying as a
 * generic error (v1.2.234). True when a failure message wins
 * this round (consumed once); installing/confirmation returns
 * false so the update dialog stays reachable for recovery.
 */
private suspend fun AppViewModel.surfaceInstallResult(): Boolean {
    // Audit2 #43: cleanup (MediaStore query/delete) and the
    // install-record read run off Main, never on the foreground
    // check path.
    val message = withContext(Dispatchers.IO) {
        // Proven-success installer cleanup before the record
        // is consumed (cancel/failure keeps APK for retry).
        runCatching {
            Updater.cleanupInstalledUpdate(
                getApplication<Application>(), installedVersion(),
            )
        }.onFailure {
            AppLog.w("updater") { "installer cleanup failed" }
        }
        runCatching {
            InstallStatusStore.consumeMessage(
                getApplication<Application>(), installedVersion(),
            )
        }.getOrNull()
    } ?: return false
    _updateState.update {
        it.copy(updateProgress = -1, updateStatus = message)
    }
    return !message.startsWith("Updated to") &&
        message != "Update installed" &&
        message != "Installing update…" &&
        !message.startsWith("Confirm the update")
}

/** Last automatic check (in-memory only, brief de-dupe). */
@Volatile private var lastAutoUpdateCheckMs = 0L

/** GitHub rate-limit horizon: no checks (auto or manual
 *  network) until this passes; dialog/badge state kept. */
@Volatile private var updateRateLimitedUntilMs = 0L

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
suspend fun AppViewModel.checkForUpdates(manual: Boolean) {
    if (_updateState.value.updateChecking) return
    // Surface install result, but never let it swallow the
    // automatic check for this foreground.
    surfaceInstallResult()
    // Manifest check is a tiny ETag request; Data saver
    // still gates the APK download, not discovering updates.
    val now = System.currentTimeMillis()
    if (!UpdaterFlow.autoCheckDue(
            manual, now, lastAutoUpdateCheckMs,
        )
    ) return
    if (!manual) lastAutoUpdateCheckMs = now
    _updateState.update { it.copy(updateChecking = true) }
    try {
        val outcome = Updater.fetchReleasesOutcome(
            installedVersion(),
            forceRefresh = manual,
        )
        if (outcome.rateLimitedUntilMs > now) {
            updateRateLimitedUntilMs = outcome.rateLimitedUntilMs
        }
        val releases = outcome.releases
        store.setUpdateLastCheck(now)
        val newer = Updater.newerReleases(releases, installedVersion())
        if (newer.isEmpty()) {
            // Phase 6: only a successful check that saw
            // releases may clear a known update; a transient
            // failure keeps the badge/dialog data.
            val clearKnown = UpdaterFlow.clearsKnownUpdate(
                outcome.failed, releases.size,
            )
            _updateState.update {
                it.copy(
                    availableUpdates = if (clearKnown) {
                        emptyList()
                    } else {
                        it.availableUpdates
                    },
                    updateStatus = if (manual) {
                        if (outcome.rateLimitedUntilMs > now) {
                            val mins = (
                                (outcome.rateLimitedUntilMs - now) /
                                    60_000L
                                ).coerceAtLeast(1L)
                            "GitHub rate limit — try again in ~" +
                                mins + " min"
                        } else if (releases.isEmpty()) {
                            when (outcome.error) {
                                Updater.CheckError.DNS ->
                                    "Couldn't reach the update " +
                                        "server (network name lookup " +
                                        "failed)"
                                Updater.CheckError.TLS ->
                                    "Update check failed (secure " +
                                        "connection error)"
                                Updater.CheckError.TIMEOUT ->
                                    "Update check timed out — " +
                                        "try again"
                                Updater.CheckError.HTTP ->
                                    "Update server error (" +
                                        outcome.httpCode + ") — " +
                                        "try again later"
                                Updater.CheckError.PARSE ->
                                    "Update information was " +
                                        "unreadable — try again later"
                                else ->
                                    "Couldn't check for updates " +
                                        "(offline?)"
                            }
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
        val suppressed = UpdaterFlow.laterSuppressesPop(
            manual, dismissed, newer.first().versionName, now,
        )
        // v1.2.415: badge/status immediately, but an
        // automatic dialog never pops mid-scroll or into
        // the startup settle. Manual checks still show at
        // once; auto-pop waits for gate idle, then shows
        // only if that exact update is still available.
        _updateState.update {
            it.copy(
                availableUpdates = newer,
                showUpdateDialog = manual && !suppressed,
                updateStatus = UpdaterFlow.availableStatus(
                    newer.first().versionName,
                ),
            )
        }
        if (!manual && !suppressed) {
            val version = newer.first().versionName
            viewModelScope.launch {
                com.neo.novastream.data.BackgroundWorkGate
                    .awaitIdleStrict(staggerMs = 2_000L)
                if (_updateState.value.availableUpdates
                        .firstOrNull()?.versionName == version &&
                    !_updateState.value.updateInstalling
                ) {
                    _updateState.update {
                        it.copy(showUpdateDialog = true)
                    }
                }
            }
        }
    } finally {
        _updateState.update { it.copy(updateChecking = false) }
    }
}

fun AppViewModel.checkForUpdatesManual() {
    viewModelScope.launch { checkForUpdates(manual = true) }
}

/** Auto-pop check on every foreground (MainActivity.onResume). */
fun AppViewModel.checkForUpdatesOnForeground() {
    // Audit2 #3: back in the app while updateInstalling is set
    // means the system installer returned/cancelled (a successful
    // replace kills this process). Clear the wedge so Update can
    // be tapped again.
    if (_updateState.value.updateInstalling) {
        _updateState.update {
            it.copy(updateInstalling = false, updateProgress = -1)
        }
    }
    viewModelScope.launch { delay(1500); checkForUpdates(manual = false) }
}

fun AppViewModel.openUpdateDialog() {
    if (_updateState.value.availableUpdates.isNotEmpty()) {
        _updateState.update { it.copy(showUpdateDialog = true) }
    } else {
        checkForUpdatesManual()
    }
}


/**
 * "Later": close now, remind again after 24h (badge remains).
 * Works WHILE downloading too (v1.2.51: it was gated on
 * !downloading, so tapping Later during a download did nothing):
 * cancels the download job and resets progress.
 */
fun AppViewModel.dismissUpdate() {
    // Installing: Later only hides the dialog; the system
    // installer keeps installing and status stays in Settings.
    // Never cancel/reset mid-install (v1.2.237).
    if (_updateState.value.updateInstalling) {
        _updateState.update { it.copy(showUpdateDialog = false) }
        return
    }
    val latest = _updateState.value.availableUpdates.firstOrNull()
    updateDownloadJob?.cancel()
    updateDownloadJob = null
    _updateState.update {
        it.copy(
            showUpdateDialog = false,
            updateProgress = -1,
            updateStatus = if (latest != null) {
                UpdaterFlow.availableStatus(latest.versionName)
            } else it.updateStatus,
        )
    }
    if (latest != null) {
        viewModelScope.launch {
            store.setUpdateDismissed(
                UpdaterFlow.dismissedRecord(
                    latest.versionName,
                    System.currentTimeMillis(),
                )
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
fun AppViewModel.downloadAndInstallUpdate() {
    val latest = _updateState.value.availableUpdates.firstOrNull() ?: return
    // Audit1 #9: synchronous guard + progress before launching,
    // so a double-tap cannot start two downloads.
    if (_updateState.value.updateProgress >= 0 ||
        _updateState.value.updateInstalling ||
        updateDownloadJob?.isActive == true
    ) return
    val app = getApplication<Application>()
    _updateState.update {
        it.copy(
                updateProgress = 0, updateProgressFraction = 0f,
                updateDownloadedBytes = 0L,
                updateTotalBytes = latest.apkSize,
                updateSpeedBytesPerSec = 0L,
                updateEtaSeconds = -1L,
                updateStatus = "Downloading…",
            )
    }
    updateDownloadJob = viewModelScope.launch {
        // Batch D: the APK download waits on metered data while
        // Data saver is on — but installing an already-downloaded
        // APK needs no network and always proceeds. The cached
        // digest check runs off-main (Audit2 #3).
        val gateReason = gateBlockReason(GateAction.UPDATE_DOWNLOAD)
        if (gateReason != null &&
            withContext(Dispatchers.IO) {
                Updater.cachedApk(app, latest)
            } == null
        ) {
            _updateState.update {
                it.copy(updateProgress = -1, updateStatus = gateReason)
            }
            return@launch
        }
        val file = try {
            Updater.downloadApk(app, latest) { progress ->
                _updateState.update {
                    it.copy(
                        updateProgress = progress.percent,
                        updateProgressFraction = progress.fraction,
                        updateDownloadedBytes = progress.bytes,
                        updateTotalBytes = progress.total,
                        updateSpeedBytesPerSec =
                            progress.speedBytesPerSec,
                        updateEtaSeconds = progress.etaSeconds,
                    )
                }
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
        // Installing phase (v1.2.237, Mohammed's flow):
        // staging progress in-dialog, then the Android
        // system installer pops up — tap Install, Android
        // installing screen, Open/Done. No silent install,
        // no app-will-close line.
        _updateState.update {
            it.copy(
                updateInstalling = true,
                updateProgress = 0,
                updateStatus = "Opening Android installer… " +
                    "tap Install",
            )
        }
        val result = Updater.installApk(
            app, file, latest.versionName,
            onProgress = { percent ->
                _updateState.update {
                    if (it.updateInstalling) {
                        it.copy(
                            updateProgress = maxOf(
                                it.updateProgress, percent,
                            ),
                        )
                    } else it
                }
            },
        )
        when (result) {
            is Updater.InstallResult.Launched -> Unit
            // Dialog + progress above; system installer pops
            // via the receiver, callbacks finish the state.
            is Updater.InstallResult.AlreadyInstalling -> {
                // Bring the system installer screen back.
                Updater.openPendingInstall(app)
            }
            Updater.InstallResult.NeedsPermission -> {
                _updateState.update {
                    it.copy(
                        updateInstalling = false,
                        updateProgress = -1,
                        updateStatus = "Allow Streamora to install " +
                            "updates, then tap Update again",
                    )
                }
                Updater.openInstallPermissionSettings(app)
            }
            is Updater.InstallResult.Failed ->
                _updateState.update {
                    it.copy(
                        updateInstalling = false,
                        updateProgress = -1,
                        updateStatus = "Update failed: " +
                            result.reason,
                    )
                }
        }
    }
}

// ---- Catalog ----

/** Manual refresh — always available; auto-refresh interval is in Settings. */
fun AppViewModel.refreshCatalog() {
    val profile = _state.value.activeProfile ?: return
    catalogRefreshPromptDeferredUntilMs = 0L
    _state.update {
        it.copy(catalogRefreshPrompt = false, pendingAutoRefresh = false)
    }
    loadCatalog(profile, manualRefresh = true)
}

/** Later on the due prompt: defer re-prompting for an hour. */
fun AppViewModel.deferCatalogRefreshPrompt() {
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
fun AppViewModel.refreshCatalogFromPrompt() {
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


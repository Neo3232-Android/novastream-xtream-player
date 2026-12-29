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

// Backup export/import (integration K god split): cohesive
// AppViewModel extension functions, verbatim from
// AppViewModel.kt, same package. Members it touches are
// internal (module-only), never public API.
// ---- Backup (complete; Batch D) ----
// Plain export: passwords stripped, credential URLs redacted.
// Encrypted export (passphrase): complete, passwords included.
// Import always goes through a preview first in the UI.

/** Strip credential query params / userinfo from URLs before export. */
internal fun AppViewModel.redactUrl(value: String): String =
    com.neo.novastream.data.CredentialUrls.redact(value)

/**
 * Build the complete backup payload. [includeSecrets] is
 * only true for the encrypted flavour: profile passwords
 * are decrypted from the device keystore into the payload
 * (which is then passphrase-encrypted before it touches
 * disk) and URLs stay unredacted. PIN/kids/app-lock state
 * and the SAF folder grant are device-local and stripped
 * either way.
 */
internal fun AppViewModel.buildBackup(includeSecrets: Boolean): BackupData {
    val s = _state.value
    fun url(value: String): String =
        if (includeSecrets) value else redactUrl(value)
    return BackupData(
        exportedAtMs = System.currentTimeMillis(),
        appVersion = installedVersion(),
        includesPasswords = includeSecrets,
        profiles = s.profiles.map { profile ->
            profile.copy(
                passwordEnc = if (includeSecrets) {
                    // Plain password inside the encrypted
                    // envelope; re-encrypted with the new
                    // device's keystore on import. The stored
                    // keystore ciphertext would be useless on
                    // another device.
                    passwordFor(profile)
                } else {
                    ""
                },
                // MAC follows the password rule: plain
                // inside the encrypted envelope only,
                // stripped from plain backups (the stored
                // keystore ciphertext is useless elsewhere
                // and must not travel in a shareable file).
                stalkerMacEnc = if (includeSecrets) {
                    StalkerIntegration.macFor(profile)
                } else {
                    ""
                },
                server = url(profile.server),
                m3uUrl = url(profile.m3uUrl),
                backupServer = url(profile.backupServer),
            )
        },
        activeProfileId = s.activeProfileId,
        // Global base settings: each viewer's subset travels
        // inside viewerProfiles below, not flattened here.
        settings = globalSettings.copy(
            parentalPinHash = "", parentalEnabled = false,
            parentalPinFailCount = 0, parentalPinLockUntilMs = 0L,
            appLockPinHash = "", appLockEnabled = false,
            appLockPinFailCount = 0, appLockPinLockUntilMs = 0L,
            kidsMode = false,
            downloadFolderUri = "", downloadFolderName = "",
        ),
        // Full lists (every viewer, every server), with
        // their viewerId stamps intact.
        favorites = allFavorites.map {
            it.copy(directUrl = url(it.directUrl))
        },
        history = allHistory.map {
            it.copy(directUrl = url(it.directUrl))
        },
        continueWatching = allContinue.map {
            it.copy(directUrl = url(it.directUrl))
        },
        watched = allWatched.map {
            it.copy(directUrl = url(it.directUrl))
        },
        favGroups = allFavGroups,
        viewerProfiles = allViewers,
        activeViewers = rememberedViewers,
        tasteSignals = allTaste,
        hiddenCategories = s.hiddenCategories,
        searchHistory = s.searchHistory,
        reminders = s.reminders,
        // Metadata only: files do not travel, and the SAF
        // document URI is meaningless on another device.
        downloads = _downloadsState.value.downloads.map { it.copy(storageUri = "") },
    )
}

/** Plain complete backup (no passwords, redacted URLs). */
fun AppViewModel.exportBackup(): String =
    JsonUtil.json.encodeToString(
        BackupData.serializer(), buildBackup(includeSecrets = false),
    )

/**
 * Passphrase-encrypted complete backup (passwords included).
 * PBKDF2 runs off-main; returns the envelope JSON to write.
 */
suspend fun AppViewModel.exportBackupEncrypted(passphrase: String): String =
    withContext(Dispatchers.Default) {
        val plain = JsonUtil.json.encodeToString(
            BackupData.serializer(),
            buildBackup(includeSecrets = true),
        )
        JsonUtil.json.encodeToString(
            EncryptedBackup.serializer(),
            BackupCrypto.encrypt(plain, passphrase),
        )
    }

fun AppViewModel.isEncryptedBackup(text: String): Boolean =
    BackupCrypto.isEncrypted(text)

/**
 * Parse (and decrypt when needed) a backup WITHOUT merging
 * anything, for the import preview. Failure messages are
 * user-safe: wrong passphrase is distinguished from a file
 * that is not a backup at all.
 */
suspend fun AppViewModel.previewBackup(
    text: String,
    passphrase: String = "",
): Result<BackupPreview> = withContext(Dispatchers.Default) {
    try {
        require(text.length <= BackupLimits.MAX_TEXT_CHARS) {
            "backup too large"
        }
        val encrypted = BackupCrypto.isEncrypted(text)
        val plain = if (encrypted) {
            val envelope = JsonUtil.json.decodeFromString(
                EncryptedBackup.serializer(), text,
            )
            BackupCrypto.decrypt(envelope, passphrase)
                ?: return@withContext Result.failure(
                    Exception(
                        "Wrong passphrase for this encrypted backup",
                    ),
                )
        } else {
            require(
                "\"profiles\"" in text || "\"settings\"" in text,
            ) { "not a backup" }
            text
        }
        require(plain.length <= BackupLimits.MAX_TEXT_CHARS) {
            "backup too large"
        }
        val backup = JsonUtil.json.decodeFromString(
            BackupData.serializer(), plain,
        )
        BackupLimits.validate(backup)?.let { reason ->
            return@withContext Result.failure(
                Exception("That backup is too large: $reason"),
            )
        }
        // A plain file claiming to include passwords is not
        // trusted: only the encrypted envelope proves it.
        val trusted = if (encrypted) {
            backup
        } else {
            backup.copy(includesPasswords = false)
        }
        Result.success(BackupPreview.of(trusted, encrypted))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(
            Exception("That file is not a Streamora backup"),
        )
    }
}

private val backupImportMutex = Mutex()

/** Back-compat entry: parse + import without a preview. */
suspend fun AppViewModel.importBackup(text: String): Result<Int> {
    val preview = previewBackup(text).getOrElse {
        return Result.failure(it)
    }
    return importBackup(preview)
}

/**
 * Import a previewed backup and AWAIT every save before
 * reporting the result (audit v1.2.83). Every profile-scoped
 * row is remapped to its final profile id; rows for unknown
 * profiles are dropped instead of orphaned. Returns how
 * many profiles were ADDED.
 */
suspend fun AppViewModel.importBackup(preview: BackupPreview): Result<Int> =
    backupImportMutex.withLock {
        try {
            val backup = preview.backup
            val current = _state.value
            // Encrypted backups carry plain passwords: encrypt
            // them with THIS device's keystore before merge.
            // Plain backups have passwords stripped by merge.
            val importProfiles = if (preview.encrypted &&
                backup.includesPasswords
            ) {
                withContext(Dispatchers.Default) {
                    backup.profiles.map { profile ->
                        profile.copy(
                            passwordEnc = if (
                                profile.passwordEnc.isBlank()
                            ) {
                                ""
                            } else {
                                Crypto.encrypt(profile.passwordEnc)
                                    ?: ""
                            },
                            stalkerMacEnc = if (
                                profile.stalkerMacEnc.isBlank()
                            ) {
                                ""
                            } else {
                                Crypto.encrypt(
                                    profile.stalkerMacEnc,
                                ) ?: ""
                            },
                        )
                    }
                }
            } else {
                backup.profiles
            }
            val merge = BackupMerge.mergeProfiles(
                current.profiles, importProfiles,
                keepPasswords = preview.encrypted &&
                    backup.includesPasswords,
            )
            val existingIds = current.profiles.mapTo(HashSet()) { it.id }
            // Viewers merge first: row stamps remap through
            // the result, and legacy unstamped rows are
            // stamped to the backup's default viewer.
            val viewerMerge = BackupMerge.mergeViewers(
                allViewers, backup.viewerProfiles,
                merge.idMap, existingIds,
            )
            val viewerRemap = viewerMerge.remap
            fun <T> merged(
                currentRows: List<T>,
                importedRows: List<T>,
                key: (T) -> Any,
            ): List<T> =
                (currentRows + importedRows).distinctBy(key)

            // Full current lists (every viewer), identity
            // includes the viewer: the same title hearted by
            // two viewers is two rows, never a collision.
            val mergedFavorites = merged(
                allFavorites,
                BackupMerge.remapFavorites(
                    backup.favorites, merge.idMap, existingIds,
                    viewerRemap,
                ),
            ) { listOf(it.profileId, it.viewerId, it.type, it.itemId) }
            val mergedHistory = ViewerProfiles.capPerViewer(
                merged(
                    allHistory,
                    BackupMerge.remapHistory(
                        backup.history, merge.idMap, existingIds,
                        viewerRemap,
                    ),
                ) {
                    listOf(it.profileId, it.viewerId, it.type, it.itemId)
                },
                cap = 100,
                rowServerId = { it.profileId },
                rowViewerId = { it.viewerId },
            )
            val mergedContinue = merged(
                allContinue,
                BackupMerge.remapContinue(
                    backup.continueWatching, merge.idMap,
                    existingIds, viewerRemap,
                ),
            ) { Triple(it.profileId, it.viewerId, it.key) }
            val mergedWatched = merged(
                allWatched,
                BackupMerge.remapFavorites(
                    backup.watched, merge.idMap, existingIds,
                    viewerRemap,
                ),
            ) { listOf(it.profileId, it.viewerId, it.type, it.itemId) }
            val mergedGroups = merged(
                allFavGroups,
                BackupMerge.remapGroups(
                    backup.favGroups, merge.idMap, existingIds,
                    viewerRemap,
                ),
            ) { it.profileId to it.id }
            val mergedTaste = ViewerProfiles.capPerViewer(
                merged(
                    allTaste,
                    BackupMerge.remapTaste(
                        backup.tasteSignals, merge.idMap,
                        existingIds, viewerRemap,
                    ),
                ) {
                    listOf(it.profileId, it.viewerId, it.type, it.itemId)
                },
                cap = 2000,
                rowServerId = { it.profileId },
                rowViewerId = { it.viewerId },
            )
            val mergedHidden = merged(
                current.hiddenCategories,
                BackupMerge.remapHidden(
                    backup.hiddenCategories, merge.idMap, existingIds,
                ),
            ) { Triple(it.profileId, it.type, it.categoryId) }
            val mergedSearch = (backup.searchHistory +
                current.searchHistory)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
                .take(30)
            val nowMs = System.currentTimeMillis()
            val mergedReminders = ReminderScheduler.futureReminders(
                merged(
                    current.reminders,
                    BackupMerge.remapReminders(
                        backup.reminders, merge.idMap, existingIds,
                    ),
                ) { it.id },
                nowMs,
            )
            // Audit A: mergeDownloads caps at the app-wide
            // MAX_DOWNLOADS, never the old silent take(100)
            // that dropped imported entries past 100.
            val mergedDownloads = BackupMerge.mergeDownloads(
                _downloadsState.value.downloads,
                BackupMerge.remapDownloads(
                    backup.downloads, merge.idMap, existingIds,
                ) {
                    -(System.currentTimeMillis() * 1000L +
                        downloadIdCounter.incrementAndGet() % 1000L)
                },
            )
            val mergedSettings = backup.settings.copy(
                gridColumns = backup.settings.gridColumns.coerceIn(2, 6),
                fontScale = backup.settings.fontScale.coerceIn(0.85f, 1.6f),
                skipIntroSeconds =
                    backup.settings.skipIntroSeconds.coerceIn(10, 180),
                subtitleSizeSp =
                    backup.settings.subtitleSizeSp.coerceIn(12, 32),
                themePack = backup.settings.themePack
                    .takeIf { it in AppSettings.THEME_PACKS } ?: "Nova",
                // Old backup: removed Midnight and the older
                // indigo default migrate like a stored install;
                // explicit schema-3 indigo is preserved and
                // unknown values fall back to Deep Ocean.
                accent = when {
                    backup.settings.schemaVersion < 3 &&
                        backup.settings.accent == "indigo" ->
                        AppSettings.DEFAULT_ACCENT
                    backup.settings.accent in AppSettings.ACCENTS ->
                        backup.settings.accent
                    else -> AppSettings.DEFAULT_ACCENT
                },
                // Schema-5 title-card default: old Art
                // Colour default migrates to Accent once;
                // explicit Classic / schema-5 Art sticks.
                titleCardStyle = if (
                    backup.settings.schemaVersion < 5 &&
                    backup.settings.titleCardStyle ==
                        com.neo.novastream.data
                            .TitleCardStyle.ART_COLOUR
                ) {
                    com.neo.novastream.data
                        .TitleCardStyle.ACCENT
                } else {
                    backup.settings.titleCardStyle
                },
                schemaVersion = backup.settings
                    .schemaVersion.coerceAtLeast(5),
                designTheme = backup.settings.designTheme
                    .takeIf { it in AppSettings.DESIGN_THEMES }
                    ?: "Nebula Silk",
                autoRefresh = backup.settings.autoRefresh
                    .takeIf { it in AppSettings.AUTO_REFRESH_OPTIONS }
                    ?: "Daily",
                downloadScheduleStartHour =
                    backup.settings.downloadScheduleStartHour
                        .coerceIn(0, 23),
                downloadScheduleEndHour =
                    backup.settings.downloadScheduleEndHour
                        .coerceIn(0, 23),
                downloadSpeedLimitKbps =
                    backup.settings.downloadSpeedLimitKbps
                        .takeIf {
                            it in AppSettings
                                .DOWNLOAD_SPEED_OPTIONS_KBPS
                        } ?: 0,
                // Device-local state never travels: PINs, kids
                // mode and the SAF folder grant stay as-is.
                parentalPinHash = globalSettings.parentalPinHash,
                parentalEnabled = globalSettings.parentalEnabled,
                parentalPinFailCount =
                    globalSettings.parentalPinFailCount,
                parentalPinLockUntilMs =
                    globalSettings.parentalPinLockUntilMs,
                appLockPinHash = globalSettings.appLockPinHash,
                appLockEnabled = globalSettings.appLockEnabled,
                appLockPinFailCount =
                    globalSettings.appLockPinFailCount,
                appLockPinLockUntilMs =
                    globalSettings.appLockPinLockUntilMs,
                kidsMode = globalSettings.kidsMode,
                downloadFolderUri = globalSettings.downloadFolderUri,
                downloadFolderName =
                    globalSettings.downloadFolderName,
            )
            // Activate the backup's profile only on a fresh
            // setup; merging into an existing one never
            // hijacks the active profile.
            val restoredActiveId = if (
                current.profiles.isEmpty()
            ) {
                BackupMerge.remapProfileId(
                    backup.activeProfileId, merge.idMap, existingIds,
                ) ?: merge.profiles.firstOrNull()?.id.orEmpty()
            } else {
                current.activeProfileId
            }
            // Adopt merged full lists, then publish only the
            // active viewer's slice + effective settings.
            allFavorites = mergedFavorites
            allHistory = mergedHistory
            allContinue = mergedContinue
            allWatched = mergedWatched
            allFavGroups = mergedGroups
            allTaste = mergedTaste
            allViewers = viewerMerge.viewers
            globalSettings = mergedSettings
            // Remembered active viewers: this device's choice
            // wins; the backup fills servers it has none for
            // (fresh restore brings the active viewer back).
            val mergedRemembered = rememberedViewers.toMutableMap()
            for ((serverId, viewerId) in backup.activeViewers) {
                val finalServer = BackupMerge.remapProfileId(
                    serverId, merge.idMap, existingIds,
                ) ?: continue
                if (finalServer in mergedRemembered) continue
                val finalViewer =
                    viewerRemap.viewerIdMap[viewerId] ?: viewerId
                if (allViewers.any {
                        it.id == finalViewer &&
                            it.serverProfileId == finalServer
                    }
                ) {
                    mergedRemembered[finalServer] = finalViewer
                }
            }
            rememberedViewers = mergedRemembered
            _state.update {
                it.copy(
                    profiles = merge.profiles,
                    activeProfileId = restoredActiveId,
                    hiddenCategories = mergedHidden,
                    searchHistory = mergedSearch,
                    reminders = mergedReminders,
                )
            }
            _downloadsState.update {
                it.copy(downloads = mergedDownloads)
            }
            ensureViewerDefaults()
            publishViewerState()
            if (_state.value.catalog != null) refreshDerived()
            invalidateContinueHistoryPersist(
                mergedContinue, mergedHistory,
            )
            // One atomic edit for the whole import: a failure
            // or process death mid-import can no longer leave
            // half the backup applied (structural phase).
            withContinuePersistLock {
            store.saveImportBatch(
                profiles = merge.profiles,
                activeProfileId = restoredActiveId.takeIf {
                    it != current.activeProfileId && it.isNotBlank()
                },
                settings = mergedSettings,
                viewerProfiles = allViewers,
                activeViewers = rememberedViewers,
                tasteSignals = mergedTaste,
                favorites = mergedFavorites,
                continueWatching = mergedContinue,
                history = mergedHistory,
                watched = mergedWatched,
                favGroups = mergedGroups,
                hiddenCategories = mergedHidden,
                searchHistory = mergedSearch,
                reminders = mergedReminders,
                downloads = mergedDownloads,
            )
            }
            // Restored reminders need their alarms armed now,
            // not after the next reboot.
            ReminderScheduler.rearmAll(
                getApplication<Application>(), mergedReminders,
            )
            sync.schedule()
            Result.success(merge.added)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception("That file is not a Streamora backup"))
        }
    }

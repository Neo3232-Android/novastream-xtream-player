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

// UiState + split state slices (integration K god split,
// verbatim from AppViewModel.kt, same package).

data class TestProfileResult(
    val account: AccountInfo?,
    val viaBackup: Boolean = false,
    val userAgentPreset: String = "",
    val primaryErrorMessage: String? = null,
)

/**
 * Hot catalog-load progress, split out of [UiState] (structural
 * phase 3): percent ticks during a download used to copy the whole
 * UiState and recompose the root. Only CatalogLoadingScreen
 * collects this. showLoadingScreen/catalogUpdating stay in UiState
 * because NovaApp branches on them and they change rarely.
 */
data class CatalogLoadState(
    val loadStep: String = "",
    val loadedLiveCount: Int = -1,
    val loadedVodCount: Int = -1,
    val loadedSeriesCount: Int = -1,
    /** Per-section download percent 0..100 (v1.2.60);
     *  -1 = unknown total (first-ever chunked load),
     *  shown indeterminate, never an invented percent. */
    val loadLivePercent: Int = -1,
    val loadVodPercent: Int = -1,
    val loadSeriesPercent: Int = -1,
    /** Weighted completed-work percent; 100 only
     *  verified; -1 = unknown (see above). */
    val loadOverallPercent: Int = -1,
    /** Latest fallback warning, visible during refresh. */
    val loadWarning: String? = null,
)

/**
 * Hot updater state, split out of [UiState] (structural phase 3):
 * download-percent ticks recomposed the whole app. Collected only
 * by the update dialog host, the nav badge wrappers and the
 * Settings update row.
 */
data class UpdateState(
    /** All releases newer than installed, newest first (skipped included). */
    val availableUpdates: List<ReleaseInfo> = emptyList(),
    val showUpdateDialog: Boolean = false,
    val updateChecking: Boolean = false,
    /** Download/install progress 0..100, -1 = idle / unknown. */
    val updateProgress: Int = -1,
    val updateProgressFraction: Float = 0f,
    val updateDownloadedBytes: Long = 0L,
    val updateTotalBytes: Long = 0L,
    val updateSpeedBytesPerSec: Long = 0L,
    val updateEtaSeconds: Long = -1L,
    /** True from staging through the system-installer
     *  session: dialog shows staging progress, then Android
     *  installer pops up (v1.2.237, Mohammed's flow). */
    val updateInstalling: Boolean = false,
    val updateStatus: String = "",
) {
    val updateAvailable: Boolean get() = availableUpdates.isNotEmpty()
}

/**
 * Hot metadata-cache state, split out of [UiState] (structural
 * phase): person photos / TMDB cast / filmography / trailer
 * entries resolve continuously while browsing and opening
 * titles; in UiState every resolved photo copied the whole root
 * state and recomposed the app. Collected only by the detail
 * and actor leaves that read them.
 */
data class MetadataState(
    /** personKey -> Wikipedia/Wikidata photo URL (cached misses prefixed "!"). */
    val personPhotos: Map<String, String> = emptyMap(),
    /** itemKey -> TMDB cast with photos (one request per title). */
    val tmdbCast: Map<String, List<CastMember>> = emptyMap(),
    /** personKey -> catalog titles matched from external filmography. */
    val externalActorTitles: Map<String, List<StreamItem>> = emptyMap(),
    /** personKeys whose external filmography is currently loading. */
    val filmographyLoading: Set<String> = emptySet(),
    /** Detail-open cast index entries (actor search/photos). */
    val castIndex: List<CastIndexEntry> = emptyList(),
)

/**
 * Hot downloads state, split out of [UiState] (structural
 * phase): progress ticks during a download copied the whole
 * root state. Collected only by the Downloads screen and the
 * Settings downloads row.
 */
data class DownloadsState(
    val downloads: List<DownloadEntry> = emptyList(),
)

/**
 * Hot progress state, split out of [UiState] (structural
 * phase): Continue/History publish every ~5s during playback;
 * in UiState each tick copied the root state and re-invoked
 * the player screen with fresh lambdas. Collected only by
 * Home, title detail, Settings counts and Live Now.
 */
@androidx.compose.runtime.Immutable
data class ProgressState(
    val history: List<HistoryItem> = emptyList(),
    val continueWatching: List<ContinueItem> = emptyList(),
) {
    /**
     * Home isolation (audit item): playback publishes progress
     * every ~5s; Home only needs history identity plus each
     * Continue card's identity and progress-bar bucket (1% of
     * duration). Ticks inside the same bucket are not a Home
     * change, so visible Home cards do not recompose behind
     * the player. Pure + unit-tested.
     */
    fun sameForHome(other: ProgressState): Boolean =
        history === other.history &&
            (continueWatching === other.continueWatching ||
                (continueWatching.size ==
                    other.continueWatching.size &&
                    continueWatching.zip(other.continueWatching)
                        .all { (a, b) ->
                            a.key == b.key &&
                                a.profileId == b.profileId &&
                                a.viewerId == b.viewerId &&
                                a.type == b.type &&
                                a.itemId == b.itemId &&
                                a.episodeId == b.episodeId &&
                                a.title == b.title &&
                                a.icon == b.icon &&
                                a.durationMs == b.durationMs &&
                                progressBucket(a) ==
                                progressBucket(b)
                        }))

    private fun progressBucket(item: ContinueItem): Long =
        if (item.durationMs > 0) {
            item.positionMs * PERCENT / item.durationMs
        } else {
            item.positionMs / UNKNOWN_DURATION_BUCKET_MS
        }

    private companion object {
        const val PERCENT = 100L
        const val UNKNOWN_DURATION_BUCKET_MS = 30_000L
    }
}

data class UiState(
    val profiles: List<Profile> = emptyList(),
    val activeProfileId: String = "",
    /** Viewers under the active server profile (switcher grid). */
    val viewerProfiles: List<ViewerProfile> = emptyList(),
    val activeViewerId: String = "",
    val settings: AppSettings = AppSettings(),
    val catalog: Catalog? = null,
    val catalogLoading: Boolean = false,
    val catalogError: String? = null,
    val favorites: List<FavItem> = emptyList(),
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
    /** Persisted personalized rows for first-frame paint;
     *  fresh discovery replaces them in place. */
    val homeDiscovery: Discovery.HomeDiscovery =
        Discovery.HomeDiscovery(),
    /** False while derived home rows are being computed (shimmer shown). */
    val derivedReady: Boolean = false,
    val serverNotice: String? = null,
    /** Dedicated loading screen state (manual refresh / first load). */
    val showLoadingScreen: Boolean = false,
    val catalogUpdating: Boolean = false,
    val pendingAutoRefresh: Boolean = false,
    /** Due-refresh prompt B while browsing; never while playing. */
    val catalogRefreshPrompt: Boolean = false,
    /** Catalog title index for instant filmography matching, off-main. */
    val titleIndex: CatalogQuery.TitleIndex? = null,
    // ---- Batch C discovery ----
    /** Like / Not for me / Hide signals (all profiles). */
    val tasteSignals: List<TasteEntry> = emptyList(),
    /** Active profile itemKey -> signal, O(1) card/detail lookups. */
    val tasteByKey: Map<String, TasteSignal> = emptyMap(),
    /** "New since your last visit" diff, precomputed off-main. */
    val catalogDiff: Discovery.CatalogDiff = Discovery.CatalogDiff(),
    /** itemKey -> every quality copy (only multi-copy titles). */
    val versionsByItemKey: Map<String, List<StreamItem>> = emptyMap(),
    /** "profileId_SERIES_id" -> exact new episode ids. */
    val newEpisodeIds: Map<String, Set<String>> = emptyMap(),
) {
    val activeProfile: Profile? get() = profiles.firstOrNull { it.id == activeProfileId }
    val activeViewer: ViewerProfile?
        get() = viewerProfiles.firstOrNull { it.id == activeViewerId }
}


package com.neo.novastream.data

import kotlinx.serialization.Serializable

enum class ProfileType { XTREAM, M3U, STALKER }
enum class ContentType { LIVE, VOD, SERIES }
enum class ThemeMode { SYSTEM, DARK, LIGHT }
enum class StreamFormat { HLS, TS }
enum class BufferProfile { LOW, DEFAULT, HIGH }
enum class SortMode { NAME, RECENT, RATING }
enum class StartSection { HOME, LIVE, VOD, SERIES }
/** Home Featured look (Mohammed 2026-12-28): Classic old
 *  full-width card is default; Tilted is current ghost-card look. */
enum class FeaturedCardStyle { CLASSIC, TILTED }
/** Title cards (Mohammed 2026-12-29): Accent Cards is
 *  the calm premium default; Art Colour keeps the OKLCH
 *  poster engine; Classic is the previous dark panel. */
enum class TitleCardStyle { ACCENT, ART_COLOUR, CLASSIC }

@androidx.compose.runtime.Immutable
@Serializable
data class Profile(
    val id: String,
    val name: String,
    val type: ProfileType = ProfileType.XTREAM,
    val server: String = "",
    val username: String = "",
    /** AES-GCM encrypted (Base64) password. Never stored or logged in plain text. */
    val passwordEnc: String = "",
    val m3uUrl: String = "",
    /** Optional backup Xtream server used if the primary fails to load. */
    val backupServer: String = "",
    /** Stable Streamora Sync identity (UUID). Survives renames;
     *  "" on legacy profiles until first sync assigns/adopts one. */
    val syncId: String = "",
    /**
     * Stalker/MAG portal MAC, AES-GCM encrypted (Base64) exactly
     * like [passwordEnc]. The portal address rides in [server].
     * The plain MAC is a credential: never stored, synced, backed
     * up in plain text, or logged (masked form only in UI hints).
     * The handshake token is session-only and never persisted.
     */
    val stalkerMacEnc: String = "",
)

@androidx.compose.runtime.Immutable
@Serializable
data class AccountInfo(
    val status: String = "",
    val expDate: Long = 0L,
    val maxConnections: Int = 0,
    val activeConnections: Int = 0,
    val isTrial: Boolean = false,
    val createdAt: Long = 0L,
)

@androidx.compose.runtime.Immutable
@Serializable
data class CastMember(
    val name: String,
    val character: String = "",
    val photoUrl: String = "",
)

/** Persisted local cast->title index entry (grows as details are opened). */
@Serializable
data class CastIndexEntry(
    val profileId: String,
    val personKey: String,
    val personName: String,
    val photoUrl: String = "",
    val itemType: ContentType,
    val itemId: String,
    val itemName: String,
    val itemIcon: String = "",
    val updatedAt: Long = 0L,
    /**
     * Parental snapshot (audit v1.2.83): without it, a cast-index
     * title that left the catalog could only be name-checked, so an
     * adult-CATEGORY title with an innocuous name leaked through
     * the actor-page fallback while parental control was locked.
     * [isAdult] null = legacy entry recorded before the snapshot
     * existed (unknown — fail closed while locked, see Visibility).
     */
    val categoryId: String = "",
    val isAdult: Boolean? = null,
)

/** One external (Wikidata) filmography credit: title + release year. */
@Serializable
data class FilmographyEntry(
    val title: String,
    val year: Int? = null,
    val qid: String = "",
)

/** Persisted filmography cache for one person (keyed by personKey). */
@Serializable
data class FilmographyCacheEntry(
    val qid: String = "",
    val fetchedAt: Long = 0L,
    val entries: List<FilmographyEntry> = emptyList(),
)

@androidx.compose.runtime.Immutable
@Serializable
data class Category(
    val id: String,
    val name: String,
    val type: ContentType,
)

@androidx.compose.runtime.Immutable
@Serializable
data class StreamItem(
    val id: String,
    val name: String,
    val icon: String = "",
    val categoryId: String = "",
    val type: ContentType = ContentType.LIVE,
    val ext: String = "",
    val rating: Double = 0.0,
    val added: Long = 0L,
    val plot: String = "",
    val cast: String = "",
    val castMembers: List<CastMember> = emptyList(),
    val director: String = "",
    val genre: String = "",
    val releaseDate: String = "",
    val durationSecs: Long = 0L,
    val trailer: String = "",
    /** Wide backdrop art URL when the server provides one (detail hero). */
    val backdrop: String = "",
    /** Direct URL for M3U items (Xtream items build their URL from the profile). */
    val directUrl: String = "",
    val tvArchive: Boolean = false,
    val archiveDurationDays: Int = 0,
    /** M3U catch-up mode: default/append/shift/flussonic/xc ("" = none). */
    val catchupType: String = "",
    /** M3U catchup-source URL template (see Catchup). Never logged. */
    val catchupSource: String = "",
    /** M3U catchup-correction, hours subtracted from programme times. */
    val catchupCorrectionHours: Double = 0.0,
    val epgChannelId: String = "",
    /** Server is_adult flag (parental filter must not rely on name only). */
    val isAdult: Boolean = false,
    /**
     * Per-stream HTTP headers from M3U #EXTVLCOPT/#KODIPROP
     * (User-Agent / Referer / Origin / Cookie). Applied by the
     * player and downloader; encrypted at rest with the catalog
     * cache and never logged (Cookie can carry credentials).
     */
    val httpHeaders: Map<String, String> = emptyMap(),
    /** Canonical metadata id ("imdb:tt…" / "tmdb:movie:123"), ""
     *  when the provider gave none. Persisted with catalog cache. */
    val canonicalId: String = "",
    /**
     * Stalker/MAG opaque channel command. NOT a playable URL: it
     * is exchanged via create_link at play/record time and the
     * returned short-lived link is never persisted. The command
     * itself can embed a tokenised URL, so Store encrypts it at
     * rest with the catalog cache and it is never logged/synced.
     */
    val stalkerCmd: String = "",
    /** Audit2 #14: every category the panel lists this item in
     *  (category_ids); [categoryId] stays the first for compat. */
    val categoryIds: List<String> = emptyList(),
) {
    fun belongsToCategory(id: String): Boolean =
        categoryId == id || id in categoryIds

    /** All category ids, primary first, de-duplicated. */
    fun allCategoryIds(): List<String> =
        (listOf(categoryId) + categoryIds)
            .filter { it.isNotBlank() }.distinct()
}

@androidx.compose.runtime.Immutable
@Serializable
data class Episode(
    val id: String,
    val title: String,
    val season: Int,
    val episodeNum: Int,
    val ext: String = "mp4",
    val plot: String = "",
    val durationSecs: Long = 0L,
    val icon: String = "",
    val releaseDate: String = "",
    val rating: Double = 0.0,
)

@androidx.compose.runtime.Immutable
@Serializable
data class SeriesDetail(
    val item: StreamItem,
    val seasons: List<Int> = emptyList(),
    val episodes: List<Episode> = emptyList(),
    /**
     * Non-blank when the provider episode list was quarantined
     * instead of presented as a season (e.g. "movie_franchise":
     * the panel grouped franchise films under a series entry).
     * Episodes/seasons are empty in that state; the UI shows an
     * honest unavailable card and Play/download never use films.
     */
    val episodesBlockedReason: String = "",
)

@Serializable
data class EpgProgram(
    val title: String,
    val description: String = "",
    val start: Long = 0L,
    val end: Long = 0L,
)

@androidx.compose.runtime.Immutable
@Serializable
data class Catalog(
    val liveCategories: List<Category> = emptyList(),
    val vodCategories: List<Category> = emptyList(),
    val seriesCategories: List<Category> = emptyList(),
    val live: List<StreamItem> = emptyList(),
    val vod: List<StreamItem> = emptyList(),
    val series: List<StreamItem> = emptyList(),
    val account: AccountInfo? = null,
    val fetchedAt: Long = 0L,
    /** XMLTV EPG URL from an M3U #EXTM3U x-tvg-url header ("" = none). */
    val epgUrl: String = "",
    /**
     * True when this catalog was loaded from the profile's backup
     * server (primary failed). Playback/detail URLs must then be
     * built against the backup server first — the stream ids in
     * this catalog belong to that server — with the primary as the
     * fallback. Persisted with the cache so a relaunch keeps the
     * same routing until a primary refresh succeeds.
     */
    val viaBackupServer: Boolean = false,
)

/**
 * Persisted Home rows snapshot (hero/recent/top/spotlight items + counts)
 * so a relaunch paints Home instantly before the ~60k catalog cache has
 * even decoded; refreshed in the background once derived data recomputes.
 */
@Serializable
data class SmartCollectionSnapshot(
    val title: String = "",
    val items: List<StreamItem> = emptyList(),
)

@Serializable
data class DiscoverySnapshotItem(
    val item: StreamItem,
    val reason: String = "",
)

@Serializable
data class DiscoverySnapshotRow(
    val title: String = "",
    val items: List<DiscoverySnapshotItem> = emptyList(),
)

@Serializable
data class HomeSnapshot(
    val profileId: String = "",
    val catalogFetchedAt: Long = 0L,
    val hideAdult: Boolean = false,
    /** Hash of the hidden-category set the rows were computed with. */
    val hiddenKey: String = "",
    /** Viewer the rows were computed for ("viewerId|MATURITY");
     *  another viewer's rows must never paint (taste/maturity). */
    val viewerKey: String = "",
    val hero: List<StreamItem> = emptyList(),
    val recentlyAdded: List<StreamItem> = emptyList(),
    val topRated: List<StreamItem> = emptyList(),
    val spotlightTitle: String = "",
    val spotlight: List<StreamItem> = emptyList(),
    /** Smart rows persisted with Home so they paint instantly (v1.2.68). */
    val smartCollections: List<SmartCollectionSnapshot> = emptyList(),
    /** Personalized discovery rows persisted so Because/More
     *  from/Directed by paint on first frame, not after the
     *  whole-pool recompute (Mohammed: rows popped in 2-3s). */
    val discoveryRecommendations: List<DiscoverySnapshotItem> =
        emptyList(),
    val discoveryRows: List<DiscoverySnapshotRow> = emptyList(),
    val counts: List<Int> = emptyList(),
    /** Day-of-year the hero Featured selection was made (daily rotation). */
    val featuredDay: Int = -1,
    /**
     * True when [hero] is the TMDB famous/popular Featured selection.
     * False = rating-based fallback hero, which must never flash on
     * screen before the real Featured arrives (v1.2.9 Home stability).
     */
    val heroIsFeatured: Boolean = false,
    // Cached account card (v1.2.11): paints instantly, fresh values
    // replace in place when the catalog/account arrives.
    val accountStatus: String = "",
    val accountExpDate: Long = 0L,
    val accountMaxConnections: Int = 0,
    val accountActiveConnections: Int = 0,
    val accountIsTrial: Boolean = false,
)

@androidx.compose.runtime.Immutable
@Serializable
data class FavItem(
    val profileId: String,
    val type: ContentType,
    val itemId: String,
    val name: String,
    val icon: String = "",
    val ext: String = "",
    val directUrl: String = "",
    val addedAt: Long = 0L,
    /** Category/adult snapshot so saved rows stay filterable when
     *  the title is no longer (or not yet) in the catalog index. */
    val categoryId: String = "",
    val isAdult: Boolean = false,
    /** Owning viewer ("" = legacy row, default viewer owns it). */
    val viewerId: String = "",
    /** Stable title identity for provider re-uploads (v1.2.225). */
    val canonicalId: String = "",
    val releaseYear: Int = 0,
)

@androidx.compose.runtime.Immutable
@Serializable
data class HistoryItem(
    val profileId: String,
    val type: ContentType,
    val itemId: String,
    val name: String,
    val icon: String = "",
    val ext: String = "",
    val directUrl: String = "",
    val watchedAt: Long = 0L,
    /**
     * v1.2.40: null = legacy entry (recorded before progress was
     * tracked, treated as watched); false = started but not
     * finished (resume this episode); true = finished.
     * History is recorded when playback STARTS, so without this a
     * merely-started episode counted as watched and Play skipped
     * to the next episode when no Continue entry survived.
     */
    val finished: Boolean? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val categoryId: String = "",
    val isAdult: Boolean = false,
    /** Owning viewer ("" = legacy row, default viewer owns it). */
    val viewerId: String = "",
    /** Stable title identity for provider re-uploads (v1.2.225). */
    val canonicalId: String = "",
    val releaseYear: Int = 0,
)

@androidx.compose.runtime.Immutable
@Serializable
data class ContinueItem(
    val profileId: String,
    val key: String,
    val title: String,
    val icon: String = "",
    val type: ContentType = ContentType.VOD,
    val itemId: String = "",
    val episodeId: String = "",
    val ext: String = "",
    val directUrl: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L,
    val categoryId: String = "",
    val isAdult: Boolean = false,
    /** Owning viewer ("" = legacy row, default viewer owns it). */
    val viewerId: String = "",
    /** Stable title identity for provider re-uploads (v1.2.225). */
    val canonicalId: String = "",
    val releaseYear: Int = 0,
)

@Serializable
data class DownloadSubtitle(
    val language: String = "ar",
    val label: String = "Arabic",
    val fileName: String = "",
    val storageUri: String = "",
    val sizeBytes: Long = 0L,
)

@Serializable
data class DownloadEntry(
    val downloadId: Long,
    val title: String,
    val fileName: String,
    val createdAt: Long = 0L,
    /** Poster art for the Downloads screen (v1.2.8). */
    val poster: String = "",
    val itemId: String = "",
    val type: ContentType = ContentType.VOD,
    val resumePositionMs: Long = 0L,
    /** Owning profile ("" = legacy download from before tracking). */
    val profileId: String = "",
    val categoryId: String = "",
    val isAdult: Boolean = false,
    /** Episode identity for series downloads (empty for legacy entries). */
    val episodeId: String = "",
    val season: Int = 0,
    val episodeNum: Int = 0,
    /**
     * SAF document URI when the finished file lives in the user's
     * chosen download folder instead of the app folder ("" = app
     * folder file named [fileName]). Partial .part files always
     * stay in the app folder so resume identity checks keep
     * working; only the completed file moves.
     */
    val storageUri: String = "",
    /** Finished size in bytes when known (0 = unknown); lets the
     *  Downloads total paint without querying SAF per row. */
    val sizeBytes: Long = 0L,
    /** Persisted pause/queue state: survives process death.
     *  Paused/interrupted entries resume the same .part file. */
    val paused: Boolean = false,
    val subtitles: List<DownloadSubtitle> = emptyList(),
    val packId: String = "",
    val queueOrder: Long = 0L,
    val resumeDurationMs: Long = 0L,
    val resumeUpdatedAt: Long = 0L,
    val canonicalId: String = "",
    val releaseYear: Int = 0,
)

@androidx.compose.runtime.Immutable
@Serializable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accent: String = "deepocean",
    val dynamicColor: Boolean = false,
    val gridColumns: Int = 3,
    val startSection: StartSection = StartSection.HOME,
    val streamFormat: StreamFormat = StreamFormat.HLS,
    val bufferProfile: BufferProfile = BufferProfile.DEFAULT,
    val userAgentPreset: String = "Streamora",
    val userAgentCustom: String = "",
    val autoPip: Boolean = true,
    val keepScreenOn: Boolean = true,
    val bouncyAnimations: Boolean = true,
    val parentalEnabled: Boolean = false,
    /** Salted PBKDF2 hash of the parental PIN (never the PIN itself).
     *  Legacy unsalted SHA-256 values are upgraded on first success. */
    val parentalPinHash: String = "",
    /** Persisted PIN attempt limiting (survives process death). */
    val parentalPinFailCount: Int = 0,
    val parentalPinLockUntilMs: Long = 0L,
    // ---- v1.2.0 ----
    val themePack: String = "Nova",
    /** Design theme: "Nebula Silk" (v1.2.44) = Aurora glass design
     *  with still glowy premium aurora borealis artwork background; "Aurora" (v1.2.35)
     *  = stylish glass design, moving nebula lights; "Classic" =
     *  previous look. All remain selectable; theme packs above
     *  remain selectable under any design. */
    // Nebula Silk is the default (v1.2.71): new installs and any
    // settings JSON without a designTheme key land on Nebula Silk.
    // A stored explicit choice (Aurora/Classic/Nebula Silk) is kept
    // exactly as saved — no migration overrides the user's pick.
    val designTheme: String = "Nebula Silk",
    val featuredCardStyle: FeaturedCardStyle =
        FeaturedCardStyle.CLASSIC,
    // Accent Cards default (Mohammed 2026-12-29).
    // Schema-5 migration moves the old Art Colour
    // default once; explicit Classic sticks, and an
    // explicit Art Colour choice after migration is
    // stored (non-default) and sticks.
    val titleCardStyle: TitleCardStyle =
        TitleCardStyle.ACCENT,
    val amoledBlack: Boolean = false,
    val fontScale: Float = 1f,
    val dataSaver: Boolean = false,
    val kidsMode: Boolean = false,
    val appLockEnabled: Boolean = false,
    val appLockPinHash: String = "",
    val appLockPinFailCount: Int = 0,
    val appLockPinLockUntilMs: Long = 0L,
    /** Settings schema version, for recovery/migration of stored JSON. */
    // Legacy-decode sentinel: encodeDefaults=false omitted the
    // old default (2) from stored JSON, so missing must decode
    // as 2 for the schema-4 accent migration to fire. Store
    // writes explicit 5 on every save. Do not "tidy".
    val schemaVersion: Int = 2,
    val resumeLastLive: Boolean = false,
    val autoNextEpisode: Boolean = true,
    val skipIntroSeconds: Int = 85,
    /** Skip Intro / Next Episode from intro/credits timestamp databases. */
    val skipSegmentsEnabled: Boolean = true,
    val subtitleSizeSp: Int = 18,
    val subtitleColor: String = "White",
    val subtitleBackground: Boolean = true,
    /** Subtitle look (v1.2.156): bold text + dark outline/shadow,
     *  editable in-player with a live preview. Defaults match the
     *  look subtitles already had. */
    val subtitleBold: Boolean = true,
    val subtitleOutline: Boolean = true,
    val preferredAudioLanguage: String = "",
    val preferredSubtitleLanguage: String = "",
    val statsOverlay: Boolean = false,
    /**
     * Opt-in (Batch B): keep audio playing when the app is
     * minimized / screen locked, with a MediaSession notification
     * and lock-screen/Bluetooth controls. Off = exact stock
     * player construction, no service, no session.
     */
    val backgroundAudio: Boolean = false,
    /**
     * Opt-in (Batch B): when DLNA-casting a movie/episode, attach
     * an Arabic SRT sidecar for Samsung TVs (CaptionInfoEx).
     * Off = DIDL/relay exactly as before.
     */
    val dlnaArabicSubtitles: Boolean = false,
    val autoRefresh: String = "Daily",
    /** Auto (max) / 120 / 90 / 60 Hz display refresh request. */
    val refreshRate: String = "Auto",
    // ---- Medium/later batch (all opt-in / default-off where they
    // could change settled behaviour; animation v2 untouched) ----
    /** My List sort: "added" / "name" / "rating" / "year". */
    val myListSort: String = "added",
    /** My List type filter: "all" / "live" / "movie" / "series" / "unwatched". */
    val myListFilter: String = "all",
    /** Pinned My List keys, profile-scoped: "profileId|TYPE_id". */
    val myListPinnedKeys: List<String> = emptyList(),
    /** Hidden Home row ids (see MediumLater.HOME_ROWS). */
    val homeHiddenRows: List<String> = emptyList(),
    /** Live Now channels dismissed with the card X, profile-
     *  scoped: "profileId|LIVE_channelId" (see LiveNowDismissals).
     *  Per-viewer subset field, like [homeHiddenRows]. */
    val liveNowDismissedKeys: List<String> = emptyList(),
    /** Home discovery-row order (ids; empty = default order). */
    val homeRowOrder: List<String> = emptyList(),
    /** Followed people, encoded "personKey|Name|photoUrl". */
    val followedActors: List<String> = emptyList(),
    /** Followed-actor new-title alerts, encoded per viewer. */
    val followedActorAlerts: List<String> = emptyList(),
    /** App language: "" = system, else "en" / "ar". */
    val appLanguage: String = "",
    /** Reduce motion: calms bouncy/ambient animation (opt-in). */
    val reduceMotion: Boolean = false,
    /** High contrast: stronger text/outline contrast (opt-in). */
    val highContrast: Boolean = false,
    /** Match display refresh rate to video fps in player (opt-in). */
    val matchFrameRate: Boolean = false,
    /** Extra player gestures: long-press 2x, swipe-seek, pinch zoom. */
    val extraPlayerGestures: Boolean = false,
    /** Persisted equalizer preset name ("Off" = none). */
    val eqPreset: String = "Off",
    /** Dialogue boost (loudness enhancement) persisted on/off. */
    val dialogueBoost: Boolean = false,
    // ---- Downloads & storage (Batch D) ----
    /** SAF tree URI of the chosen download folder ("" = app folder).
     *  Device-local: never imported from a backup (the persistable
     *  permission does not travel with the file). */
    val downloadFolderUri: String = "",
    /** Display name of [downloadFolderUri] for Settings/Downloads. */
    val downloadFolderName: String = "",
    /** Downloads wait for Wi-Fi instead of using mobile data. */
    val downloadWifiOnly: Boolean = false,
    /** Downloads only run inside the nightly window below. */
    val downloadScheduleEnabled: Boolean = false,
    /** Window start hour 0..23 (inclusive). */
    val downloadScheduleStartHour: Int = 0,
    /** Window end hour 0..23 (exclusive); start == end = all day. */
    val downloadScheduleEndHour: Int = 7,
    /** Download speed cap in KB/s; 0 = unlimited. */
    val downloadSpeedLimitKbps: Int = 0,
    /** Device-local opt-in diagnostics; default off, never synced. */
    val diagnosticsEnabled: Boolean = false,
    /** Subtitle language bundled with downloads ("" = none). */
    val downloadSubtitleLanguage: String = "ar",
    /** Soft download storage cap in MB; 0 = unlimited. */
    val downloadStorageLimitMb: Int = 0,
    val autoDeleteWatchedDownloads: Boolean = false,
) {
    fun effectiveUserAgent(): String = when (userAgentPreset) {
        "Custom" -> userAgentCustom.ifBlank { DEFAULT_UA }
        "VLC" -> "VLC/3.0.20 LibVLC/3.0.20"
        "ExoPlayer" -> "ExoPlayerLib/1.11.1"
        "Smart TV" -> "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.5) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/4.0 TV Safari/537.36"
        else -> DEFAULT_UA
    }

    companion object {
        const val DEFAULT_UA = "Streamora/1.2.10 (Android)"
        val UA_PRESETS = listOf("Streamora", "VLC", "ExoPlayer", "Smart TV", "Custom")
        const val DEFAULT_ACCENT = "deepocean"
        val ACCENTS = listOf(
            "deepocean", "indigo", "teal", "violet",
            "amber", "rose", "green",
        )
        val THEME_PACKS = listOf("Nova", "Sunset", "Ocean", "Emerald", "Crimson", "Royal", "Mono")
        val DESIGN_THEMES = listOf("Nebula Silk", "Aurora", "Classic")
        val SUBTITLE_COLORS = listOf("White", "Yellow", "Cyan", "Green", "Pink")
        val AUTO_REFRESH_OPTIONS = listOf("Manual only", "Every 12 hours", "Daily", "Every 3 days", "Weekly")
        val LANGUAGES = listOf("", "en", "ar", "fr", "es", "de", "tr", "hi", "ur")
        /** Download speed caps offered in Settings (KB/s, 0 = unlimited). */
        val DOWNLOAD_SPEED_OPTIONS_KBPS = listOf(0, 256, 512, 1024, 2048, 5120)
    }
}

/** A request to play something; built by the UI, consumed by the player screen. */
data class PlayRequest(
    val title: String,
    val url: String,
    val type: ContentType,
    val itemId: String = "",
    val icon: String = "",
    val ext: String = "",
    val directUrl: String = "",
    val resumePositionMs: Long = 0L,
    /** Sibling live channels for zapping (in-memory only). */
    val liveSiblings: List<StreamItem> = emptyList(),
    /** Sibling episodes for next/previous (in-memory only). */
    val episodes: List<Episode> = emptyList(),
    val episodeIndex: Int = -1,
    val seriesId: String = "",
    /** Series title/release date for IMDb + skip-segment lookup. */
    val seriesName: String = "",
    val seriesReleaseDate: String = "",
    val isCatchup: Boolean = false,
    /** Catch-up programme identity (browser / Start Over / Go Live). */
    val catchupProgramTitle: String = "",
    val catchupStartEpochSec: Long = 0L,
    val catchupEndEpochSec: Long = 0L,
    /** 1-based position inside liveSiblings, for channel-number display. */
    val channelNumber: Int = 0,
    val categoryId: String = "",
    val isAdult: Boolean = false,
    /** M3U per-stream HTTP headers (see StreamItem.httpHeaders). */
    val httpHeaders: Map<String, String> = emptyMap(),
    /**
     * Same title on the profile's other server (backup when playing
     * from primary, primary when the catalog came from backup).
     * The player retries this once, at the same position, if the
     * primary URL fails. Empty = no failover (M3U/direct/local).
     */
    val fallbackUrl: String = "",
    /**
     * Other versions of this same movie (quality/container
     * copies from the catalog's version group), quality-ranked,
     * in-memory only like [liveSiblings] — never persisted or
     * synced, they embed the account like [url] does. The
     * player tries them, at the same resume position, only
     * during bounded recovery when the chosen copy fails;
     * healthy playback never touches them. Empty for live,
     * series episodes, downloads and single-copy titles.
     */
    val alternateUrls: List<String> = emptyList(),
    /**
     * Downloaded episodes: episodeId -> local file URI. Episode
     * navigation must play these offline instead of re-streaming
     * (which would also burn the account's single connection).
     */
    val localEpisodeUrls: Map<String, String> = emptyMap(),
    /** Detail-page Watch Together: open the room sheet on entry. */
    val openWatchTogether: Boolean = false,
    /** Stable title identity carried into Continue/History. */
    val canonicalId: String = "",
    val releaseYear: Int = 0,
    val downloadId: Long = 0L,
    val bundledSubtitleUri: String = "",
    val bundledSubtitleLanguage: String = "",
    val localEpisodeDownloadIds: Map<String, Long> = emptyMap(),
)

@Serializable
data class FavGroup(
    val id: String,
    val profileId: String,
    val name: String,
    val itemKeys: List<String> = emptyList(),
    /** Owning viewer ("" = legacy group, default viewer owns it). */
    val viewerId: String = "",
)

@Serializable
data class HiddenCategory(
    val profileId: String,
    val type: ContentType,
    val categoryId: String,
)

@Serializable
data class EpgReminder(
    val id: String,
    val profileId: String,
    val channelId: String,
    val channelName: String,
    val programTitle: String,
    val startEpochSec: Long,
)

private val AdultTokenRegex = Regex("[^\\p{L}\\p{N}+]+")

object AdultFilter {
    // Strong markers: a whole-token match is enough on its own.
    private val strongTokens = setOf(
        "adult", "xxx", "porn", "porno", "pornhub", "xvideos", "xnxx",
        "redtube", "youporn", "erotic", "erotica", "playboy",
        "hustler", "brazzers", "nude", "nudity", "hardcore", "nsfw",
        "للكبار", "اباحي", "إباحي", "اباحية", "إباحية",
    )
    // Weak markers: only adult with a suggestive companion token, so
    // mainstream titles ("Sex Education", "Sex and the City") and
    // place names ("Essex", "Sussex", "Middlesex" — different tokens)
    // are never hidden by parental control.
    private val weakTokens = setOf("sex", "sexy")
    private val weakCompanions = setOf(
        "channel", "channels", "tv", "live", "hot", "girls", "girl",
        "women", "woman", "babes", "babe", "club", "cam", "cams",
        "video", "videos", "movies", "movie", "films", "film", "zone",
        "only", "night", "nights", "show", "shows", "chat", "dating",
        "escort", "escorts", "massage", "lingerie", "fetish", "bdsm",
        "lesbian", "lesbians", "gay", "milf", "teen", "teens", "anal",
        "oral", "blowjob", "handjob", "creampie", "gangbang", "hentai",
        "strip", "stripper", "strippers", "topless", "boobs", "tits",
        "pussy", "cock", "dick", "cum", "fuck", "fucking", "slut",
        "whore", "hooker", "prostitute", "swinger", "swingers",
    )
    private val allowlistedPhrases = listOf(
        "sex education", "sex and the city", "sex, lies",
    )
    // Manual token scan (v1.2.385): regex split per title
    // fed Home derivation when adult hiding is on. Same
    // tokens as split([^\\p{L}\\p{N}+]+) on the lowercase
    // name, without allocating the split machinery.
    private fun tokens(name: String): List<String> =
        tokensLower(name.lowercase())

    private fun tokensLower(lower: String): List<String> {
        val out = ArrayList<String>()
        var start = -1
        for (i in lower.indices) {
            val ch = lower[i]
            val isToken = ch.isLetterOrDigit() || ch == '+'
            if (isToken && start < 0) start = i
            if (!isToken && start >= 0) {
                out.add(lower.substring(start, i))
                start = -1
            }
        }
        if (start >= 0) out.add(lower.substring(start))
        return out
    }
    fun isAdult(name: String): Boolean {
        val lower = name.lowercase()
        if ("18+" in lower || "+18" in lower) return true
        // One lowercase per title (v1.2.393): isAdult +
        // tokens each lowercased every catalog name in
        // Home derivation scans.
        val toks = tokensLower(lower)
        if (toks.any { it in strongTokens }) return true
        if (allowlistedPhrases.any { it in lower }) {
            val stripped = allowlistedPhrases.fold(lower) { acc, p ->
                acc.replace(p, " ")
            }
            val rest = tokens(stripped)
            return rest.any { it in strongTokens } ||
                (rest.any { it in weakTokens } &&
                    rest.any { it in weakCompanions })
        }
        if (toks.size == 1 && toks[0] in weakTokens) return true
        return toks.any { it in weakTokens } &&
            toks.any { it in weakCompanions }
    }
    fun isAdult(item: StreamItem): Boolean = item.isAdult || isAdult(item.name)
    fun isAdultCategory(name: String): Boolean = isAdult(name)
}

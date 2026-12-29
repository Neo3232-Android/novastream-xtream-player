package com.neo.novastream.data

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Viewer profiles (who is watching), layered UNDER a server
 * [Profile]: one Xtream/M3U account can hold several viewers,
 * each with their own My List, history, continue watching,
 * taste signals, My List groups, watched marks and a settings
 * subset. The catalog, credentials, downloads, hidden
 * categories and parental/device settings stay shared per
 * server/device — switching viewer never re-logs-in, never
 * reloads the catalog and never touches another viewer's rows.
 *
 * Migration contract: every pre-viewer row is unstamped
 * (viewerId == ""). Unstamped rows belong to the server's
 * DEFAULT viewer, which is created automatically the first
 * time a server profile is seen, seeded with the settings in
 * effect at that moment. Nothing is rewritten or moved, so an
 * existing install keeps its exact My List / history /
 * continue / taste / settings under the default viewer. The
 * default viewer can be renamed/re-avatar-ed/re-matured but
 * never deleted, so unstamped legacy rows always have an
 * owner. New rows are stamped with the active viewer's id.
 */
enum class ViewerMaturity { KIDS, TEEN, ADULT }

/**
 * The per-viewer settings subset. Everything not listed here
 * (theme/design, stream format, buffer, user agent, data
 * saver, downloads, parental PIN, kids mode, app lock) is
 * device/server state and stays global: a viewer switch must
 * never change how streams are fetched or weaken a lock.
 */
@Serializable
data class ViewerSettings(
    val accent: String = "deepocean",
    /** 0 = pre-Midnight stored viewer; 1 = Midnight migration
     *  ran; 2 = Deep Ocean migration ran, so an explicit choice
     *  made after it (including indigo) sticks. */
    val accentDefaultVersion: Int = 0,
    val gridColumns: Int = 3,
    val startSection: StartSection = StartSection.HOME,
    val autoNextEpisode: Boolean = true,
    val subtitleSizeSp: Int = 18,
    val subtitleColor: String = "White",
    val subtitleBackground: Boolean = true,
    val subtitleBold: Boolean = true,
    val subtitleOutline: Boolean = true,
    val preferredAudioLanguage: String = "",
    val preferredSubtitleLanguage: String = "",
    val myListSort: String = "added",
    val myListFilter: String = "all",
    /** Pinned My List keys, "profileId|TYPE_id" (own slice only). */
    val myListPinnedKeys: List<String> = emptyList(),
    val homeHiddenRows: List<String> = emptyList(),
    /** Dismissed Live Now keys, "profileId|LIVE_channelId". */
    val liveNowDismissedKeys: List<String> = emptyList(),
    val homeRowOrder: List<String> = emptyList(),
    /** Followed people, encoded "personKey|Name|photoUrl". */
    val followedActors: List<String> = emptyList(),
    val followedActorAlerts: List<String> = emptyList(),
) {
    /** Overlay this viewer's subset onto the global settings. */
    fun applyTo(global: AppSettings): AppSettings = global.copy(
        accent = accent,
        gridColumns = gridColumns,
        startSection = startSection,
        autoNextEpisode = autoNextEpisode,
        subtitleSizeSp = subtitleSizeSp,
        subtitleColor = subtitleColor,
        subtitleBackground = subtitleBackground,
        subtitleBold = subtitleBold,
        subtitleOutline = subtitleOutline,
        preferredAudioLanguage = preferredAudioLanguage,
        preferredSubtitleLanguage = preferredSubtitleLanguage,
        myListSort = myListSort,
        myListFilter = myListFilter,
        myListPinnedKeys = myListPinnedKeys,
        homeHiddenRows = homeHiddenRows,
        liveNowDismissedKeys = liveNowDismissedKeys,
        homeRowOrder = homeRowOrder,
        followedActors = followedActors,
        followedActorAlerts = followedActorAlerts,
    )

    companion object {
        /** Capture the subset from effective (overlaid) settings. */
        fun from(settings: AppSettings): ViewerSettings = ViewerSettings(
            accent = settings.accent,
            accentDefaultVersion = 2,
            gridColumns = settings.gridColumns,
            startSection = settings.startSection,
            autoNextEpisode = settings.autoNextEpisode,
            subtitleSizeSp = settings.subtitleSizeSp,
            subtitleColor = settings.subtitleColor,
            subtitleBackground = settings.subtitleBackground,
            subtitleBold = settings.subtitleBold,
            subtitleOutline = settings.subtitleOutline,
            preferredAudioLanguage = settings.preferredAudioLanguage,
            preferredSubtitleLanguage = settings.preferredSubtitleLanguage,
            myListSort = settings.myListSort,
            myListFilter = settings.myListFilter,
            myListPinnedKeys = settings.myListPinnedKeys,
            homeHiddenRows = settings.homeHiddenRows,
            liveNowDismissedKeys = settings.liveNowDismissedKeys,
            homeRowOrder = settings.homeRowOrder,
            followedActors = settings.followedActors,
            followedActorAlerts = settings.followedActorAlerts,
        )

        /**
         * Global settings as persisted: the subset fields are
         * restored from [globalBase] so the stored global file
         * keeps its pre-viewer values and the viewer's copy is
         * the only place a subset change lives.
         */
        fun stripFrom(
            effective: AppSettings,
            globalBase: AppSettings,
        ): AppSettings = from(globalBase).applyTo(effective)
    }
}

@Serializable
data class ViewerProfile(
    val id: String,
    /** Owning server [Profile.id]. */
    val serverProfileId: String,
    val name: String,
    /** Avatar id from [ViewerAvatars.IDS]. */
    val avatar: String = ViewerAvatars.DEFAULT,
    val maturity: ViewerMaturity = ViewerMaturity.ADULT,
    /** True for the auto-created owner of legacy unstamped rows. */
    val isDefault: Boolean = false,
    val createdAt: Long = 0L,
    val settings: ViewerSettings = ViewerSettings(),
    /** Stable Streamora Sync identity (UUID), survives renames. */
    val syncId: String = "",
) {
    val isKids: Boolean get() = maturity == ViewerMaturity.KIDS
}

/**
 * Home Live Now dismissals (the card X, same as Continue
 * Watching): channels the viewer removed from the Live Now
 * row. Stored in the per-viewer settings subset, keyed by
 * server profile + channel so one server's channel ids never
 * hide another server's, and one viewer's dismissals never
 * hide another viewer's row. Dismissing only hides the card
 * from Live Now — the channel stays in Live, My List and
 * history, and Undo restores the exact key. Bounded: the
 * oldest dismissal is evicted past [MAX] (that channel can
 * simply reappear in Live Now; nothing else is lost).
 */
object LiveNowDismissals {
    const val MAX = 200

    fun key(profileId: String, channelId: String): String =
        "$profileId|LIVE_$channelId"

    fun isDismissed(
        keys: List<String>,
        profileId: String,
        channelId: String,
    ): Boolean = key(profileId, channelId) in keys

    /** Dismiss, most-recent last, capped at [MAX]. Idempotent. */
    fun dismiss(
        keys: List<String>,
        profileId: String,
        channelId: String,
    ): List<String> {
        val k = key(profileId, channelId)
        return (keys.filter { it != k } + k).takeLast(MAX)
    }

    /** Undo a dismissal. Idempotent. */
    fun restore(
        keys: List<String>,
        profileId: String,
        channelId: String,
    ): List<String> = keys.filter { it != key(profileId, channelId) }

    /** Clamp stored/synced keys: well-formed, distinct, capped. */
    fun sanitize(keys: List<String>): List<String> = keys
        .map { it.trim() }
        .filter { it.contains("|LIVE_") && it.substringAfter("|LIVE_").isNotBlank() }
        .distinct()
        .takeLast(MAX)
}

/** Built-in avatar set: gradient + symbol, no image downloads. */
object ViewerAvatars {
    const val DEFAULT = "nebula"
    val IDS = listOf(
        "nebula", "bolt", "heart", "movie", "tv",
        "music", "sport", "moon", "kids", "play",
    )

    fun sanitize(id: String): String =
        id.takeIf { it in IDS } ?: DEFAULT

    /** Next avatar not used by [siblings] (variety on create). */
    fun suggest(siblings: List<ViewerProfile>): String {
        val used = siblings.mapTo(HashSet()) { it.avatar }
        return IDS.firstOrNull { it !in used } ?: DEFAULT
    }
}

object ViewerProfiles {
    /** Soft cap per server; the switcher grid stays one screen. */
    const val MAX_PER_SERVER = 8
    const val MAX_NAME_LENGTH = 24

    fun sanitizeName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(MAX_NAME_LENGTH)

    fun forServer(
        viewers: List<ViewerProfile>,
        serverProfileId: String,
    ): List<ViewerProfile> = viewers
        .filter { it.serverProfileId == serverProfileId }
        .sortedWith(
            compareByDescending<ViewerProfile> { it.isDefault }
                .thenBy { it.createdAt },
        )

    fun defaultFor(
        viewers: List<ViewerProfile>,
        serverProfileId: String,
    ): ViewerProfile? = forServer(viewers, serverProfileId)
        .firstOrNull { it.isDefault }
        ?: forServer(viewers, serverProfileId).firstOrNull()

    /**
     * The viewer that should be active for [serverProfileId]:
     * the remembered one when it still exists on that server,
     * else the default viewer, else null (not migrated yet).
     */
    fun resolveActive(
        viewers: List<ViewerProfile>,
        serverProfileId: String,
        rememberedViewerId: String?,
    ): ViewerProfile? {
        val siblings = forServer(viewers, serverProfileId)
        return siblings.firstOrNull { it.id == rememberedViewerId }
            ?: siblings.firstOrNull { it.isDefault }
            ?: siblings.firstOrNull()
    }

    /**
     * Default-migration: ensure every server profile has a
     * default viewer. Returns the (possibly unchanged) list;
     * [changed] tells the caller to persist. Existing viewers
     * and rows are never modified. A server that already has
     * viewers but no default (hand-edited/imported data) gets
     * its earliest viewer promoted instead of a new empty one,
     * so its rows keep their owner.
     */
    data class Migration(
        val viewers: List<ViewerProfile>,
        val changed: Boolean,
    )

    fun ensureDefaults(
        viewers: List<ViewerProfile>,
        serverProfiles: List<Profile>,
        seedSettings: ViewerSettings,
        nowMs: Long,
        newId: () -> String = { UUID.randomUUID().toString() },
    ): Migration {
        var out = viewers
        var changed = false
        for (server in serverProfiles) {
            val siblings = forServer(out, server.id)
            when {
                siblings.isEmpty() -> {
                    out = out + ViewerProfile(
                        id = newId(),
                        serverProfileId = server.id,
                        name = "Main",
                        avatar = ViewerAvatars.DEFAULT,
                        maturity = ViewerMaturity.ADULT,
                        isDefault = true,
                        createdAt = nowMs,
                        settings = seedSettings,
                    )
                    changed = true
                }
                siblings.none { it.isDefault } -> {
                    val promote = siblings.first()
                    out = out.map {
                        if (it.id == promote.id) {
                            it.copy(isDefault = true)
                        } else {
                            it
                        }
                    }
                    changed = true
                }
            }
        }
        // Viewers whose server is gone are dropped here too, so
        // a deleted server never leaves switcher ghosts behind.
        val serverIds = serverProfiles.mapTo(HashSet()) { it.id }
        val pruned = out.filter { it.serverProfileId in serverIds }
        if (pruned.size != out.size) {
            out = pruned
            changed = true
        }
        return Migration(out, changed)
    }

    /** Does a row stamped [rowViewerId] belong to [viewer]? */
    fun belongs(rowViewerId: String, viewer: ViewerProfile?): Boolean {
        if (viewer == null) return false
        return rowViewerId == viewer.id ||
            (rowViewerId.isBlank() && viewer.isDefault)
    }

    /**
     * Replace one viewer's slice inside a full row list: rows
     * outside the slice (other viewers, other servers, legacy
     * rows of a non-default viewer) are kept byte-for-byte and
     * in order; the new slice is appended in its own order.
     * This is what makes clear/toggle/cap operations on the
     * active slice incapable of wiping another viewer.
     */
    fun <T> replaceSlice(
        full: List<T>,
        serverProfileId: String,
        viewer: ViewerProfile?,
        rowServerId: (T) -> String,
        rowViewerId: (T) -> String,
        newSlice: List<T>,
    ): List<T> {
        if (viewer == null) return full
        val kept = full.filterNot {
            rowServerId(it) == serverProfileId &&
                belongs(rowViewerId(it), viewer)
        }
        return kept + newSlice
    }

    /** One viewer's slice of a full row list, order preserved. */
    fun <T> slice(
        full: List<T>,
        serverProfileId: String,
        viewer: ViewerProfile?,
        rowServerId: (T) -> String,
        rowViewerId: (T) -> String,
    ): List<T> {
        if (viewer == null) return emptyList()
        return full.filter {
            rowServerId(it) == serverProfileId &&
                belongs(rowViewerId(it), viewer)
        }
    }

    /**
     * Cap a merged list per (server, viewer) instead of
     * globally, so importing/trimming one viewer's history can
     * never evict another viewer's rows. Order preserved;
     * the first [cap] rows of each slice survive (callers keep
     * slices newest-first).
     */
    fun <T> capPerViewer(
        rows: List<T>,
        cap: Int,
        rowServerId: (T) -> String,
        rowViewerId: (T) -> String,
    ): List<T> {
        val counts = HashMap<Pair<String, String>, Int>()
        return rows.filter { row ->
            val key = rowServerId(row) to rowViewerId(row)
            val count = (counts[key] ?: 0) + 1
            counts[key] = count
            count <= cap
        }
    }

    fun canCreate(
        viewers: List<ViewerProfile>,
        serverProfileId: String,
    ): Boolean = forServer(viewers, serverProfileId).size < MAX_PER_SERVER

    fun nameTaken(
        viewers: List<ViewerProfile>,
        serverProfileId: String,
        name: String,
        exceptId: String? = null,
    ): Boolean {
        val wanted = sanitizeName(name).lowercase()
        if (wanted.isBlank()) return true
        return forServer(viewers, serverProfileId).any {
            it.id != exceptId && it.name.trim().lowercase() == wanted
        }
    }

    /**
     * Sanitize a viewer coming from storage/backup: ids must be
     * UUIDs (they end up in keys), names/avatars/settings are
     * clamped to the same ranges Settings enforces.
     */
    fun sanitized(viewer: ViewerProfile): ViewerProfile? {
        val id = runCatching { UUID.fromString(viewer.id).toString() }
            .getOrNull() ?: return null
        val name = sanitizeName(viewer.name).ifBlank { "Viewer" }
        val s = viewer.settings
        return viewer.copy(
            id = id,
            name = name,
            avatar = ViewerAvatars.sanitize(viewer.avatar),
            settings = s.copy(
                accent = when {
                    // Removed Midnight default and the older
                    // indigo default move to Deep Ocean once;
                    // explicit other accents are preserved.
                    s.accentDefaultVersion < 2 &&
                        s.accent == "midnight" ->
                        AppSettings.DEFAULT_ACCENT
                    s.accentDefaultVersion < 1 &&
                        s.accent == "indigo" ->
                        AppSettings.DEFAULT_ACCENT
                    s.accent in AppSettings.ACCENTS -> s.accent
                    else -> AppSettings.DEFAULT_ACCENT
                },
                accentDefaultVersion =
                    s.accentDefaultVersion.coerceAtLeast(2),
                gridColumns = s.gridColumns.coerceIn(2, 6),
                subtitleSizeSp = s.subtitleSizeSp.coerceIn(12, 32),
                subtitleColor = s.subtitleColor
                    .takeIf { it in AppSettings.SUBTITLE_COLORS }
                    ?: "White",
                myListSort = s.myListSort
                    .takeIf { it in setOf("added", "name", "rating", "year") }
                    ?: "added",
                myListFilter = s.myListFilter.takeIf {
                    it in setOf("all", "live", "movie", "series", "unwatched")
                } ?: "all",
                myListPinnedKeys = s.myListPinnedKeys.take(500),
                homeHiddenRows = s.homeHiddenRows.take(50),
                liveNowDismissedKeys = LiveNowDismissals.sanitize(
                    s.liveNowDismissedKeys,
                ),
                homeRowOrder = s.homeRowOrder.take(50),
                followedActors = s.followedActors.take(200),
                followedActorAlerts = s.followedActorAlerts.take(300),
            ),
        )
    }
}

/**
 * Maturity gate beyond the adult filter. TEEN hides adult
 * content exactly like parental control. KIDS additionally
 * hides horror/thriller/crime/war genre titles (and
 * horror/thriller-named channels/categories), because Xtream
 * catalogs carry no age ratings to gate on — genre/category/
 * name is the honest signal available, and the UI says so.
 */
private val MaturityTokenRegex = Regex("[^\\p{L}\\p{N}]+")

object MaturityFilter {
    private val kidsBlockedGenres = setOf(
        "horror", "thriller", "crime", "war",
    )
    private val kidsBlockedNameTokens = setOf("horror", "thriller")

    fun hidesAdult(maturity: ViewerMaturity): Boolean =
        maturity != ViewerMaturity.ADULT

    private fun tokens(raw: String): Set<String> =
        raw.lowercase().split(MaturityTokenRegex)
            .filter { it.isNotBlank() }.toSet()

    fun allows(item: StreamItem, maturity: ViewerMaturity): Boolean {
        if (maturity == ViewerMaturity.ADULT) return true
        if (AdultFilter.isAdult(item)) return false
        if (maturity == ViewerMaturity.TEEN) return true
        if (tokens(item.genre).any { it in kidsBlockedGenres }) {
            return false
        }
        return tokens(item.name).none { it in kidsBlockedNameTokens }
    }

    fun allowsCategory(
        name: String,
        maturity: ViewerMaturity,
    ): Boolean {
        if (maturity == ViewerMaturity.ADULT) return true
        if (AdultFilter.isAdultCategory(name)) return false
        if (maturity == ViewerMaturity.TEEN) return true
        val toks = tokens(name)
        return toks.none {
            it in kidsBlockedGenres || it in kidsBlockedNameTokens
        }
    }

    /** Saved-row check (no catalog item): name + adult snapshot. */
    fun allowsRow(
        name: String,
        isAdult: Boolean,
        maturity: ViewerMaturity,
    ): Boolean {
        if (maturity == ViewerMaturity.ADULT) return true
        if (isAdult || AdultFilter.isAdult(name)) return false
        if (maturity == ViewerMaturity.TEEN) return true
        return tokens(name).none { it in kidsBlockedNameTokens }
    }
}

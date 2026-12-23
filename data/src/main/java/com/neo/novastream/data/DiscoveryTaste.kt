package com.neo.novastream.data

import kotlinx.serialization.Serializable

// Taste signals, explained-item/row types and the home
// discovery cache, extracted verbatim from Discovery.kt
// (audit J). Same package.
// ---------------------------------------------------------------- taste

enum class TasteSignal { LIKE, NOT_FOR_ME, HIDDEN }

/**
 * One explicit taste signal. Genre/cast/director/category are
 * snapshotted so the taste profile still works when the title leaves
 * the catalog or its catalog copy carries no metadata. No stream URL
 * or credential is ever stored here.
 */
@Serializable
@androidx.compose.runtime.Immutable
data class TasteEntry(
    val profileId: String,
    val type: ContentType,
    val itemId: String,
    val name: String,
    val icon: String = "",
    val genre: String = "",
    val cast: String = "",
    val director: String = "",
    val categoryId: String = "",
    val signal: TasteSignal = TasteSignal.LIKE,
    val updatedAt: Long = 0L,
    val isAdult: Boolean = false,
    /** Owning viewer ("" = legacy row, default viewer owns it). */
    val viewerId: String = "",
) {
    val itemKey: String get() = "${type}_$itemId"
}

object Taste {
    fun itemKey(item: StreamItem): String = "${item.type}_${item.id}"

    fun forProfile(entries: List<TasteEntry>, profileId: String): List<TasteEntry> =
        entries.filter { it.profileId == profileId }

    /** itemKey -> signal for the active profile (O(1) card lookups). */
    fun byKey(entries: List<TasteEntry>, profileId: String): Map<String, TasteSignal> =
        forProfile(entries, profileId).associate { it.itemKey to it.signal }

    /** Titles the user hid: out of Home rows, browse, recs and similar. */
    fun hiddenKeys(entries: List<TasteEntry>, profileId: String): Set<String> =
        forProfile(entries, profileId)
            .filter { it.signal == TasteSignal.HIDDEN }
            .map { it.itemKey }.toSet()

    /** Hidden + Not-for-me: never recommended / never in More Like This. */
    fun excludedKeys(entries: List<TasteEntry>, profileId: String): Set<String> =
        forProfile(entries, profileId)
            .filter { it.signal != TasteSignal.LIKE }
            .map { it.itemKey }.toSet()

    /** Not-for-me only: still browsable, never recommended. */
    fun notForMeKeys(entries: List<TasteEntry>, profileId: String): Set<String> =
        forProfile(entries, profileId)
            .filter { it.signal == TasteSignal.NOT_FOR_ME }
            .map { it.itemKey }.toSet()

    fun likedKeys(entries: List<TasteEntry>, profileId: String): Set<String> =
        forProfile(entries, profileId)
            .filter { it.signal == TasteSignal.LIKE }
            .map { it.itemKey }.toSet()

    fun signalFor(
        item: StreamItem,
        tasteByKey: Map<String, TasteSignal>,
    ): TasteSignal? = tasteByKey[itemKey(item)]

    fun isHidden(item: StreamItem, tasteByKey: Map<String, TasteSignal>): Boolean =
        signalFor(item, tasteByKey) == TasteSignal.HIDDEN

    /** Hidden or Not-for-me: out of every discovery row / similar. */
    fun isExcluded(item: StreamItem, tasteByKey: Map<String, TasteSignal>): Boolean {
        val signal = signalFor(item, tasteByKey)
        return signal == TasteSignal.HIDDEN || signal == TasteSignal.NOT_FOR_ME
    }

    /**
     * Drop taste-excluded titles from a small already-derived list
     * (a Home row, a similar list) so a Hide / Not-for-me tap
     * removes the card instantly without recomputing the row.
     * [dropNotForMe] false keeps Not-for-me (browse surfaces).
     * Input is assumed profile/viewer-sliced, like [byKey].
     */
    fun filterItems(
        items: List<StreamItem>,
        tasteByKey: Map<String, TasteSignal>,
        dropNotForMe: Boolean = true,
    ): List<StreamItem> {
        if (tasteByKey.isEmpty()) return items
        return items.filter { item ->
            val signal = signalFor(item, tasteByKey)
            signal != TasteSignal.HIDDEN &&
                (!dropNotForMe || signal != TasteSignal.NOT_FOR_ME)
        }
    }

    /** [filterItems] for explained rows; reasons ride along. */
    fun filterExplained(
        items: List<ExplainedItem>,
        tasteByKey: Map<String, TasteSignal>,
        dropNotForMe: Boolean = true,
    ): List<ExplainedItem> {
        if (tasteByKey.isEmpty()) return items
        return items.filter { explained ->
            val signal = signalFor(explained.item, tasteByKey)
            signal != TasteSignal.HIDDEN &&
                (!dropNotForMe || signal != TasteSignal.NOT_FOR_ME)
        }
    }

    /**
     * Apply [signal] to [item]: tapping the same signal again clears
     * it, a different signal replaces the old one. Pure; the caller
     * applies to state synchronously and persists (same pattern as
     * favorites/watched).
     */
    fun apply(
        entries: List<TasteEntry>,
        profileId: String,
        item: StreamItem,
        signal: TasteSignal,
        nowMs: Long,
        viewerId: String = "",
    ): List<TasteEntry> {
        val existing = entries.firstOrNull {
            it.profileId == profileId && it.type == item.type && it.itemId == item.id
        }
        val without = entries.filterNot { it === existing }
        if (existing?.signal == signal) return without
        return without + TasteEntry(
            profileId = profileId,
            type = item.type,
            itemId = item.id,
            name = item.name,
            icon = item.icon,
            genre = item.genre,
            cast = item.cast.ifBlank {
                item.castMembers.joinToString(", ") { it.name }
            },
            director = item.director,
            categoryId = item.categoryId,
            signal = signal,
            updatedAt = nowMs,
            isAdult = AdultFilter.isAdult(item),
            viewerId = viewerId,
        )
    }
}

// ------------------------------------------------- explained recommendations

/** A title plus the plain-English reason it is being shown. */
data class ExplainedItem(val item: StreamItem, val reason: String)

/** Where a taste seed came from; drives budgets + recency decay. */
enum class SeedSource { LIKED, WATCHED, OTHER }

/** One taste seed: a liked / watched title, or a negative signal. */
data class TasteSeed(
    val name: String,
    val type: ContentType,
    val genre: String = "",
    val cast: String = "",
    val director: String = "",
    val categoryId: String = "",
    val weight: Double = 1.0,
    /** "Because you liked" / "Because you watched". */
    val reasonPrefix: String = "Because you watched",
    /** "TYPE_id" of the seed title ("" = unknown, dedupe by title). */
    val itemKey: String = "",
    /** When liked/watched, epoch ms (0 = unknown, no recency decay). */
    val seedAtMs: Long = 0L,
    /** Explicit source; OTHER derives it from [reasonPrefix]. */
    val source: SeedSource = SeedSource.OTHER,
)

/** Kind of discovery row; display order is the enum order below. */
enum class DiscoveryRowKind {
    BECAUSE_LIKED, BECAUSE_WATCHED, FRANCHISE, ACTOR, DIRECTOR,
    TASTE_GENRE,
}

/**
 * One Home discovery row, fully derived off-main: the UI only
 * paints [title]/[subtitle] and the explained [items]. [id] is
 * stable across recomputes (seed/person/genre keyed) so row
 * identity, hide/reorder state and list keys survive a refresh.
 */
data class DiscoveryRow(
    val id: String,
    val kind: DiscoveryRowKind,
    val title: String,
    val subtitle: String = "",
    val items: List<ExplainedItem> = emptyList(),
    /** Seed title key for BECAUSE_* / FRANCHISE rows. */
    val seedItemKey: String = "",
    val seedName: String = "",
    /** CatalogQuery.personKey for ACTOR / DIRECTOR rows. */
    val personKey: String = "",
    /** Normalised genre key for TASTE_GENRE rows. */
    val genreKey: String = "",
)

/** Budgets for [Discovery.discoveryRows]; all counts are titles. */
data class DiscoveryRowConfig(
    val maxLikedSeedRows: Int = 2,
    val maxWatchedSeedRows: Int = 2,
    val itemsPerRow: Int = 18,
    /** Rows thinner than this after cross-row dedupe are dropped. */
    val minItemsPerRow: Int = 6,
    /** A complete franchise can legitimately be 2-3 titles. */
    val franchiseMinItems: Int = 2,
    val includeGenreRow: Boolean = true,
    val includeActorRow: Boolean = true,
    val includeDirectorRow: Boolean = true,
)

/**
 * Latest Home discovery result only (v1.2.227 audit B):
 * returning from a title repaints the rows instantly instead
 * of recomputing over the whole pool from empty. One entry,
 * keyed by the caller's input fingerprint; the result holds
 * only row items, never the catalog, so a replaced catalog
 * is not pinned. A key mismatch is a miss, never stale rows.
 */
object HomeDiscoveryCache {
    @Volatile
    private var entry: Pair<String, Discovery.HomeDiscovery>? = null

    fun get(key: String): Discovery.HomeDiscovery? =
        entry?.takeIf { it.first == key }?.second

    fun put(key: String, value: Discovery.HomeDiscovery) {
        entry = key to value
    }

    fun clear() {
        entry = null
    }
}

package com.neo.novastream.data

/**
 * Canonical Art Record batch 2/6: one immutable URL per
 * identity + slot + record version. A slot fixes the reserved
 * aspect and the official TMDB size for each art kind (poster
 * and backdrop size ladders differ; a poster path at a
 * backdrop-only size 404s), so the UI never re-derives art.
 */
enum class ArtSlot(
    val key: String,
    val posterSize: String,
    val backdropSize: String,
    val aspect: Float,
    val wide: Boolean,
    val placeholderKey: String,
) {
    POSTER_THUMB(
        "poster-thumb", "w185", "w300", 2f / 3f,
        wide = false, placeholderKey = "poster-thumb",
    ),
    POSTER_GRID(
        "poster-grid", "w342", "w300", 2f / 3f,
        wide = false, placeholderKey = "poster-thumb",
    ),
    // Batch 3/6: Browse list-row wide thumb (84x56 box);
    // backdrop w300, poster fallback at poster-ladder w185.
    BACKDROP_THUMB(
        "backdrop-thumb", "w185", "w300", 16f / 9f,
        wide = true, placeholderKey = "poster-thumb",
    ),
    BACKDROP_FEATURED(
        "backdrop-featured", "w780", "w1280", 16f / 9f,
        wide = true, placeholderKey = "poster-grid",
    ),
    ;

    /** Stable even if the CDN URL changes. */
    fun cacheKey(identityKey: String, version: Int): String =
        "$identityKey|$key|v$version"

    /** Same identity, smaller slot: the already-decoded Home
     *  card bitmap paints instantly under Featured while the
     *  sharper backdrop crossfades over it (same picture). */
    fun placeholderCacheKey(
        identityKey: String,
        version: Int,
    ): String = "$identityKey|$placeholderKey|v$version"
}

/**
 * The single art decision for one identity + slot, computed
 * in :data from the persisted record. [url] blank + [pending]
 * = record not landed yet, monogram paints, art fades in
 * once. [url] blank + not pending = definitive no-art record,
 * monogram is the art. [requestResolve] asks the resolver
 * queue for this visible identity's record.
 */
data class UiArtDecision(
    val identityKey: String,
    val slot: ArtSlot,
    val url: String = "",
    val version: Int = 0,
    val pending: Boolean = false,
    val requestResolve: Boolean = false,
) {
    val cacheKey: String
        get() = slot.cacheKey(identityKey, version)
    val placeholderCacheKey: String
        get() = slot.placeholderCacheKey(identityKey, version)
}

/**
 * No in-view swap: a showing URL is frozen for the entry; a
 * better/newer record applies at the next entry boundary.
 * The only in-view change is placeholder -> first art (or
 * placeholder -> definitive monogram).
 */
fun freezeArtDecision(
    current: UiArtDecision?,
    next: UiArtDecision,
): UiArtDecision = when {
    current == null -> next
    current.identityKey != next.identityKey ||
        current.slot != next.slot -> current
    current.pending && !next.pending -> next
    else -> current
}

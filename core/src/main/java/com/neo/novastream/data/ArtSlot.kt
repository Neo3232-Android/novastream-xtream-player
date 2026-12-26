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
        wide = true, placeholderKey = "backdrop-thumb",
    ),
    // Batch 4/6: detail hero, poster-first (small centred
    // poster w500); backdrop-only art (w780) becomes the
    // full-width banner via UiArtDecision.wideArt. The
    // placeholder is the grid slot of the same identity, so
    // the already-decoded grid bitmap paints instantly and
    // the sharper detail art crossfades over the same
    // picture (never a different poster, never a hole).
    POSTER_DETAIL(
        "poster-detail", "w500", "w780", 2f / 3f,
        wide = false, placeholderKey = "poster-grid",
    ),
    // Batch 4/6: episode still w300 (official still size);
    // fallback decided in :data from the series record
    // (backdrop w300, then poster on its w185 ladder).
    EPISODE_STILL(
        "episode-still", "w185", "w300", 16f / 9f,
        wide = true, placeholderKey = "backdrop-thumb",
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
    // Detail hero: the user is looking at this exact poster,
    // so its resolve skips the 2.5s background settle gate
    // (that gate was the couple-seconds placeholder).
    val urgentResolve: Boolean = false,
    // Batch 4/6: the chosen art is landscape (backdrop/still
    // kind). Detail hero sizes its banner vs small poster
    // from this alone; pending reserves wide only when no
    // provider poster exists to keep the portrait layout.
    val wideArt: Boolean = false,
    // True only when [url] came from the persisted record:
    // a load error then marks that record suspect. An
    // episode's own still erroring must never delete the
    // (healthy) series record.
    val fromRecord: Boolean = false,
    // Episode discriminator ("|s1e1") so two episodes of one
    // series never share a Coil key for different stills.
    val keySuffix: String = "",
    // Explicit placeholder key when the slot default is not
    // the same picture (episode fallback vs own still).
    val placeholderKeyOverride: String = "",
) {
    /** Normalized picture identity: TMDB size segment
     *  stripped, so provider v0 and record v1 of the SAME
     *  picture share one Coil entry (no re-download, no
     *  placeholder loss), while a changed picture gets a
     *  new key instead of serving stale art forever. */
    val pictureKey: String
        get() {
            val normalized = url.replace(
                Regex("/t/p/(w\\d+|original)/"), "/t/p/",
            )
            val digest = java.security.MessageDigest
                .getInstance("SHA-256")
                .digest(normalized.toByteArray())
            return digest.take(8).joinToString("") {
                "%02x".format(it)
            }
        }
    val cacheKey: String
        get() = "$identityKey|${slot.key}$keySuffix|$pictureKey"
    val placeholderCacheKey: String
        get() = placeholderKeyOverride.ifBlank {
            "$identityKey|${slot.placeholderKey}|$pictureKey"
        }

    /** Reserved aspect: detail backdrop-only art is a 16:9
     *  banner; every other slot keeps its fixed aspect. */
    val aspect: Float
        get() = if (slot == ArtSlot.POSTER_DETAIL && wideArt) {
            16f / 9f
        } else {
            slot.aspect
        }
}

/**
 * No in-view swap: a showing URL is frozen for the entry; a
 * better/newer record applies at the next entry boundary.
 * The only in-view change is placeholder -> first art (or
 * placeholder -> definitive monogram). A pending decision
 * also accepts the landed decision after an identity
 * upgrade (provider key -> canonical key when vod/series
 * info stamps the id mid-entry): rejecting it on identity
 * mismatch left the monogram stuck, and resetting state on
 * the upgrade is what flashed poster -> placeholder ->
 * poster on the detail hero. Pending -> pending follows
 * the upgrade too, so the resolve request and wide-art
 * reservation track the live identity.
 */
fun freezeArtDecision(
    current: UiArtDecision?,
    next: UiArtDecision,
): UiArtDecision = when {
    current == null -> next
    current.slot != next.slot -> current
    current.pending && !next.pending -> next
    current.pending && next.pending &&
        (current.identityKey != next.identityKey ||
            (!current.requestResolve && next.requestResolve) ||
            current.wideArt != next.wideArt) -> next
    else -> current
}

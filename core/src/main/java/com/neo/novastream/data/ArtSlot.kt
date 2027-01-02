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
    // Featured proper-art gate (Mohammed screenshots
    // v1.2.416): true only when this decision is the FINAL
    // art for the title — a landed record (canonical /
    // search / cache, a definitive provider-miss, or a
    // definitive blank). Provider art painted while no
    // record exists is NOT proper: it must never satisfy
    // the startup first-frame gate and never be sampled
    // for the Featured palette/glow, or the wrong/low
    // provider picture (and its colours) paint first and
    // the proper TMDB backdrop swaps in on a later entry.
    val properArt: Boolean = false,
    // Pending Featured only: the trusted provider art held
    // back while the proper record resolves. The UI paints
    // it only after a bounded wait (offline / transient
    // failure safety), frozen for that entry; it is never
    // the first picture while a record can still land.
    val fallbackUrl: String = "",
    val fallbackWideArt: Boolean = false,
) {
    /** Bounded-wait fallback accepted: provider art frozen
     *  for this entry (properArt stays false, so the gate
     *  and palette still never claim it). Copy recomputes
     *  the stored cache/picture keys for the new URL. */
    fun withFallback(): UiArtDecision = copy(
        url = fallbackUrl,
        pending = false,
        requestResolve = false,
        urgentResolve = false,
        wideArt = fallbackWideArt,
    )
    /** Normalized picture identity: TMDB size segment
     *  stripped, so provider v0 and record v1 of the SAME
     *  picture share one Coil entry (no re-download, no
     *  placeholder loss), while a changed picture gets a
     *  new key instead of serving stale art forever. */
    // Stored, not computed getters (v1.2.308): cacheKey was
    // rebuilt (synchronized LRU lookup + concat) on every
    // access, ~5x per entering card on Main.
    val pictureKey: String = PictureKeyCache.keyFor(url)
    val cacheKey: String =
        "$identityKey|${slot.key}$keySuffix|$pictureKey"
    val placeholderCacheKey: String =
        placeholderKeyOverride.ifBlank {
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
/**
 * Detail hero layout freeze (audit #4): the banner-vs-small
 * -poster shape is predicted once at entry (placeholder
 * shape never flips on pending->pending or live-decision
 * changes), settles exactly once when the first real
 * (non-pending) art decision lands, then locks for the
 * whole entry — a quality-copy switch or newer record can
 * never flip the painted layout. Returns the locked shape,
 * or null while still pending (caller keeps its entry
 * prediction).
 */
fun freezeHeroWideLayout(
    locked: Boolean?,
    wideArt: Boolean,
    pending: Boolean,
): Boolean? = locked ?: if (pending) null else wideArt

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

/**
 * Slow-scroll fix (v1.2.284): pictureKey was a computed
 * getter compiling a Regex + SHA-256 + hex-format on EVERY
 * access (~4x per entering card, on Main). Same digest
 * output (cache keys unchanged), computed once per URL in a
 * bounded LRU; size segment stripped without regex.
 */
internal object PictureKeyCache {
    private const val CAP = 4096
    private val cache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, String>,
            ): Boolean = size > CAP
        },
    )
    private val hex = "0123456789abcdef".toCharArray()
    // getInstance per cache miss on Main (v1.2.317).
    private val digestLocal = ThreadLocal.withInitial {
        java.security.MessageDigest.getInstance("SHA-256")
    }

    fun keyFor(url: String): String {
        cache[url]?.let { return it }
        val normalized = normalize(url)
        val digest = digestLocal.get()
            .digest(normalized.toByteArray())
        val out = CharArray(16)
        for (i in 0 until 8) {
            val b = digest[i].toInt() and 0xff
            out[i * 2] = hex[b shr 4]
            out[i * 2 + 1] = hex[b and 0x0f]
        }
        val key = String(out)
        cache[url] = key
        return key
    }

    private fun normalize(url: String): String {
        val marker = "/t/p/"
        val start = url.indexOf(marker)
        if (start < 0) return url
        val segStart = start + marker.length
        val segEnd = url.indexOf('/', segStart)
        if (segEnd < 0) return url
        val seg = url.substring(segStart, segEnd)
        val isSize = seg == "original" ||
            (seg.length > 1 && seg[0] == 'w' &&
                seg.drop(1).all { it.isDigit() })
        if (!isSize) return url
        return url.substring(0, segStart) + url.substring(segEnd + 1)
    }
}

package com.neo.novastream.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * TMDB ratings via the TMDB Stremio addon (free, no key) — the same
 * source already used for cast photos and Featured.
 *
 * Server ratings are useless (Mohammed, v1.2.23), so the dark
 * unlabelled server-rating badge is gone: IMDb (gold, Cinemeta) stays
 * primary, and when IMDb has no match the badge shows the TMDB rating
 * labelled "TMDB". The addon maps TMDB's vote_average into the
 * Stremio `imdbRating` field (verified live: Extraction -> "6.8",
 * its TMDB score), so that field here IS the TMDB rating.
 *
 * Batch 5/6: this object is now only the persisted rating
 * cache the badges read; the fetch merged into
 * IdentityMetadata (one fetch per identity), which writes
 * definitive answers here. Absent misses retry after 7 days;
 * ambiguous titles retry after 1 day, never as a miss.
 *
 * Low-vote guard (v1.2.118): the addon exposes vote_average but NOT
 * vote_count, so a brand-new title with a single 10 vote shows a
 * fake-looking "TMDB 10.0" (verified live: Fight for My Way 2026,
 * tmdb:340229, 10.0 from exactly 1 vote; no IMDb rating exists).
 * Averages ABOVE 9.5 are treated as low-vote noise and hidden
 * everywhere; exactly 9.5 stays visible because it is a real,
 * heavily-voted score (Breaking Bad is IMDb 9.5, and the TMDB
 * addon returns 9.5 for it too — the v1.2.118 >= 9.5 guard hid
 * its chip entirely, Mohammed's screenshot 2026-12-17). Hidden
 * values cache as a miss and retry later, by which time real
 * votes may have produced a believable average.
 */
object TmdbRatings {

    /** "type|titleKey|year" -> "6.8|Comedy/Drama" (rating|TMDB
     *  genres), or "!epochDay" miss. Old entries are rating-only
     *  ("6.8") and backfill genres once on display (v1.2.121). */
    val resolved = ShardedSnapshotMap<String>()

    /** In-memory bound (audit1 #34), matching Store's cap. */
    const val MAX_ENTRIES = 20_000

    /** Lazy persist signal (see ImdbRatings.persist, v1.2.122). */
    @Volatile var persist: (() -> Unit)? = null

    fun cacheKey(item: StreamItem): String = ImdbRatings.cacheKey(item)

    fun loadCached(cached: Map<String, String>) {
        val migrated = cached.mapValues { (_, v) ->
            // Expire on load: v1.2.372 converted poisoned
            // misses to same-day ambiguous stamps, which then
            // blocked the very retry the update was meant to
            // allow. Visible titles resolve immediately once;
            // a still-ambiguous result restamps today.
            when {
                // Matched but zero/implausible rating cached
                // as definitive hid the pill forever.
                (v.substringBefore('|').toDoubleOrNull()
                    ?.let { !plausible(it) } == true) ->
                    "?0" + v.substringAfter('|', "")
                        .let { if (it.isBlank()) "" else "|$it" }
                else -> v
            }
        }
        val incoming = migrated.filter { (k, v) ->
            k !in resolved || v.startsWith("?0") ||
                (resolved[k]?.startsWith("?") == true &&
                    v.contains("|tt"))
        }
        resolved.putAllBatched(incoming)
        trimToCap()
    }

    /** Age-ordered eviction (see ImdbRatings.trimToCap). */
    private fun trimToCap() {
        if (resolved.size <= MAX_ENTRIES) return
        val kept = trimRatingCache(
            resolved.snapshotMap(),
            MAX_ENTRIES - 1_000,
            Long.MAX_VALUE,
        )
        val evict = resolved.keys.filter { it !in kept }
        resolved.removeAllBatched(evict)
    }

    /** Cached TMDB rating for an item, null when unknown/miss. */
    fun ratingFor(item: StreamItem): Double? =
        ratingFromCache(item, resolved)

    /** Cached TMDB rating from a snapshot map (sort/filter paths). */
    fun ratingFromCache(item: StreamItem, cache: Map<String, String>): Double? =
        ratingFromCacheKey(cacheKey(item), cache)

    /** Reuse an already-built rating key: Home derivation scans
     *  ~49k titles, and recomputing titleKey/year for the TMDB
     *  fallback doubled that work on every IMDb miss (v1.2.383
     *  diagnostics: home_phase_a 4.9s). */
    fun ratingFromCacheKey(key: String, cache: Map<String, String>): Double? =
        cache[key]?.takeUnless { it.startsWith("!") }
            ?.substringBefore('|')?.toDoubleOrNull()
            ?.takeIf { plausible(it) }

    /** TMDB genres cached for an item (empty when unknown). The
     *  addon search meta already carries them; v1.2.121 stops
     *  discarding them, so a title with a TMDB rating but no
     *  server/Cinemeta genre (Bad Day 2026: TMDB 6.1, genre
     *  Comedy, no IMDb rating yet) still shows its genre. */
    fun genresFor(item: StreamItem): List<String> =
        genresFromCacheValue(resolved[cacheKey(item)])

    fun genresFromCacheValue(raw: String?): List<String> =
        raw?.takeUnless { it.startsWith("!") }
            // Segment 1 only: segment 2 is the resolve-day
            // stamp (audit1 #34), never a genre.
            ?.split('|')?.getOrNull(1)
            ?.split('/')?.map { it.trim() }?.filter { it.isNotBlank() }
            .orEmpty()

    fun encodeCache(rating: Double, genres: List<String>): String =
        "%.1f".format(java.util.Locale.US, rating) + "|" +
            genres.joinToString("/") + "|" +
            (System.currentTimeMillis() / 86_400_000L)

    /** Believable vote average; > 9.5 means too few votes to trust.
     *  Exactly 9.5 is real (Breaking Bad) and must show. */
    fun plausible(rating: Double): Boolean = rating > 0 && rating <= 9.5

    /**
     * Retry due (Phase 6, mirroring IMDb): unknown; ambiguous
     * >= 1 day; absent miss >= 7 days; hit missing its genre
     * segment or day stamp backfills once; hit stale >= 30
     * days refreshes — TMDB averages move too, and a backup
     * rating frozen forever could outlive the real score by
     * years. Pure + tested.
     */
    fun retryDue(raw: String?, today: Long): Boolean {
        val cached = raw ?: return true
        if (cached.startsWith("?") || cached.startsWith("!")) {
            val day = cached.substringBefore('|')
                .drop(1).toLongOrNull() ?: 0L
            return today - day >=
                if (cached.startsWith("?")) 1 else 7
        }
        // Hit: rating-only (no genre segment) or unstamped
        // entries refetch once to backfill/stamp.
        if ('|' !in cached) return true
        val day = cached.split('|').getOrNull(2)
            ?.toLongOrNull() ?: return true
        return today - day >= 30
    }

    /** True when this title still needs a network resolution. */
    fun needsResolve(item: StreamItem): Boolean {
        if (item.type == ContentType.LIVE) return false
        return retryDue(
            resolved[cacheKey(item)],
            System.currentTimeMillis() / 86_400_000L,
        )
    }

    /** Existing plausible TMDB hit, if any. A refresh that
     *  now answers miss/ambiguous/no-rating must never erase
     *  a known backup rating (no title without a rating):
     *  keep the hit and restamp its day, like IMDb. */
    private fun keepHitRestamped(item: StreamItem): Boolean {
        val key = cacheKey(item)
        val existing = resolved[key] ?: return false
        val rating = existing
            .takeUnless { it.startsWith("!") || it.startsWith("?") }
            ?.substringBefore('|')?.toDoubleOrNull()
            ?.takeIf { plausible(it) } ?: return false
        val today = System.currentTimeMillis() / 86_400_000L
        val parts = existing.split('|').toMutableList()
        while (parts.size < 3) parts.add("")
        if (parts[2] != today.toString()) {
            parts[2] = today.toString()
            resolved[key] = parts.joinToString("|")
            persist?.invoke()
        }
        return true
    }

    /** Kick off resolution for a displayed title (no-op if
     *  known). Batch 5/6: the unified IdentityMetadata fetch
     *  fills this cache; visible work, prefetch yields. */
    fun resolve(item: StreamItem) {
        val ambiguous = resolved[cacheKey(item)]
            ?.startsWith("?") == true
        if (!needsResolve(item) && !ambiguous) return
        IdentityMetadata.requestVisible(item, force = ambiguous)
    }

    /**
     * Definitive TMDB answer from the unified fetch. Rating
     * 0.0 = matched but not believable yet (unrated or
     * low-vote >9.5): genres still count, chip stays hidden.
     * Written only while the title still needs resolving.
     */
    fun recordDefinitive(
        item: StreamItem,
        rating: Double,
        genres: List<String>,
    ) {
        if (!needsResolve(item) &&
            resolved[cacheKey(item)]?.startsWith("?") != true &&
            resolved[cacheKey(item)]?.startsWith("!") != true
        ) return
        if (rating <= 0 && keepHitRestamped(item)) return
        resolved[cacheKey(item)] = encodeCache(rating, genres)
        trimToCap()
        persist?.invoke()
    }

    /** Definitive TMDB no-match: 7-day miss. Transient
     *  failures and ambiguity never land here. */
    fun recordMiss(item: StreamItem) {
        if (keepHitRestamped(item)) return
        if (!needsResolve(item) &&
            resolved[cacheKey(item)]?.startsWith("?") != true &&
            resolved[cacheKey(item)]?.startsWith("!") != true
        ) return
        val today = System.currentTimeMillis() / 86_400_000L
        if (resolved[cacheKey(item)] == "!$today") return
        resolved[cacheKey(item)] = "!$today"
        trimToCap()
        persist?.invoke()
    }

    fun recordAmbiguous(item: StreamItem) {
        if (keepHitRestamped(item)) return
        if (!needsResolve(item) &&
            resolved[cacheKey(item)]?.startsWith("?") != true &&
            resolved[cacheKey(item)]?.startsWith("!") != true
        ) return
        val today = System.currentTimeMillis() / 86_400_000L
        if (resolved[cacheKey(item)] == "?$today") return
        resolved[cacheKey(item)] = "?$today"
        trimToCap()
        persist?.invoke()
    }

    /** Rating + genres from a TMDB addon meta root (by-id fetch);
     *  rating 0.0 when matched but not believable yet, mirroring
     *  [matchTmdb]. Null when the root carries no meta. */
    fun parseMetaRating(root: JsonObject): Pair<Double, List<String>>? {
        val meta = root["meta"] as? JsonObject ?: return null
        val rating = (meta["imdbRating"] as? JsonPrimitive)?.content
            ?.toDoubleOrNull()?.takeIf { plausible(it) } ?: 0.0
        return rating to parseMetaGenres(meta)
    }

    // ---- Pure matching (unit-tested) ----

    /**
     * TMDB rating of the search meta whose normalized title matches
     * exactly and whose year is within ±1. Exact-title any-year only
     * when the item year is unknown.
     */
    fun matchTmdbRating(search: JsonObject, title: String, year: Int?): Double? =
        matchTmdb(search, title, year)?.first?.takeIf { plausible(it) }

    /**
     * Matched TMDB rating + genres. The rating is 0.0 when the
     * title matched but its average is not believable yet (0.0
     * unrated, or > 9.5 low-vote noise): genres still count, so
     * Featured/detail can show them while the chip stays hidden.
     */
    fun matchTmdb(
        search: JsonObject,
        title: String,
        year: Int?,
        signals: BackdropArt.ItemSignals? = null,
    ): Pair<Double, List<String>>? =
        (matchTmdbResult(search, title, year, signals)
            as? BackdropArt.MatchResult.Matched)?.value

    fun matchTmdbResult(
        search: JsonObject,
        title: String,
        year: Int?,
        signals: BackdropArt.ItemSignals? = null,
    ): BackdropArt.MatchResult<Pair<Double, List<String>>> {
        val metas = search["metas"] as? JsonArray
            ?: return BackdropArt.MatchResult.Absent
        // Count exact titles BEFORE the plausibility filter, so a
        // hidden fake 10.0 remake cannot make the other remake look
        // like the unique exact match (Fight for My Way 2017/2026):
        // every exact candidate enters matchExact, rating 0.0
        // when not believable yet.
        val exact = ArrayList<
            BackdropArt.ExactCandidate<Pair<Double, List<String>>>
            >()
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val name = (meta["name"] as? JsonPrimitive)?.content.orEmpty()
            if (!BackdropArt.metadataTitleMatches(name, title)) continue
            // Addon maps TMDB vote_average into imdbRating.
            val rating = (meta["imdbRating"] as? JsonPrimitive)?.content
                ?.toDoubleOrNull()?.takeIf { plausible(it) } ?: 0.0
            val releaseYear = ((meta["releaseInfo"] as? JsonPrimitive)?.content
                ?: (meta["year"] as? JsonPrimitive)?.content)
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            val identity = CanonicalId.validImdbId(
                (meta["imdb_id"] as? JsonPrimitive)?.content,
            ) ?: (meta["id"] as? JsonPrimitive)?.content
                ?.trim()?.lowercase().orEmpty()
            exact += BackdropArt.ExactCandidate(
                releaseYear,
                identity,
                rating to parseMetaGenres(meta),
                signalScore = BackdropArt.signalScore(meta, signals),
                poison = rating <= 0.0 &&
                    CanonicalId.validImdbId(
                        (meta["imdb_id"] as? JsonPrimitive)?.content,
                    ) == null,
            )
        }
        // Audit #26: same remake refusal as art.
        return BackdropArt.matchExactResult(exact, year)
    }

    /** Addon meta genres ("genre"/"genres" string array). */
    fun parseMetaGenres(meta: JsonObject): List<String> {
        val arr = (meta["genre"] as? JsonArray)
            ?: (meta["genres"] as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
    }
}

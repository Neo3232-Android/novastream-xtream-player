package com.neo.novastream.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * IMDb ratings via Cinemeta (Stremio's free, no-key API).
 *
 * Mohammed wants IMDb ratings, not server ratings. Batch 5/6:
 * this object is now only the persisted rating cache the
 * badges read; the fetch itself merged into IdentityMetadata
 * (one fetch per identity fills art/description/cast/rating/
 * episodes), which writes definitive answers here via
 * [recordDefinitive]/[recordMiss]. Absent misses retry after 7 days;
 * ambiguous titles retry after 1 day, never as a miss.
 */
object ImdbRatings {

    /** "type|titleKey|year" -> "8.0|tt1234567|Drama/Romance"
     *  (rating|imdbId|Cinemeta genres), or "!epochDay" miss.
     *  Old entries lack the genre segment and backfill on display. */
    val resolved = ShardedSnapshotMap<String>()

    /** In-memory bound (audit1 #34), matching the persisted
     *  cap in Store: the map used to grow unbounded for the
     *  whole session while only the persisted copy trimmed. */
    const val MAX_ENTRIES = 20_000

    /** Lazy persist signal: the saver snapshots [resolved] itself
     *  when it actually writes, so prefetching thousands of titles
     *  does not copy the whole map per title (v1.2.122). */
    @Volatile var persist: (() -> Unit)? = null

    fun cacheKey(item: StreamItem): String =
        "${item.type}|${CatalogQuery.titleKey(item.name)}|" +
            (CatalogQuery.yearOf(item)?.toString() ?: "")

    fun loadCached(cached: Map<String, String>) {
        // Invalidate poisoned plain misses from before the
        // ambiguity fix: they may mean "two same-year films",
        // not absent. Convert to 1-day ambiguous retry; a
        // truly absent title rewrites a real miss on resolve.
        val migrated = cached.mapValues { (_, v) ->
            // Expire on load: v1.2.372 converted poisoned
            // misses to same-day ambiguous stamps, which then
            // blocked the very retry the update was meant to
            // allow. Visible titles resolve immediately once;
            // a still-ambiguous result restamps today.
            when {
                // v1.2.374 versioned poison purge: plain
                // miss/ambiguous AND matched-but-zero-rating
                // ("!day|tt|genres") all retry immediately.
                // Keep id/genres segments for identity reuse.
                // Keep miss/ambiguous stamps: expiring
                // every launch retried thousands of titles
                // and stuttered. Visible ? cards force one
                // throttled retry via the badge instead.
                else -> v
            }
        }
        // Overwrite in-memory poison too: loadCached can run
        // after a same-session ambiguous stamp landed.
        val incoming = migrated.filter { (k, v) ->
            k !in resolved || v.startsWith("?0") ||
                (resolved[k]?.startsWith("?") == true &&
                    v.contains("|tt"))
        }
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot { resolved.putAll(incoming) }
        trimToCap()
    }

    /** Age-ordered eviction (oldest resolve day, misses
     *  first) with headroom so trimming amortizes. */
    private fun trimToCap() {
        if (resolved.size <= MAX_ENTRIES) return
        val kept = trimRatingCache(
            resolved.snapshotMap(),
            MAX_ENTRIES - 1_000,
            Long.MAX_VALUE,
        )
        val evict = resolved.keys.filter { it !in kept }
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot {
                evict.forEach { resolved.remove(it) }
            }
    }

    /** Cached IMDb rating for an item, null when unknown/miss. */
    fun ratingFor(item: StreamItem): Double? =
        resolved[cacheKey(item)]?.takeUnless { it.startsWith("!") }
            ?.substringBefore('|')?.toDoubleOrNull()
            // Same low-vote guard as TMDB: above 9.5 is a handful
            // of votes, not a real score; exactly 9.5 is real
            // (Breaking Bad, IMDb's top-rated series). The cached
            // IMDb ID stays usable either way.
            ?.takeIf { TmdbRatings.plausible(it) }

    /** Cached IMDb ID for an item, null when unknown (old cache
     *  entries). Also present on "!epochDay|tt…|genres" entries:
     *  title matched on Cinemeta but has no IMDb rating yet. */
    fun imdbIdFor(item: StreamItem): String? =
        CanonicalId.imdbId(item.canonicalId)
            ?: CanonicalId.validImdbId(
                resolved[cacheKey(item)]
                    ?.split('|')?.getOrNull(1),
            )

    /** Cinemeta genres cached for an item (empty when unknown).
     *  Kept even when there is no IMDb rating yet (Bad Day 2026:
     *  Cinemeta Action/Comedy, imdbRating empty). */
    fun genresFor(item: StreamItem): List<String> =
        resolved[cacheKey(item)]
            ?.split('|')?.getOrNull(2)
            ?.split('/')?.map { it.trim() }?.filter { it.isNotBlank() }
            .orEmpty()

    /**
     * Server genre merged with Cinemeta + TMDB genres, deduped
     * by canonical key (Arabic/English aliases fold together).
     * Server often lists only the primary genre (Grey's Anatomy
     * = "Drama"; Cinemeta/IMDb also has "Romance", v1.2.120),
     * and sometimes none at all while TMDB has one (Bad Day
     * 2026 = Comedy, no IMDb rating yet, v1.2.121).
     */
    fun mergedGenre(item: StreamItem): String =
        mergeGenres(item.genre, genresFor(item) + TmdbRatings.genresFor(item))

    fun mergeGenres(serverGenre: String, extra: List<String>): String {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        // Every source label is split too: combined TMDB TV genres
        // ("Action & Adventure", "Sci-Fi & Fantasy") expand to their
        // components so they dedupe against Cinemeta/server labels
        // instead of stacking beside them (The Mandalorian showed
        // 7 genres incl. a bogus "amp", Mohammed 2026-12-18).
        // Display cap 4: hero meta + chips stay premium-simple.
        val labels = CatalogQuery.splitGenres(serverGenre) +
            extra.flatMap { CatalogQuery.splitGenres(it) }
        for (label in labels) {
            val clean = label.trim()
            if (clean.isBlank()) continue
            if (seen.add(CatalogQuery.normalizeGenre(clean))) out.add(clean)
            if (out.size == 4) break
        }
        return out.joinToString(" / ")
    }

    // Trailing "|epochDay" (audit1 #34) stamps resolve age
    // for eviction; readers use fixed segments, so old
    // entries without it still parse (and evict first).
    private fun encode(rating: Double, imdbId: String, genres: List<String>): String =
        "%.1f".format(java.util.Locale.US, rating) + "|" + imdbId + "|" +
            genres.joinToString("/") + "|" +
            (System.currentTimeMillis() / 86_400_000L)

    /** No IMDb rating yet but the title matched: keep id + genres
     *  under a miss stamp so the rating retries in 30 days while
     *  genres show now (Bad Day 2026, v1.2.121). */
    private fun encodeOrMiss(
        rating: Double,
        imdbId: String,
        genres: List<String>,
        today: Long,
    ): String =
        if (rating > 0) encode(rating, imdbId, genres)
        else "!$today|$imdbId|" + genres.joinToString("/")

    /**
     * Rating to sort/filter by: IMDb when cached, else TMDB when
     * cached, else 0. Server rating is never used anywhere (v1.2.23).
     */
    fun effectiveRating(
        item: StreamItem,
        cache: Map<String, String>,
        tmdbCache: Map<String, String> = emptyMap(),
    ): Double {
        // Skip building the cache key (title normalization) entirely
        // when nothing is cached — this runs per item in Home derivation.
        if (cache.isEmpty() && tmdbCache.isEmpty()) return 0.0
        val key = cacheKey(item)
        val imdb = cache[key]?.takeUnless { it.startsWith("!") }
            ?.substringBefore('|')?.toDoubleOrNull()
        if (imdb != null && TmdbRatings.plausible(imdb)) return imdb
        return TmdbRatings.ratingFromCache(item, tmdbCache) ?: 0.0
    }

    /** True when this title still needs a network resolution:
     *  unknown, an old hit missing its genre segment, an
     * absent miss older than 7 days, or an ambiguous
     * retry stamp older than 1 day. */
    fun needsResolve(item: StreamItem): Boolean {
        if (item.type == ContentType.LIVE) return false
        val cached = resolved[cacheKey(item)] ?: return true
        // Hit with genre segment = done. Old hit without it
        // refetches once to backfill Cinemeta genres.
        if (!cached.startsWith("!") &&
            !cached.startsWith("?") &&
            cached.count { it == '|' } >= 2
        ) return false
        if (!cached.startsWith("!") &&
            !cached.startsWith("?")
        ) return true
        val missDay = cached.substringBefore('|').drop(1).toLongOrNull() ?: 0L
        val today = System.currentTimeMillis() / 86_400_000L
        return today - missDay >=
            if (cached.startsWith("?")) 1 else 7
    }

    /** Kick off resolution for a displayed title (no-op if
     *  known). Batch 5/6: the unified IdentityMetadata fetch
     *  fills this cache; visible work, prefetch yields. */
    fun resolve(item: StreamItem) {
        // Visible ambiguous cards force one throttled retry:
        // same-day stamp must not strand Ritual/Ray/Delirium.
        val ambiguous = resolved[cacheKey(item)]
            ?.startsWith("?") == true
        if (!needsResolve(item) && !ambiguous) return
        IdentityMetadata.requestVisible(item, force = ambiguous)
    }

    /**
     * Definitive Cinemeta answer from the unified fetch:
     * rating (0.0 = matched, no IMDb rating yet; id + genres
     * still kept) written only while this title still needs
     * resolving, so a cached hit is never churned.
     */
    fun recordDefinitive(
        item: StreamItem,
        rating: Double,
        imdbId: String,
        genres: List<String>,
    ) {
        if (!needsResolve(item) &&
            resolved[cacheKey(item)]?.startsWith("?") != true &&
            resolved[cacheKey(item)]?.startsWith("!") != true
        ) return
        val today = System.currentTimeMillis() / 86_400_000L
        resolved[cacheKey(item)] =
            encodeOrMiss(rating, imdbId, genres, today)
        trimToCap()
        persist?.invoke()
    }

    /** Definitive Cinemeta no-match (search answered, title
     *  absent): 7-day miss. Transient failures and ambiguous
     *  same-title/same-year results never land here. */
    fun recordMiss(item: StreamItem) {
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

    /** Ambiguous identity: short 1-day retry, not a miss. */
    fun recordAmbiguous(item: StreamItem) {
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

    /**
     * IMDb ID for a detail title, fetching via the unified
     * IdentityMetadata bundle (which also fills rating/art/
     * cast/description) when the cache has none. A fresh
     * definitive miss answers null without network, as
     * before. Null when not on IMDb / offline. Never throws.
     */
    suspend fun ensureImdbId(item: StreamItem): String? {
        imdbIdFor(item)?.let { return it }
        if (item.type == ContentType.LIVE) return null
        val cached = resolved[cacheKey(item)]
        if (cached != null &&
            (cached.startsWith("!") || cached.startsWith("?"))
        ) {
            val missDay = cached.substringBefore('|')
                .drop(1).toLongOrNull() ?: 0L
            val today = System.currentTimeMillis() / 86_400_000L
            val ttl = if (cached.startsWith("?")) 1 else 7
            if (today - missDay < ttl) return null
        }
        return IdentityMetadata.fetch(item).imdbId
    }

    // ---- Pure parsers / matching (unit-tested) ----

    /**
     * Pick the Cinemeta meta whose normalized title matches
     * exactly, resolved by the shared BackdropArt.matchExact
     * rule (year ±1, unique-identity fallback, remake refusal).
     */
    fun matchCinemeta(
        search: JsonObject,
        title: String,
        year: Int?,
        signals: BackdropArt.ItemSignals? = null,
    ): String? = (matchCinemetaResult(search, title, year, signals)
        as? BackdropArt.MatchResult.Matched)?.value

    fun matchCinemetaResult(
        search: JsonObject,
        title: String,
        year: Int?,
        signals: BackdropArt.ItemSignals? = null,
    ): BackdropArt.MatchResult<String> {
        val metas = search["metas"] as? JsonArray
            ?: return BackdropArt.MatchResult.Absent
        val exact =
            ArrayList<BackdropArt.ExactCandidate<String>>()
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val name = (meta["name"] as? JsonPrimitive)?.content.orEmpty()
            if (!BackdropArt.metadataTitleMatches(name, title)) continue
            // Audit #29: only a well-formed tt id may leave
            // here; it is interpolated into meta URLs.
            val imdbId = CanonicalId.validImdbId(
                (meta["imdb_id"] as? JsonPrimitive)?.content,
            ) ?: CanonicalId.validImdbId(
                (meta["id"] as? JsonPrimitive)?.content,
            ) ?: continue
            val releaseYear = (meta["releaseInfo"] as? JsonPrimitive)?.content
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            exact += BackdropArt.ExactCandidate(
                releaseYear, imdbId, imdbId,
                signalScore = BackdropArt.signalScore(meta, signals),
            )
        }
        // Audit #26: same remake refusal as art — no
        // first-result guess when the year cannot decide.
        return BackdropArt.matchExactResult(exact, year)
    }

    /** Cinemeta meta genres ("genre"/"genres" string array). */
    fun parseGenres(metaRoot: JsonObject): List<String> {
        val meta = metaRoot["meta"] as? JsonObject ?: return emptyList()
        val arr = (meta["genre"] as? JsonArray)
            ?: (meta["genres"] as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
    }

    fun parseImdbRating(metaRoot: JsonObject): Double? {
        val meta = metaRoot["meta"] as? JsonObject ?: return null
        val raw = (meta["imdbRating"] as? JsonPrimitive)?.content ?: return null
        return raw.toDoubleOrNull()?.takeIf { it > 0 }
    }
}

package com.neo.novastream.data

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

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
 * Displayed titles only, exact normalized title + year ±1 match,
 * cached persistently incl. misses (30-day retry), 6 concurrent.
 * Prefetched with IMDb ratings so chips are instant (v1.2.122).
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
    val resolved = mutableStateMapOf<String, String>()

    /** Lazy persist signal (see ImdbRatings.persist, v1.2.122). */
    @Volatile var persist: (() -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // 3 concurrent (v1.2.123, was 6 in v1.2.122): poster loading
    // slowed under prefetch contention; posters win.
    private val gate = Semaphore(3)

    /** Visible-card resolves in flight; prefetch yields to these. */
    val visiblePending = java.util.concurrent.atomic.AtomicInteger(0)
    private val inFlight = java.util.Collections.synchronizedSet(HashSet<String>())

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.23 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    fun cacheKey(item: StreamItem): String = ImdbRatings.cacheKey(item)

    fun loadCached(cached: Map<String, String>) {
        val incoming = cached.filterKeys { it !in resolved }
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot { resolved.putAll(incoming) }
    }

    /** Cached TMDB rating for an item, null when unknown/miss. */
    fun ratingFor(item: StreamItem): Double? =
        ratingFromCache(item, resolved)

    /** Cached TMDB rating from a snapshot map (sort/filter paths). */
    fun ratingFromCache(item: StreamItem, cache: Map<String, String>): Double? =
        cache[cacheKey(item)]?.takeUnless { it.startsWith("!") }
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
            ?.substringAfter('|', "")
            ?.split('/')?.map { it.trim() }?.filter { it.isNotBlank() }
            .orEmpty()

    fun encodeCache(rating: Double, genres: List<String>): String =
        "%.1f".format(java.util.Locale.US, rating) + "|" +
            genres.joinToString("/")

    /** Believable vote average; > 9.5 means too few votes to trust.
     *  Exactly 9.5 is real (Breaking Bad) and must show. */
    fun plausible(rating: Double): Boolean = rating > 0 && rating <= 9.5

    /** True when this title still needs a network resolution. */
    fun needsResolve(item: StreamItem): Boolean {
        if (item.type == ContentType.LIVE) return false
        val cached = resolved[cacheKey(item)] ?: return true
        // Hit with genre segment = done. Old rating-only hit
        // refetches once to backfill TMDB genres.
        if (!cached.startsWith("!") && '|' in cached) return false
        if (!cached.startsWith("!")) return true
        val missDay = cached.drop(1).toLongOrNull() ?: 0L
        val today = System.currentTimeMillis() / 86_400_000L
        return today - missDay >= 30
    }

    /** Kick off resolution for a displayed title (no-op if known).
     *  Visible work: prefetch pauses while any of these run. */
    fun resolve(item: StreamItem) {
        if (!needsResolve(item)) return
        visiblePending.incrementAndGet()
        scope.launch {
            try {
                resolveNow(item)
            } finally {
                visiblePending.decrementAndGet()
            }
        }
    }

    /** Resolve one title now (prefetch + visible share this path;
     *  deduped by cache key while in flight). */
    suspend fun resolveNow(item: StreamItem) {
        if (!needsResolve(item)) return
        val key = cacheKey(item)
        if (!inFlight.add(key)) return
        try {
            gate.withPermit {
                // Network failure must NOT cache as a 30-day miss
                // (v1.2.119, same fix as IMDb).
                val result = runCatching { fetchRating(item) }
                if (result.isSuccess) {
                    val today = System.currentTimeMillis() / 86_400_000L
                    resolved[key] = result.getOrNull()?.let { (rating, genres) ->
                        encodeCache(rating, genres)
                    } ?: "!$today"
                    persist?.invoke()
                }
            }
        } finally {
            inFlight.remove(key)
        }
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun getJson(url: String): JsonObject? {
        if (!ProviderBackoff.canRequest("tmdb-addon")) return null
        val request = Request.Builder().url(url).header("User-Agent", UA).build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) { ProviderBackoff.recordFailure("tmdb-addon"); null }
                else BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES)?.takeIf { it.isNotBlank() }?.also { ProviderBackoff.recordSuccess("tmdb-addon") }?.let { body ->
                    JsonUtil.json.parseToJsonElement(body) as? JsonObject
                }
            }
        }.onFailure { ProviderBackoff.recordFailure("tmdb-addon") }.getOrNull()
    }

    private fun fetchRating(item: StreamItem): Pair<Double, List<String>>? {
        val catalogType = if (item.type == ContentType.SERIES) "series" else "movie"
        // Canonical id first (audit F): Arabic-only titles with a
        // provider tmdb/imdb id resolve by meta id directly.
        val metaId = CanonicalId.imdbId(item.canonicalId)
            ?: CanonicalId.tmdbMetaId(item.canonicalId)
        if (metaId != null) {
            val root = getJson(
                "https://tmdb.elfhosted.com/meta/$catalogType/$metaId.json"
            ) ?: throw java.io.IOException("TMDB addon meta failed")
            parseMetaRating(root)?.let { return it }
        }
        for (query in BackdropArt.metadataSearchQueries(item.name)) {
            val search = getJson(
                "https://tmdb.elfhosted.com/catalog/$catalogType/tmdb.top/search=" +
                    enc(query) + ".json"
            ) ?: throw java.io.IOException("TMDB addon search failed")
            matchTmdb(search, item.name, CatalogQuery.yearOf(item))
                ?.let { return it }
        }
        return null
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
    ): Pair<Double, List<String>>? {
        val metas = search["metas"] as? JsonArray ?: return null
        // Count exact titles BEFORE the plausibility filter, so a
        // hidden fake 10.0 remake cannot make the other remake look
        // like the unique exact match (Fight for My Way 2017/2026).
        var exactCount = 0
        val candidates =
            mutableListOf<Triple<Double, List<String>, Int?>>()
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val name = (meta["name"] as? JsonPrimitive)?.content.orEmpty()
            if (!BackdropArt.metadataTitleMatches(name, title)) continue
            exactCount++
            // Addon maps TMDB vote_average into imdbRating.
            val rating = (meta["imdbRating"] as? JsonPrimitive)?.content
                ?.toDoubleOrNull()?.takeIf { plausible(it) } ?: 0.0
            val releaseYear = ((meta["releaseInfo"] as? JsonPrimitive)?.content
                ?: (meta["year"] as? JsonPrimitive)?.content)
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            candidates.add(Triple(rating, parseMetaGenres(meta), releaseYear))
        }
        if (candidates.isEmpty()) return null
        if (year == null) return candidates.first().let { it.first to it.second }
        candidates.firstOrNull { (_, _, releaseYear) ->
            releaseYear == null || kotlin.math.abs(releaseYear - year) <= 1
        }?.let { return it.first to it.second }
        // Wrong server year + single exact title: accept (see IMDb).
        return if (exactCount == 1) {
            candidates.first().let { it.first to it.second }
        } else null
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

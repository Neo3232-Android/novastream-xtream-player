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
 * IMDb ratings via Cinemeta (Stremio's free, no-key API).
 *
 * Mohammed wants IMDb ratings, not server ratings. For displayed
 * movie/series titles only (never a 48k bulk scan): clean the title,
 * Cinemeta search, match exact normalized title + year ±1, fetch meta
 * imdbRating. Cached persistently per title+year incl. misses (30-day
 * retry), throttled to 4 concurrent, off-main.
 */
object ImdbRatings {

    /** "type|titleKey|year" -> "8.0|tt1234567|Drama/Romance"
     *  (rating|imdbId|Cinemeta genres), or "!epochDay" miss.
     *  Old entries lack the genre segment and backfill on display. */
    val resolved = mutableStateMapOf<String, String>()

    /** Lazy persist signal: the saver snapshots [resolved] itself
     *  when it actually writes, so prefetching thousands of titles
     *  does not copy the whole map per title (v1.2.122). */
    @Volatile var persist: (() -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // 4 concurrent (v1.2.123): v1.2.122 raised this to 8 for
    // prefetch and poster loading slowed — posters win the
    // network/CPU, ratings fill in behind them.
    private val gate = Semaphore(4)

    /** Visible-card resolves in flight; prefetch yields to these
     *  so on-screen posters always win the network (v1.2.122). */
    val visiblePending = java.util.concurrent.atomic.AtomicInteger(0)
    private val inFlight = java.util.Collections.synchronizedSet(HashSet<String>())

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.10 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    fun cacheKey(item: StreamItem): String =
        "${item.type}|${CatalogQuery.titleKey(item.name)}|" +
            (CatalogQuery.yearOf(item)?.toString() ?: "")

    fun loadCached(cached: Map<String, String>) {
        val incoming = cached.filterKeys { it !in resolved }
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot { resolved.putAll(incoming) }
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
            ?: resolved[cacheKey(item)]
            ?.split('|')?.getOrNull(1)?.takeIf { it.startsWith("tt") }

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

    private fun encode(rating: Double, imdbId: String, genres: List<String>): String =
        "%.1f".format(java.util.Locale.US, rating) + "|" + imdbId + "|" +
            genres.joinToString("/")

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
     *  unknown, an old hit missing its genre segment, or a miss
     *  older than 30 days. */
    fun needsResolve(item: StreamItem): Boolean {
        if (item.type == ContentType.LIVE) return false
        val cached = resolved[cacheKey(item)] ?: return true
        // Hit with genre segment = done. Old hit without it
        // refetches once to backfill Cinemeta genres.
        if (!cached.startsWith("!") && cached.count { it == '|' } >= 2) return false
        if (!cached.startsWith("!")) return true
        val missDay = cached.substringBefore('|').drop(1).toLongOrNull() ?: 0L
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
                // (v1.2.119): one flaky moment hid real ratings
                // for a month. Only a definitive no-match caches.
                val result = runCatching { fetchRating(item) }
                if (result.isSuccess) {
                    val today = System.currentTimeMillis() / 86_400_000L
                    resolved[key] = result.getOrNull()?.let { (rating, imdbId, genres) ->
                        encodeOrMiss(rating, imdbId, genres, today)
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
        if (!ProviderBackoff.canRequest("cinemeta")) return null
        val request = Request.Builder().url(url).header("User-Agent", UA).build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) { ProviderBackoff.recordFailure("cinemeta"); null }
                else BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES)?.takeIf { it.isNotBlank() }?.also { ProviderBackoff.recordSuccess("cinemeta") }?.let { body ->
                    JsonUtil.json.parseToJsonElement(body) as? JsonObject
                }
            }
        }.onFailure { ProviderBackoff.recordFailure("cinemeta") }.getOrNull()
    }

    /**
     * IMDb ID for a detail title, fetching (and caching rating+id) when
     * the cache has none — e.g. entries cached before IDs were stored.
     * Null when the title is not on IMDb / offline. Never throws.
     */
    suspend fun ensureImdbId(item: StreamItem): String? {
        imdbIdFor(item)?.let { return it }
        if (item.type == ContentType.LIVE) return null
        val key = cacheKey(item)
        val cached = resolved[key]
        if (cached != null && cached.startsWith("!")) {
            val missDay = cached.substringBefore('|').drop(1).toLongOrNull() ?: 0L
            val today = System.currentTimeMillis() / 86_400_000L
            if (today - missDay < 30) return null
        }
        val result = kotlinx.coroutines.withContext(Dispatchers.IO) {
            gate.withPermit { runCatching { fetchRating(item) } }
        }
        // Network failure: no miss cached (see resolve()).
        if (result.isFailure) return null
        val found = result.getOrNull()
        val today = System.currentTimeMillis() / 86_400_000L
        resolved[key] = found?.let { (rating, imdbId, genres) ->
            encodeOrMiss(rating, imdbId, genres, today)
        } ?: "!$today"
        persist?.invoke()
        return found?.second
    }

    private fun fetchRating(item: StreamItem): Triple<Double, String, List<String>>? {
        val catalogType = if (item.type == ContentType.SERIES) "series" else "movie"
        // Canonical id first (audit F): an Arabic-only title with a
        // provider imdb_id resolves by id, no title search at all.
        // Otherwise search each metadata query (raw Arabic, then
        // transliterated) until one matches.
        // getJson null = network/HTTP failure: throw so callers do
        // not cache it as a definitive miss. No match / no rating
        // in a successful response stays a definitive null.
        var imdbId = CanonicalId.imdbId(item.canonicalId)
        if (imdbId == null) {
            for (query in BackdropArt.metadataSearchQueries(item.name)) {
                val search = getJson(
                    "https://v3-cinemeta.strem.io/catalog/$catalogType/top/search=" +
                        enc(query) + ".json"
                ) ?: throw java.io.IOException("Cinemeta search failed")
                imdbId = matchCinemeta(
                    search, item.name, CatalogQuery.yearOf(item),
                )
                if (imdbId != null) break
            }
        }
        if (imdbId == null) return null
        val meta = getJson(
            "https://v3-cinemeta.strem.io/meta/$catalogType/$imdbId.json"
        ) ?: throw java.io.IOException("Cinemeta meta failed")
        // No IMDb rating yet is NOT a no-match: keep the id and
        // Cinemeta genres (rating 0.0 -> miss-stamped cache entry).
        val rating = parseImdbRating(meta) ?: 0.0
        return Triple(rating, imdbId, parseGenres(meta))
    }

    // ---- Pure parsers / matching (unit-tested) ----

    /**
     * Pick the Cinemeta meta whose normalized title matches exactly and
     * whose year is within ±1 (The Avengers 2012 vs 1998). Falls back
     * to exact-title any-year only when the item year is unknown.
     */
    fun matchCinemeta(search: JsonObject, title: String, year: Int?): String? {
        val metas = search["metas"] as? JsonArray ?: return null
        val exact = mutableListOf<Pair<String, Int?>>()
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val name = (meta["name"] as? JsonPrimitive)?.content.orEmpty()
            if (!BackdropArt.metadataTitleMatches(name, title)) continue
            val imdbId = (meta["imdb_id"] as? JsonPrimitive)?.content
                ?: (meta["id"] as? JsonPrimitive)?.content.orEmpty()
            if (!imdbId.startsWith("tt")) continue
            val releaseYear = (meta["releaseInfo"] as? JsonPrimitive)?.content
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            exact.add(imdbId to releaseYear)
        }
        if (exact.isEmpty()) return null
        if (year == null) return exact.first().first
        exact.firstOrNull { (_, releaseYear) ->
            releaseYear == null || kotlin.math.abs(releaseYear - year) <= 1
        }?.let { return it.first }
        // Server year is sometimes wrong (latest season, re-release):
        // a single exact-title result is that title regardless.
        // Multiple exact titles (remakes) still require the year.
        return if (exact.size == 1) exact.first().first else null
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

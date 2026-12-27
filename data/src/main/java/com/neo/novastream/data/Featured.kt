package com.neo.novastream.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.TimeUnit

/**
 * Featured hero = famous/popular titles only (Mohammed: "not just rdm
 * movies based on ratings"). Source: TMDB addon Trending + Popular
 * catalogs (verified ids tmdb.trending / tmdb.top for movie+series),
 * matched against his server catalog by normalized title + year.
 * Rotates daily. Offline fallback stays the rating-based hero.
 */
object Featured {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    data class PopularTitle(val name: String, val year: Int?, val isSeries: Boolean)

    /**
     * Persisted Featured selection to paint INSTANTLY on open
     * (v1.2.10). Deliberately NO day check: a stale/day-old selection
     * still shows immediately while today's refresh runs in the
     * background for the next launch — never an empty/skeleton hero
     * when a cached selection exists. Only a true first-ever launch
     * (no cached Featured for this profile) returns empty.
     */
    fun cachedHero(
        snapshot: HomeSnapshot?,
        profileId: String,
        hideAdult: Boolean,
        hiddenKeys: Set<String> = emptySet(),
    ): List<StreamItem> =
        // No exact hideAdult/hiddenKey match (Mohammed
        // 2026-12-28): backgrounding re-locks adult, so on
        // return hideAdult flips vs the persisted snapshot
        // and the exact-match gate emptied Featured for ~1s
        // (blank aurora skeleton) until the Featured fetch
        // landed. The visibility filter below already
        // enforces CURRENT adult/hidden rules per title, so
        // the gate only ever caused the blank frame.
        if (snapshot != null && snapshot.heroIsFeatured &&
            snapshot.profileId == profileId
        ) {
            snapshot.hero.filter {
                Visibility.isVisible(it, hideAdult, hiddenKeys) &&
                    // Known-below-floor titles (War of the
                    // Worlds 2.5) never repaint; unknown rating
                    // (cache not loaded yet at cold paint) is
                    // kept so return never blanks, and publish
                    // repair rematches it against proof >= 6.0.
                    CatalogQuery.knownRating(it).let { rating ->
                        rating == 0.0 || rating >= MIN_RATING
                    }
            }
        } else {
            emptyList()
        }

    /** Featured floor (Mohammed 2026-12-28): 6.0+, not 7. */
    const val MIN_RATING = 6.0

    fun parseCatalog(json: String, isSeries: Boolean): List<PopularTitle> =
        runCatching {
            val root = JsonUtil.json.parseToJsonElement(json) as? JsonObject
                ?: return emptyList()
            val metas = root["metas"] as? JsonArray ?: return emptyList()
            metas.mapNotNull { el ->
                val m = el as? JsonObject ?: return@mapNotNull null
                fun str(key: String) = (m[key] as? JsonPrimitive)?.content.orEmpty()
                val name = str("name").trim()
                if (name.isBlank()) return@mapNotNull null
                val year = str("releaseInfo").take(4).toIntOrNull()
                    ?: str("year").take(4).toIntOrNull()
                PopularTitle(name, year, isSeries)
            }
        }.getOrDefault(emptyList())

    /** Match popular titles to catalog items; daily rotation offset. */
    fun match(
        popular: List<PopularTitle>,
        catalog: Catalog,
        hideAdult: Boolean,
        dayOfYear: Int,
        limit: Int = 5,
        hiddenKeys: Set<String> = emptySet(),
        ratingOf: (StreamItem) -> Double = {
            CatalogQuery.knownRating(it)
        },
    ): List<StreamItem> {
        if (popular.isEmpty()) return emptyList()
        val byKey = HashMap<String, MutableList<StreamItem>>()
        fun index(items: List<StreamItem>) {
            for (item in items) {
                if (!Visibility.isVisible(item, hideAdult, hiddenKeys)) continue
                byKey.getOrPut(CatalogQuery.titleKey(item.name)) { mutableListOf() }
                    .add(item)
            }
        }
        index(catalog.vod); index(catalog.series)
        val matched = ArrayList<StreamItem>()
        val seen = HashSet<String>()
        val seenCanonical = HashSet<String>()
        for (title in popular) {
            val titleKey = CatalogQuery.titleKey(title.name)
            if (titleKey.isBlank()) continue
            // Trending + Popular can list the same title twice (and
            // two remakes of it): the hero shows it once.
            if (!seen.add("${title.isSeries}|$titleKey")) continue
            val candidates = byKey[titleKey].orEmpty()
                .filter { item ->
                    (item.type == ContentType.SERIES) == title.isSeries &&
                        (title.year == null ||
                            CatalogQuery.yearOf(item)?.let {
                                kotlin.math.abs(it - title.year) <= 1
                            } != false) &&
                        // Rating floor with proof (Mohammed
                        // 2026-12-28): Featured is 6.0+ only;
                        // War of the Worlds at 2.5 is excluded
                        // and an unknown rating is not proof, so
                        // it cannot be selected either. Server
                        // rating never counts (knownRating is
                        // IMDb/TMDB cache only).
                        ratingOf(item) >= MIN_RATING &&
                        // Art proof: a Featured card with no art
                        // source paints a monogram hero.
                        (item.icon.isNotBlank() ||
                            item.canonicalId.isNotBlank())
                }
            // Closest year first (an undated or ±1 remake copy must
            // not beat the exact-year copy just for being FHD), then
            // FHD / never 4K when a lighter copy exists, then the
            // known IMDb/TMDB rating, server rating last.
            fun yearDistance(item: StreamItem): Int {
                val itemYear = CatalogQuery.yearOf(item)
                return when {
                    title.year == null || itemYear == null -> 1
                    else -> kotlin.math.abs(itemYear - title.year)
                }
            }
            val best = candidates.minWithOrNull(
                compareBy<StreamItem> { yearDistance(it) }
                    .thenBy { CatalogQuery.qualityRank(it.name) }
                    .thenByDescending { ratingOf(it) }
                    .thenBy { it.name.lowercase() }
            )
            if (best != null) {
                // Dedupe by canonical identity too: the same
                // title under two provider names/years shows once.
                val canonical = best.canonicalId.trim()
                if (canonical.isEmpty() ||
                    seenCanonical.add(canonical)
                ) {
                    matched.add(best)
                }
            }
        }
        // Mix movies + series (Mohammed 2026-12-28): popular
        // order is movie-trending, series-trending, movie-top,
        // series-top, so a consecutive rotation window could be
        // all one type. Interleave preserving rank order.
        val movies = matched.filter { it.type != ContentType.SERIES }
        val series = matched.filter { it.type == ContentType.SERIES }
        val mixed = ArrayList<StreamItem>(matched.size)
        var mi = 0
        var si = 0
        while (mi < movies.size || si < series.size) {
            if (mi < movies.size) mixed.add(movies[mi++])
            if (si < series.size) mixed.add(series[si++])
        }
        if (mixed.size <= limit) return mixed
        val start = dayOfYear.mod(mixed.size)
        return (0 until limit).map { mixed[(start + it) % mixed.size] }
    }

    // Bounded, thread-safe TMDB genre-boost cache (v1.2.50): LRU
    // 64 genres, in-flight dedupe, 10-min negative cache so a dead
    // addon is not retried for every card prefetch.
    private val genreBoostCache =
        object : LinkedHashMap<String, Set<String>>(32, 0.75f, true) {
            override fun removeEldestEntry(
                e: MutableMap.MutableEntry<String, Set<String>>,
            ) = size > 64
        }
    private val genreBoostInFlight = mutableSetOf<String>()
    private val genreBoostFailedAt = HashMap<String, Long>()

    private fun genreBoostKey(genre: String, isSeries: Boolean): String? {
        val clean = genre.trim().replaceFirstChar { it.uppercase() }
        return if (clean.isBlank()) null else "$isSeries|$clean"
    }

    /** Instant, non-blocking: cached boost only, never network. */
    fun cachedGenreBoost(genre: String, isSeries: Boolean): Set<String> {
        val key = genreBoostKey(genre, isSeries) ?: return emptySet()
        return synchronized(genreBoostCache) { genreBoostCache[key] }
            ?: emptySet()
    }

    /**
     * TMDB same-genre popular titles (titleKey set) to boost
     * "More Like This" — the addon has no recommendations catalog
     * (verified live in its manifest), so genre discover on
     * tmdb.top is the closest reachable signal. Empty on failure;
     * local weighted scoring still applies. Callers must NOT block
     * UI on this (v1.2.50: background prefetch only).
     */
    suspend fun fetchGenreBoost(genre: String, isSeries: Boolean): Set<String> {
        val clean = genre.trim().replaceFirstChar { it.uppercase() }
        val cacheKey = genreBoostKey(genre, isSeries) ?: return emptySet()
        synchronized(genreBoostCache) {
            genreBoostCache[cacheKey]?.let { return it }
            val failedAt = genreBoostFailedAt[cacheKey] ?: 0L
            if (cacheKey in genreBoostInFlight ||
                System.currentTimeMillis() - failedAt < 10 * 60 * 1000L
            ) {
                return emptySet()
            }
            genreBoostInFlight += cacheKey
        }
        try {
            val type = if (isSeries) "series" else "movie"
            val encoded = java.net.URLEncoder.encode(clean, "UTF-8")
                .replace("+", "%20")
            val body = withContext(Dispatchers.IO) {
                runCatching {
                    client.newCall(
                        Request.Builder()
                            .url("https://tmdb.elfhosted.com/catalog/$type/tmdb.top/genre=$encoded.json")
                            .header("User-Agent", "Streamora/1.2.10 (Android)")
                            .build()
                    ).execute().use { if (it.isSuccessful) BoundedBody.readString(it.body, BoundedBody.METADATA_BYTES) else null }
                }.getOrNull()
            }
            val keys = body?.let {
                parseCatalog(it, isSeries)
                    .map { t -> CatalogQuery.titleKey(t.name) }
                    .filter { k -> k.isNotBlank() }
                    .toSet()
            }.orEmpty()
            synchronized(genreBoostCache) {
                if (keys.isNotEmpty()) {
                    genreBoostCache[cacheKey] = keys
                    genreBoostFailedAt.remove(cacheKey)
                } else {
                    genreBoostFailedAt[cacheKey] = System.currentTimeMillis()
                }
            }
            return keys
        } finally {
            synchronized(genreBoostCache) { genreBoostInFlight -= cacheKey }
        }
    }

    suspend fun fetchPopular(): List<PopularTitle> = withContext(Dispatchers.IO) {
        val urls = listOf(
            "https://tmdb.elfhosted.com/catalog/movie/tmdb.trending.json" to false,
            "https://tmdb.elfhosted.com/catalog/series/tmdb.trending.json" to true,
            "https://tmdb.elfhosted.com/catalog/movie/tmdb.top.json" to false,
            "https://tmdb.elfhosted.com/catalog/series/tmdb.top.json" to true,
        )
        val all = ArrayList<PopularTitle>()
        val seen = HashSet<String>()
        for ((url, isSeries) in urls) {
            val body = runCatching {
                client.newCall(
                    Request.Builder().url(url)
                        .header("User-Agent", "Streamora/1.2.10 (Android)")
                        .build()
                ).execute().use { if (it.isSuccessful) BoundedBody.readString(it.body, BoundedBody.METADATA_BYTES) else null }
            }.getOrNull() ?: continue
            for (t in parseCatalog(body, isSeries)) {
                if (seen.add("${t.isSeries}|${CatalogQuery.titleKey(t.name)}")) all.add(t)
            }
        }
        all
    }
}

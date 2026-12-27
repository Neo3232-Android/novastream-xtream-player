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
                Visibility.isVisible(it, hideAdult, hiddenKeys)
            }
        } else {
            emptyList()
        }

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
                            } != false)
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
                    .thenByDescending { CatalogQuery.knownRating(it) }
                    .thenByDescending { CatalogQuery.normalizeRating(it.rating) }
                    .thenBy { it.name.lowercase() }
            )
            if (best != null) matched.add(best)
        }
        if (matched.size <= limit) return matched
        val start = dayOfYear.mod(matched.size)
        return (0 until limit).map { matched[(start + it) % matched.size] }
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

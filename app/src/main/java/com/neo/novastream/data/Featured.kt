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
    ): List<StreamItem> =
        if (snapshot != null && snapshot.heroIsFeatured &&
            snapshot.profileId == profileId &&
            snapshot.hideAdult == hideAdult
        ) snapshot.hero else emptyList()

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
    ): List<StreamItem> {
        if (popular.isEmpty()) return emptyList()
        val byKey = HashMap<String, MutableList<StreamItem>>()
        fun index(items: List<StreamItem>) {
            for (item in items) {
                if (hideAdult && AdultFilter.isAdult(item.name)) continue
                byKey.getOrPut(CatalogQuery.titleKey(item.name)) { mutableListOf() }
                    .add(item)
            }
        }
        index(catalog.vod); index(catalog.series)
        val matched = ArrayList<StreamItem>()
        val seen = HashSet<String>()
        for (title in popular) {
            val candidates = byKey[CatalogQuery.titleKey(title.name)].orEmpty()
                .filter { item ->
                    (item.type == ContentType.SERIES) == title.isSeries &&
                        (title.year == null ||
                            CatalogQuery.yearOf(item)?.let {
                                kotlin.math.abs(it - title.year) <= 1
                            } != false)
                }
            val best = candidates.maxByOrNull { CatalogQuery.normalizeRating(it.rating) }
            if (best != null && seen.add("${best.type}_${best.id}")) matched.add(best)
        }
        if (matched.size <= limit) return matched
        val start = dayOfYear.mod(matched.size)
        return (0 until limit).map { matched[(start + it) % matched.size] }
    }

    private val genreBoostCache = HashMap<String, Set<String>>()

    /**
     * TMDB same-genre popular titles (titleKey set) to boost
     * "More Like This" — the addon has no recommendations catalog
     * (verified live in its manifest), so genre discover on
     * tmdb.top is the closest reachable signal. Empty on failure;
     * local weighted scoring still applies.
     */
    suspend fun fetchGenreBoost(genre: String, isSeries: Boolean): Set<String> {
        val clean = genre.trim().replaceFirstChar { it.uppercase() }
        if (clean.isBlank()) return emptySet()
        val cacheKey = "$isSeries|$clean"
        genreBoostCache[cacheKey]?.let { return it }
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
                ).execute().use { if (it.isSuccessful) it.body?.string() else null }
            }.getOrNull()
        } ?: return emptySet()
        val keys = parseCatalog(body, isSeries)
            .map { CatalogQuery.titleKey(it.name) }
            .filter { it.isNotBlank() }
            .toSet()
        if (keys.isNotEmpty()) genreBoostCache[cacheKey] = keys
        return keys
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
                ).execute().use { if (it.isSuccessful) it.body?.string() else null }
            }.getOrNull() ?: continue
            for (t in parseCatalog(body, isSeries)) {
                if (seen.add("${t.isSeries}|${CatalogQuery.titleKey(t.name)}")) all.add(t)
            }
        }
        all
    }
}

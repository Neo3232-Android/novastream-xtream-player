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
                        .header("User-Agent", "Streamora/1.2.9 (Android)")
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

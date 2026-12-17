package com.neo.novastream.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Real episode-title fallback (Mohammed, 2026-12-18).
 *
 * Some Xtream panels return no episode name at all: the title is a
 * placeholder ("S01E03", "Episode 3") or a dotted release filename
 * ("The.Lord.of.the.Rings...S01E01..."), which also ran cut off
 * behind the Play button. When any episode in a series needs a
 * title, fetch the real names once for the whole series and fill
 * only those episodes — server titles that are already real are
 * never overwritten.
 *
 * Sources, in order (all free, no key, verified live 2026-12-18
 * for The Lord of the Rings: The Rings of Power tt7631058 —
 * S1E1 "A Shadow of the Past", S1E2 "Adrift", S1E3 "Adar"):
 *  1. TVmaze /shows/{id}/episodes (show by IMDb lookup, else
 *     exact title + premiere year ±1 singlesearch)
 *  2. Cinemeta series meta videos[] (by IMDb ID)
 *  3. TMDB addon series meta videos[] (by IMDb ID, else search)
 * IMDb ID comes from the existing Cinemeta rating chain.
 * Session-cached per series; never throws; a failed fetch leaves
 * the server titles untouched (the card still wraps them safely).
 */
object EpisodeTitles {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.10 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    /** series key -> (season to episodeNum) to real title. */
    private val cache = java.util.Collections.synchronizedMap(
        HashMap<String, Map<Pair<Int, Int>, String>>(),
    )

    private val placeholderRegex = Regex(
        """(?i)^(s\d{1,2}[\s._-]*e\d{1,3}|\d{1,2}x\d{1,3}|e\d{1,3}|""" +
            """episode\s*\d+|season\s*\d+\s*episode\s*\d+)$""",
    )

    /** True when [title] carries no real episode name. */
    fun needsTitle(title: String): Boolean {
        val clean = title.trim()
        if (clean.isBlank()) return true
        if (placeholderRegex.matches(clean)) return true
        // Dotted/underscored release filename: no spaces, several
        // separators ("The.Lord.of.the.Rings.The.Rings.of.Power").
        if (!clean.contains(' ') &&
            clean.count { it == '.' || it == '_' } >= 2
        ) return true
        return false
    }

    /**
     * Display-safe form of a dotted filename title, used only when
     * no real title could be fetched: separators become spaces so
     * the card can wrap it instead of running behind Play.
     */
    fun displayTitle(title: String): String {
        val clean = title.trim()
        if (clean.contains(' ') ||
            clean.count { it == '.' || it == '_' } < 2
        ) return clean
        return clean.replace('.', ' ').replace('_', ' ')
            .replace(Regex("\\s+"), " ").trim()
            .ifBlank { clean }
    }

    /**
     * Fill placeholder episode titles in [detail] with real names.
     * Returns [detail] unchanged when nothing needs a title or no
     * source resolves. Bounded so detail opening never hangs.
     */
    suspend fun enrich(detail: SeriesDetail): SeriesDetail {
        if (detail.episodes.none { needsTitle(it.title) }) return detail
        val titles = withTimeoutOrNull(15_000) {
            runCatching { fetchTitles(detail.item) }.getOrNull()
        }.orEmpty()
        if (titles.isEmpty()) return detail
        return detail.copy(
            episodes = detail.episodes.map { episode ->
                if (!needsTitle(episode.title)) episode
                else titles[episode.season to episode.episodeNum]
                    ?.takeIf { !needsTitle(it) }
                    ?.let { episode.copy(title = it) }
                    ?: episode
            },
        )
    }

    private suspend fun fetchTitles(
        item: StreamItem,
    ): Map<Pair<Int, Int>, String> {
        val key = CatalogQuery.titleKey(item.name) + "|" +
            (CatalogQuery.yearOf(item)?.toString() ?: "")
        cache[key]?.let { return it }
        val imdbId = ImdbRatings.ensureImdbId(item)
        val titles = withContext(Dispatchers.IO) {
            fetchTvmazeTitles(item, imdbId)
                .ifEmpty { fetchCinemetaTitles(imdbId) }
                .ifEmpty { fetchTmdbTitles(item, imdbId) }
        }
        // Cache even an empty result for the session: reopening the
        // series must not re-pay three failing requests each time.
        cache[key] = titles
        return titles
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun getJsonElement(url: String): JsonElement? {
        val request = Request.Builder().url(url).header("User-Agent", UA).build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else response.body?.string()?.takeIf { it.isNotBlank() }
                    ?.let { JsonUtil.json.parseToJsonElement(it) }
            }
        }.getOrNull()
    }

    private fun getJson(url: String): JsonObject? =
        getJsonElement(url) as? JsonObject

    private fun cleanTitle(item: StreamItem): String =
        CatalogQuery.titleKey(item.name)
            .split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            .ifBlank { item.name.trim() }

    // ---- TVmaze ----

    private fun fetchTvmazeTitles(
        item: StreamItem,
        imdbId: String?,
    ): Map<Pair<Int, Int>, String> {
        val show = imdbId?.takeIf { it.startsWith("tt") }?.let {
            getJson("https://api.tvmaze.com/lookup/shows?imdb=$it")
        }?.takeIf { show ->
            val extImdb = ((show["externals"] as? JsonObject)
                ?.get("imdb") as? JsonPrimitive)?.content
            extImdb == null || extImdb == imdbId
        } ?: getJson(
            "https://api.tvmaze.com/singlesearch/shows?q=" + enc(cleanTitle(item))
        )?.takeIf { show ->
            val name = (show["name"] as? JsonPrimitive)?.content.orEmpty()
            val premieredYear = (show["premiered"] as? JsonPrimitive)?.content
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            val year = CatalogQuery.yearOf(item)
            CatalogQuery.titleKey(name) == CatalogQuery.titleKey(item.name) &&
                (year == null || premieredYear == null ||
                    kotlin.math.abs(premieredYear - year) <= 1)
        } ?: return emptyMap()
        val showId = (show["id"] as? JsonPrimitive)?.content?.toIntOrNull()
            ?: return emptyMap()
        val episodes = getJsonElement(
            "https://api.tvmaze.com/shows/$showId/episodes",
        ) as? JsonArray ?: return emptyMap()
        return parseTvmazeEpisodes(episodes)
    }

    // ---- Cinemeta / TMDB addon (Stremio meta videos[]) ----

    private fun fetchCinemetaTitles(
        imdbId: String?,
    ): Map<Pair<Int, Int>, String> {
        val id = imdbId?.takeIf { it.startsWith("tt") } ?: return emptyMap()
        val root = getJson("https://v3-cinemeta.strem.io/meta/series/$id.json")
            ?: return emptyMap()
        return parseMetaVideos(root)
    }

    private fun fetchTmdbTitles(
        item: StreamItem,
        imdbId: String?,
    ): Map<Pair<Int, Int>, String> {
        val metaId = imdbId?.takeIf { it.startsWith("tt") } ?: run {
            val search = getJson(
                "https://tmdb.elfhosted.com/catalog/series/tmdb.top/search=" +
                    enc(cleanTitle(item)) + ".json",
            ) ?: return emptyMap()
            TmdbCast.matchSearch(search, item.name, CatalogQuery.yearOf(item))
        } ?: return emptyMap()
        val root = getJson("https://tmdb.elfhosted.com/meta/series/$metaId.json")
            ?: return emptyMap()
        return parseMetaVideos(root)
    }

    // ---- Pure parsers (unit-tested) ----

    /** TVmaze /shows/{id}/episodes[] -> (season, number) to name. */
    fun parseTvmazeEpisodes(root: JsonArray): Map<Pair<Int, Int>, String> {
        val out = HashMap<Pair<Int, Int>, String>()
        for (el in root) {
            val obj = el as? JsonObject ?: continue
            val season = (obj["season"] as? JsonPrimitive)?.content
                ?.toIntOrNull() ?: continue
            val number = (obj["number"] as? JsonPrimitive)?.content
                ?.toIntOrNull() ?: continue
            val name = (obj["name"] as? JsonPrimitive)?.content
                ?.trim().orEmpty()
            if (season > 0 && number > 0 && name.isNotBlank()) {
                out.putIfAbsent(season to number, name)
            }
        }
        return out
    }

    /**
     * Stremio meta videos[] (Cinemeta + TMDB addon share the shape)
     * -> (season, episode) to name. Season 0 specials/featurettes
     * are skipped: server episode lists start at season 1.
     */
    fun parseMetaVideos(root: JsonObject): Map<Pair<Int, Int>, String> {
        val videos = ((root["meta"] as? JsonObject)?.get("videos")
            as? JsonArray) ?: return emptyMap()
        val out = HashMap<Pair<Int, Int>, String>()
        for (el in videos) {
            val obj = el as? JsonObject ?: continue
            val season = (obj["season"] as? JsonPrimitive)?.content
                ?.toIntOrNull() ?: continue
            val number = ((obj["episode"] as? JsonPrimitive)?.content
                ?: (obj["number"] as? JsonPrimitive)?.content)
                ?.toIntOrNull() ?: continue
            val name = ((obj["name"] as? JsonPrimitive)?.content
                ?: (obj["title"] as? JsonPrimitive)?.content)
                ?.trim().orEmpty()
            if (season > 0 && number > 0 && name.isNotBlank()) {
                out.putIfAbsent(season to number, name)
            }
        }
        return out
    }
}

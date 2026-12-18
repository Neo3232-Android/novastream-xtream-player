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

    /** Real title + still for one episode from an external source. */
    data class EpisodeMeta(val title: String = "", val still: String = "")

    /** series key -> (season to episodeNum) to real title/still. */
    private val cache = java.util.Collections.synchronizedMap(
        HashMap<String, Map<Pair<Int, Int>, EpisodeMeta>>(),
    )

    private val placeholderRegex = Regex(
        """(?i)^(s\d{1,2}[\s._-]*e\d{1,3}|\d{1,2}x\d{1,3}|e\d{1,3}|""" +
            """episode\s*\d+|season\s*\d+\s*episode\s*\d+)$""",
    )

    // SxxExx / 1x03 token embedded anywhere in a filename-style
    // title ("The Mandalorian S01E01 Chapter 1 ... 1080p",
    // Mohammed 2026-12-18): the real name must be fetched, and
    // the token stripped for display when no fetch resolves.
    private val embeddedRegex = Regex(
        """(?i)(?<![a-z0-9])(s\d{1,2}[\s._-]*e\d{1,3}|""" +
            """season[\s._-]*\d{1,2}[\s._-]*episode[\s._-]*\d{1,3}|""" +
            """\d{1,2}x\d{2,3})(?![a-z0-9])""",
    )

    // Release-filename junk tokens; their presence marks a title
    // as filename-style even when it also carries real words.
    private val junkRegex = Regex(
        """(?i)(?<![a-z0-9])(2160p|1080p|720p|480p|4k|uhd|hdr10?|""" +
            """web[\s._-]?dl|webrip|bluray|brrip|hdrip|dvdrip|hdtv|""" +
            """x26[45]|h\.?26[45]|hevc|avc|aac|ac3|dts|remux|""" +
            """repack|amzn|dsnp|hmax|atvp)(?![a-z0-9])""",
    )

    private val extensionRegex = Regex("""(?i)\.(mkv|mp4|avi|ts|m4v|webm)$""")

    /** True when [title] carries no clean real episode name. */
    fun needsTitle(title: String): Boolean {
        val clean = title.trim()
        if (clean.isBlank()) return true
        if (placeholderRegex.matches(clean)) return true
        if (embeddedRegex.containsMatchIn(clean)) return true
        if (junkRegex.containsMatchIn(clean)) return true
        // Dotted/underscored release filename: no spaces, several
        // separators ("The.Lord.of.the.Rings.The.Rings.of.Power").
        if (!clean.contains(' ') &&
            clean.count { it == '.' || it == '_' } >= 2
        ) return true
        return false
    }

    /**
     * Display-safe form of a filename-style title, used when no
     * real title could be fetched: the SxxExx token and release
     * junk are stripped and separators become spaces, so the card
     * shows the episode name part instead of "Show S01E01 ...".
     * Text after the token wins ("... S01E01 Chapter 1" ->
     * "Chapter 1"); text before it is the fallback
     * ("Chapter 1 S01E01" -> "Chapter 1").
     */
    fun displayTitle(title: String): String {
        var clean = title.trim().replace(extensionRegex, "")
        if (!needsTitle(clean)) return clean
        val embedded = embeddedRegex.find(clean)
        if (embedded != null) {
            val after = stripJunk(clean.substring(embedded.range.last + 1))
            val before = stripJunk(clean.substring(0, embedded.range.first))
            clean = after.ifBlank { before }
        } else {
            clean = stripJunk(clean)
        }
        return clean.ifBlank { title.trim() }
    }

    /** Separators to spaces, junk/bracket tokens out, tidy edges. */
    private fun stripJunk(text: String): String {
        var out = text
            .replace(Regex("""\[[^\]]*]"""), " ")
            .replace('.', ' ').replace('_', ' ')
        out = junkRegex.replace(out, " ")
        return out.replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '–', '—', ':', '|', '·', ',')
    }

    /**
     * Fill placeholder episode titles in [detail] with real names.
     * Returns [detail] unchanged when nothing needs a title or no
     * source resolves. Bounded so detail opening never hangs.
     */
    suspend fun enrich(detail: SeriesDetail): SeriesDetail {
        // Fetch when a title is placeholder/filename-style OR an
        // episode still is missing (server gave no movie_image —
        // "?" placeholder cards, Mohammed 2026-12-18).
        if (detail.episodes.none {
                needsTitle(it.title) || it.icon.isBlank()
            }
        ) return detail
        val metas = withTimeoutOrNull(15_000) {
            runCatching { fetchTitles(detail.item) }.getOrNull()
        }.orEmpty()
        return detail.copy(
            episodes = detail.episodes.map { episode ->
                val meta = metas[episode.season to episode.episodeNum]
                var out = episode
                if (needsTitle(episode.title)) {
                    out = out.copy(
                        title = meta?.title?.takeIf { !needsTitle(it) }
                            // No real title fetched: at least strip
                            // the SxxExx filename junk for display.
                            ?: displayTitle(episode.title),
                    )
                }
                if (out.icon.isBlank() && !meta?.still.isNullOrBlank()) {
                    out = out.copy(icon = meta.still)
                }
                out
            },
        )
    }

    private suspend fun fetchTitles(
        item: StreamItem,
    ): Map<Pair<Int, Int>, EpisodeMeta> {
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
                else BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES)?.takeIf { it.isNotBlank() }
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
    ): Map<Pair<Int, Int>, EpisodeMeta> {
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
        return parseTvmazeEpisodeMeta(episodes)
    }

    // ---- Cinemeta / TMDB addon (Stremio meta videos[]) ----

    private fun fetchCinemetaTitles(
        imdbId: String?,
    ): Map<Pair<Int, Int>, EpisodeMeta> {
        val id = imdbId?.takeIf { it.startsWith("tt") } ?: return emptyMap()
        val root = getJson("https://v3-cinemeta.strem.io/meta/series/$id.json")
            ?: return emptyMap()
        return parseMetaVideoMeta(root)
    }

    private fun fetchTmdbTitles(
        item: StreamItem,
        imdbId: String?,
    ): Map<Pair<Int, Int>, EpisodeMeta> {
        val metaId = imdbId?.takeIf { it.startsWith("tt") } ?: run {
            val search = getJson(
                "https://tmdb.elfhosted.com/catalog/series/tmdb.top/search=" +
                    enc(cleanTitle(item)) + ".json",
            ) ?: return emptyMap()
            TmdbCast.matchSearch(search, item.name, CatalogQuery.yearOf(item))
        } ?: return emptyMap()
        val root = getJson("https://tmdb.elfhosted.com/meta/series/$metaId.json")
            ?: return emptyMap()
        return parseMetaVideoMeta(root)
    }

    // ---- Pure parsers (unit-tested) ----

    /** TVmaze /shows/{id}/episodes[] -> (season, number) to title+still. */
    fun parseTvmazeEpisodeMeta(root: JsonArray): Map<Pair<Int, Int>, EpisodeMeta> {
        val out = HashMap<Pair<Int, Int>, EpisodeMeta>()
        for (el in root) {
            val obj = el as? JsonObject ?: continue
            val season = (obj["season"] as? JsonPrimitive)?.content
                ?.toIntOrNull() ?: continue
            val number = (obj["number"] as? JsonPrimitive)?.content
                ?.toIntOrNull() ?: continue
            val name = (obj["name"] as? JsonPrimitive)?.content
                ?.trim().orEmpty()
            val image = obj["image"] as? JsonObject
            val still = ((image?.get("medium") as? JsonPrimitive)?.content
                ?: (image?.get("original") as? JsonPrimitive)?.content)
                ?.trim().orEmpty()
            if (season > 0 && number > 0 &&
                (name.isNotBlank() || still.isNotBlank())
            ) {
                out.putIfAbsent(season to number, EpisodeMeta(name, still))
            }
        }
        return out
    }

    /** TVmaze episodes -> (season, number) to name only. */
    fun parseTvmazeEpisodes(root: JsonArray): Map<Pair<Int, Int>, String> =
        parseTvmazeEpisodeMeta(root).mapValues { it.value.title }
            .filterValues { it.isNotBlank() }

    /**
     * Stremio meta videos[] (Cinemeta + TMDB addon share the shape)
     * -> (season, episode) to title+thumbnail. Season 0 specials/
     * featurettes are skipped: server lists start at season 1.
     */
    fun parseMetaVideoMeta(root: JsonObject): Map<Pair<Int, Int>, EpisodeMeta> {
        val videos = ((root["meta"] as? JsonObject)?.get("videos")
            as? JsonArray) ?: return emptyMap()
        val out = HashMap<Pair<Int, Int>, EpisodeMeta>()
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
            val still = (obj["thumbnail"] as? JsonPrimitive)?.content
                ?.trim().orEmpty()
            if (season > 0 && number > 0 &&
                (name.isNotBlank() || still.isNotBlank())
            ) {
                out.putIfAbsent(season to number, EpisodeMeta(name, still))
            }
        }
        return out
    }

    /** Stremio meta videos[] -> (season, episode) to name only. */
    fun parseMetaVideos(root: JsonObject): Map<Pair<Int, Int>, String> =
        parseMetaVideoMeta(root).mapValues { it.value.title }
            .filterValues { it.isNotBlank() }
}

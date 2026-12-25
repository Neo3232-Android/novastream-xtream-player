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

    /** Real title + still + overview for one episode. */
    data class EpisodeMeta(
        val title: String = "",
        val still: String = "",
        val overview: String = "",
    )

    /** Canonical title description + episode metadata. */
    data class TitleMeta(
        val description: String = "",
        val episodes: Map<Pair<Int, Int>, EpisodeMeta> = emptyMap(),
        // Canonical series art: still fallback for episodes
        // whose own still is missing everywhere (Harry Potter
        // S1E1 had no still in any source while E2 did, so E1
        // showed the plain green TV placeholder).
        val backdrop: String = "",
        val poster: String = "",
    )

    /**
     * Identity+language key -> canonical metadata. Canonical id
     * is part of the key (v1.2.260): title-only caching let a
     * franchise/movie identity supply text for the series page
     * sharing its name.
     */
    private val cache = java.util.Collections.synchronizedMap(
        HashMap<String, TitleMeta>(),
    )

    fun cacheKey(item: StreamItem, arabic: Boolean): String {
        val cid = item.canonicalId.trim().lowercase()
            .takeIf { CanonicalId.isValid(it) }
        val identity = if (cid != null) {
            "cid|$cid"
        } else {
            CatalogQuery.titleKey(item.name) + "|" +
                (CatalogQuery.yearOf(item)?.toString() ?: "")
        }
        return "${item.type}|$identity|${if (arabic) "ar" else "en"}"
    }

    /**
     * Description choice, identity first, language second:
     * canonical fetched overview wins over provider plot (the
     * provider grouped Harry Potter movies under the HBO
     * series), except an Arabic provider plot wins over a
     * non-Arabic fetched one in Arabic UI. English fetched
     * text is the fallback when Arabic is missing — never
     * blank while a canonical overview exists.
     */
    fun chooseDescription(
        provider: String,
        fetched: String,
        arabic: Boolean,
    ): String {
        val providerText = provider.trim()
        val fetchedText = fetched.trim()
        if (fetchedText.isBlank()) return providerText
        if (arabic && providerText.isNotBlank() &&
            BackdropArt.hasArabicScript(providerText) &&
            !BackdropArt.hasArabicScript(fetchedText)
        ) return providerText
        return fetchedText
    }

    /** Strip TVmaze HTML summaries to plain text. */
    fun stripHtml(raw: String): String = raw
        .replace(Regex("""(?i)<br\s*/?>"""), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&amp;", "&").replace("&quot;", "\"")
        .replace("&#39;", "'").replace("&nbsp;", " ")
        .replace(Regex("""\s+"""), " ").trim()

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
     * Episode still chain (pure, fixture-tested): own still ->
     * canonical backdrop/poster -> BackdropArt identity cache
     * -> trusted provider backdrop/poster. Junk/relative URLs
     * normalize; a provider placeholder icon equal to the
     * series cover is not a still. Harry Potter S1E1: still
     * missing everywhere, canonical backdrop must paint.
     */
    fun episodeStillFallback(
        episodeIcon: String,
        metaStill: String,
        metaBackdrop: String,
        metaPoster: String,
        cachedBackdrop: String,
        cachedPoster: String,
        providerBackdrop: String,
        providerPoster: String,
        providerTrusted: Boolean,
    ): String {
        val own = CatalogQuery.normalizeArtUrl(episodeIcon, poster = false)
        val providerUrls = setOf(
            CatalogQuery.normalizeArtUrl(providerBackdrop, poster = false),
            CatalogQuery.normalizeArtUrl(providerPoster),
        ).filter { it.isNotBlank() }.toSet()
        if (own.isNotBlank() &&
            (providerTrusted || own !in providerUrls)
        ) return own
        return listOf(
            CatalogQuery.normalizeArtUrl(metaStill, poster = false),
            CatalogQuery.normalizeArtUrl(metaBackdrop, poster = false),
            CatalogQuery.normalizeArtUrl(metaPoster),
            CatalogQuery.normalizeArtUrl(cachedBackdrop, poster = false),
            CatalogQuery.normalizeArtUrl(cachedPoster),
            if (providerTrusted) {
                CatalogQuery.normalizeArtUrl(
                    providerBackdrop, poster = false,
                )
            } else "",
            if (providerTrusted) {
                CatalogQuery.normalizeArtUrl(providerPoster)
            } else "",
        ).firstOrNull { it.isNotBlank() }.orEmpty()
    }

    /**
     * Fill placeholder episode titles, missing stills, blank
     * episode overviews and the series description from the
     * canonical identity (same identity as cast/poster).
     * Provider episode plots that exist are kept; a quarantined
     * movie-franchise page never keeps provider plot.
     */
    suspend fun enrich(
        detail: SeriesDetail,
        arabic: Boolean = false,
    ): SeriesDetail {
        val blocked = detail.episodesBlockedReason.isNotBlank()
        val needsFetch = blocked || detail.item.plot.isBlank() ||
            detail.episodes.any {
                needsTitle(it.title) ||
                    CatalogQuery.normalizeArtUrl(
                        it.icon, poster = false,
                    ).isBlank() || it.plot.isBlank()
            }
        if (!needsFetch) return detail
        val meta = withTimeoutOrNull(15_000) {
            runCatching { fetchTitleMeta(detail.item, arabic) }
                .getOrNull()
        } ?: TitleMeta()
        val description = chooseDescription(
            provider = if (blocked) "" else detail.item.plot,
            fetched = meta.description,
            arabic = arabic,
        )
        return detail.copy(
            item = if (description.isNotBlank() &&
                description != detail.item.plot
            ) {
                detail.item.copy(plot = description)
            } else {
                detail.item
            },
            episodes = detail.episodes.map { episode ->
                val epMeta = meta.episodes[
                    episode.season to episode.episodeNum
                ]
                var out = episode
                if (needsTitle(episode.title)) {
                    out = out.copy(
                        title = epMeta?.title
                            ?.takeIf { !needsTitle(it) }
                            ?: displayTitle(episode.title),
                    )
                }
                val providerTrusted = !blocked &&
                    !CanonicalId.typeMismatch(
                        detail.item.canonicalId,
                        detail.item.type,
                    )
                val cachedArt = BackdropArt.artFor(detail.item)
                val fallbackStill = episodeStillFallback(
                    episodeIcon = out.icon,
                    metaStill = epMeta?.still.orEmpty(),
                    metaBackdrop = meta.backdrop,
                    metaPoster = meta.poster,
                    cachedBackdrop = cachedArt.backdrop,
                    cachedPoster = cachedArt.poster,
                    providerBackdrop = detail.item.backdrop,
                    providerPoster = detail.item.icon,
                    providerTrusted = providerTrusted,
                )
                if (fallbackStill.isNotBlank() &&
                    fallbackStill != out.icon
                ) {
                    out = out.copy(icon = fallbackStill)
                } else if (fallbackStill.isBlank()) {
                    // Identity art may land via BackdropArt;
                    // episode row fallback paints it then.
                    BackdropArt.resolve(detail.item)
                }
                if (out.plot.isBlank() &&
                    !epMeta?.overview.isNullOrBlank()
                ) {
                    out = out.copy(plot = epMeta.overview)
                }
                out
            },
        )
    }

    /**
     * Canonical description for a movie/series detail page:
     * fetched overview (English fallback in Arabic UI) or the
     * provider plot when no canonical overview exists.
     */
    suspend fun fetchTitleDescription(
        item: StreamItem,
        arabic: Boolean = false,
    ): String {
        if (item.type == ContentType.LIVE) return item.plot
        val meta = withTimeoutOrNull(15_000) {
            runCatching { fetchTitleMeta(item, arabic) }.getOrNull()
        } ?: TitleMeta()
        return chooseDescription(item.plot, meta.description, arabic)
    }

    private suspend fun fetchTitleMeta(
        item: StreamItem,
        arabic: Boolean,
    ): TitleMeta {
        val key = cacheKey(item, arabic)
        cache[key]?.let { return it }
        val imdbId = CanonicalId.imdbId(item.canonicalId)
            ?: ImdbRatings.ensureImdbId(item)
        val meta = withContext(Dispatchers.IO) {
            var out = fetchTmdbMeta(item, imdbId)
            out = mergeTitleMeta(
                out, fetchCinemetaMeta(item, imdbId),
            )
            if (item.type == ContentType.SERIES) {
                out = mergeTitleMeta(
                    out, fetchTvmazeMeta(item, imdbId),
                )
            }
            out
        }
        // Cache only real metadata: an empty result cached
        // for the session left E1 art/description blank until
        // restart even after sources recovered.
        if (meta.description.isNotBlank() ||
            meta.episodes.isNotEmpty() ||
            meta.backdrop.isNotBlank() || meta.poster.isNotBlank()
        ) {
            cache[key] = meta
        }
        return meta
    }

    /** Primary (TMDB) text wins; later sources fill blanks. */
    fun mergeTitleMeta(
        primary: TitleMeta,
        extra: TitleMeta,
    ): TitleMeta {
        if (extra.description.isBlank() &&
            extra.episodes.isEmpty() &&
            extra.backdrop.isBlank() && extra.poster.isBlank()
        ) return primary
        val episodes = HashMap(primary.episodes)
        for ((key, ep) in extra.episodes) {
            val current = episodes[key]
            episodes[key] = if (current == null) ep else EpisodeMeta(
                title = current.title.ifBlank { ep.title },
                still = current.still.ifBlank { ep.still },
                overview = current.overview.ifBlank { ep.overview },
            )
        }
        return TitleMeta(
            description = primary.description
                .ifBlank { extra.description },
            episodes = episodes,
            backdrop = primary.backdrop.ifBlank { extra.backdrop },
            poster = primary.poster.ifBlank { extra.poster },
        )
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

    // ---- Canonical meta sources ----

    private fun catalogType(item: StreamItem): String =
        if (item.type == ContentType.SERIES) "series" else "movie"

    private fun fetchTmdbMeta(
        item: StreamItem,
        imdbId: String?,
    ): TitleMeta {
        val type = catalogType(item)
        val metaId = CanonicalId.imdbId(item.canonicalId)
            ?: CanonicalId.tmdbMetaId(item.canonicalId)
            ?: imdbId?.takeIf { it.startsWith("tt") }
            ?: run {
                var found: String? = null
                for (query in BackdropArt
                    .metadataSearchQueries(item.name)) {
                    val search = getJson(
                        "https://tmdb.elfhosted.com/catalog/" +
                            "$type/tmdb.top/search=" +
                            enc(query) + ".json",
                    ) ?: continue
                    found = matchSearchMetaId(
                        search, item.name,
                        CatalogQuery.yearOf(item), type,
                    )
                    if (found != null) break
                }
                found
            } ?: return TitleMeta()
        val root = getJson(
            "https://tmdb.elfhosted.com/meta/$type/$metaId.json",
        ) ?: return TitleMeta()
        return parseTitleMeta(root, type, metaId)
    }

    private fun fetchCinemetaMeta(
        item: StreamItem,
        imdbId: String?,
    ): TitleMeta {
        val id = CanonicalId.imdbId(item.canonicalId)
            ?: imdbId?.takeIf { it.startsWith("tt") }
            ?: return TitleMeta()
        val type = catalogType(item)
        val root = getJson(
            "https://v3-cinemeta.strem.io/meta/$type/$id.json",
        ) ?: return TitleMeta()
        return parseTitleMeta(root, type, id)
    }

    private fun fetchTvmazeMeta(
        item: StreamItem,
        imdbId: String?,
    ): TitleMeta {
        val show = imdbId?.takeIf { it.startsWith("tt") }?.let {
            getJson("https://api.tvmaze.com/lookup/shows?imdb=$it")
        }?.takeIf { show ->
            val extImdb = ((show["externals"] as? JsonObject)
                ?.get("imdb") as? JsonPrimitive)?.content
            extImdb == null || extImdb == imdbId
        } ?: getJson(
            "https://api.tvmaze.com/singlesearch/shows?q=" +
                enc(cleanTitle(item))
        )?.takeIf { show ->
            val name = (show["name"] as? JsonPrimitive)
                ?.content.orEmpty()
            val premieredYear = (show["premiered"]
                as? JsonPrimitive)?.content
                ?.let {
                    Regex("""(19|20)\d{2}""").find(it)?.value
                        ?.toIntOrNull()
                }
            val year = CatalogQuery.yearOf(item)
            CatalogQuery.titleKey(name) ==
                CatalogQuery.titleKey(item.name) &&
                (year == null || premieredYear == null ||
                    kotlin.math.abs(premieredYear - year) <= 1)
        } ?: return TitleMeta()
        val description = stripHtml(
            (show["summary"] as? JsonPrimitive)?.content.orEmpty(),
        )
        val showImage = show["image"] as? JsonObject
        val showPoster = ((showImage?.get("original")
            as? JsonPrimitive)?.content
            ?: (showImage?.get("medium")
                as? JsonPrimitive)?.content)
            ?.trim().orEmpty()
        val showId = (show["id"] as? JsonPrimitive)?.content
            ?.toIntOrNull()
            ?: return TitleMeta(description, poster = showPoster)
        val episodes = getJsonElement(
            "https://api.tvmaze.com/shows/$showId/episodes",
        ) as? JsonArray
            ?: return TitleMeta(description, poster = showPoster)
        return TitleMeta(
            description = description,
            episodes = parseTvmazeEpisodeMeta(episodes),
            poster = showPoster,
        )
    }

    /**
     * Search meta id with identity guards: exact title, type
     * must agree when present, year ±1 when known, and never
     * guess between distinct-year remakes when year is unknown.
     */
    fun matchSearchMetaId(
        root: JsonObject,
        title: String,
        year: Int?,
        expectedType: String,
    ): String? {
        val metas = root["metas"] as? JsonArray ?: return null
        val exact = ArrayList<Pair<Int?, String>>()
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val metaType = (meta["type"] as? JsonPrimitive)
                ?.content?.trim()?.lowercase().orEmpty()
            if (metaType.isNotBlank() &&
                metaType != expectedType
            ) continue
            val name = (meta["name"] as? JsonPrimitive)
                ?.content.orEmpty()
            if (!BackdropArt.metadataTitleMatches(name, title)) {
                continue
            }
            val imdbId = (meta["imdb_id"] as? JsonPrimitive)
                ?.content.orEmpty()
            val tmdbId = (meta["id"] as? JsonPrimitive)
                ?.content.orEmpty()
            val metaId = when {
                imdbId.startsWith("tt") -> imdbId
                tmdbId.startsWith("tmdb:") -> tmdbId
                else -> continue
            }
            val releaseYear = ((meta["releaseInfo"]
                as? JsonPrimitive)?.content
                ?: (meta["year"] as? JsonPrimitive)?.content)
                ?.let {
                    Regex("""(19|20)\d{2}""").find(it)?.value
                        ?.toIntOrNull()
                }
            exact += releaseYear to metaId
        }
        if (year != null) {
            return exact.firstOrNull { (releaseYear, _) ->
                releaseYear != null &&
                    kotlin.math.abs(releaseYear - year) <= 1
            }?.second
        }
        if (exact.mapNotNull { it.first }.distinct().size > 1) {
            return null
        }
        return exact.firstOrNull()?.second
    }

    /**
     * Stremio meta -> description + episode overviews, with
     * type/id identity validation when the meta carries them.
     */
    fun parseTitleMeta(
        root: JsonObject,
        expectedType: String? = null,
        expectedId: String? = null,
    ): TitleMeta {
        val meta = root["meta"] as? JsonObject ?: return TitleMeta()
        val metaType = (meta["type"] as? JsonPrimitive)
            ?.content?.trim()?.lowercase().orEmpty()
        if (expectedType != null && metaType.isNotBlank() &&
            metaType != expectedType
        ) return TitleMeta()
        if (expectedId != null) {
            val ids = listOf(
                (meta["id"] as? JsonPrimitive)?.content,
                (meta["imdb_id"] as? JsonPrimitive)?.content,
            ).mapNotNull { it?.trim()?.lowercase() }
                .filter { it.isNotBlank() }
            if (ids.isNotEmpty() &&
                expectedId.lowercase() !in ids
            ) return TitleMeta()
        }
        val description = listOf("description", "overview")
            .firstNotNullOfOrNull { field ->
                (meta[field] as? JsonPrimitive)?.content
                    ?.trim()?.takeIf { it.isNotBlank() }
            }.orEmpty()
        return TitleMeta(
            description = stripHtml(description),
            episodes = parseMetaVideoMeta(root),
            backdrop = CatalogQuery.normalizeArtUrl(
                ((meta["background"] as? JsonPrimitive)?.content
                    ?: (meta["backdrop"] as? JsonPrimitive)?.content)
                    .orEmpty(),
                poster = false,
            ),
            poster = CatalogQuery.normalizeArtUrl(
                (meta["poster"] as? JsonPrimitive)?.content.orEmpty(),
            ),
        )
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
            val still = CatalogQuery.normalizeArtUrl(
                ((image?.get("medium") as? JsonPrimitive)?.content
                    ?: (image?.get("original") as? JsonPrimitive)?.content)
                    .orEmpty(),
                poster = false,
            )
            val overview = stripHtml(
                (obj["summary"] as? JsonPrimitive)?.content.orEmpty(),
            )
            if (season > 0 && number > 0 &&
                (name.isNotBlank() || still.isNotBlank() ||
                    overview.isNotBlank())
            ) {
                out.putIfAbsent(
                    season to number,
                    EpisodeMeta(name, still, overview),
                )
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
            val still = CatalogQuery.normalizeArtUrl(
                (obj["thumbnail"] as? JsonPrimitive)?.content.orEmpty(),
                poster = false,
            )
            val overview = listOf("overview", "description")
                .firstNotNullOfOrNull { field ->
                    (obj[field] as? JsonPrimitive)?.content
                        ?.trim()?.takeIf { it.isNotBlank() }
                }.orEmpty()
            if (season > 0 && number > 0 &&
                (name.isNotBlank() || still.isNotBlank() ||
                    overview.isNotBlank())
            ) {
                out.putIfAbsent(
                    season to number,
                    EpisodeMeta(name, still, stripHtml(overview)),
                )
            }
        }
        return out
    }

    /** Stremio meta videos[] -> (season, episode) to name only. */
    fun parseMetaVideos(root: JsonObject): Map<Pair<Int, Int>, String> =
        parseMetaVideoMeta(root).mapValues { it.value.title }
            .filterValues { it.isNotBlank() }
}

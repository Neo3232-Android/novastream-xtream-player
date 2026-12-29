package com.neo.novastream.data

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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
 * Batch 5/6: the fetch merged into IdentityMetadata (one
 * fetch per identity: TMDB meta, then Cinemeta meta filling
 * blanks, then TVmaze for series detail — same sources and
 * merge order as the old chain here, verified live
 * 2026-12-18 for The Rings of Power tt7631058). The old
 * unbounded session HashMap is retired; the bundle lives in
 * IdentityMetadata's bounded session cache. This object
 * keeps the pure title/description rules and parsers.
 * Never throws; a failed fetch leaves server titles
 * untouched (the card still wraps them safely).
 */
object EpisodeTitles {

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
        // Canonical series art from the same meta fetch.
        // Episode-still fallback paints the series ArtRecord,
        // not this; these fields mark the meta as real for
        // the IdentityMetadata session cache.
        val backdrop: String = "",
        val poster: String = "",
    )

    /**
     * Identity+language key (pure; the session cache itself
     * moved to IdentityMetadata in batch 5/6). Canonical id
     * is part of the key: title-only caching let a
     * franchise/movie identity supply text for the series
     * page sharing its name.
     */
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
            runCatching {
                IdentityMetadata.fetch(detail.item, detail = true)
                    .titleMeta
            }.getOrNull()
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
                // Batch 4/6: enrich fills only the episode's
                // OWN meta still. A missing still falls back
                // to the series ArtRecord backdrop, decided
                // in ArtRecords.decideEpisodeStill (one URL
                // in the UI) — the old 8-source still chain
                // here is deleted, so E1 art and detail hero
                // art are the same record picture.
                val providerTrusted = !blocked &&
                    !CanonicalId.typeMismatch(
                        detail.item.canonicalId,
                        detail.item.type,
                    )
                val ownIcon = CatalogQuery.normalizeArtUrl(
                    out.icon, poster = false,
                )
                val providerUrls = setOf(
                    CatalogQuery.normalizeArtUrl(
                        detail.item.backdrop, poster = false,
                    ),
                    CatalogQuery.normalizeArtUrl(detail.item.icon),
                ).filter { it.isNotBlank() }.toSet()
                val metaStill = CatalogQuery.normalizeArtUrl(
                    epMeta?.still.orEmpty(), poster = false,
                )
                if (metaStill.isNotBlank() &&
                    (ownIcon.isBlank() ||
                        (!providerTrusted &&
                            ownIcon in providerUrls))
                ) {
                    out = out.copy(icon = metaStill)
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
            runCatching {
                IdentityMetadata.fetch(item, detail = true)
                    .titleMeta
            }.getOrNull()
        } ?: TitleMeta()
        return chooseDescription(item.plot, meta.description, arabic)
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
        signals: BackdropArt.ItemSignals? = null,
    ): String? = (matchSearchMetaIdResult(
        root, title, year, expectedType, signals,
    ) as? BackdropArt.MatchResult.Matched)?.value

    fun matchSearchMetaIdResult(
        root: JsonObject,
        title: String,
        year: Int?,
        expectedType: String,
        signals: BackdropArt.ItemSignals? = null,
    ): BackdropArt.MatchResult<String> {
        val metas = root["metas"] as? JsonArray
            ?: return BackdropArt.MatchResult.Absent
        val exact =
            ArrayList<BackdropArt.ExactCandidate<String>>()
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
            // Audit #29: only well-formed ids may leave here;
            // they are interpolated into meta URLs.
            val tmdbId = (meta["id"] as? JsonPrimitive)
                ?.content?.trim()?.lowercase().orEmpty()
            val metaId = CanonicalId.validImdbId(
                (meta["imdb_id"] as? JsonPrimitive)?.content,
            ) ?: tmdbId.takeIf {
                Regex("""tmdb:[1-9]\d*""").matches(it)
            } ?: continue
            val releaseYear = ((meta["releaseInfo"]
                as? JsonPrimitive)?.content
                ?: (meta["year"] as? JsonPrimitive)?.content)
                ?.let {
                    Regex("""(19|20)\d{2}""").find(it)?.value
                        ?.toIntOrNull()
                }
            val rating = (meta["imdbRating"] as? JsonPrimitive)
                ?.content?.toDoubleOrNull() ?: 0.0
            exact += BackdropArt.ExactCandidate(
                releaseYear, metaId, metaId,
                signalScore = BackdropArt.signalScore(meta, signals),
                poison = rating <= 0.0 &&
                    CanonicalId.validImdbId(
                        (meta["imdb_id"] as? JsonPrimitive)?.content,
                    ) == null,
            )
        }
        return BackdropArt.matchExactResult(exact, year)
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
            // Audit #28: an id-less default payload is not
            // this title; the requested id must be carried.
            if (expectedId.lowercase() !in ids) {
                return TitleMeta()
            }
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

package com.neo.novastream.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Cast photos from the TMDB Stremio addon (free, no key).
 *
 * Wikimedia photo fetching kept failing on Mohammed's phone, so cast
 * photos now come from ONE request per title:
 *   GET https://tmdb.elfhosted.com/meta/movie/{imdbId}.json
 *   -> meta.app_extras.cast[] {name, character, photo(image.tmdb.org)}
 * Verified live for Extraction (tt8936646): Chris Hemsworth,
 * Rudhraksh Jaiswal, Randeep Hooda and director Sam Hargrave (he is in
 * the cast list too). Series use /meta/series/{imdbId}.json, same shape
 * (verified Breaking Bad tt0903747). image.tmdb.org serves Coil's
 * default UA fine (200 verified).
 *
 * Fallback chain when a title is not on IMDb:
 *  1. TMDB addon meta by IMDb ID (primary)
 *  2. TMDB addon catalog search by title+year
 *     (/catalog/{type}/tmdb.top/search={title}.json, verified live),
 *     then meta by the matched tmdb:/imdb id
 *  3. Series only: TVmaze all-seasons cast (character + photo). The
 *     TMDB addon lists only the CURRENT season's cast for a series —
 *     Grey's Anatomy returns 13 names, so departed regulars the server
 *     still lists (Kevin McKidd, Kelly McCreary, Kim Raver) got no
 *     character pill. TVmaze /shows/{id}/cast has all 40 with
 *     character names (verified live 2026-12-17).
 *  4. Server-provided cast photos (merged first, never overwritten)
 *  5. Wikidata/Openverse per-person fallback (PersonPhoto)
 *  6. Initial avatar only if all fail
 */
object TmdbCast {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.10 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun getJsonElement(url: String): JsonElement? {
        val request = Request.Builder().url(url).header("User-Agent", UA).build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES)?.takeIf { it.isNotBlank() }?.let { body ->
                    JsonUtil.json.parseToJsonElement(body)
                }
            }
        }.getOrNull()
    }

    private fun getJson(url: String): JsonObject? =
        getJsonElement(url) as? JsonObject

    private fun catalogType(item: StreamItem): String =
        if (item.type == ContentType.SERIES) "series" else "movie"

    /**
     * Cast with photos for [item]. Uses [imdbId] when known, else TMDB
     * catalog search by title+year. Empty list when unresolved/offline.
     * Never throws.
     */
    suspend fun fetchCast(item: StreamItem, imdbId: String?): List<CastMember> =
        withContext(Dispatchers.IO) {
            if (item.type == ContentType.LIVE) return@withContext emptyList()
            val type = catalogType(item)
            val metaId = imdbId?.takeIf { it.startsWith("tt") }
                ?: CanonicalId.imdbId(item.canonicalId)
                ?: CanonicalId.tmdbMetaId(item.canonicalId)
                ?: searchMetaId(item)
            val tmdb = metaId?.let {
                getJson("https://tmdb.elfhosted.com/meta/$type/$it.json")
            }?.let { parseCast(it) }.orEmpty()
            if (item.type != ContentType.SERIES) {
                return@withContext if (tmdb.size >= 8) tmdb
                else combineCast(tmdb, fetchCinemetaCast(imdbId, type))
            }
            // TMDB series cast = current season only; TVmaze carries
            // every season's regulars with character names, so merge
            // it in (TMDB order/photos win, TVmaze fills + appends).
            var cast = combineCast(tmdb, fetchTvmazeCast(item, imdbId))
            // Sparse cast (The Mandalorian: TMDB + TVmaze list only
            // Pedro Pascal + Katee Sackhoff, server only Pedro —
            // Mohammed 2026-12-18 "where's the rest of the cast"):
            // TVmaze episode guest cast carries the wider ensemble
            // (S1E1 alone lists Carl Weathers, Nick Nolte, Werner
            // Herzog...), Cinemeta names fill any remaining gaps.
            if (cast.size < 8) {
                cast = combineCast(cast, fetchTvmazeGuestCast(item, imdbId))
            }
            if (cast.size < 8) {
                cast = combineCast(cast, fetchCinemetaCast(imdbId, type))
            }
            cast
        }

    private fun cleanTitle(item: StreamItem): String =
        CatalogQuery.titleKey(item.name)
            .split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            .ifBlank { item.name.trim() }

    /** TMDB catalog search by clean title; match title + year ±1.
     *  Arabic-only titles try the raw Arabic query first. */
    private fun searchMetaId(item: StreamItem): String? {
        for (query in BackdropArt.metadataSearchQueries(item.name)) {
            val root = getJson(
                "https://tmdb.elfhosted.com/catalog/${catalogType(item)}/tmdb.top/search=" +
                    enc(query) + ".json"
            ) ?: continue
            matchSearch(root, item.name, CatalogQuery.yearOf(item))
                ?.let { return it }
        }
        return null
    }

    /** Resolve the TVmaze show id for a series, or null. */
    private fun resolveTvmazeShowId(item: StreamItem, imdbId: String?): Int? {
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
        } ?: return null
        return (show["id"] as? JsonPrimitive)?.content?.toIntOrNull()
    }

    /**
     * TVmaze all-seasons cast for a series. Show resolved by IMDb ID
     * lookup (redirects to the show, OkHttp follows), else exact
     * title + premiere year ±1 singlesearch. Empty when unresolved.
     */
    private fun fetchTvmazeCast(item: StreamItem, imdbId: String?): List<CastMember> {
        val showId = resolveTvmazeShowId(item, imdbId) ?: return emptyList()
        val cast = getJsonElement("https://api.tvmaze.com/shows/$showId/cast")
            as? JsonArray ?: return emptyList()
        return parseTvmazeCast(cast)
    }

    /**
     * TVmaze episode guest cast, aggregated from the first episode
     * of each season (max 4 seasons). Only called when the regular
     * cast is sparse — some shows list 2 regulars on TVmaze/TMDB
     * while the ensemble sits in guest cast (The Mandalorian S1E1
     * guest cast = 15 names, verified live 2026-12-18).
     */
    private fun fetchTvmazeGuestCast(
        item: StreamItem,
        imdbId: String?,
    ): List<CastMember> {
        val showId = resolveTvmazeShowId(item, imdbId) ?: return emptyList()
        val episodes = getJsonElement(
            "https://api.tvmaze.com/shows/$showId/episodes",
        ) as? JsonArray ?: return emptyList()
        val firstPerSeason = firstEpisodeIdsPerSeason(episodes)
        val out = ArrayList<CastMember>()
        for (episodeId in firstPerSeason) {
            val guest = getJsonElement(
                "https://api.tvmaze.com/episodes/$episodeId/guestcast",
            ) as? JsonArray ?: continue
            out += parseTvmazeCast(guest)
            if (out.size >= 40) break
        }
        return out
    }

    /** Cinemeta meta cast[] names (no photo/character) as last fill. */
    private fun fetchCinemetaCast(imdbId: String?, type: String): List<CastMember> {
        val id = imdbId?.takeIf { it.startsWith("tt") } ?: return emptyList()
        val root = getJson("https://v3-cinemeta.strem.io/meta/$type/$id.json")
            ?: return emptyList()
        return parseCinemetaCast(root)
    }

    // ---- Pure parsers / merging (unit-tested) ----

    /** meta.app_extras.cast[] -> CastMembers with photo + character. */
    fun parseCast(root: JsonObject): List<CastMember> {
        val meta = root["meta"] as? JsonObject ?: return emptyList()
        val cast = ((meta["app_extras"] as? JsonObject)?.get("cast") as? JsonArray)
            ?: return emptyList()
        return cast.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (name.isBlank()) return@mapNotNull null
            CastMember(
                name = name,
                character = (obj["character"] as? JsonPrimitive)?.content?.trim().orEmpty(),
                photoUrl = (obj["photo"] as? JsonPrimitive)?.content?.trim().orEmpty(),
            )
        }
    }

    /** TVmaze /shows/{id}/cast[] -> CastMembers with character + photo. */
    fun parseTvmazeCast(root: JsonArray): List<CastMember> =
        root.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val person = obj["person"] as? JsonObject ?: return@mapNotNull null
            val name = (person["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
            if (name.isBlank()) return@mapNotNull null
            val character = ((obj["character"] as? JsonObject)
                ?.get("name") as? JsonPrimitive)?.content?.trim().orEmpty()
            val image = person["image"] as? JsonObject
            val photo = ((image?.get("medium") as? JsonPrimitive)?.content
                ?: (image?.get("original") as? JsonPrimitive)?.content)
                ?.trim().orEmpty()
            CastMember(name = name, character = character, photoUrl = photo)
        }

    /** First episode id of each season (season > 0), max 4 seasons. */
    fun firstEpisodeIdsPerSeason(root: JsonArray): List<Int> {
        val bySeason = sortedMapOf<Int, Pair<Int, Int>>() // season -> (number, id)
        for (el in root) {
            val obj = el as? JsonObject ?: continue
            val season = (obj["season"] as? JsonPrimitive)?.content
                ?.toIntOrNull() ?: continue
            val number = (obj["number"] as? JsonPrimitive)?.content
                ?.toIntOrNull() ?: continue
            val id = (obj["id"] as? JsonPrimitive)?.content
                ?.toIntOrNull() ?: continue
            if (season <= 0 || number <= 0) continue
            val current = bySeason[season]
            if (current == null || number < current.first) {
                bySeason[season] = number to id
            }
        }
        return bySeason.values.take(4).map { it.second }
    }

    /** Cinemeta meta.cast[] (plain names) -> CastMembers. */
    fun parseCinemetaCast(root: JsonObject): List<CastMember> {
        val cast = ((root["meta"] as? JsonObject)?.get("cast") as? JsonArray)
            ?: return emptyList()
        return cast.mapNotNull { el ->
            val name = (el as? JsonPrimitive)?.content?.trim().orEmpty()
            if (name.isBlank()) null else CastMember(name = name)
        }
    }

    /**
     * Primary (TMDB) cast first, blanks filled from [extra] (TVmaze),
     * then extra members the primary list lacks appended in their own
     * order — departed series regulars keep character + photo.
     */
    fun combineCast(
        primary: List<CastMember>,
        extra: List<CastMember>,
    ): List<CastMember> {
        if (extra.isEmpty()) return primary
        if (primary.isEmpty()) return extra
        val filled = primary.map { member ->
            if (member.photoUrl.isNotBlank() && member.character.isNotBlank()) member
            else {
                val match = extra.firstOrNull {
                    CatalogQuery.personMatches(member.name, it.name)
                }
                if (match == null) member else member.copy(
                    character = member.character.ifBlank { match.character },
                    photoUrl = member.photoUrl.ifBlank { match.photoUrl },
                )
            }
        }
        val appended = extra.filter { candidate ->
            primary.none { CatalogQuery.personMatches(candidate.name, it.name) }
        }
        return filled + appended
    }

    /**
     * Pick the search meta whose normalized title matches exactly and
     * year is within ±1. Returns its imdb_id when present, else the
     * tmdb: id (meta endpoint accepts both, verified live).
     */
    fun matchSearch(root: JsonObject, title: String, year: Int?): String? {
        val metas = root["metas"] as? JsonArray ?: return null
        var exactAnyYear: String? = null
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val name = (meta["name"] as? JsonPrimitive)?.content.orEmpty()
            if (!BackdropArt.metadataTitleMatches(name, title)) continue
            val imdbId = (meta["imdb_id"] as? JsonPrimitive)?.content.orEmpty()
            val tmdbId = (meta["id"] as? JsonPrimitive)?.content.orEmpty()
            val metaId = when {
                imdbId.startsWith("tt") -> imdbId
                tmdbId.startsWith("tmdb:") -> tmdbId
                else -> continue
            }
            val releaseYear = ((meta["releaseInfo"] as? JsonPrimitive)?.content
                ?: (meta["year"] as? JsonPrimitive)?.content)
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            if (year == null || releaseYear == null) {
                if (exactAnyYear == null) exactAnyYear = metaId
                if (year == null) return metaId
            } else if (kotlin.math.abs(releaseYear - year) <= 1) {
                return metaId
            }
        }
        return if (year == null) exactAnyYear else null
    }

    /**
     * Merge enriched cast into the server cast row: server order/names
     * win, enrichment fills photo + character by fuzzy name match,
     * and enriched members the server never listed are appended —
     * a server listing ONE actor (The Mandalorian: Pedro Pascal
     * only) must not hide the rest of the cast (Mohammed
     * 2026-12-18). Capped at 40, matching the persisted cache cap.
     */
    fun mergeCast(server: List<CastMember>, tmdb: List<CastMember>): List<CastMember> {
        if (tmdb.isEmpty()) return server
        if (server.isEmpty()) return tmdb.take(40)
        val filled = server.map { member ->
            if (member.photoUrl.isNotBlank() && member.character.isNotBlank()) member
            else {
                val match = tmdb.firstOrNull {
                    CatalogQuery.personMatches(member.name, it.name)
                }
                if (match == null) member else member.copy(
                    character = member.character.ifBlank { match.character },
                    photoUrl = member.photoUrl.ifBlank { match.photoUrl },
                )
            }
        }
        val appended = tmdb.filter { candidate ->
            server.none { CatalogQuery.personMatches(candidate.name, it.name) }
        }
        return (filled + appended).take(40)
    }

    /** Photo for a director (often present in the TMDB cast list). */
    fun photoFor(name: String, cast: List<CastMember>): String =
        cast.firstOrNull { CatalogQuery.personMatches(name, it.name) }
            ?.photoUrl.orEmpty()
}

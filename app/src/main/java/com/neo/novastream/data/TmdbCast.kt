package com.neo.novastream.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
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
 *  3. Server-provided cast photos (merged first, never overwritten)
 *  4. Wikidata/Openverse per-person fallback (PersonPhoto)
 *  5. Initial avatar only if all fail
 */
object TmdbCast {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.10 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/novastream-xtream-player)"

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun getJson(url: String): JsonObject? {
        val request = Request.Builder().url(url).header("User-Agent", UA).build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else response.body?.string()?.takeIf { it.isNotBlank() }?.let { body ->
                    JsonUtil.json.parseToJsonElement(body) as? JsonObject
                }
            }
        }.getOrNull()
    }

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
                ?: searchMetaId(item)
                ?: return@withContext emptyList()
            val root = getJson("https://tmdb.elfhosted.com/meta/$type/$metaId.json")
                ?: return@withContext emptyList()
            parseCast(root)
        }

    /** TMDB catalog search by clean title; match title + year ±1. */
    private fun searchMetaId(item: StreamItem): String? {
        val cleanTitle = CatalogQuery.titleKey(item.name)
            .split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            .ifBlank { item.name.trim() }
        val root = getJson(
            "https://tmdb.elfhosted.com/catalog/${catalogType(item)}/tmdb.top/search=" +
                enc(cleanTitle) + ".json"
        ) ?: return null
        return matchSearch(root, item.name, CatalogQuery.yearOf(item))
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

    /**
     * Pick the search meta whose normalized title matches exactly and
     * year is within ±1. Returns its imdb_id when present, else the
     * tmdb: id (meta endpoint accepts both, verified live).
     */
    fun matchSearch(root: JsonObject, title: String, year: Int?): String? {
        val metas = root["metas"] as? JsonArray ?: return null
        val wantedKey = CatalogQuery.titleKey(title)
        var exactAnyYear: String? = null
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val name = (meta["name"] as? JsonPrimitive)?.content.orEmpty()
            if (CatalogQuery.titleKey(name) != wantedKey) continue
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
     * Merge TMDB cast into the server cast row: server order/names win,
     * TMDB fills photo + character by fuzzy name match. When the server
     * gave no cast at all, TMDB cast (top 24) becomes the row.
     */
    fun mergeCast(server: List<CastMember>, tmdb: List<CastMember>): List<CastMember> {
        if (tmdb.isEmpty()) return server
        if (server.isEmpty()) return tmdb.take(24)
        return server.map { member ->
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
    }

    /** Photo for a director (often present in the TMDB cast list). */
    fun photoFor(name: String, cast: List<CastMember>): String =
        cast.firstOrNull { CatalogQuery.personMatches(name, it.name) }
            ?.photoUrl.orEmpty()
}

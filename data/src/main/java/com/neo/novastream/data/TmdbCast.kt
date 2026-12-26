package com.neo.novastream.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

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
 * Batch 5/6: the fetch merged into IdentityMetadata (one
 * fetch per identity). The chain it runs is unchanged:
 * TMDB addon meta by IMDb/canonical id (else exact
 * title+year search, then meta), series TVmaze all-seasons
 * cast (TMDB lists only the current season — Grey's Anatomy
 * departed regulars, verified live 2026-12-17), TVmaze guest
 * cast + Cinemeta names when sparse, then server photos
 * (merged first, never overwritten), PersonPhoto per-person
 * fallback, initials last. This object keeps the parsers
 * and cast merging.
 */
object TmdbCast {

    /**
     * Cast with photos for [item]. Batch 5/6: served by the
     * unified IdentityMetadata detail bundle (TMDB meta cast,
     * TVmaze all-seasons + guest cast for series, Cinemeta
     * names filling a sparse cast — same sources and merge
     * order as the old chain here). [imdbId] is accepted for
     * call-site compatibility; identity resolution inside
     * the bundle prefers the canonical/cached IMDb id, which
     * is where the caller's id came from. Empty list when
     * unresolved/offline. Never throws.
     */
    suspend fun fetchCast(
        item: StreamItem,
        imdbId: String?,
    ): List<CastMember> {
        if (item.type == ContentType.LIVE) return emptyList()
        return IdentityMetadata.fetch(item, detail = true).cast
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

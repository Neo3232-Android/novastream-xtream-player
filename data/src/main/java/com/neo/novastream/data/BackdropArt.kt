package com.neo.novastream.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure identity-art matching (batch 5/6).
 *
 * The fetched-art chain that lived here — its own search,
 * 600-entry mutableStateMap, whole-map DataStore persist and
 * visible-card resolve — is retired: IdentityMetadata now
 * fetches once per identity and ArtRecords persists the
 * result per identity (catalog-sized, Room). What remains is
 * the exact matching logic the unified fetch reuses, so
 * identity rules cannot drift: exact normalized title +
 * year ±1, remake-guess refusal, Arabic raw + transliterated
 * queries, type/id validation on meta art.
 */
object BackdropArt {

    data class Art(val backdrop: String = "", val poster: String = "")

    sealed interface FetchResult {
        data class Found(val art: Art) : FetchResult
        data object Miss : FetchResult
        data object TransientFailure : FetchResult
    }

    /**
     * Grid/list fallback order for the legacy PosterImage
     * candidates: fetched portrait poster first, then wide
     * art. Failed URLs are skipped.
     */
    fun fallbackUrl(
        art: Art,
        serverBackdrop: String = "",
        failedUrls: Set<String> = emptySet(),
    ): String = listOf(art.poster, serverBackdrop, art.backdrop)
        .map { it.trim() }
        .firstOrNull { it.isNotBlank() && it !in failedUrls }
        .orEmpty()

    fun searchQueries(rawTitle: String): List<String> {
        val cleaned = rawTitle
            .replace(Regex("""(?i)\b(dubbed|subbed|arabic|english|مدبلج|مترجم)\b"""), " ")
            .replace(Regex("""[\[\(][^\]\)]*[\]\)]"""), " ")
            .replace(Regex("""\s+"""), " ").trim()
        val translit = CatalogQuery.titleKey(rawTitle)
            .split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        return listOf(cleaned, translit).filter { it.isNotBlank() }.distinct()
    }

    /** True when a title carries Arabic-script letters. */
    fun hasArabicScript(raw: String): Boolean =
        raw.any { it.code in 0x0600..0x06FF || it.code in 0x0750..0x077F }

    /**
     * Search queries for external metadata (ratings/cast/art).
     * Latin titles keep the single clean-title query. Arabic-only
     * titles (audit F) previously searched only the folded
     * titleKey and matched only Latin meta names, so they cached
     * a 30-day miss and never got rating/cast chips: they now try
     * the raw Arabic title first (TMDB/Cinemeta index Arabic
     * names), then the transliterated key.
     */
    fun metadataSearchQueries(rawTitle: String): List<String> =
        if (hasArabicScript(rawTitle)) {
            searchQueries(rawTitle)
        } else {
            listOf(
                CatalogQuery.titleKey(rawTitle)
                    .split(' ')
                    .joinToString(" ") {
                        it.replaceFirstChar { c -> c.uppercase() }
                    }
                    .ifBlank { rawTitle.trim() }
            )
        }

    /** Meta-name match for one catalog title: normalized Latin
     *  key equality, or Arabic-script equality (folded) so an
     *  Arabic meta name matches an Arabic-only catalog title. */
    fun metadataTitleMatches(metaName: String, title: String): Boolean {
        if (CatalogQuery.titleKey(metaName) ==
            CatalogQuery.titleKey(title)
        ) {
            return true
        }
        val metaArabic = arabicKey(metaName)
        return metaArabic.isNotBlank() &&
            metaArabic == arabicKey(title)
    }

    fun arabicKey(raw: String): String = raw.lowercase()
        .replace(Regex("""[ً-ٰٟ]"""), "")
        .replace('أ','ا').replace('إ','ا').replace('آ','ا')
        .replace('ة','ه').replace('ى','ي')
        .replace(Regex("""[^\p{L}\p{N}]+"""), " ")
        .replace(Regex("""\b(مدبلج|مترجم)\b"""), " ")
        .replace(Regex("""\s+"""), " ").trim()

    // ---- Pure matching (unit-tested) ----

    /** TMDB originals are huge; w1280 is plenty for a phone hero. */
    fun downscale(url: String): String =
        url.replace("image.tmdb.org/t/p/original/", "image.tmdb.org/t/p/w1280/")

    /**
     * Art from a TMDB-addon meta response (canonical-id path).
     * Identity validation: when the meta carries a type or id,
     * it must agree with the requested type/id — a movie meta
     * must never supply art for a series page (and vice versa).
     */
    fun parseMetaArt(
        root: JsonObject,
        expectedType: String? = null,
        expectedId: String? = null,
    ): Art? {
        val meta = root["meta"] as? JsonObject ?: root
        val metaType = (meta["type"] as? JsonPrimitive)
            ?.content?.trim()?.lowercase().orEmpty()
        if (expectedType != null && metaType.isNotBlank() &&
            metaType != expectedType
        ) return null
        if (expectedId != null) {
            val ids = listOf(
                (meta["id"] as? JsonPrimitive)?.content,
                (meta["imdb_id"] as? JsonPrimitive)?.content,
            ).mapNotNull { it?.trim()?.lowercase() }
                .filter { it.isNotBlank() }
            if (ids.isNotEmpty() &&
                expectedId.lowercase() !in ids
            ) return null
        }
        val art = Art(
            backdrop = CatalogQuery.normalizeArtUrl(
                downscale(
                    (meta["background"] as? JsonPrimitive)
                        ?.content.orEmpty()
                ),
                poster = false,
            ),
            poster = CatalogQuery.normalizeArtUrl(
                (meta["poster"] as? JsonPrimitive)?.content.orEmpty(),
            ),
        )
        return art.takeIf {
            it.backdrop.isNotBlank() || it.poster.isNotBlank()
        }
    }

    fun matchArt(
        search: JsonObject,
        title: String,
        year: Int?,
        expectedType: String? = null,
    ): Art? {
        val metas = search["metas"] as? JsonArray ?: return null
        val exact = ArrayList<Pair<Int?, Art>>()
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val metaType = (meta["type"] as? JsonPrimitive)
                ?.content?.trim()?.lowercase().orEmpty()
            if (expectedType != null && metaType.isNotBlank() &&
                metaType != expectedType
            ) continue
            val name = (meta["name"] as? JsonPrimitive)?.content.orEmpty()
            if (!metadataTitleMatches(name, title)) continue
            val art = Art(
                backdrop = CatalogQuery.normalizeArtUrl(
                    downscale(
                        (meta["background"] as? JsonPrimitive)
                            ?.content.orEmpty()
                    ),
                    poster = false,
                ),
                poster = CatalogQuery.normalizeArtUrl(
                    (meta["poster"] as? JsonPrimitive)
                        ?.content.orEmpty(),
                ),
            )
            if (art.backdrop.isBlank() && art.poster.isBlank()) continue
            val releaseYear = ((meta["releaseInfo"] as? JsonPrimitive)?.content
                ?: (meta["year"] as? JsonPrimitive)?.content)
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            exact += releaseYear to art
        }
        if (year != null) {
            return exact.firstOrNull { (releaseYear, _) ->
                releaseYear != null &&
                    kotlin.math.abs(releaseYear - year) <= 1
            }?.second
        }
        // Year unknown: never guess between remakes/franchise
        // entries sharing the name. One exact identity (or
        // duplicates of it) is safe; distinct years are not.
        val distinctYears = exact.mapNotNull { it.first }.distinct()
        if (distinctYears.size > 1) return null
        return exact.firstOrNull()?.second
    }
}

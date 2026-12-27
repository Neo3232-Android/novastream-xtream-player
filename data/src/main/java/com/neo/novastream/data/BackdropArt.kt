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

    /** One exact-title search candidate for [matchExact]. */
    data class ExactCandidate<T>(
        val releaseYear: Int?,
        /** Meta identity (imdb/tmdb id) when the search meta
         *  carries one; blank falls back to the year as the
         *  identity proxy. */
        val identity: String,
        val value: T,
    )

    /**
     * THE shared exact-title match rule (audit #26): art,
     * IMDb/TMDB ratings, cast and search-meta-id all resolve
     * through here so no chain guesses a remake another chain
     * refused. Candidates are already exact-title (+type)
     * filtered by the caller.
     *
     *  - Year known: a ±1-year candidate wins (exact year
     *    preferred); several distinct identities inside the
     *    window is ambiguity, not a first-wins guess.
     *  - No ±1 candidate (wrong server year, e.g. latest
     *    season): accept only a single distinct identity —
     *    the unique exact title. Remakes refuse.
     *  - Year unknown: accept only a single distinct
     *    identity; distinct-year/id remakes refuse instead
     *    of returning whichever the search listed first.
     */
    fun <T> matchExact(
        candidates: List<ExactCandidate<T>>,
        year: Int?,
    ): T? {
        if (candidates.isEmpty()) return null
        fun identityOf(c: ExactCandidate<T>): String =
            c.identity.trim().lowercase()
                .ifBlank { "year:${c.releaseYear ?: "?"}" }
        if (year != null) {
            val inWindow = candidates.filter {
                it.releaseYear != null &&
                    kotlin.math.abs(it.releaseYear - year) <= 1
            }
            if (inWindow.isNotEmpty()) {
                val exactYear = inWindow.filter {
                    it.releaseYear == year
                }
                val pool = exactYear.ifEmpty { inWindow }
                if (pool.map { identityOf(it) }
                        .distinct().size > 1
                ) {
                    return null
                }
                return pool.first().value
            }
        }
        if (candidates.map { identityOf(it) }
                .distinct().size > 1
        ) {
            return null
        }
        return candidates.first().value
    }

    /**
     * Art from a TMDB-addon meta response (canonical-id path).
     * Identity validation: a requested id must be carried by
     * the meta (audit #28 — an id-less default payload is not
     * this title), and a carried type must agree — a movie
     * meta must never supply art for a series page.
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
            if (expectedId.lowercase() !in ids) return null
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
        val exact = ArrayList<ExactCandidate<Art>>()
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
                    (meta["poster"] as? JsonPrimitive)?.content.orEmpty(),
                ),
            )
            if (art.backdrop.isBlank() && art.poster.isBlank()) continue
            val releaseYear = ((meta["releaseInfo"] as? JsonPrimitive)?.content
                ?: (meta["year"] as? JsonPrimitive)?.content)
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            val identity = CanonicalId.validImdbId(
                (meta["imdb_id"] as? JsonPrimitive)?.content,
            ) ?: (meta["id"] as? JsonPrimitive)?.content
                ?.trim()?.lowercase().orEmpty()
            exact += ExactCandidate(releaseYear, identity, art)
        }
        return matchExact(exact, year)
    }

}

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
        /** Director/cast/genre/poster evidence score. */
        val signalScore: Int = 0,
        /** Unrated, id-less candidate that must not poison
         *  an otherwise rated exact match (Ray 2004 short). */
        val poison: Boolean = false,
    )

    sealed interface MatchResult<out T> {
        data class Matched<T>(val value: T) : MatchResult<T>
        data object Absent : MatchResult<Nothing>
        data object Ambiguous : MatchResult<Nothing>
    }

    data class ItemSignals(
        val directors: List<String> = emptyList(),
        val cast: List<String> = emptyList(),
        val genres: List<String> = emptyList(),
        val posters: List<String> = emptyList(),
        val runtimeSecs: Long = 0L,
        val plot: String = "",
    )

    fun itemSignals(item: StreamItem): ItemSignals =
        ItemSignals(
            directors = CatalogQuery.parseCastNames(item.director),
            cast = item.castMembers.map { it.name } +
                CatalogQuery.parseCastNames(item.cast),
            genres = CatalogQuery.splitGenres(item.genre),
            posters = listOf(item.icon, item.backdrop),
            runtimeSecs = item.durationSecs,
            plot = item.plot,
        )

    private fun metaNames(meta: JsonObject, vararg keys: String): List<String> =
        keys.flatMap { key ->
            when (val v = meta[key]) {
                is JsonArray -> v.flatMap { el ->
                    when (el) {
                        is JsonPrimitive -> listOf(el.content)
                        is JsonObject -> listOf(
                            (el["name"] as? JsonPrimitive)?.content.orEmpty(),
                        )
                        else -> emptyList()
                    }
                }
                is JsonPrimitive -> CatalogQuery.parseCastNames(v.content)
                else -> emptyList()
            }
        }.map { it.trim() }.filter { it.isNotBlank() }

    /** Director > cast > poster > genre evidence. Genre or
     *  poster alone never clears the winner threshold. */
    fun signalScore(meta: JsonObject, signals: ItemSignals?): Int {
        if (signals == null) return 0
        var score = 0
        val directors = metaNames(meta, "director", "directors")
        if (directors.any { d ->
                signals.directors.any { CatalogQuery.personMatches(d, it) }
            }
        ) score += 100
        val cast = metaNames(meta, "cast", "actors") +
            (((meta["app_extras"] as? JsonObject)
                ?.get("cast") as? JsonArray)
                ?.mapNotNull {
                    ((it as? JsonObject)?.get("name")
                        as? JsonPrimitive)?.content
                }.orEmpty())
        val castHits = signals.cast.distinctBy {
            CatalogQuery.personKey(it)
        }.count { wanted ->
            cast.any { CatalogQuery.personMatches(it, wanted) }
        }
        score += minOf(castHits, 3) * 40
        val poster = (meta["poster"] as? JsonPrimitive)?.content.orEmpty()
        fun posterKey(url: String): String =
            url.substringBefore('?').trim().lowercase()
                .substringAfterLast('/')
        // Exact poster filename is identity evidence, not a
        // weak hint: provider art for these titles is the
        // candidate's TMDB poster file. It must clear the
        // winner threshold on its own (Ritual/Delirium).
        if (poster.isNotBlank() && signals.posters.any {
                it.isNotBlank() && posterKey(it) == posterKey(poster)
            }
        ) score += 60
        val runtime = (meta["runtime"] as? JsonPrimitive)
            ?.content.orEmpty()
        val runtimeMins = Regex("""(?:(\d+)h)?\s*(\d+)min""")
            .find(runtime)?.let {
                (it.groupValues[1].toIntOrNull() ?: 0) * 60 +
                    (it.groupValues[2].toIntOrNull() ?: 0)
            } ?: 0
        if (signals.runtimeSecs > 0 && runtimeMins > 0 &&
            kotlin.math.abs(signals.runtimeSecs / 60 - runtimeMins) <= 3
        ) score += 35
        val description = (meta["description"] as? JsonPrimitive)
            ?.content.orEmpty()
        if (signals.plot.isNotBlank() && description.isNotBlank()) {
            fun words(text: String) = text.lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length > 3 }.toSet()
            val wanted = words(signals.plot)
            val offered = words(description)
            if (wanted.isNotEmpty() &&
                wanted.intersect(offered).size >=
                maxOf(4, wanted.size / 4)
            ) score += 50
        }
        val genres = metaNames(meta, "genre", "genres")
            .flatMap { CatalogQuery.splitGenres(it) }
            .map { CatalogQuery.normalizeGenre(it) }.toSet()
        if (signals.genres.any {
                CatalogQuery.normalizeGenre(it) in genres
            }
        ) score += 10
        return score
    }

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
    ): T? = (matchExactResult(candidates, year)
        as? MatchResult.Matched)?.value

    /** 64-bit difference hash from 9x8 grayscale pixels. */
    fun dHash(gray: IntArray): Long {
        if (gray.size < 72) return 0L
        var hash = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            hash = (hash shl 1) or
                if (gray[y * 9 + x] > gray[y * 9 + x + 1]) 1L else 0L
        }
        return hash
    }

    fun hamming(a: Long, b: Long): Int =
        java.lang.Long.bitCount(a xor b)

    /** Poster identity winner: near-identical art with a
     *  clear margin over every other exact candidate. */
    fun posterWinnerIndex(distances: List<Int>): Int? {
        if (distances.isEmpty()) return null
        val ranked = distances.withIndex()
            .sortedBy { it.value }
        val best = ranked[0]
        val second = ranked.getOrNull(1)?.value ?: 64
        return if (best.value <= 10 && second - best.value >= 8) {
            best.index
        } else null
    }

    /** Three-state exact match: ambiguity is not absence. */
    fun <T> matchExactResult(
        candidates: List<ExactCandidate<T>>,
        year: Int?,
    ): MatchResult<T> {
        if (candidates.isEmpty()) return MatchResult.Absent
        fun identityOf(c: ExactCandidate<T>): String =
            c.identity.trim().lowercase()
                .ifBlank { "year:${c.releaseYear ?: "?"}" }
        var pool = candidates
        if (year != null) {
            val inWindow = candidates.filter {
                it.releaseYear != null &&
                    kotlin.math.abs(it.releaseYear - year) <= 1
            }
            if (inWindow.isNotEmpty()) {
                val exactYear = inWindow.filter {
                    it.releaseYear == year
                }
                pool = exactYear.ifEmpty { inWindow }
            }
        }
        // Drop 0-rating/no-id poison only when a real rated
        // candidate remains in the same exact pool.
        if (pool.any { !it.poison }) {
            pool = pool.filter { !it.poison }
        }
        val identities = pool.map { identityOf(it) }.distinct()
        if (identities.size <= 1) {
            return MatchResult.Matched(pool.first().value)
        }
        val ranked = identities.map { identity ->
            val group = pool.filter { identityOf(it) == identity }
            identity to (group.maxOf { it.signalScore } to group.first())
        }.sortedByDescending { it.second.first }
        val top = ranked[0].second
        val secondScore = ranked[1].second.first
        // Clear winner only: director, or cast evidence,
        // with a real margin. Never guess a wrong rating.
        return if (top.first >= 40 && top.first - secondScore >= 25) {
            MatchResult.Matched(top.second.value)
        } else {
            MatchResult.Ambiguous
        }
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
        signals: ItemSignals? = null,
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
            exact += ExactCandidate(
                releaseYear, identity, art,
                signalScore = signalScore(meta, signals),
            )
        }
        return matchExact(exact, year)
    }

}

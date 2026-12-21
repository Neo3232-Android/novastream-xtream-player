package com.neo.novastream.data

/**
 * Canonical metadata identity (audit canonical-ID batch).
 *
 * One stable string per real title, independent of the provider's
 * copy id and of Arabic/English naming:
 *   "imdb:tt0903747"        (preferred, cross-provider)
 *   "tmdb:movie:1396" / "tmdb:tv:1396"
 *
 * Populated from provider fields (tmdb_id / imdb_id) at catalog
 * parse time and persisted with the catalog cache. Dedupe,
 * Versions grouping and Watch Together matching prefer it over
 * title heuristics; titles without one keep the exact old
 * heuristic behaviour.
 */
object CanonicalId {

    private val imdbPattern = Regex("""tt\d{7,10}""")

    fun fromImdb(raw: String?): String {
        val value = raw?.trim()?.lowercase().orEmpty()
        val match = imdbPattern.find(value) ?: return ""
        // Bare ids and imdb.com/title/tt… URLs both land here.
        return "imdb:${match.value}"
    }

    fun fromTmdb(raw: String?, type: ContentType): String {
        val digits = raw?.trim()?.filter { it.isDigit() }.orEmpty()
        if (digits.isBlank() || digits.all { it == '0' }) return ""
        val kind = if (type == ContentType.SERIES) "tv" else "movie"
        return "tmdb:$kind:${digits.trimStart('0')}"
    }

    /** Provider field map -> canonical id (IMDb wins over TMDB). */
    fun fromFields(fields: Map<String, String>, type: ContentType): String {
        for (key in listOf("imdb_id", "imdb", "imdbid", "imdb_code")) {
            val id = fromImdb(fields[key])
            if (id.isNotBlank()) return id
        }
        for (key in listOf("tmdb_id", "tmdb", "tmdbid")) {
            val id = fromTmdb(fields[key], type)
            if (id.isNotBlank()) return id
        }
        return ""
    }

    fun isValid(value: String): Boolean =
        value.startsWith("imdb:tt") || value.startsWith("tmdb:")

    fun imdbId(canonicalId: String): String? =
        canonicalId.removePrefix("imdb:").takeIf {
            canonicalId.startsWith("imdb:") && it.startsWith("tt")
        }

    /** Identity key for dedupe/Versions: canonical when known. */
    fun identityKey(item: StreamItem): String =
        if (isValid(item.canonicalId)) {
            "${item.type}|cid|${item.canonicalId}"
        } else {
            "${item.type}|${CatalogQuery.titleKey(item.name).ifBlank { item.id }}"
        }

    /**
     * True when two copies are provably the same title, false when
     * provably different (both canonical, unequal — remakes), null
     * when canonical ids cannot decide (fall back to heuristics).
     */
    fun sameTitle(a: StreamItem, b: StreamItem): Boolean? {
        if (!isValid(a.canonicalId) || !isValid(b.canonicalId)) return null
        return a.type == b.type && a.canonicalId == b.canonicalId
    }
}

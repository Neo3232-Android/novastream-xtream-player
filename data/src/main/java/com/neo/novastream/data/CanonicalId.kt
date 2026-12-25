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

    private val imdbPattern = Regex("""tt\d{7,10}(?!\d)""")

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

    /** Provider field map -> canonical id (IMDb wins over TMDB).
     *  Keys are matched case-insensitively: panels spell them
     *  imdb_id / imdbId / imdbid / themoviedb_id interchangeably,
     *  and the streaming parser lowercases every key it captures. */
    fun fromFields(fields: Map<String, String>, type: ContentType): String {
        val lower = HashMap<String, String>(fields.size)
        for ((key, value) in fields) {
            if (value.isNotBlank()) lower.putIfAbsent(key.lowercase(), value)
        }
        for (key in listOf(
            "imdb_id", "imdb", "imdbid", "imdb_code", "imdbcode",
        )) {
            val id = fromImdb(lower[key])
            if (id.isNotBlank()) return id
        }
        for (key in listOf(
            "tmdb_id", "tmdb", "tmdbid", "themoviedb_id",
            "themoviedb", "tmdb_code",
        )) {
            val id = fromTmdb(lower[key], type)
            if (id.isNotBlank()) return id
        }
        return ""
    }

    private val validPattern = Regex(
        """imdb:tt\d{7,10}|tmdb:(movie|tv):[1-9]\d*|tmdb:[1-9]\d*"""
    )

    fun isValid(value: String): Boolean = validPattern.matches(value)

    /**
     * True when a TMDB canonical id names the opposite kind:
     * tmdb:movie:* on a SERIES entry or tmdb:tv:* on a movie.
     * Provider art/plot for such an entry is identity-suspect
     * (franchise grouping) and must not win over fetched art.
     */
    fun typeMismatch(canonicalId: String, type: ContentType): Boolean =
        (type == ContentType.SERIES &&
            canonicalId.startsWith("tmdb:movie:")) ||
            (type == ContentType.VOD &&
                canonicalId.startsWith("tmdb:tv:"))

    /** Canonicalize a stored/provider value of any known shape
     *  ("tt0903747", "tmdb:1396", "imdb:tt0903747") or "" . */
    fun normalize(value: String, type: ContentType): String {
        val raw = value.trim().lowercase()
        if (raw.isEmpty()) return ""
        fromImdb(raw).takeIf { it.isNotBlank() }?.let { return it }
        if (raw.startsWith("tmdb:")) {
            return fromTmdb(raw.substringAfterLast(':'), type)
        }
        return ""
    }

    fun imdbId(canonicalId: String): String? =
        canonicalId.removePrefix("imdb:").takeIf {
            canonicalId.startsWith("imdb:") &&
                imdbPattern.matches(it)
        }

    /** TMDB Stremio-addon meta id ("tmdb:1396") for a canonical
     *  tmdb id, null for imdb/blank. The addon meta endpoint
     *  accepts this and bare imdb ids (verified in TmdbCast). */
    fun tmdbMetaId(canonicalId: String): String? {
        if (!canonicalId.startsWith("tmdb:")) return null
        val digits = canonicalId.substringAfterLast(':')
        return digits.takeIf {
            it.isNotEmpty() && it.all { c -> c.isDigit() } &&
                it.any { c -> c != '0' }
        }?.let { "tmdb:${it.trimStart('0')}" }
    }

    /**
     * Enrich copies that lack a canonical id from a sibling copy
     * of the same title (same type + titleKey, compatible year)
     * that has one — panels often stamp tmdb_id on the FHD copy
     * only, leaving the 4K/Arabic copies unidentified for dedupe,
     * Versions and reconcile. Only an UNAMBIGUOUS donor set (one
     * distinct canonical id among compatible siblings) enriches,
     * so remakes sharing a title never cross-contaminate. A tmdb
     * id upgrades to a sibling's imdb id under the same rule.
     * Returns the input list unchanged when nothing enriches.
     */
    fun enrich(items: List<StreamItem>): List<StreamItem> {
        if (items.size < 2) return items
        val donorsByKey = HashMap<String, MutableList<StreamItem>>()
        for (item in items) {
            if (item.type == ContentType.LIVE) continue
            if (!isValid(item.canonicalId)) continue
            val key = "${item.type}|${CatalogQuery.titleKey(item.name)}"
            donorsByKey.getOrPut(key) { ArrayList() }.add(item)
        }
        if (donorsByKey.isEmpty()) return items
        var changed = false
        val out = items.map { item ->
            val needsId = !isValid(item.canonicalId) ||
                item.canonicalId.startsWith("tmdb:")
            if (item.type == ContentType.LIVE || !needsId) {
                return@map item
            }
            val key = "${item.type}|${CatalogQuery.titleKey(item.name)}"
            val year = CatalogQuery.yearOf(item)
            val donorIds = donorsByKey[key].orEmpty()
                .filter { donor ->
                    donor.id != item.id &&
                        (year == null ||
                            CatalogQuery.yearOf(donor) == null ||
                            CatalogQuery.yearOf(donor) == year)
                }
                .map { it.canonicalId }
                .distinct()
            // A unique imdb donor wins over tmdb donors of the
            // same title; otherwise the donor set must be unique.
            val donor = donorIds.filter { it.startsWith("imdb:") }
                .singleOrNull()
                ?: donorIds.singleOrNull()
            when {
                donor == null -> item
                !isValid(item.canonicalId) -> {
                    changed = true
                    item.copy(canonicalId = donor)
                }
                donor.startsWith("imdb:") -> {
                    changed = true
                    item.copy(canonicalId = donor)
                }
                else -> item
            }
        }
        return if (changed) out else items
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

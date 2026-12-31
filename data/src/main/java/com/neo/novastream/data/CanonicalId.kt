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
        // Streaming parser already lowercases keys (the hot
        // catalog path, ~49k items): direct lookup first, no
        // per-item HashMap copy. Mixed-case legacy maps fall
        // through to the exact old normalization below.
        for (key in listOf(
            "imdb_id", "imdb", "imdbid", "imdb_code", "imdbcode",
        )) {
            val id = fromImdb(fields[key])
            if (id.isNotBlank()) return id
        }
        for (key in listOf(
            "tmdb_id", "tmdb", "tmdbid", "themoviedb_id",
            "themoviedb", "tmdb_code",
        )) {
            val id = fromTmdb(fields[key], type)
            if (id.isNotBlank()) return id
        }
        if (fields.keys.all { it == it.lowercase() }) return ""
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

    // Manual check, exact same acceptance as the old regex
    // (imdb:tt + 7-10 digits | tmdb:(movie|tv):[1-9]digits |
    // tmdb:[1-9]digits): isValid runs at least twice per art
    // decision per entering card, and Regex.matches on Main
    // during a fling is pure overhead (v1.2.308).
    fun isValid(value: String): Boolean {
        fun digits(from: Int, min: Int, max: Int): Boolean {
            val n = value.length - from
            if (n < min || n > max) return false
            for (i in from until value.length) {
                if (!value[i].isDigit()) return false
            }
            return true
        }
        fun positiveDigits(from: Int): Boolean =
            from < value.length && value[from] in '1'..'9' &&
                digits(from, 1, Int.MAX_VALUE)
        return when {
            value.startsWith("imdb:tt") -> digits(7, 7, 10)
            value.startsWith("tmdb:movie:") -> positiveDigits(11)
            value.startsWith("tmdb:tv:") -> positiveDigits(8)
            value.startsWith("tmdb:") -> positiveDigits(5)
            else -> false
        }
    }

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
            // Audit #1: a kinded id naming the opposite kind is
            // a different title, never re-stamped with this
            // entry's kind (tmdb:movie:671 on a series must not
            // become tmdb:tv:671). Ignore it; title+year search
            // resolves the real identity.
            if (typeMismatch(raw, type)) return ""
            return fromTmdb(raw.substringAfterLast(':'), type)
        }
        return ""
    }

    fun imdbId(canonicalId: String): String? =
        canonicalId.removePrefix("imdb:").takeIf {
            canonicalId.startsWith("imdb:") &&
                imdbPattern.matches(it)
        }

    /** A bare IMDb id only when it is exactly tt + 7-10 digits
     *  (audit #29): provider/cache/meta values are interpolated
     *  into URLs, so "tt../../" or "tt123?x=" must never pass
     *  a startsWith("tt") check. Null otherwise. */
    fun validImdbId(raw: String?): String? =
        raw?.trim()?.lowercase()?.takeIf {
            imdbPattern.matches(it)
        }

    /** TMDB Stremio-addon meta id ("tmdb:1396") for a canonical
     *  tmdb id, null for imdb/blank. The addon meta endpoint
     *  accepts this and bare imdb ids (verified in TmdbCast).
     *  Audit #1: the addon id drops the movie/tv kind, so a
     *  kind-mismatched canonical id (tmdb:movie:N on a series)
     *  must yield null here — fetching series/tmdb:N would
     *  return a different series that happens to share N. */
    fun tmdbMetaId(canonicalId: String, type: ContentType): String? {
        if (!canonicalId.startsWith("tmdb:")) return null
        if (typeMismatch(canonicalId, type)) return null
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
    /** Deterministic chunked parallel ranges for enrich. */
    private fun runParallelRanges(
        size: Int,
        block: (from: Int, until: Int) -> Unit,
    ) {
        val threads = minOf(
            4,
            Runtime.getRuntime().availableProcessors(),
        ).coerceAtLeast(1)
        if (size < 4096 || threads == 1) {
            block(0, size)
            return
        }
        val pool = java.util.concurrent.Executors
            .newFixedThreadPool(threads)
        try {
            val chunk = (size + threads - 1) / threads
            val futures = (0 until size step chunk).map { from ->
                pool.submit {
                    block(from, minOf(size, from + chunk))
                }
            }
            futures.forEach { it.get() }
        } finally {
            pool.shutdown()
        }
    }

    fun enrich(
        items: List<StreamItem>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): List<StreamItem> {
        if (items.size < 2) {
            onProgress(items.size, items.size)
            return items
        }
        // Precompute title key + year ONCE per item and index
        // donors by key+year (v1.2.387 refresh speed): the old
        // pass recomputed titleKey for every donor and every
        // recipient and yearOf for every donor candidate, so
        // Movies enrich repeated the same normalization tens
        // of thousands of times while Series waited.
        val keys = arrayOfNulls<String>(items.size)
        val years = arrayOfNulls<Int>(items.size)
        // Title-key/year normalization is the enrich CPU cost;
        // chunk it across cores (order preserved, donor rules
        // unchanged). Series enrich is the refresh tail, so
        // this directly shortens sequential refresh.
        runParallelRanges(items.size) { from, until ->
            for (index in from until until) {
                val item = items[index]
                keys[index] =
                    "${item.type}|${CatalogQuery.titleKey(item.name)}"
                years[index] = CatalogQuery.yearOf(item)
            }
        }
        // donorKey -> (donor id -> donor item ids with that id)
        val donorsByKeyYear =
            HashMap<String, HashMap<String, MutableSet<String>>>()
        for ((index, item) in items.withIndex()) {
            if (item.type == ContentType.LIVE) continue
            if (!isValid(item.canonicalId)) continue
            if (typeMismatch(item.canonicalId, item.type)) continue
            val year = years[index] ?: continue
            val byId = donorsByKeyYear.getOrPut(
                keys[index]!! + "|" + year,
            ) { HashMap() }
            byId.getOrPut(item.canonicalId) { HashSet() }.add(item.id)
        }
        if (donorsByKeyYear.isEmpty()) {
            onProgress(items.size, items.size)
            return items
        }
        val changed =
            java.util.concurrent.atomic.AtomicBoolean(false)
        val processed =
            java.util.concurrent.atomic.AtomicInteger(0)
        val out = arrayOfNulls<StreamItem>(items.size)
        runParallelRanges(items.size) { from, until ->
          for (index in from until until) {
            val item = items[index]
            val done = processed.incrementAndGet()
            if (done % 1024 == 0) {
                onProgress(done, items.size)
            }
            val mismatched =
                typeMismatch(item.canonicalId, item.type)
            val needsId = !isValid(item.canonicalId) ||
                mismatched ||
                item.canonicalId.startsWith("tmdb:")
            if (item.type == ContentType.LIVE || !needsId) {
                out[index] = item
                continue
            }
            val year = years[index]
            val donorIds = if (year == null) {
                emptyList()
            } else {
                donorsByKeyYear[keys[index]!! + "|" + year]
                    .orEmpty()
                    .filterValues { donorItemIds ->
                        // A donor set made only of this item
                        // itself never enriches it.
                        donorItemIds.any { it != item.id }
                    }
                    .keys.toList()
            }
            val donor = donorIds.filter { it.startsWith("imdb:") }
                .singleOrNull()
                ?: donorIds.singleOrNull()
            out[index] = when {
                donor == null -> item
                !isValid(item.canonicalId) || mismatched -> {
                    changed.set(true)
                    item.copy(canonicalId = donor)
                }
                donor.startsWith("imdb:") -> {
                    changed.set(true)
                    item.copy(canonicalId = donor)
                }
                else -> item
            }
          }
        }
        onProgress(items.size, items.size)
        return if (changed.get()) {
            out.map { it!! }
        } else {
            items
        }
    }

    /** Identity key for dedupe/Versions: canonical when known
     *  and kind-consistent. A kind-mismatched id names a
     *  different title (audit #1), so two entries stamped
     *  with it must not group as one identity. */
    fun identityKey(item: StreamItem): String =
        if (isValid(item.canonicalId) &&
            !typeMismatch(item.canonicalId, item.type)
        ) {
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
        // Kind-mismatched ids cannot prove sameness or
        // difference (audit #1): fall back to heuristics.
        if (typeMismatch(a.canonicalId, a.type) ||
            typeMismatch(b.canonicalId, b.type)
        ) {
            return null
        }
        if (a.type != b.type) return false
        if (a.canonicalId == b.canonicalId) return true
        // Different namespaces (tmdb:tv:84773 vs
        // imdb:tt7631058) can name the SAME title; they are
        // incomparable, not proof of a remake. Returning
        // false here kept duplicate Rings cards in See All
        // even though title/genre/poster matched.
        val namespaceA = a.canonicalId.substringBefore(':')
        val namespaceB = b.canonicalId.substringBefore(':')
        return if (namespaceA == namespaceB) false else null
    }
}

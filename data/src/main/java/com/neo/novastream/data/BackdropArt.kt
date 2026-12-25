package com.neo.novastream.data

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Wide backdrop art fallback via the TMDB Stremio addon.
 *
 * Server catalogs often give only a portrait poster (Featured hero
 * then letterboxes with bars left/right) or no usable inner art at
 * all (Insidious detail hero was black, v1.2.24). The addon search
 * meta carries `background` (wide TMDB backdrop) and `poster`
 * (verified live 2026-12-09: Insidious -> background
 * image.tmdb.org/.../aXOUc4dkzp9wmJG5lC2iAE6VUdt.jpg).
 *
 * Exact normalized title + year ±1 match, cached persistently incl.
 * misses (3-day retry, so a newly
 * released series gains art quickly), 4 concurrent, displayed titles only.
 */
object BackdropArt {

    data class Art(val backdrop: String = "", val poster: String = "")

    /** cacheKey -> "backdrop\nposter", or "!epochDay" miss.
     *  Bounded (backlog D): capped at [MAX_ENTRIES] in memory and
     *  in the persisted copy — it previously grew for the life of
     *  the install, one entry per title ever displayed. */
    val resolved = mutableStateMapOf<String, String>()

    const val MAX_ENTRIES = 600

    /** Drop eldest entries (misses first) down to the cap. */
    fun trimToCap() {
        if (resolved.size <= MAX_ENTRIES) return
        val trimmed = trimStringCache(resolved.toMap(), MAX_ENTRIES)
        val drop = resolved.keys.filter { it !in trimmed }
        drop.forEach { resolved.remove(it) }
    }

    @Volatile var persist: ((Map<String, String>) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(4)
    private val inFlight = java.util.Collections.synchronizedSet(HashSet<String>())

    @Volatile private var persistJob: Job? = null

    /** Coalesce persists: one whole-map DataStore write per burst. */
    private fun schedulePersist() {
        persistJob?.cancel()
        persistJob = scope.launch {
            delay(2_000)
            persist?.invoke(trimStringCache(resolved.toMap(), MAX_ENTRIES))
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.26 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    /**
     * Identity-aware art cache (v1.2.260): canonical id is part
     * of the key and the generation bumped art3 -> art4, so art
     * fetched under a title-only identity (Harry Potter movie
     * poster cached for the HBO series page) can never be reused
     * for a different canonical identity sharing the name.
     */
    fun cacheKey(item: StreamItem): String {
        val cid = item.canonicalId.trim().lowercase()
            .takeIf { CanonicalId.isValid(it) }
        return if (cid != null) {
            "art4|${item.type}|cid|$cid|" +
                (CatalogQuery.yearOf(item)?.toString() ?: "")
        } else {
            "art4|" + ImdbRatings.cacheKey(item)
        }
    }

    fun loadCached(cached: Map<String, String>) {
        // Trim BEFORE merging so an oversized legacy persisted map
        // never lands in memory whole.
        // Drop every pre-art4 entry: title-only keys may hold
        // wrong-identity art (franchise movie poster on a series).
        val incoming = trimStringCache(
            cached.filterKeys { it.startsWith("art4|") },
            MAX_ENTRIES,
        ).filterKeys { it !in resolved }
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot { resolved.putAll(incoming) }
        trimToCap()
    }

    fun artFor(item: StreamItem): Art =
        selectCachedArt(resolved, item)

    /**
     * Cache-first lookup. A grid item often has no release year in
     * its catalog row while the detail item does, so the exact keys
     * differ even though detail already fetched the art. When the
     * requested year is unknown, reuse the one cached year variant
     * for that exact type+title; if several year variants exist,
     * do not guess between remakes.
     */
    fun selectCachedArt(
        entries: Map<String, String>,
        item: StreamItem,
    ): Art {
        parseArt(entries[cacheKey(item)])?.let { return it }
        // Canonical identity: exact key only. Reusing another
        // year/identity variant is how franchise art leaked in.
        if (CanonicalId.isValid(item.canonicalId)) return Art()
        if (CatalogQuery.yearOf(item) != null) return Art()
        val prefix = "art4|${item.type}|${CatalogQuery.titleKey(item.name)}|"
        val variants = entries.entries.asSequence()
            .filter { it.key.startsWith(prefix) }
            .mapNotNull { parseArt(it.value) }
            .distinct()
            .toList()
        return variants.singleOrNull() ?: Art()
    }

    fun parseArt(raw: String?): Art? {
        if (raw.isNullOrBlank() || raw.startsWith("!")) return null
        val parts = raw.split("\n", limit = 2)
        val art = Art(
            parts.getOrElse(0) { "" },
            parts.getOrElse(1) { "" },
        )
        return art.takeIf {
            it.backdrop.isNotBlank() || it.poster.isNotBlank()
        }
    }

    /** True only when a network resolve can add something: no
     *  usable cached art and no fresh definitive miss. */
    fun needsResolve(
        item: StreamItem,
        today: Long = System.currentTimeMillis() / 86_400_000L,
    ): Boolean = needsResolve(item, artFor(item), today)

    /** Same check with art the caller already resolved, so a
     *  poster card does not scan the cache twice per recompose. */
    fun needsResolve(
        item: StreamItem,
        art: Art,
        today: Long = System.currentTimeMillis() / 86_400_000L,
    ): Boolean {
        if (item.type == ContentType.LIVE) return false
        if (art.poster.isNotBlank() || art.backdrop.isNotBlank()) {
            return false
        }
        val cached = resolved[cacheKey(item)] ?: return true
        if (!cached.startsWith("!")) return true
        val missDay = cached.drop(1).toLongOrNull() ?: return true
        return today - missDay >= 3
    }

    /**
     * Grid/list fallback order: fetched portrait poster first,
     * then any wide art (server backdrop, then fetched backdrop).
     * Failed URLs are skipped so a dead poster advances to wide
     * art instead of leaving initials.
     */
    fun fallbackUrl(
        art: Art,
        serverBackdrop: String = "",
        failedUrls: Set<String> = emptySet(),
    ): String = listOf(art.poster, serverBackdrop, art.backdrop)
        .map { it.trim() }
        .firstOrNull { it.isNotBlank() && it !in failedUrls }
        .orEmpty()

    sealed interface FetchResult {
        data class Found(val art: Art) : FetchResult
        data object Miss : FetchResult
        data object TransientFailure : FetchResult
    }

    /** Only a definitive no-match is cached as a miss. Network,
     *  HTTP and parse failures stay uncached so a later visit can
     *  retry instead of showing initials for 30 days. */
    fun cacheValueFor(result: FetchResult, today: Long): String? =
        when (result) {
            is FetchResult.Found ->
                if (result.art.backdrop.isNotBlank() ||
                    result.art.poster.isNotBlank()
                ) {
                    "${result.art.backdrop}\n${result.art.poster}"
                } else "!$today"
            FetchResult.Miss -> "!$today"
            FetchResult.TransientFailure -> null
        }

    /** Kick off resolution for a displayed title (no-op if known).
     *  Callers compose only visible cards; in-flight keys dedupe
     *  repeats and the semaphore caps concurrency at four. */
    fun resolve(item: StreamItem) {
        if (!needsResolve(item)) return
        val key = cacheKey(item)
        if (!inFlight.add(key)) return
        scope.launch {
            try {
                gate.withPermit {
                    // Another card may have filled the cache while
                    // this request waited for a permit.
                    if (!needsResolve(item)) return@withPermit
                    val result = runCatching { fetchArt(item) }
                        .getOrElse { FetchResult.TransientFailure }
                    val today = System.currentTimeMillis() / 86_400_000L
                    cacheValueFor(result, today)?.let { value ->
                        resolved[key] = value
                        trimToCap()
                        schedulePersist()
                    }
                }
            } finally {
                inFlight.remove(key)
            }
        }
    }

    /**
     * Blocking resolve on the caller's (IO) thread, reusing the
     * exact visible-card chain, for the Canonical Art Record
     * shadow resolver (batch 1). Does not touch the 600-entry
     * cache or its persist: the record store is its own home.
     * Transient failures stay TransientFailure, never a miss.
     */
    fun resolveBlocking(item: StreamItem): FetchResult =
        runCatching { fetchArt(item) }
            .getOrElse { FetchResult.TransientFailure }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun fetchArt(item: StreamItem): FetchResult {
        val catalogType = if (item.type == ContentType.SERIES) "series" else "movie"
        // Same identity as cast: a provider canonical id beats
        // title search, so poster/backdrop/cast cannot split
        // across franchise/remake entries sharing one name.
        val metaId = CanonicalId.imdbId(item.canonicalId)
            ?: CanonicalId.tmdbMetaId(item.canonicalId)
        if (metaId != null) {
            val root = runCatching {
                val request = Request.Builder()
                    .url(
                        "https://tmdb.elfhosted.com/meta/" +
                            "$catalogType/$metaId.json"
                    )
                    .header("User-Agent", UA)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null
                    else BoundedBody.readString(
                        response.body, BoundedBody.METADATA_BYTES,
                    )?.takeIf { it.isNotBlank() }?.let { body ->
                        JsonUtil.json.parseToJsonElement(body)
                            as? JsonObject
                    }
                }
            }.getOrNull()
            root?.let {
                parseMetaArt(it, catalogType, metaId)
            }?.let { return FetchResult.Found(it) }
        }
        var sawSearch = false
        for (query in searchQueries(item.name)) {
            val request = Request.Builder()
                .url(
                    "https://tmdb.elfhosted.com/catalog/$catalogType/tmdb.top/search=" +
                        enc(query) + ".json"
                )
                .header("User-Agent", UA)
                .build()
            val search = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null
                    else BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES)?.takeIf { it.isNotBlank() }?.let { body ->
                        JsonUtil.json.parseToJsonElement(body) as? JsonObject
                    }
                }
            }.getOrNull() ?: continue
            if (search["metas"] !is JsonArray) continue
            sawSearch = true
            matchArt(
                search, item.name, CatalogQuery.yearOf(item),
                catalogType,
            )?.let {
                return FetchResult.Found(it)
            }
            // Cinemeta fallback for Arabic titles TMDB addon misses.
            fetchCinemetaArt(item, query)?.let { return FetchResult.Found(it) }
        }
        return if (sawSearch) FetchResult.Miss else FetchResult.TransientFailure
    }

    private fun fetchCinemetaArt(item: StreamItem, query: String): Art? {
        val catalogType = if (item.type == ContentType.SERIES) "series" else "movie"
        val request = Request.Builder()
            .url("https://v3-cinemeta.strem.io/catalog/$catalogType/top/search=" + enc(query) + ".json")
            .header("User-Agent", UA).build()
        val search = runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES)?.takeIf { it.isNotBlank() }?.let {
                    JsonUtil.json.parseToJsonElement(it) as? JsonObject
                }
            }
        }.getOrNull() ?: return null
        return matchArt(
            search, item.name, CatalogQuery.yearOf(item),
            catalogType,
        )
    }

    /** Raw Arabic first (TMDB/Cinemeta index Arabic names), then
     *  transliterated key. Strip dub/sub tags in both scripts. */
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

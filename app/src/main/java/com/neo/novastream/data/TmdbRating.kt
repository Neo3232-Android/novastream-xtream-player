package com.neo.novastream.data

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
 * TMDB ratings via the TMDB Stremio addon (free, no key) — the same
 * source already used for cast photos and Featured.
 *
 * Server ratings are useless (Mohammed, v1.2.23), so the dark
 * unlabelled server-rating badge is gone: IMDb (gold, Cinemeta) stays
 * primary, and when IMDb has no match the badge shows the TMDB rating
 * labelled "TMDB". The addon maps TMDB's vote_average into the
 * Stremio `imdbRating` field (verified live: Extraction -> "6.8",
 * its TMDB score), so that field here IS the TMDB rating.
 *
 * Displayed titles only, exact normalized title + year ±1 match,
 * cached persistently incl. misses (30-day retry), 4 concurrent.
 *
 * Low-vote guard (v1.2.118): the addon exposes vote_average but NOT
 * vote_count, so a brand-new title with a single 10 vote shows a
 * fake-looking "TMDB 10.0" (verified live: Fight for My Way 2026,
 * tmdb:340229, 10.0 from exactly 1 vote; no IMDb rating exists).
 * Averages ABOVE 9.5 are treated as low-vote noise and hidden
 * everywhere; exactly 9.5 stays visible because it is a real,
 * heavily-voted score (Breaking Bad is IMDb 9.5, and the TMDB
 * addon returns 9.5 for it too — the v1.2.118 >= 9.5 guard hid
 * its chip entirely, Mohammed's screenshot 2026-12-17). Hidden
 * values cache as a miss and retry later, by which time real
 * votes may have produced a believable average.
 */
object TmdbRatings {

    /** "type|titleKey|year" -> "6.8", or "!epochDay" miss. */
    val resolved = mutableStateMapOf<String, String>()

    @Volatile var persist: ((Map<String, String>) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(4)
    private val inFlight = java.util.Collections.synchronizedSet(HashSet<String>())

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.23 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    fun cacheKey(item: StreamItem): String = ImdbRatings.cacheKey(item)

    fun loadCached(cached: Map<String, String>) {
        for ((k, v) in cached) if (k !in resolved) resolved[k] = v
    }

    /** Cached TMDB rating for an item, null when unknown/miss. */
    fun ratingFor(item: StreamItem): Double? =
        resolved[cacheKey(item)]?.takeUnless { it.startsWith("!") }
            ?.toDoubleOrNull()?.takeIf { plausible(it) }

    /** Cached TMDB rating from a snapshot map (sort/filter paths). */
    fun ratingFromCache(item: StreamItem, cache: Map<String, String>): Double? =
        cache[cacheKey(item)]?.takeUnless { it.startsWith("!") }
            ?.toDoubleOrNull()?.takeIf { plausible(it) }

    /** Believable vote average; > 9.5 means too few votes to trust.
     *  Exactly 9.5 is real (Breaking Bad) and must show. */
    fun plausible(rating: Double): Boolean = rating > 0 && rating <= 9.5

    /** Kick off resolution for a displayed title (no-op if known). */
    fun resolve(item: StreamItem) {
        if (item.type == ContentType.LIVE) return
        val key = cacheKey(item)
        val cached = resolved[key]
        if (cached != null) {
            if (!cached.startsWith("!")) return
            val missDay = cached.drop(1).toLongOrNull() ?: 0L
            val today = System.currentTimeMillis() / 86_400_000L
            if (today - missDay < 30) return
        }
        if (!inFlight.add(key)) return
        scope.launch {
            try {
                gate.withPermit {
                    // Network failure must NOT cache as a 30-day miss
                    // (v1.2.119, same fix as IMDb).
                    val result = runCatching { fetchRating(item) }
                    if (result.isSuccess) {
                        val today = System.currentTimeMillis() / 86_400_000L
                        resolved[key] = result.getOrNull()?.let {
                            "%.1f".format(java.util.Locale.US, it)
                        } ?: "!$today"
                        persist?.invoke(resolved.toMap())
                    }
                }
            } finally {
                inFlight.remove(key)
            }
        }
    }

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

    private fun fetchRating(item: StreamItem): Double? {
        val cleanTitle = CatalogQuery.titleKey(item.name)
            .split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            .ifBlank { item.name.trim() }
        val catalogType = if (item.type == ContentType.SERIES) "series" else "movie"
        val search = getJson(
            "https://tmdb.elfhosted.com/catalog/$catalogType/tmdb.top/search=" +
                enc(cleanTitle) + ".json"
        ) ?: throw java.io.IOException("TMDB addon search failed")
        return matchTmdbRating(search, item.name, CatalogQuery.yearOf(item))
    }

    // ---- Pure matching (unit-tested) ----

    /**
     * TMDB rating of the search meta whose normalized title matches
     * exactly and whose year is within ±1. Exact-title any-year only
     * when the item year is unknown.
     */
    fun matchTmdbRating(search: JsonObject, title: String, year: Int?): Double? {
        val metas = search["metas"] as? JsonArray ?: return null
        val wantedKey = CatalogQuery.titleKey(title)
        // Count exact titles BEFORE the plausibility filter, so a
        // hidden fake 10.0 remake cannot make the other remake look
        // like the unique exact match (Fight for My Way 2017/2026).
        var exactCount = 0
        val candidates = mutableListOf<Pair<Double, Int?>>()
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val name = (meta["name"] as? JsonPrimitive)?.content.orEmpty()
            if (CatalogQuery.titleKey(name) != wantedKey) continue
            exactCount++
            // Addon maps TMDB vote_average into imdbRating.
            val rating = (meta["imdbRating"] as? JsonPrimitive)?.content
                ?.toDoubleOrNull()?.takeIf { plausible(it) } ?: continue
            val releaseYear = ((meta["releaseInfo"] as? JsonPrimitive)?.content
                ?: (meta["year"] as? JsonPrimitive)?.content)
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            candidates.add(rating to releaseYear)
        }
        if (candidates.isEmpty()) return null
        if (year == null) return candidates.first().first
        candidates.firstOrNull { (_, releaseYear) ->
            releaseYear == null || kotlin.math.abs(releaseYear - year) <= 1
        }?.let { return it.first }
        // Wrong server year + single exact title: accept (see IMDb).
        return if (exactCount == 1) candidates.first().first else null
    }
}

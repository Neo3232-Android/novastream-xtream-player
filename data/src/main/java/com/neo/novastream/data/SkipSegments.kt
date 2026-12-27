package com.neo.novastream.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** One intro/credits window in milliseconds. [endMs] null = runs to the end. */
data class SkipSegment(val startMs: Long, val endMs: Long? = null)

/** Intro + credits windows for one episode (either may be missing). */
data class EpisodeSegments(
    val intro: SkipSegment? = null,
    val credits: SkipSegment? = null,
) {
    val isEmpty: Boolean get() = intro == null && credits == null
}

/**
 * Skip Intro / Next Episode timestamps from community databases
 * (verified live 2026-12-09, Breaking Bad S1E1):
 *  1. TheIntroDB  GET https://api.theintrodb.org/v2/media?imdb_id=tt0903747&season=1&episode=1
 *     -> {"intro":[{"start_ms":228674,"end_ms":246134}],
 *         "credits":[{"start_ms":3432904,"end_ms":null}]}
 *  2. IntroDB     GET https://api.introdb.app/segments?imdb_id=tt0903747&season=1&episode=1
 *     -> {"intro":null,"outro":{"start_ms":3431000,"end_ms":3500000},...}
 *
 * Series IMDb ID comes from the existing Cinemeta chain
 * ([ImdbRatings.ensureImdbId]). Timestamps are sanity-checked against
 * the actual episode duration: a different cut on the user's server
 * (credits ending far from the real duration, intro past the end)
 * rejects that segment instead of skipping to the wrong place.
 * Cached persistently per episode incl. misses (7-day retry, since
 * community submissions keep growing). No data = no button.
 */
object SkipSegments {

    /** "imdbId|s|e" -> "introStart,introEnd,creditsStart,creditsEnd,epochDay"
     *  (-1 = absent), or "!epochDay" miss. */
    val resolved = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile var persist: ((Map<String, String>) -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.19 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    fun cacheKey(imdbId: String, season: Int, episode: Int): String =
        "$imdbId|$season|$episode"

    // Audit2 #42: bounded session+persisted cache.
    const val MAX_ENTRIES = 5_000

    fun loadCached(cached: Map<String, String>) {
        for ((k, v) in cached) {
            if (resolved.size >= MAX_ENTRIES) break
            resolved.putIfAbsent(k, v)
        }
    }

    private fun putBounded(key: String, value: String) {
        if (resolved.size >= MAX_ENTRIES && !resolved.containsKey(key)) {
            // Drop an arbitrary eldest chunk; segments refetch.
            resolved.keys.take(MAX_ENTRIES / 10)
                .forEach { resolved.remove(it) }
        }
        resolved[key] = value
    }

    /**
     * Segments for one episode, validated against [durationMs] when
     * known (>0). Null when no database has usable data. Never throws.
     */
    suspend fun fetch(
        imdbId: String,
        season: Int,
        episode: Int,
        durationMs: Long,
    ): EpisodeSegments? {
        if (!imdbId.startsWith("tt") || season < 0 || episode < 0) return null
        val key = cacheKey(imdbId, season, episode)
        val today = System.currentTimeMillis() / 86_400_000L
        resolved[key]?.let { cached ->
            if (cached.startsWith("!")) {
                val missDay = cached.drop(1).toLongOrNull() ?: 0L
                if (today - missDay < 7) return null
            } else {
                decode(cached)?.let { return validate(it, durationMs) }
            }
        }
        val found = withContext(Dispatchers.IO) {
            runCatching { fetchRemote(imdbId, season, episode) }.getOrNull()
        }
        if (found == null || found.isEmpty) {
            putBounded(key, "!$today")
            persist?.invoke(resolved.toMap())
            return null
        }
        putBounded(key, encode(found, today))
        persist?.invoke(resolved.toMap())
        return validate(found, durationMs)
    }

    private fun fetchRemote(imdbId: String, season: Int, episode: Int): EpisodeSegments {
        val primary = getJson(
            "https://api.theintrodb.org/v2/media?imdb_id=$imdbId" +
                "&season=$season&episode=$episode"
        )?.let { parseTheIntroDb(it) }
        if (primary != null && primary.intro != null && primary.credits != null) {
            return primary
        }
        val secondary = getJson(
            "https://api.introdb.app/segments?imdb_id=$imdbId" +
                "&season=$season&episode=$episode"
        )?.let { parseIntroDb(it) }
        return EpisodeSegments(
            intro = primary?.intro ?: secondary?.intro,
            credits = primary?.credits ?: secondary?.credits,
        )
    }

    private fun getJson(url: String): JsonObject? {
        val request = Request.Builder().url(url).header("User-Agent", UA).build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES)?.takeIf { it.isNotBlank() }?.let { body ->
                    JsonUtil.json.parseToJsonElement(body) as? JsonObject
                }
            }
        }.getOrNull()
    }

    // ---- Pure parsers / validation / cache codec (unit-tested) ----

    /** TheIntroDB: intro/credits arrays of {start_ms, end_ms} (either nullable). */
    fun parseTheIntroDb(root: JsonObject): EpisodeSegments = EpisodeSegments(
        intro = firstSegment(root["intro"] as? JsonArray),
        credits = firstSegment(root["credits"] as? JsonArray),
    )

    private fun firstSegment(array: JsonArray?): SkipSegment? {
        val obj = array?.firstOrNull() as? JsonObject ?: return null
        val start = (obj["start_ms"] as? JsonPrimitive)?.longOrNull
        val end = (obj["end_ms"] as? JsonPrimitive)?.longOrNull
        // start_ms null means "from the beginning" for intros.
        return SkipSegment(startMs = start ?: 0L, endMs = end)
    }

    /** IntroDB: intro/outro objects (or null) with start_ms/end_ms. */
    fun parseIntroDb(root: JsonObject): EpisodeSegments {
        fun segment(key: String): SkipSegment? {
            val obj = root[key] as? JsonObject ?: return null
            val start = (obj["start_ms"] as? JsonPrimitive)?.longOrNull ?: return null
            val end = (obj["end_ms"] as? JsonPrimitive)?.longOrNull
            return SkipSegment(startMs = start, endMs = end)
        }
        return EpisodeSegments(intro = segment("intro"), credits = segment("outro"))
    }

    /**
     * Reject segments that cannot belong to this cut of the episode.
     * [durationMs] <= 0 (unknown yet) keeps everything; the player
     * re-validates once the real duration is known.
     */
    fun validate(segments: EpisodeSegments, durationMs: Long): EpisodeSegments? {
        val intro = segments.intro?.takeIf { seg ->
            val end = seg.endMs
            seg.startMs >= 0 && end != null && end > seg.startMs &&
                end - seg.startMs in 3_000..600_000 &&
                seg.startMs <= 1_800_000 &&
                (durationMs <= 0 || end < durationMs)
        }
        val credits = segments.credits?.takeIf { seg ->
            if (seg.startMs <= 0) return@takeIf false
            if (durationMs <= 0) return@takeIf true
            if (seg.startMs >= durationMs) return@takeIf false
            // Credits live in the back half; earlier means wrong episode/cut.
            if (seg.startMs < durationMs / 2) return@takeIf false
            val end = seg.endMs
            // A known credits end far from the real duration = different
            // cut (e.g. server file has minutes more/less). Reject.
            end == null ||
                kotlin.math.abs(end - durationMs) <= maxOf(120_000L, durationMs / 10)
        }
        val result = EpisodeSegments(intro = intro, credits = credits)
        return result.takeUnless { it.isEmpty }
    }

    fun encode(segments: EpisodeSegments, epochDay: Long): String = listOf(
        segments.intro?.startMs ?: -1L,
        segments.intro?.endMs ?: -1L,
        segments.credits?.startMs ?: -1L,
        segments.credits?.endMs ?: -1L,
        epochDay,
    ).joinToString(",")

    fun decode(raw: String): EpisodeSegments? {
        val parts = raw.split(',').map { it.toLongOrNull() ?: return null }
        if (parts.size != 5) return null
        fun segment(start: Long, end: Long): SkipSegment? =
            if (start < 0) null else SkipSegment(start, end.takeIf { it >= 0 })
        val result = EpisodeSegments(
            intro = segment(parts[0], parts[1]),
            credits = segment(parts[2], parts[3]),
        )
        return result.takeUnless { it.isEmpty }
    }
}

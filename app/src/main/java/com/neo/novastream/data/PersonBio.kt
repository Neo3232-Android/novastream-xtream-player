package com.neo.novastream.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Actor/director biography from the free Wikipedia REST summary
 * (same no-key source family as PersonPhoto). One request, only
 * when an actor page opens, off-main, cached in memory per person
 * for the session. Any failure degrades to no bio text — the page
 * never blocks on it.
 */
object PersonBio {

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.10 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    private val cache = BoundedLruCache<String, String>(
        maxEntries = 128,
        maxBytes = 512L * 1024,
        sizeOf = { it.length.toLong() },
    )

    /** Bio extract for [name], "" when unknown/unavailable. */
    suspend fun fetch(name: String): String {
        val clean = name.trim()
        if (clean.isBlank()) return ""
        val key = CatalogQuery.personKey(clean)
        cache.get(key)?.let { return it }
        val bio = withContext(Dispatchers.IO) {
            runCatching {
                val title = URLEncoder.encode(
                    clean.replace(' ', '_'), "UTF-8",
                ).replace("+", "%20")
                val request = Request.Builder()
                    .url(
                        "https://en.wikipedia.org/api/rest_v1/page/" +
                            "summary/$title"
                    )
                    .header("User-Agent", UA)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use ""
                    val body = BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES).orEmpty()
                    parseSummaryExtract(body)
                }
            }.getOrDefault("")
        }
        // Cache misses too (session only) so re-opening the page
        // never re-hammers Wikipedia for a person with no article.
        cache.put(key, bio)
        return bio
    }

    /** Extract text from a REST summary JSON body; disambiguation
     *  pages and non-article types yield "". Pure, unit-tested. */
    internal fun parseSummaryExtract(body: String): String {
        val root = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(body)
                as? JsonObject
        }.getOrNull() ?: return ""
        val type = (root["type"] as? JsonPrimitive)?.content.orEmpty()
        if (type == "disambiguation") return ""
        val extract = (root["extract"] as? JsonPrimitive)
            ?.content?.trim().orEmpty()
        // A real bio is a sentence or more; one-liners are usually
        // the wrong article (a place/object sharing the name).
        return if (extract.length >= 60) extract else ""
    }
}

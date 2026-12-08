package com.neo.novastream.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Actor/director photos from free, no-key sources.
 *
 * Mohammed's Xtream server sends cast NAMES only, so photos come from:
 *  1. Wikipedia REST summary thumbnail (exact title, then search API
 *     fuzzy fallback — handles "Park Shin Hye" -> "Park Shin-hye").
 *  2. Wikidata: entity search -> P18 (image) claim -> Commons thumbnail.
 *
 * Only people actually displayed are fetched, throttled to 3 concurrent
 * requests, off-main, with results (including misses) cached by the
 * caller persistently. Any failure degrades to the initial avatar.
 */
object PersonPhoto {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val gate = Semaphore(3)

    private const val UA = "Streamora/1.2.3 (Android IPTV player)"

    /** Photo URL for [name], or "" when no source has one. Never throws. */
    suspend fun fetchPhotoUrl(name: String): String = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isBlank()) return@withContext ""
        gate.withPermit {
            runCatching { wikipediaSummaryThumb(clean) }.getOrDefault("")
                .ifBlank { runCatching { wikipediaSearchThumb(clean) }.getOrDefault("") }
                .ifBlank { runCatching { wikidataThumb(clean) }.getOrDefault("") }
        }
    }

    private fun getJson(url: String): JsonObject? {
        val request = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty()
            if (body.isBlank()) return null
            return runCatching {
                JsonUtil.json.parseToJsonElement(body) as? JsonObject
            }.getOrNull()
        }
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun wikipediaSummaryThumb(title: String): String {
        val root = getJson(
            "https://en.wikipedia.org/api/rest_v1/page/summary/" + enc(title.replace(' ', '_'))
        ) ?: return ""
        return parseSummaryThumb(root)
    }

    private fun wikipediaSearchThumb(name: String): String {
        val root = getJson(
            "https://en.wikipedia.org/w/api.php?action=query&list=search" +
                "&srsearch=" + enc("$name actor") +
                "&format=json&srlimit=5"
        ) ?: return ""
        val title = parseSearchTitle(root, name) ?: return ""
        if (CatalogQuery.personKey(title) == CatalogQuery.personKey(name)) {
            return wikipediaSummaryThumb(title)
        }
        // Only accept a search hit that plausibly is the same person.
        return if (CatalogQuery.personMatches(name, title)) {
            wikipediaSummaryThumb(title)
        } else ""
    }

    private fun wikidataThumb(name: String): String {
        val search = getJson(
            "https://www.wikidata.org/w/api.php?action=wbsearchentities" +
                "&search=" + enc(name) + "&language=en&format=json&limit=3"
        ) ?: return ""
        val qid = parseWikidataQid(search, name) ?: return ""
        val entity = getJson(
            "https://www.wikidata.org/wiki/Special:EntityData/$qid.json"
        ) ?: return ""
        val file = parseWikidataImageFile(entity, qid) ?: return ""
        return "https://commons.wikimedia.org/wiki/Special:FilePath/" +
            enc(file) + "?width=400"
    }

    // ---- Pure parsers (unit-tested with real API fixtures) ----

    internal fun parseSummaryThumb(root: JsonObject): String {
        val thumb = (root["thumbnail"] as? JsonObject)
            ?.get("source")?.let { (it as? JsonPrimitive)?.content }.orEmpty()
        if (thumb.isNotBlank()) return thumb
        return (root["originalimage"] as? JsonObject)
            ?.get("source")?.let { (it as? JsonPrimitive)?.content }.orEmpty()
    }

    internal fun parseSearchTitle(root: JsonObject, name: String): String? {
        val results = ((root["query"] as? JsonObject)?.get("search") as? JsonArray)
            ?: return null
        val titles = results.mapNotNull { el ->
            ((el as? JsonObject)?.get("title") as? JsonPrimitive)?.content
        }
        return titles.firstOrNull { CatalogQuery.personMatches(name, it) }
            ?: titles.firstOrNull()
    }

    internal fun parseWikidataQid(root: JsonObject, name: String): String? {
        val results = root["search"] as? JsonArray ?: return null
        for (el in results) {
            val obj = el as? JsonObject ?: continue
            val label = (obj["label"] as? JsonPrimitive)?.content.orEmpty()
            val id = (obj["id"] as? JsonPrimitive)?.content.orEmpty()
            if (id.isNotBlank() && CatalogQuery.personMatches(name, label)) return id
        }
        return null
    }

    internal fun parseWikidataImageFile(root: JsonObject, qid: String): String? {
        val entity = ((root["entities"] as? JsonObject)?.get(qid) as? JsonObject)
            ?: return null
        val claims = (entity["claims"] as? JsonObject)?.get("P18") as? JsonArray
            ?: return null
        val first = claims.firstOrNull() as? JsonObject ?: return null
        val value = (((first["mainsnak"] as? JsonObject)
            ?.get("datavalue") as? JsonObject)?.get("value") as? JsonPrimitive)
            ?.content
        return value?.takeIf { it.isNotBlank() }
    }
}

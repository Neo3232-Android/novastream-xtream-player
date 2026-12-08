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
 * Actor/director photos + full filmography from free, no-key sources.
 *
 * Mohammed's Xtream server sends cast NAMES only, and its local cast
 * metadata covers just a couple of titles per actor (Chris Evans showed
 * 2). So, Wikidata-first:
 *  1. Resolve the person via wbsearchentities, preferring descriptions
 *     containing actor/actress/director/filmmaker. (Wikipedia-first
 *     failed for Chris Evans: the REST summary is a disambiguation page
 *     with no thumbnail, while Wikidata Q178348 has a P18 image.)
 *  2. Photo = P18 claim -> Commons Special:FilePath width=400.
 *     Fallback: Wikipedia REST summary / search thumbnails.
 *  3. Filmography = SPARQL reverse cast-member (P161) + director (P57)
 *     for the resolved QID, titles from the enwiki sitelink when the
 *     label is a raw QID (e.g. Q182218 = The Avengers).
 *
 * Only people actually displayed are fetched, throttled, off-main, with
 * results cached by the caller persistently. Any failure degrades to
 * the initial avatar / local cast index.
 */
object PersonPhoto {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val gate = Semaphore(3)

    // Wikimedia asks API clients to identify themselves descriptively.
    private const val UA =
        "Streamora/1.2.5 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/novastream-xtream-player)"

    /** Resolved Wikidata identity for a person name. */
    data class PersonIdentity(val qid: String, val photoUrl: String)

    /** Photo URL for [name], or "" when no source has one. Never throws. */
    suspend fun fetchPhotoUrl(name: String): String = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isBlank()) return@withContext ""
        gate.withPermit {
            runCatching { wikidataIdentity(clean)?.photoUrl.orEmpty() }
                .getOrDefault("")
                .ifBlank { runCatching { wikipediaSummaryThumb(clean) }.getOrDefault("") }
                .ifBlank { runCatching { wikipediaSearchThumb(clean) }.getOrDefault("") }
        }
    }

    /**
     * Full external filmography for [name] (title + year per credit),
     * plus the resolved QID. Empty list when unresolved/offline.
     * Never throws.
     */
    suspend fun fetchFilmography(name: String): FilmographyCacheEntry =
        withContext(Dispatchers.IO) {
            val clean = name.trim()
            if (clean.isBlank()) return@withContext FilmographyCacheEntry()
            gate.withPermit {
                runCatching {
                    val qid = resolveQid(clean)
                        ?: return@runCatching FilmographyCacheEntry()
                    val entries = sparqlFilmography(qid)
                    FilmographyCacheEntry(
                        qid = qid,
                        fetchedAt = System.currentTimeMillis(),
                        entries = entries,
                    )
                }.getOrDefault(FilmographyCacheEntry())
            }
        }

    private fun getJson(url: String, accept: String? = null): JsonObject? {
        val builder = Request.Builder().url(url).header("User-Agent", UA)
        if (accept != null) builder.header("Accept", accept)
        client.newCall(builder.build()).execute().use { response ->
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

    /** wbsearchentities -> best QID for a film person, or null. */
    private fun resolveQid(name: String): String? {
        val search = getJson(
            "https://www.wikidata.org/w/api.php?action=wbsearchentities" +
                "&search=" + enc(name) + "&language=en&format=json&limit=5"
        ) ?: return null
        return parseWikidataQid(search, name)
    }

    private fun wikidataIdentity(name: String): PersonIdentity? {
        val qid = resolveQid(name) ?: return null
        val entity = getJson(
            "https://www.wikidata.org/wiki/Special:EntityData/$qid.json"
        ) ?: return PersonIdentity(qid, "")
        val file = parseWikidataImageFile(entity, qid)
        val photo = if (file.isNullOrBlank()) "" else
            "https://commons.wikimedia.org/wiki/Special:FilePath/" +
                enc(file) + "?width=400"
        return PersonIdentity(qid, photo)
    }

    private fun sparqlFilmography(qid: String): List<FilmographyEntry> {
        // MIN(year) + GROUP BY collapses duplicate P577 release dates;
        // the enwiki sitelink gives a real title when the label is a QID.
        val query = """
            SELECT ?film ?filmLabel (MIN(YEAR(?date)) AS ?year) ?article WHERE {
              { ?film wdt:P161 wd:$qid } UNION { ?film wdt:P57 wd:$qid }
              OPTIONAL { ?film wdt:P577 ?date }
              OPTIONAL { ?article schema:about ?film;
                                   schema:isPartOf <https://en.wikipedia.org/> }
              SERVICE wikibase:label { bd:serviceParam wikibase:language "en" }
            } GROUP BY ?film ?filmLabel ?article LIMIT 300
        """.trimIndent()
        val root = getJson(
            "https://query.wikidata.org/sparql?format=json&query=" + enc(query),
            accept = "application/sparql-results+json",
        ) ?: return emptyList()
        return parseSparqlFilmography(root)
    }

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
        return if (CatalogQuery.personMatches(name, title)) {
            wikipediaSummaryThumb(title)
        } else ""
    }

    // ---- Pure parsers (unit-tested with real API fixtures) ----

    internal fun parseSummaryThumb(root: JsonObject): String {
        // Disambiguation pages (e.g. "Chris Evans") have no thumbnail;
        // never treat them as the person.
        val type = (root["type"] as? JsonPrimitive)?.content.orEmpty()
        if (type == "disambiguation") return ""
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

    private val filmPersonWords = listOf(
        "actor", "actress", "director", "filmmaker", "film producer",
        "screenwriter", "voice actor",
    )

    /**
     * Best QID from wbsearchentities: name must match (fuzzy), and
     * film-people descriptions win — "Chris Evans" the American actor
     * (Q178348) over the author/politician of the same name.
     */
    internal fun parseWikidataQid(root: JsonObject, name: String): String? {
        val results = root["search"] as? JsonArray ?: return null
        var fallback: String? = null
        for (el in results) {
            val obj = el as? JsonObject ?: continue
            val label = (obj["label"] as? JsonPrimitive)?.content.orEmpty()
            val id = (obj["id"] as? JsonPrimitive)?.content.orEmpty()
            val description = (obj["description"] as? JsonPrimitive)
                ?.content.orEmpty().lowercase()
            if (id.isBlank() || !CatalogQuery.personMatches(name, label)) continue
            if (filmPersonWords.any { it in description }) return id
            if (fallback == null) fallback = id
        }
        return fallback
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

    private val qidLabelRegex = Regex("""Q\d+""")

    /** "https://en.wikipedia.org/wiki/The_Avengers_(2012_film)" -> "The Avengers". */
    internal fun sitelinkTitle(articleUrl: String): String {
        val slug = articleUrl.substringAfter("/wiki/", "")
        if (slug.isBlank()) return ""
        val decoded = runCatching {
            java.net.URLDecoder.decode(slug, "UTF-8")
        }.getOrDefault(slug)
        return decoded.replace('_', ' ')
            .replace(Regex("""\s*\([^)]*\)\s*$"""), "")
            .trim()
    }

    /**
     * SPARQL results -> filmography entries. Label wins unless it is a
     * raw QID, then the enwiki sitelink title is used. Poster entities
     * and duplicates are dropped.
     */
    internal fun parseSparqlFilmography(root: JsonObject): List<FilmographyEntry> {
        val bindings = ((root["results"] as? JsonObject)
            ?.get("bindings") as? JsonArray) ?: return emptyList()
        val byTitleKey = LinkedHashMap<String, FilmographyEntry>()
        for (el in bindings) {
            val row = el as? JsonObject ?: continue
            fun value(key: String): String =
                ((row[key] as? JsonObject)?.get("value") as? JsonPrimitive)
                    ?.content.orEmpty()
            val filmUrl = value("film")
            val qid = filmUrl.substringAfterLast('/').takeIf {
                it.matches(qidLabelRegex)
            }.orEmpty()
            val label = value("filmLabel")
            val article = value("article")
            val title = when {
                label.isNotBlank() && !label.matches(qidLabelRegex) -> label
                article.isNotBlank() -> sitelinkTitle(article)
                else -> ""
            }.trim()
            if (title.isBlank()) continue
            // Poster/artwork entities credited to the actor are not titles.
            if (title.lowercase().endsWith("poster")) continue
            val year = value("year").toIntOrNull()
            val key = CatalogQuery.titleKey(title) + "|" + (year?.toString() ?: "")
            val existing = byTitleKey[key]
            if (existing == null || (existing.year == null && year != null)) {
                byTitleKey[key] = FilmographyEntry(title = title, year = year, qid = qid)
            }
        }
        return byTitleKey.values.sortedWith(
            compareByDescending<FilmographyEntry> { it.year ?: 0 }
                .thenBy { it.title.lowercase() }
        )
    }
}

package com.neo.novastream.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Real franchise membership from Wikidata (v1.2.145).
 *
 * The old Franchise row GUESSED membership from title words and
 * cast surnames; every tune traded false positives (King &
 * Conqueror / New Girl in Fast X, from surname collisions with
 * the pooled Fast ensemble) against missing titles. Membership
 * is a fact in a database instead: each film/series entity can
 * carry P179 "part of the series", queried here by the IMDb ID
 * the app already resolves via Cinemeta.
 *
 * Route (Wikidata Action API, free, no key — deliberately NOT
 * the SPARQL endpoint, which rate-limits hard):
 *  1. search haswbstatement:P345=<imdbId> -> seed entity
 *     (verified: its P345 claim really is this IMDb ID);
 *  2. seed P179 -> series id(s). Gap fills when P179 is absent
 *     (Hobbs & Shaw): series whose P527 "has part" contains the
 *     seed, else the P155/P156 neighbour's P179 (Hobbs follows
 *     The Fate of the Furious);
 *  3. members = search haswbstatement:P179=<series> plus the
 *     series entity's own P527 parts, each verified to really
 *     carry the P179 claim (search index can be stale);
 *  4. a title in several series (Avengers: Endgame is in the
 *     MCU, the Avengers films, a phase and a saga) uses the
 *     SMALLEST series — the actual franchise, not the universe.
 *
 * Member titles come from the English label, English aliases,
 * P1476 title claims and the enwiki sitelink (labels are often
 * missing where P1476/sitelink exist — Fast & Furious 6, Dune).
 * Years are the modal P577 year (earliest dates can be a
 * premiere a year early). Results cache persistently by IMDb
 * ID (30-day refresh) so reopening paints instantly; a network
 * failure caches nothing and the strict title fallback in
 * [MediumLater.franchiseTitles] still runs.
 */
object WikidataFranchise {

    @Serializable
    data class Member(
        val titles: List<String> = emptyList(),
        val year: Int? = null,
        val years: List<Int> = emptyList(),
        val imdbId: String = "",
    )

    /** imdbId -> "epochDay\n<members JSON>". */
    val resolved = java.util.Collections.synchronizedMap(
        LinkedHashMap<String, String>(),
    )

    @Volatile var persist: ((Map<String, String>) -> Unit)? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.145 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    private const val API = "https://www.wikidata.org/w/api.php"

    fun loadCached(cached: Map<String, String>) {
        synchronized(resolved) {
            for ((k, v) in cached) if (k !in resolved) resolved[k] = v
        }
    }

    /** Cached members for [imdbId], null when unknown/stale. An
     *  empty list is a real answer (standalone title). */
    fun cachedMembers(imdbId: String): List<Member>? {
        val raw = synchronized(resolved) { resolved[imdbId] } ?: return null
        val day = raw.substringBefore('\n').toLongOrNull() ?: return null
        val today = System.currentTimeMillis() / 86_400_000L
        if (today - day >= 30) return null
        return decodeMembers(raw.substringAfter('\n', ""))
    }

    fun encodeMembers(members: List<Member>, epochDay: Long): String =
        epochDay.toString() + "\n" + JsonUtil.json.encodeToString(
            ListSerializer(Member.serializer()), members,
        )

    fun decodeMembers(raw: String): List<Member>? = runCatching {
        JsonUtil.json.decodeFromString(
            ListSerializer(Member.serializer()), raw,
        )
    }.getOrNull()

    /**
     * Members of the franchise [imdbId] belongs to, or null when
     * the lookup could not run (offline / HTTP failure — nothing
     * is cached then). Empty list = Wikidata knows the title and
     * it belongs to no series. Never throws.
     */
    suspend fun membersFor(
        imdbId: String,
        shouldContinue: () -> Boolean = { true },
    ): List<Member>? {
        if (!imdbId.startsWith("tt")) return null
        cachedMembers(imdbId)?.let { return it }
        val members = withContext(Dispatchers.IO) {
            runCatching {
                fetchMembers(imdbId, shouldContinue)
            }.getOrNull()
        } ?: return null
        val today = System.currentTimeMillis() / 86_400_000L
        val snapshot = synchronized(resolved) {
            resolved[imdbId] = encodeMembers(members, today)
            // Bounded: franchise lookups are per detail open.
            while (resolved.size > 2000) {
                resolved.remove(resolved.keys.first())
            }
            resolved.toMap()
        }
        persist?.invoke(snapshot)
        return members
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun getJson(
        url: String,
        shouldContinue: () -> Boolean,
    ): JsonObject? {
        if (!shouldContinue()) return null
        val request = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES)
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        JsonUtil.json.parseToJsonElement(it)
                            as? JsonObject
                    }
            }
        }.getOrNull()
    }

    private fun searchIds(
        statement: String,
        shouldContinue: () -> Boolean,
    ): List<String>? {
        val root = getJson(
            "$API?action=query&list=search&format=json" +
                "&srlimit=500&srsearch=" + enc(statement),
            shouldContinue,
        ) ?: return null
        return parseSearchIds(root)
    }

    private fun entities(
        ids: List<String>,
        shouldContinue: () -> Boolean,
    ): Map<String, JsonObject>? {
        if (ids.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, JsonObject>()
        for (chunk in ids.distinct().chunked(50)) {
            val root = getJson(
                "$API?action=wbgetentities&format=json" +
                    "&props=labels|aliases|claims|sitelinks" +
                    "&languages=en&sitefilter=enwiki&ids=" +
                    enc(chunk.joinToString("|")),
                shouldContinue,
            ) ?: return null
            out += parseEntities(root)
        }
        return out
    }

    private fun fetchMembers(
        imdbId: String,
        shouldContinue: () -> Boolean,
    ): List<Member>? {
        val seedIds = searchIds("haswbstatement:P345=$imdbId", shouldContinue)
            ?: return null
        if (seedIds.isEmpty()) return emptyList()
        val seeds = entities(seedIds, shouldContinue) ?: return null
        // Only entities whose P345 claim really is this IMDb ID
        // (search can also surface e.g. an "Encore" re-release).
        val seedEntities = seeds.filterValues { entity ->
            imdbId in claimStrings(entity, "P345")
        }
        if (seedEntities.isEmpty()) return emptyList()

        var seriesIds = seedEntities.values
            .flatMap { claimIds(it, "P179") }.distinct()
        if (seriesIds.isEmpty()) {
            // Gap fill 1: a series listing the seed as a part.
            val viaParts = ArrayList<String>()
            for (seedId in seedEntities.keys) {
                val found = searchIds("haswbstatement:P527=$seedId", shouldContinue)
                    ?: return null
                viaParts += found
            }
            seriesIds = viaParts.distinct()
        }
        if (seriesIds.isEmpty()) {
            // Gap fill 2: predecessor/successor (P155/P156) that
            // does carry P179 — Hobbs & Shaw follows Fate.
            val neighbourIds = seedEntities.values
                .flatMap { claimIds(it, "P155") + claimIds(it, "P156") }
                .distinct()
            val neighbours = entities(neighbourIds, shouldContinue) ?: return null
            seriesIds = neighbours.values
                .flatMap { claimIds(it, "P179") }.distinct()
        }
        if (seriesIds.isEmpty()) return emptyList()

        // Members per series; smallest series wins (Avengers
        // films, not the whole MCU).
        var best: List<Member>? = null
        for (seriesId in seriesIds) {
            val memberIds = searchIds("haswbstatement:P179=$seriesId", shouldContinue)
                ?: return null
            val seriesEntity = entities(listOf(seriesId), shouldContinue)
                ?: return null
            val partIds = seriesEntity[seriesId]
                ?.let { claimIds(it, "P527") }.orEmpty()
            val allIds = (memberIds + partIds).distinct()
            if (allIds.isEmpty()) continue
            val memberEntities = entities(allIds, shouldContinue) ?: return null
            val members = allIds.mapNotNull { id ->
                val entity = memberEntities[id] ?: return@mapNotNull null
                // Verify membership on the entity itself; P527
                // parts are trusted from the series side.
                if (id !in partIds &&
                    seriesId !in claimIds(entity, "P179")
                ) {
                    return@mapNotNull null
                }
                memberOf(entity)
            }.filter { it.titles.isNotEmpty() || it.imdbId.isNotBlank() }
            if (members.size >= 2 &&
                (best == null || members.size < best.size)
            ) {
                best = members
            }
        }
        return best ?: emptyList()
    }

    // ---- Pure parsers (unit-tested) ----

    fun parseSearchIds(root: JsonObject): List<String> {
        val search = (root["query"] as? JsonObject)
            ?.get("search") as? JsonArray ?: return emptyList()
        return search.mapNotNull {
            ((it as? JsonObject)?.get("title") as? JsonPrimitive)
                ?.content?.takeIf { id -> id.startsWith("Q") }
        }
    }

    fun parseEntities(root: JsonObject): Map<String, JsonObject> {
        val entities = root["entities"] as? JsonObject
            ?: return emptyMap()
        return entities.mapNotNull { (id, value) ->
            (value as? JsonObject)?.let { id to it }
        }.toMap()
    }

    /** Entity-id claim values (P179 series, P527 parts, …). */
    fun claimIds(entity: JsonObject, property: String): List<String> =
        claims(entity, property).mapNotNull { value ->
            ((value as? JsonObject)?.get("id") as? JsonPrimitive)
                ?.content
        }

    /** String claim values (P345 IMDb ID). */
    fun claimStrings(entity: JsonObject, property: String): List<String> =
        claims(entity, property).mapNotNull {
            (it as? JsonPrimitive)?.content
        }

    private fun claims(entity: JsonObject, property: String): List<*> {
        val arr = (entity["claims"] as? JsonObject)
            ?.get(property) as? JsonArray ?: return emptyList<Any>()
        return arr.mapNotNull { claim ->
            ((claim as? JsonObject)?.get("mainsnak") as? JsonObject)
                ?.get("datavalue")?.let {
                    (it as? JsonObject)?.get("value")
                }
        }
    }

    /** One member entity -> titles + year(s) + IMDb ID. */
    fun memberOf(entity: JsonObject): Member {
        val titles = LinkedHashSet<String>()
        ((entity["labels"] as? JsonObject)?.get("en") as? JsonObject)
            ?.get("value")?.let {
                (it as? JsonPrimitive)?.content
                    ?.takeIf { t -> t.isNotBlank() }
                    ?.let(titles::add)
            }
        ((entity["aliases"] as? JsonObject)?.get("en") as? JsonArray)
            ?.forEach { alias ->
                ((alias as? JsonObject)?.get("value") as? JsonPrimitive)
                    ?.content?.takeIf { it.isNotBlank() }
                    ?.let(titles::add)
            }
        // P1476 title claims (English only): present where the
        // English label is missing (Fast & Furious 6, Dune).
        for (value in claims(entity, "P1476")) {
            val obj = value as? JsonObject ?: continue
            val language = (obj["language"] as? JsonPrimitive)?.content
            if (language != null && language != "en") continue
            (obj["text"] as? JsonPrimitive)?.content
                ?.takeIf { it.isNotBlank() }?.let(titles::add)
        }
        // enwiki sitelink, minus "(2021 film)" disambiguation.
        ((entity["sitelinks"] as? JsonObject)?.get("enwiki")
            as? JsonObject)?.get("title")
            ?.let { (it as? JsonPrimitive)?.content }
            ?.replace(Regex("""\s*\([^)]*\)\s*$"""), "")
            ?.takeIf { it.isNotBlank() }?.let(titles::add)

        val years = claims(entity, "P577").mapNotNull { value ->
            ((value as? JsonObject)?.get("time") as? JsonPrimitive)
                ?.content?.let { time ->
                    Regex("""^[+-]?(\d{4})""").find(time)
                        ?.groupValues?.get(1)?.toIntOrNull()
                }
        }.filter { it in 1880..2100 }
        // Modal year: earliest P577 can be a premiere a year
        // before release (Dune: Part Two, The Avengers).
        val year = years.groupingBy { it }.eachCount()
            .entries.maxWithOrNull(
                compareBy<Map.Entry<Int, Int>> { it.value }
                    .thenBy { it.key },
            )?.key
        return Member(
            titles = titles.toList(),
            year = year,
            years = years.distinct().sorted(),
            imdbId = claimStrings(entity, "P345")
                .firstOrNull { it.startsWith("tt") }.orEmpty(),
        )
    }
}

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
 * misses (30-day retry), 4 concurrent, displayed titles only.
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

    fun cacheKey(item: StreamItem): String = ImdbRatings.cacheKey(item)

    fun loadCached(cached: Map<String, String>) {
        // Trim BEFORE merging so an oversized legacy persisted map
        // never lands in memory whole.
        for ((k, v) in trimStringCache(cached, MAX_ENTRIES)) {
            if (k !in resolved) resolved[k] = v
        }
        trimToCap()
    }

    fun artFor(item: StreamItem): Art {
        val raw = resolved[cacheKey(item)] ?: return Art()
        if (raw.startsWith("!")) return Art()
        val parts = raw.split("\n", limit = 2)
        return Art(parts.getOrElse(0) { "" }, parts.getOrElse(1) { "" })
    }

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
                    val found = runCatching { fetchArt(item) }.getOrNull()
                    val today = System.currentTimeMillis() / 86_400_000L
                    resolved[key] = if (found != null &&
                        (found.backdrop.isNotBlank() || found.poster.isNotBlank())
                    ) {
                        "${found.backdrop}\n${found.poster}"
                    } else "!$today"
                    trimToCap()
                    schedulePersist()
                }
            } finally {
                inFlight.remove(key)
            }
        }
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun fetchArt(item: StreamItem): Art? {
        val cleanTitle = CatalogQuery.titleKey(item.name)
            .split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            .ifBlank { item.name.trim() }
        val catalogType = if (item.type == ContentType.SERIES) "series" else "movie"
        val request = Request.Builder()
            .url(
                "https://tmdb.elfhosted.com/catalog/$catalogType/tmdb.top/search=" +
                    enc(cleanTitle) + ".json"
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
        }.getOrNull() ?: return null
        return matchArt(search, item.name, CatalogQuery.yearOf(item))
    }

    // ---- Pure matching (unit-tested) ----

    /** TMDB originals are huge; w1280 is plenty for a phone hero. */
    fun downscale(url: String): String =
        url.replace("image.tmdb.org/t/p/original/", "image.tmdb.org/t/p/w1280/")

    fun matchArt(search: JsonObject, title: String, year: Int?): Art? {
        val metas = search["metas"] as? JsonArray ?: return null
        val wantedKey = CatalogQuery.titleKey(title)
        var exactAnyYear: Art? = null
        for (el in metas) {
            val meta = el as? JsonObject ?: continue
            val name = (meta["name"] as? JsonPrimitive)?.content.orEmpty()
            if (CatalogQuery.titleKey(name) != wantedKey) continue
            val art = Art(
                backdrop = downscale(
                    (meta["background"] as? JsonPrimitive)?.content.orEmpty()
                ),
                poster = (meta["poster"] as? JsonPrimitive)?.content.orEmpty(),
            )
            if (art.backdrop.isBlank() && art.poster.isBlank()) continue
            val releaseYear = ((meta["releaseInfo"] as? JsonPrimitive)?.content
                ?: (meta["year"] as? JsonPrimitive)?.content)
                ?.let { Regex("""(19|20)\d{2}""").find(it)?.value?.toIntOrNull() }
            if (year == null || releaseYear == null) {
                if (exactAnyYear == null) exactAnyYear = art
                if (year == null) return art
            } else if (kotlin.math.abs(releaseYear - year) <= 1) {
                return art
            }
        }
        return if (year == null) exactAnyYear else null
    }
}

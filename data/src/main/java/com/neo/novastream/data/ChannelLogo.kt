package com.neo.novastream.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Channel logo resolver: server icon first (handled by UI on error),
 * then iptv-org's public dataset (channels.json + logos.json, cached
 * weekly on disk), then Wikidata P154. Resolved URLs are cached per
 * normalized channel name persistently; only displayed channels are
 * resolved, throttled. UI falls back to monogram art — never empty.
 */
object ChannelLogos {

    /** normalized channel name -> logo URL ("" = known miss). */
    val resolved = ShardedSnapshotMap<String>()

    /** Lazy persist signal (audit1 #34): the saver
     *  snapshots [resolved] itself when it writes, instead
     *  of a whole-map copy on every logo resolution. */
    @Volatile var persist: (() -> Unit)? = null

    /** Session bound (audit2 #41), matching Store's cap. */
    const val MAX_ENTRIES = 5_000
    private const val MAX_IN_FLIGHT = 2_000
    @Volatile private var appContext: Context? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(3)
    private val inFlight = java.util.Collections.synchronizedSet(HashSet<String>())

    @Volatile private var index: Map<String, String>? = null
    // Audit2 #41: one loader at a time under a mutex; the
    // old indexLoading flag + 200ms poll let two callers
    // both pass the check and race the index write.
    private val indexMutex = Mutex()

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private const val UA =
        "Streamora/1.2.10 (Android IPTV player; " +
            "https://github.com/Neo3232-Android/streamora-downloads)"

    fun init(context: Context, cached: Map<String, String>) {
        appContext = context.applicationContext
        if (resolved.isEmpty() && cached.isNotEmpty()) {
            resolved.putAll(safeEntries(cached))
            trimToCap()
        }
    }

    fun loadCached(cached: Map<String, String>) {
        val incoming = safeEntries(cached)
            .filterKeys { it !in resolved }
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot { resolved.putAll(incoming) }
        trimToCap()
    }

    /** Persisted logos re-validated on load (audit1 #33):
     *  a credentialed/private URL cached by an older build
     *  becomes a miss instead of painting again. */
    private fun safeEntries(
        cached: Map<String, String>,
    ): Map<String, String> = cached.mapValues { (_, url) ->
        if (url.isBlank()) "" else ArtUrlSafety.safeArtUrl(url)
    }

    private fun trimToCap() {
        if (resolved.size <= MAX_ENTRIES) return
        // Misses (blank) evict before found logos.
        val evict = resolved.entries
            .sortedBy { if (it.value.isBlank()) 0 else 1 }
            .take(resolved.size - (MAX_ENTRIES - 500))
            .map { it.key }
        androidx.compose.runtime.snapshots.Snapshot
            .withMutableSnapshot {
                evict.forEach { resolved.remove(it) }
            }
    }

    /** Cached logo for a channel name, "" when unknown/miss. */
    fun logoFor(channelName: String): String =
        resolved[normalizeChannelName(channelName)].orEmpty()

    /** Kick off resolution for a displayed channel (no-op if known). */
    fun resolve(channelName: String) {
        val key = normalizeChannelName(channelName)
        if (key.isBlank() || key in resolved) return
        if (inFlight.size >= MAX_IN_FLIGHT) return
        if (!inFlight.add(key)) return
        scope.launch {
            try {
                gate.withPermit {
                    val url = ArtUrlSafety.safeArtUrl(
                        runCatching { lookup(channelName, key) }
                            .getOrDefault(""),
                    )
                    resolved[key] = url
                    trimToCap()
                    persist?.invoke()
                }
            } finally {
                inFlight.remove(key)
            }
        }
    }

    private suspend fun lookup(channelName: String, key: String): String {
        ensureIndex()
        index?.let { idx ->
            matchLogo(key, idx)?.let { return it }
        }
        return wikidataLogo(channelName)
    }

    /** Download/cache the iptv-org dataset index (weekly refresh). */
    private suspend fun ensureIndex() {
        if (index != null) return
        indexMutex.withLock {
            if (index != null) return
            withContext(Dispatchers.IO) {
                val ctx = appContext ?: return@withContext
                val file = File(ctx.filesDir, "iptv_org_logo_index.json")
                val fresh = file.exists() &&
                    System.currentTimeMillis() - file.lastModified() < 7L * 86_400_000L
                if (fresh) {
                    val loaded = runCatching {
                        JsonUtil.json.decodeFromString(
                            kotlinx.serialization.builtins.MapSerializer(
                                kotlinx.serialization.serializer<String>(),
                                kotlinx.serialization.serializer<String>(),
                            ), file.readText(),
                        )
                    }.getOrNull()
                    if (!loaded.isNullOrEmpty()) {
                        index = loaded
                        return@withContext
                    }
                }
                val channels = getText("https://iptv-org.github.io/api/channels.json")
                val logos = getText("https://iptv-org.github.io/api/logos.json")
                if (channels != null && logos != null) {
                    val built = buildLogoIndex(channels, logos)
                    if (built.isNotEmpty()) {
                        index = built
                        // Atomic publish (audit2 #41): a
                        // kill mid-write must not leave a
                        // truncated index the next launch
                        // parses as empty.
                        runCatching {
                            val tmp = File(
                                file.parentFile,
                                file.name + ".tmp",
                            )
                            tmp.writeText(
                                JsonUtil.json.encodeToString(
                                    kotlinx.serialization.builtins.MapSerializer(
                                        kotlinx.serialization.serializer<String>(),
                                        kotlinx.serialization.serializer<String>(),
                                    ), built,
                                )
                            )
                            if (!tmp.renameTo(file)) {
                                tmp.copyTo(file, overwrite = true)
                                tmp.delete()
                            }
                        }
                    }
                }
                // Stale cache beats nothing when offline.
                if (index == null && file.exists()) {
                    index = runCatching {
                        JsonUtil.json.decodeFromString(
                            kotlinx.serialization.builtins.MapSerializer(
                                kotlinx.serialization.serializer<String>(),
                                kotlinx.serialization.serializer<String>(),
                            ), file.readText(),
                        )
                    }.getOrNull()
                }
            }
        }
    }

    private fun getText(url: String): String? {
        val request = Request.Builder().url(url).header("User-Agent", UA).build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null
                else BoundedBody.readString(response.body, BoundedBody.METADATA_BYTES)?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** Wikidata P154 (logo image) fallback. */
    private fun wikidataLogo(channelName: String): String {
        val clean = channelName
            .replace(Regex("""[\[\(][^\]\)]*[\]\)]"""), " ")
            .replace(Regex("""\b(FHD|HD|4K|HEVC|UHD|SD)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s+"""), " ").trim()
        if (clean.isBlank()) return ""
        val searchBody = getText(
            "https://www.wikidata.org/w/api.php?action=wbsearchentities" +
                "&search=" + enc(clean) + "&language=en&format=json&limit=3"
        ) ?: return ""
        val search = runCatching {
            JsonUtil.json.parseToJsonElement(searchBody) as? JsonObject
        }.getOrNull() ?: return ""
        val results = search["search"] as? JsonArray ?: return ""
        for (el in results) {
            val obj = el as? JsonObject ?: continue
            val label = (obj["label"] as? JsonPrimitive)?.content.orEmpty()
            val qid = (obj["id"] as? JsonPrimitive)?.content.orEmpty()
            if (qid.isBlank()) continue
            if (normalizeChannelName(label) != normalizeChannelName(clean) &&
                !CatalogQuery.personMatches(clean, label)
            ) continue
            val entityBody = getText(
                "https://www.wikidata.org/wiki/Special:EntityData/$qid.json"
            ) ?: continue
            val entity = runCatching {
                JsonUtil.json.parseToJsonElement(entityBody) as? JsonObject
            }.getOrNull() ?: continue
            val file = parseP154(entity, qid)
            if (!file.isNullOrBlank()) {
                return "https://commons.wikimedia.org/wiki/Special:FilePath/" +
                    enc(file) + "?width=400"
            }
        }
        return ""
    }

    fun parseP154(root: JsonObject, qid: String): String? {
        val entity = ((root["entities"] as? JsonObject)?.get(qid) as? JsonObject)
            ?: return null
        val claims = (entity["claims"] as? JsonObject)?.get("P154") as? JsonArray
            ?: return null
        val first = claims.firstOrNull() as? JsonObject ?: return null
        return (((first["mainsnak"] as? JsonObject)
            ?.get("datavalue") as? JsonObject)?.get("value") as? JsonPrimitive)
            ?.content?.takeIf { it.isNotBlank() }
    }

    // ---- Pure normalization / matching (unit-tested) ----

    private val channelTagTokens = setOf(
        "fhd", "hd", "4k", "uhd", "sd", "hevc", "h265", "x265", "1080p",
        "720p", "2160p", "raw", "backup", "vip", "premium", "arabic",
        "english", "dubbed", "multi", "y", "s", "a", "b",
    )

    /**
     * "Bein Sport 1 (Y) FHD" -> "bein sports 1". Strips bracket tags,
     * quality/provider tokens, normalizes beIN/Sport variants.
     */
    private val bracketTagRegex = Regex("""[\[\(][^\]\)]*[\]\)]""")
    private val beInRegex = Regex("""(?i)\bbe\s*in\b""")
    private val sportRegex = Regex("""(?i)\bsport\b""")

    fun normalizeChannelName(raw: String): String {
        var text = raw
            .replace(bracketTagRegex, " ")
            .replace(beInRegex, "bein")
            .replace(sportRegex, "sports")
        val tokens = CatalogQuery.personKey(text)
            .split(' ')
            .filter { it.isNotBlank() && it !in channelTagTokens }
        return tokens.joinToString(" ")
    }

    /**
     * Build normalized-name -> logo URL index from iptv-org datasets.
     * Regex-scans the JSON text (no 14 MB object tree in memory).
     */
    fun buildLogoIndex(channelsJson: String, logosJson: String): Map<String, String> {
        // channel id -> best logo url (in_use PNG/JPG preferred, no SVG:
        // Coil cannot decode SVG without an extra decoder).
        val logoByChannel = HashMap<String, String>()
        val logoRegex = Regex(
            """"channel"\s*:\s*"([^"]+)"[^}]*?"in_use"\s*:\s*(true|false)[^}]*?"format"\s*:\s*"([^"]*)"[^}]*?"url"\s*:\s*"([^"]+)""""
        )
        for (m in logoRegex.findAll(logosJson)) {
            val (channel, inUse, format, url) = m.destructured
            if (format.equals("SVG", ignoreCase = true)) continue
            val existing = logoByChannel[channel]
            if (existing == null || inUse == "true") {
                if (existing == null || inUse == "true") {
                    logoByChannel[channel] = url
                }
            }
        }
        val index = HashMap<String, String>()
        val channelRegex = Regex(
            """"id"\s*:\s*"([^"]+)"\s*,\s*"name"\s*:\s*"((?:[^"\\]|\\.)*)"\s*,\s*"alt_names"\s*:\s*\[([^\]]*)\]"""
        )
        val altRegex = Regex(""""((?:[^"\\]|\\.)*)"""")
        for (m in channelRegex.findAll(channelsJson)) {
            val (id, name, alts) = m.destructured
            val logo = logoByChannel[id] ?: continue
            val names = listOf(name) + altRegex.findAll(alts).map { it.groupValues[1] }
            for (candidate in names) {
                val key = normalizeChannelName(unescape(candidate))
                if (key.isNotBlank()) index.putIfAbsent(key, logo)
            }
        }
        return index
    }

    private fun unescape(text: String): String = runCatching {
        (JsonUtil.json.parseToJsonElement("\"$text\"") as? JsonPrimitive)?.content
    }.getOrNull() ?: text

    /** Exact normalized match, then fuzzy token match over the index. */
    fun matchLogo(normalizedKey: String, index: Map<String, String>): String? {
        index[normalizedKey]?.let { return it }
        val queryTokens = normalizedKey.split(' ').filter { it.isNotBlank() }
        if (queryTokens.isEmpty()) return null
        var best: String? = null
        var bestScore = 0.0
        for ((candidateKey, url) in index) {
            // Prune: must share the first token or a number token.
            val candidateTokens = candidateKey.split(' ')
            if (candidateTokens.firstOrNull() != queryTokens.firstOrNull() &&
                queryTokens.none { it.all { c -> c.isDigit() } && it in candidateTokens }
            ) continue
            val score = CatalogQuery.smartMatchScore(normalizedKey, candidateKey)
                ?: continue
            // Channel numbers must agree ("sports 1" != "sports 2").
            val queryNumbers = queryTokens.filter { it.all { c -> c.isDigit() } }.toSet()
            val candidateNumbers = candidateTokens
                .filter { it.all { c -> c.isDigit() } }.toSet()
            if (queryNumbers.isNotEmpty() && queryNumbers != candidateNumbers) continue
            if (score > bestScore) {
                bestScore = score
                best = url
            }
        }
        return if (bestScore >= 70.0) best else null
    }
}

package com.neo.novastream.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** One YouTube trailer candidate. */
data class TrailerCandidate(
    val videoId: String,
    val title: String = "",
    val channel: String = "",
    val durationSecs: Long = 0L,
    /** True when this id came from the Xtream server's youtube_trailer. */
    val fromServer: Boolean = false,
)

/** One direct trailer stream attempt for the Media3 player. */
data class TrailerStream(
    val videoUrl: String,
    /** Separate audio track to merge (adaptive formats), if any. */
    val audioUrl: String? = null,
    val mimeType: String? = null,
    val qualityLabel: String = "",
    /** Video height (480/720 ladder); 0 when unknown (HLS/DASH). */
    val height: Int = 0,
    /**
     * User-Agent of the InnerTube client that issued these URLs.
     * googlevideo binds URLs to that client (c= param): fetching with
     * a different UA 403s. Probe and player must send this exact UA.
     */
    val userAgent: String? = null,
)

/**
 * Finds the RIGHT official trailer and resolves a direct stream for
 * Streamora's own Media3 player. Primary path is on-device InnerTube
 * extraction (the same approach NewPipeExtractor uses, without the
 * GPL library/desugaring/Rhino): ANDROID_VR and IOS player clients
 * return direct, unciphered googlevideo URLs and need no PO token
 * for adaptive formats (verified live 2026-12-09 against a real
 * official trailer; each candidate URL is range-probed before it is
 * handed to the player). Invidious/Piped instances are the secondary
 * path — most public instances are dead, API-disabled, or bot-blocked
 * (verified live 2026-12-09), which is why trailers fell back to the
 * WebView on-device. The youtube-nocookie WebView embed is only the
 * last fallback when no direct stream resolves/plays.
 *
 * No YouTube API key: search "<title> <year> official trailer" through
 * public Invidious instances, then YouTube search HTML, merge with the
 * server-provided youtube_trailer id (verified via oEmbed), and rank:
 * "official trailer" + exact title/year + studio channels win; scenes,
 * clips, interviews, featurettes, reviews, reactions and fan-made
 * videos are rejected outright. Teasers rank far below real trailers.
 */
object TrailerSearch {

    // Audit2 #42: bounded session caches (search + stream).
    private const val MAX_CACHE_ENTRIES = 256
    private const val CACHE_TTL_MS = 30 * 60_000L

    /** Sweep expired, then oldest, until under [max]. Pure-ish. */
    fun <V> trimTimedCache(
        cache: MutableMap<String, Pair<Long, V>>,
        max: Int,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (cache.size < max) return
        cache.entries.removeIf { nowMs - it.value.first >= CACHE_TTL_MS }
        while (cache.size >= max) {
            val oldest = cache.entries.minByOrNull { it.value.first }
                ?: break
            cache.remove(oldest.key)
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .build()

    const val FALLBACK_UA =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"

    private const val UA =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36 Streamora/1.2.10"

    private val invidiousInstances = listOf(
        "invidious.materialio.us",
        "yt.chocolatemoo53.com",
        "inv.nadeko.net",
        "invidious.nerdvpn.de",
    )

    private val videoIdRegex = Regex("""[A-Za-z0-9_-]{11}""")

    /** Extract a YouTube video id from an id, watch URL, or embed URL.
     *  URL forms must really be on a YouTube host: a provider field
     *  pointing at evil.example/watch?v=… must not mint an id. */
    fun extractVideoId(raw: String): String {
        val text = raw.trim()
        if (text.matches(videoIdRegex)) return text
        val patterns = listOf(
            Regex(
                """(?i)^https?://(?:www\.|m\.)?youtube(?:-nocookie)?\.com/""" +
                    """(?:watch\?(?:[^#]*&)?v=|embed/|shorts/|live/)([A-Za-z0-9_-]{11})"""
            ),
            Regex(
                """(?i)^https?://youtu\.be/([A-Za-z0-9_-]{11})"""
            ),
        )
        for (pattern in patterns) {
            pattern.find(text)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return ""
    }

    // ---- WebView fallback allowlist (audit F) ----
    // The trailer WebView runs JavaScript; its navigation must be
    // pinned to YouTube embed hosts so a compromised/redirecting
    // embed can never wander to an arbitrary site inside the app.
    // The UI WebViewClient shouldOverrideUrlLoading delegates here.

    private val webViewHosts = setOf(
        "www.youtube-nocookie.com", "youtube-nocookie.com",
        "www.youtube.com", "youtube.com", "m.youtube.com",
        "consent.youtube.com",
    )

    /** Embed URL for the WebView fallback, "" for an invalid id. */
    fun webViewEmbedUrl(videoId: String): String =
        if (videoId.matches(videoIdRegex)) {
            "https://www.youtube-nocookie.com/embed/$videoId" +
                "?autoplay=1&playsinline=1&rel=0&modestbranding=1"
        } else {
            ""
        }

    /**
     * True only for https navigations to an allowlisted YouTube
     * host (exact host match — youtube-nocookie.com.evil.example
     * and userinfo tricks fail), plus about:blank for teardown.
     * http, javascript:, data:, file:, intent: and non-443 ports
     * are all refused.
     */
    fun isAllowedWebViewUrl(rawUrl: String?): Boolean {
        val url = rawUrl?.trim().orEmpty()
        if (url == "about:blank") return true
        val parsed = runCatching { java.net.URI(url) }.getOrNull()
            ?: return false
        if (!parsed.scheme.equals("https", ignoreCase = true)) {
            return false
        }
        if (parsed.userInfo != null) return false
        if (parsed.port != -1 && parsed.port != 443) return false
        val host = parsed.host?.lowercase() ?: return false
        return host in webViewHosts
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private suspend fun getText(
        url: String,
        http: OkHttpClient = client,
    ): String? {
        val request = Request.Builder().url(url).header("User-Agent", UA)
            .header("Accept-Language", "en-US,en;q=0.9").build()
        val context = currentCoroutineContext()
        return runCatching {
            http.newCall(request).awaitResponse().use { response ->
                if (!response.isSuccessful) null
                else BoundedBody.readString(
                    response.body, 4L * 1024 * 1024,
                ) { context.isActive }?.takeIf { it.isNotBlank() }
            }
        }.getOrElse { failure ->
            if (failure is kotlinx.coroutines.CancellationException) {
                throw failure
            }
            null
        }
    }

    /** Bounded timestamped cache (audit2 #34). */
    private fun <V> pruneCache(
        cache: java.util.concurrent.ConcurrentHashMap<
            String, Pair<Long, V>>,
        maxEntries: Int = 64,
        ttlMs: Long = 30 * 60_000L,
    ) {
        val now = System.currentTimeMillis()
        cache.entries.removeIf { now - it.value.first > ttlMs }
        while (cache.size > maxEntries) {
            val eldest = cache.entries
                .minByOrNull { it.value.first } ?: break
            cache.remove(eldest.key, eldest.value)
        }
    }

    /**
     * Ranked official-trailer candidates for a title. Empty when nothing
     * plausible is found (caller shows an in-app message, never leaves
     * the app). Never throws.
     */
    // Candidate search cache + in-flight sharing (v1.2.104): the
    // detail-page preload and a Trailer tap used to run the SAME
    // search twice in parallel; now the tap joins the preload.
    private val searchScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val searchCache =
        java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<TrailerCandidate>>>()
    private val searchInFlight =
        java.util.concurrent.ConcurrentHashMap<String, Deferred<List<TrailerCandidate>>>()

    suspend fun findTrailers(
        title: String,
        year: Int?,
        serverTrailer: String,
    ): List<TrailerCandidate> {
        val cacheKey = title.lowercase() + "|" + (year ?: "") + "|" +
            extractVideoId(serverTrailer)
        searchCache[cacheKey]?.let { (at, cached) ->
            if (System.currentTimeMillis() - at < 30 * 60_000L) {
                return cached
            }
            searchCache.remove(cacheKey)
        }
        val deferred = searchInFlight.computeIfAbsent(cacheKey) {
            searchScope.async {
                findTrailersInternal(title, year, serverTrailer)
            }
        }
        try {
            val result = deferred.await()
            if (result.isNotEmpty()) {
                // Audit2 #42: session caches are capped; expired
                // entries sweep first, then oldest by timestamp.
                trimTimedCache(searchCache, MAX_CACHE_ENTRIES)
                searchCache[cacheKey] =
                    System.currentTimeMillis() to result
                pruneCache(searchCache)
            }
            return result
        } finally {
            searchInFlight.remove(cacheKey, deferred)
        }
    }

    private suspend fun findTrailersInternal(
        title: String,
        year: Int?,
        serverTrailer: String,
    ): List<TrailerCandidate> = withContext(Dispatchers.IO) {
        val cleanTitle = CatalogQuery.titleKey(title)
            .split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            .ifBlank { title.trim() }
        val query = buildString {
            append(cleanTitle)
            if (year != null) append(' ').append(year)
            append(" official trailer")
        }
        val found = LinkedHashMap<String, TrailerCandidate>()
        // v1.2.102: race every source in parallel with a hard cap.
        // Sequential instance probing (dead hosts eating full
        // timeouts) was why "Finding trailer" took so long.
        val serverId = extractVideoId(serverTrailer)
        supervisorScope {
            val searches = invidiousInstances.map { host ->
                async(Dispatchers.IO) {
                    getText(
                        "https://$host/api/v1/search?q=" + enc(query) +
                            "&type=video"
                    )?.let { parseInvidious(it) }.orEmpty()
                }
            } + async(Dispatchers.IO) {
                getText(
                    "https://www.youtube.com/results?search_query=" +
                        enc(query)
                )?.let { parseYouTubeHtml(it) }.orEmpty()
            }
            val serverMeta = async(Dispatchers.IO) {
                if (serverId.isNotBlank()) oEmbed(serverId) else null
            }
            // First non-empty source wins; stragglers cancelled
            // (awaitAll would let one dead host eat the whole cap
            // and discard results that already landed).
            val channel = Channel<List<TrailerCandidate>>(Channel.UNLIMITED)
            searches.forEach { deferred ->
                launch {
                    val parsed = runCatching { deferred.await() }
                        .getOrNull().orEmpty()
                    channel.trySend(parsed)
                }
            }
            var received = 0
            // Server-provided id is already a playable candidate:
            // don't hold the loading screen for a full search.
            val searchCapMs = if (serverId.isNotBlank()) 1_800L else 4_000L
            // Audit2 #34: first NON-EMPTY source used to cancel
            // the rest, so a junk-only answer (scenes/clips the
            // ranker rejects) beat a slower official result.
            // Collect until a candidate actually passes ranking,
            // then a short grace window for a better source,
            // bounded by the same overall cap.
            val deadline = System.currentTimeMillis() + searchCapMs
            var graceDeadline = Long.MAX_VALUE
            while (received < searches.size) {
                val now = System.currentTimeMillis()
                val waitMs = minOf(deadline, graceDeadline) - now
                if (waitMs <= 0) break
                val parsed = withTimeoutOrNull(waitMs) {
                    channel.receive()
                } ?: break
                received++
                parsed.forEach { found.putIfAbsent(it.videoId, it) }
                if (graceDeadline == Long.MAX_VALUE &&
                    rankTrailers(found.values.toList(), title, year)
                        .isNotEmpty()
                ) {
                    graceDeadline = System.currentTimeMillis() + 600L
                }
            }
            searches.forEach { it.cancel() }
            if (serverId.isNotBlank()) {
                val meta = withTimeoutOrNull(2_000L) { serverMeta.await() }
                val existing = found[serverId]
                found[serverId] = existing?.copy(fromServer = true)
                    ?: TrailerCandidate(
                        videoId = serverId,
                        title = meta?.first.orEmpty(),
                        channel = meta?.second.orEmpty(),
                        fromServer = true,
                    )
            }
        }
        rankTrailers(found.values.toList(), title, year)
    }


    // ---- Direct stream resolution for the Media3 player ----

    private val streamClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .build()

    // Verified live 2026-12-09: yt.chocolatemoo53.com is the only
    // public Invidious instance with API enabled returning playable
    // adaptive formats; materialio/nadeko/nerdvpn disable the videos
    // endpoint. api.piped.private.coffee answers but often has no
    // streams; the rest of the old list is dead/gone/bot-blocked.
    private val streamInvidiousInstances = listOf(
        "yt.chocolatemoo53.com",
        "invidious.materialio.us",
        "inv.nadeko.net",
    )

    private val pipedInstances = listOf(
        "api.piped.private.coffee",
        "pipedapi.kavin.rocks",
        "pipedapi.leptons.xyz",
        "api.piped.yt",
    )

    /**
     * Ordered direct-stream attempts for [videoId] (best first).
     * 1) On-device InnerTube extraction (ANDROID_VR, then IOS) with
     *    range-probed URLs — the reliable path.
     * 2) Invidious/Piped instances raced in parallel, also probed so
     *    a dead instance's URLs never win.
     * Empty only when everything fails — caller falls back to the
     * embed WebView. Never throws; bounded so fallback is prompt.
     * Stream URLs are never logged.
     */
    // Resolved-stream cache (googlevideo URLs live for hours;
    // 30 min TTL is safely inside that). Detail-page preload fills
    // it, so tapping Trailer usually starts instantly.
    private val streamCache =
        java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<TrailerStream>>>()

    fun cachedStream(videoId: String): List<TrailerStream>? {
        val (at, attempts) = streamCache[videoId] ?: return null
        if (System.currentTimeMillis() - at > 30 * 60_000L) {
            streamCache.remove(videoId)
            return null
        }
        return attempts
    }

    private val resolveInFlight =
        java.util.concurrent.ConcurrentHashMap<String, Deferred<List<TrailerStream>>>()

    suspend fun resolveStream(videoId: String): List<TrailerStream> {
        if (!videoId.matches(videoIdRegex)) return emptyList()
        cachedStream(videoId)?.let { return it }
        // Join the detail-page preload's resolve instead of starting
        // a second identical extraction on tap (v1.2.104).
        val deferred = resolveInFlight.computeIfAbsent(videoId) {
            searchScope.async { resolveStreamInternal(it) }
        }
        try {
            return deferred.await()
        } finally {
            resolveInFlight.remove(videoId, deferred)
        }
    }

    private suspend fun resolveStreamInternal(
        videoId: String,
    ): List<TrailerStream> =
        withContext(Dispatchers.IO) {
            cachedStream(videoId)?.let { return@withContext it }

            // Race InnerTube clients in parallel. v1.2.104: the
            // old code ALWAYS waited a 1.2s rival window after the
            // first answer, then probed with 1 MiB ranges and
            // downloaded 384 KB per answer for a speed contest —
            // seconds of "Loading trailer…" before the player even
            // started. Now: primary client (VISIONOS) wins the
            // moment it answers; a lesser client gets only a 500ms
            // grace window; probes are tiny parallel range checks.
            val raced = withTimeoutOrNull(9_000L) {
                supervisorScope {
                    val channel =
                        Channel<Pair<Int, List<TrailerStream>>>(Channel.UNLIMITED)
                    val jobs = innerTubeClients.mapIndexed { priority, spec ->
                        launch(Dispatchers.IO) {
                            val attempts = runCatching {
                                fetchInnerTube(spec, videoId)
                            }.getOrNull().orEmpty()
                            if (attempts.isNotEmpty()) {
                                channel.trySend(priority to attempts)
                            }
                        }
                    }
                    val answers = mutableListOf<Pair<Int, List<TrailerStream>>>()
                    withTimeoutOrNull(8_500L) {
                        answers += channel.receive()
                        if (answers.none { it.first == 0 }) {
                            withTimeoutOrNull(500L) {
                                while (answers.size < jobs.size &&
                                    answers.none { it.first == 0 }
                                ) {
                                    answers += channel.receive()
                                }
                            }
                        }
                    }
                    jobs.forEach { it.cancel() }
                    // Probe answers in parallel; highest-priority
                    // client whose first playable attempt serves
                    // bytes wins.
                    answers.sortedBy { it.first }
                        .map { (priority, attempts) ->
                            async(Dispatchers.IO) {
                                val start = attempts.indexOfFirst {
                                    probeAttempt(it)
                                }
                                if (start < 0) null
                                else priority to attempts.drop(start)
                            }
                        }
                        .mapNotNull { it.await() }
                        .minByOrNull { it.first }
                        ?.second
                }
            }
            if (!raced.isNullOrEmpty()) {
                trimTimedCache(streamCache, MAX_CACHE_ENTRIES)
                streamCache[videoId] =
                    System.currentTimeMillis() to raced
                pruneCache(streamCache)
                return@withContext raced
            }

            val endpoints: List<Pair<String, (String) -> List<TrailerStream>>> =
                streamInvidiousInstances.map { host ->
                    "https://$host/api/v1/videos/$videoId" to
                        { body: String -> parseInvidiousStream(body) }
                } + pipedInstances.map { host ->
                    "https://$host/streams/$videoId" to
                        { body: String -> parsePipedStream(body) }
                }
            val fallbackResult = withTimeoutOrNull(6_000L) {
                supervisorScope {
                    val results = Channel<List<TrailerStream>>(Channel.UNLIMITED)
                    val jobs = endpoints.map { (url, parse) ->
                        launch {
                            val attempts = getText(url, streamClient)
                                ?.let { runCatching { parse(it) }.getOrNull() }
                                .orEmpty()
                            if (attempts.isNotEmpty()) results.trySend(attempts)
                        }
                    }
                    // Collect answers as they land; first whose stream
                    // actually serves bytes wins. Unprobed answers are
                    // kept as a last resort for the player to try.
                    var fallback: List<TrailerStream> = emptyList()
                    var winner: List<TrailerStream> = emptyList()
                    while (winner.isEmpty() && jobs.any { it.isActive }) {
                        val next = results.tryReceive().getOrNull()
                        if (next.isNullOrEmpty()) {
                            delay(200L)
                        } else {
                            if (fallback.isEmpty()) fallback = next
                            if (probeAttempt(next.first())) winner = next
                        }
                    }
                    if (winner.isEmpty()) {
                        var next = results.tryReceive().getOrNull()
                        while (next != null && winner.isEmpty()) {
                            if (fallback.isEmpty()) fallback = next
                            if (probeAttempt(next.first())) winner = next
                            next = results.tryReceive().getOrNull()
                        }
                    }
                    jobs.forEach { it.cancel() }
                    winner.ifEmpty { fallback }
                }
            } ?: emptyList()
            if (fallbackResult.isNotEmpty()) {
                streamCache[videoId] =
                    System.currentTimeMillis() to fallbackResult
                pruneCache(streamCache)
            }
            fallbackResult
        }

    // ---- On-device InnerTube extraction (primary trailer path) ----

    private data class InnerTubeClient(
        val clientName: String,
        val clientVersion: String,
        val clientIdHeader: String,
        val userAgent: String,
        val contextFields: Map<String, Any>,
    )

    private val innerTubeClients = listOf(
        // Primary: VISIONOS (Apple Vision Pro app, as NewPipe uses).
        // Direct unciphered URLs, no PO token, and its googlevideo
        // URLs serve open-ended ranges — ANDROID_VR adaptive URLs
        // are now GVS-PO-token gated and 403 on open-ended ranges
        // (only bounded ~1MiB ranges / muxed format 18 survive),
        // which is why trailers failed in Media3 despite a passing
        // 1KB probe. UA must match on probe + playback.
        InnerTubeClient(
            clientName = "VISIONOS",
            clientVersion = "1.02",
            clientIdHeader = "101",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) " +
                "AppleWebKit/605.1.15 (KHTML, like Gecko) " +
                "Version/18.0 Safari/605.1.15",
            contextFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "RealityDevice17,1",
                "osName" to "visionOS",
                "osVersion" to "26.5.23O471",
            ),
        ),
        InnerTubeClient(
            clientName = "ANDROID_VR",
            clientVersion = "1.65.10",
            clientIdHeader = "28",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 " +
                "(Linux; U; Android 12; Quest 3 Build/SQ3A.220605.009.A1) gzip",
            contextFields = mapOf(
                "deviceMake" to "Oculus",
                "deviceModel" to "Quest 3",
                "osName" to "Android",
                "osVersion" to "12",
                "androidSdkVersion" to 32,
            ),
        ),
        // Works when ANDROID_VR hits the bot check (verified live).
        InnerTubeClient(
            clientName = "IOS",
            clientVersion = "21.02.3",
            clientIdHeader = "5",
            userAgent = "com.google.ios.youtube/21.02.3 " +
                "(iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            contextFields = mapOf(
                "deviceMake" to "Apple",
                "deviceModel" to "iPhone16,2",
                "osName" to "iPhone",
                "osVersion" to "18.3.2.22D82",
            ),
        ),
    )

    @Volatile
    private var visitorData: String = ""

    private suspend fun fetchInnerTube(
        spec: InnerTubeClient,
        videoId: String,
    ): List<TrailerStream> {
        suspend fun call(withVisitor: String): String? {
            val body = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", spec.clientName)
                        put("clientVersion", spec.clientVersion)
                        put("hl", "en")
                        put("gl", "US")
                        put("utcOffsetMinutes", 0)
                        if (withVisitor.isNotBlank()) {
                            put("visitorData", withVisitor)
                        }
                        for ((key, value) in spec.contextFields) {
                            when (value) {
                                is Int -> put(key, value)
                                else -> put(key, value.toString())
                            }
                        }
                    }
                }
                put("videoId", videoId)
                putJsonObject("playbackContext") {
                    putJsonObject("contentPlaybackContext") {
                        put("html5Preference", "HTML5_PREF_WANTS")
                    }
                }
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }
            val builder = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .header("User-Agent", spec.userAgent)
                .header("X-YouTube-Client-Name", spec.clientIdHeader)
                .header("X-YouTube-Client-Version", spec.clientVersion)
            if (withVisitor.isNotBlank()) {
                builder.header("X-Goog-Visitor-Id", withVisitor)
            }
            val request = builder
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val context = currentCoroutineContext()
            return runCatching {
                streamClient.newCall(request).awaitResponse()
                    .use { response ->
                        if (!response.isSuccessful) null
                        else BoundedBody.readString(
                            response.body, 4L * 1024 * 1024,
                        ) { context.isActive }
                    }
            }.getOrElse { failure ->
                if (failure is
                    kotlinx.coroutines.CancellationException
                ) {
                    throw failure
                }
                null
            }
        }

        var text = call(visitorData) ?: return emptyList()
        var attempts = parseInnerTubeStream(text)
        if (attempts.isEmpty()) {
            // Bot check / no formats: harvest visitorData from the
            // response and retry once with it (session identity is
            // what the bot check wants; no PO token needed here).
            val fresh = extractVisitorData(text)
            if (fresh.isNotBlank() && fresh != visitorData) {
                visitorData = fresh
                text = call(fresh) ?: return emptyList()
                attempts = parseInnerTubeStream(text)
            }
        }
        // Stamp issuing client's UA — googlevideo checks it.
        return attempts.map { it.copy(userAgent = spec.userAgent) }
    }

    fun extractVisitorData(body: String): String {
        val root = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonObject
        }.getOrNull() ?: return ""
        val context = root["responseContext"] as? JsonObject ?: return ""
        return strField(context, "visitorData")
    }

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    /**
     * True when [attempt]'s video (and audio, if separate) URL really
     * serves bytes — a 1KB range request following redirects. Guards
     * against dead instances and PO-token/bot-blocked googlevideo
     * URLs (403) reaching the player. Never logs URLs.
     */
    private suspend fun probeAttempt(attempt: TrailerStream): Boolean {
        suspend fun probe(url: String): Boolean {
            // SSRF (audit2 #34): stream URLs come from
            // third-party payloads; never probe the LAN.
            // Full DNS check on IO before connecting.
            if (!withContext(Dispatchers.IO) {
                    PublicHostGuard.isPublicHttpsUrl(url)
                }
            ) {
                return false
            }
            return runCatching {
            // Tiny bounded range + issuing client's UA: exactly
            // how the chunked player source fetches, without
            // pulling a megabyte just to say yes (v1.2.104).
            // Open-ended ranges 403 on PO-token-gated clients
            // (verified live on the Hershey trailer).
            val request = Request.Builder().url(url)
                .header("User-Agent", attempt.userAgent ?: UA)
                .header("Range", "bytes=0-65535")
                .build()
            probeClient.newCall(request).awaitResponse()
                .use { response ->
                    // Redirects must not land on the LAN.
                    if (!PublicHostGuard.isPublicHttpsUrlLiteral(
                            response.request.url.toString(),
                        )
                    ) {
                        false
                    } else if (
                        response.code != 200 && response.code != 206
                    ) {
                        false
                    } else {
                        val stream = response.body?.byteStream()
                        val first = stream?.read() ?: -1
                        first >= 0
                    }
                }
            }.getOrElse { failure ->
                if (failure is
                    kotlinx.coroutines.CancellationException
                ) {
                    throw failure
                }
                false
            }
        }
        // Video and audio probed in parallel, not one after another.
        return supervisorScope {
            val video = async(Dispatchers.IO) { probe(attempt.videoUrl) }
            val audioUrl = attempt.audioUrl
            val audio = if (audioUrl == null) null
            else async(Dispatchers.IO) { probe(audioUrl) }
            video.await() && (audio?.await() ?: true)
        }
    }

    /**
     * InnerTube player response -> ordered attempts: merged adaptive
     * avc1+mp4a at the best heights (<=1080p), then HLS manifest,
     * then muxed formats. Ciphered/SABR formats (no direct url) are
     * skipped; non-OK playability (bot check, login) yields empty so
     * the next client/instance is tried. Pure; unit-tested.
     */
    fun parseInnerTubeStream(body: String): List<TrailerStream> {
        val root = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonObject
        }.getOrNull() ?: return emptyList()
        val status = (root["playabilityStatus"] as? JsonObject)
            ?.let { strField(it, "status") }.orEmpty()
        if (status.isNotBlank() && status != "OK") return emptyList()
        val streaming = root["streamingData"] as? JsonObject
            ?: return emptyList()
        val adaptive = (streaming["adaptiveFormats"] as? JsonArray)
            ?.take(100)?.mapNotNull { it as? JsonObject }.orEmpty()
        val muxedFormats = (streaming["formats"] as? JsonArray)
            ?.take(50)?.mapNotNull { it as? JsonObject }.orEmpty()

        fun height(obj: JsonObject): Int =
            longField(obj, "height").toInt().takeIf { it > 0 }
                ?: heightOf(strField(obj, "qualityLabel"))

        // ~110 kbps audio is plenty for a trailer and leaves the
        // pipe to video (max-bitrate audio competed with it).
        val audio = adaptive.filter {
            val mime = strField(it, "mimeType")
            mime.startsWith("audio/mp4") && "mp4a" in mime &&
                validStreamUrl(strField(it, "url"))
        }.minByOrNull {
            kotlin.math.abs(longField(it, "bitrate") - 110_000L)
        }

        val attempts = mutableListOf<TrailerStream>()
        if (audio != null) {
            // Ladder 480p -> 720p only (Mohammed: 480 min, 720
            // max). Start at 480 for an instant, stall-free first
            // frame; the player ramps to 720 once the buffer is
            // healthy. Per height keep the lightest encode
            // (<=30fps, lowest bitrate) so the CDN pipe is never
            // asked for more than the picture needs.
            val byHeight = adaptive.filter {
                val mime = strField(it, "mimeType")
                mime.startsWith("video/mp4") && "avc1" in mime &&
                    validStreamUrl(strField(it, "url")) &&
                    height(it) in 480..720
            }.groupBy { height(it) }
                .mapValues { (_, group) ->
                    group.minWithOrNull(
                        compareBy(
                            { if (longField(it, "fps") > 30) 1 else 0 },
                            { longField(it, "bitrate") },
                        )
                    )!!
                }
            for (target in listOf(480, 720)) {
                val video = byHeight[target] ?: continue
                attempts += TrailerStream(
                    videoUrl = strField(video, "url"),
                    audioUrl = strField(audio, "url"),
                    qualityLabel = strField(video, "qualityLabel")
                        .ifBlank { "${target}p" },
                    height = target,
                )
            }
            // A lone in-between height (e.g. 540p) still plays.
            if (attempts.isEmpty()) {
                byHeight.entries.minByOrNull { it.key }?.let { (h, video) ->
                    attempts += TrailerStream(
                        videoUrl = strField(video, "url"),
                        audioUrl = strField(audio, "url"),
                        qualityLabel = strField(video, "qualityLabel")
                            .ifBlank { "${h}p" },
                        height = h,
                    )
                }
            }
        }

        val hls = strField(streaming, "hlsManifestUrl")
        if (validStreamUrl(hls)) {
            attempts += TrailerStream(
                videoUrl = hls,
                mimeType = "application/x-mpegURL",
                qualityLabel = "HLS",
            )
        }

        val muxed = muxedFormats.filter {
            val mime = strField(it, "mimeType")
            mime.startsWith("video/mp4") && "avc1" in mime && "mp4a" in mime &&
                validStreamUrl(strField(it, "url")) &&
                height(it) in 480..720
        }.minByOrNull { kotlin.math.abs(height(it) - 480) }
        if (muxed != null) {
            attempts += TrailerStream(
                videoUrl = strField(muxed, "url"),
                qualityLabel = strField(muxed, "qualityLabel"),
                height = height(muxed),
            )
        }
        return attempts.distinctBy { it.videoUrl }
    }

    private fun validStreamUrl(url: String): Boolean =
        url.length in 12..8192 && ' ' !in url && '"' !in url &&
            PublicHostGuard.isPublicHttpsUrlLiteral(url)

    private fun heightOf(label: String, resolution: String = ""): Int {
        Regex("""(\d{3,4})p""").find(label)?.groupValues?.getOrNull(1)
            ?.toIntOrNull()?.let { return it }
        return resolution.substringAfter('x', "").toIntOrNull() ?: 0
    }

    private fun longField(obj: JsonObject, key: String): Long =
        (obj[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L

    private fun strField(obj: JsonObject, key: String): String =
        (obj[key] as? JsonPrimitive)?.content.orEmpty()

    /**
     * Invidious /api/v1/videos: adaptiveFormats (separate mp4 video +
     * mp4a audio, merged by Media3) preferred at HD, then muxed
     * formatStreams, then the DASH manifest. Pure; unit-tested.
     */
    fun parseInvidiousStream(body: String): List<TrailerStream> {
        val root = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonObject
        }.getOrNull() ?: return emptyList()
        if (strField(root, "error").isNotBlank()) return emptyList()
        val attempts = mutableListOf<TrailerStream>()

        val adaptive = (root["adaptiveFormats"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }.orEmpty()
        val video = adaptive.filter {
            val type = strField(it, "type")
            type.startsWith("video/mp4") &&
                ("avc1" in type || "codecs" !in type) &&
                validStreamUrl(strField(it, "url"))
        }.maxByOrNull {
            val height = heightOf(
                strField(it, "qualityLabel"), strField(it, "resolution"),
            )
            // Best at or below 1080p; anything taller ranks last.
            if (height in 480..720) -kotlin.math.abs(height - 480) else Int.MIN_VALUE
        }
        val audio = adaptive.filter {
            strField(it, "type").startsWith("audio/mp4") &&
                validStreamUrl(strField(it, "url"))
        }.minByOrNull {
            kotlin.math.abs(longField(it, "bitrate") - 128_000L)
        }
        val videoHeight = video?.let {
            heightOf(strField(it, "qualityLabel"), strField(it, "resolution"))
        } ?: 0
        if (video != null && audio != null && videoHeight in 480..720) {
            attempts += TrailerStream(
                videoUrl = strField(video, "url"),
                audioUrl = strField(audio, "url"),
                qualityLabel = strField(video, "qualityLabel"),
                height = videoHeight,
            )
        }

        // 480..720 only (Mohammed's trailer rule, audit2
        // #34): a lone 144p/1080p muxed format used to be
        // added anyway because maxByOrNull still returns it.
        val muxed = (root["formatStreams"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }.orEmpty()
            .filter {
                strField(it, "type").startsWith("video/mp4") &&
                    validStreamUrl(strField(it, "url")) &&
                    heightOf(
                        strField(it, "qualityLabel"),
                        strField(it, "resolution"),
                    ) in 480..720
            }
            .minByOrNull {
                kotlin.math.abs(
                    heightOf(
                        strField(it, "qualityLabel"),
                        strField(it, "resolution"),
                    ) - 480,
                )
            }
        if (muxed != null) {
            attempts += TrailerStream(
                videoUrl = strField(muxed, "url"),
                qualityLabel = strField(muxed, "qualityLabel"),
                height = heightOf(
                    strField(muxed, "qualityLabel"),
                    strField(muxed, "resolution"),
                ),
            )
        }

        val dash = strField(root, "dashUrl")
        if (validStreamUrl(dash)) {
            attempts += TrailerStream(
                videoUrl = dash,
                mimeType = "application/dash+xml",
                qualityLabel = "DASH",
            )
        }
        return attempts.distinctBy { it.videoUrl }
    }

    /**
     * Piped /streams: videoStreams (videoOnly = adaptive) + audioStreams,
     * same preference order as Invidious. Pure; unit-tested.
     */
    fun parsePipedStream(body: String): List<TrailerStream> {
        val root = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonObject
        }.getOrNull() ?: return emptyList()
        if (strField(root, "error").isNotBlank()) return emptyList()
        val attempts = mutableListOf<TrailerStream>()

        val videos = (root["videoStreams"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }.orEmpty()
            .filter { validStreamUrl(strField(it, "url")) }
        val audios = (root["audioStreams"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }.orEmpty()
            .filter { validStreamUrl(strField(it, "url")) }

        fun pipedHeight(obj: JsonObject): Int =
            longField(obj, "height").toInt()
                .takeIf { it > 0 } ?: heightOf(strField(obj, "quality"))
        fun isMp4(obj: JsonObject): Boolean {
            val format = strField(obj, "format").uppercase()
            val codec = strField(obj, "codec").lowercase()
            return format.contains("MPEG_4") || format == "MP4" ||
                codec.startsWith("avc1") || codec.startsWith("mp4a")
        }

        val adaptiveVideo = videos.filter {
            strField(it, "videoOnly") == "true" && isMp4(it)
        }.maxByOrNull {
            val height = pipedHeight(it)
            if (height in 480..720) -kotlin.math.abs(height - 480) else Int.MIN_VALUE
        }
        val audio = audios.filter { isMp4(it) }
            .minByOrNull {
                kotlin.math.abs(longField(it, "bitrate") - 128_000L)
            }
        val adaptiveHeight = adaptiveVideo?.let { pipedHeight(it) } ?: 0
        if (adaptiveVideo != null && audio != null &&
            adaptiveHeight in 480..720
        ) {
            attempts += TrailerStream(
                videoUrl = strField(adaptiveVideo, "url"),
                audioUrl = strField(audio, "url"),
                qualityLabel = strField(adaptiveVideo, "quality"),
                height = adaptiveHeight,
            )
        }

        val muxed = videos.filter {
            strField(it, "videoOnly") != "true" && isMp4(it) &&
                pipedHeight(it) in 480..720
        }.minByOrNull { kotlin.math.abs(pipedHeight(it) - 480) }
        if (muxed != null) {
            attempts += TrailerStream(
                videoUrl = strField(muxed, "url"),
                qualityLabel = strField(muxed, "quality"),
                height = pipedHeight(muxed),
            )
        }

        val dash = strField(root, "dash")
        if (validStreamUrl(dash)) {
            attempts += TrailerStream(
                videoUrl = dash,
                mimeType = "application/dash+xml",
                qualityLabel = "DASH",
            )
        }
        return attempts.distinctBy { it.videoUrl }
    }

    private suspend fun oEmbed(
        videoId: String,
    ): Pair<String, String>? {
        val body = getText(
            "https://www.youtube.com/oembed?url=" +
                enc("https://www.youtube.com/watch?v=$videoId") + "&format=json"
        ) ?: return null
        return parseOEmbed(body)
    }

    // ---- Pure parsers / ranking (unit-tested) ----

    fun parseOEmbed(body: String): Pair<String, String>? {
        val root = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonObject
        }.getOrNull() ?: return null
        val title = (root["title"] as? JsonPrimitive)?.content.orEmpty()
        val author = (root["author_name"] as? JsonPrimitive)?.content.orEmpty()
        return if (title.isBlank() && author.isBlank()) null else title to author
    }

    fun parseInvidious(body: String): List<TrailerCandidate> {
        val array = runCatching {
            JsonUtil.json.parseToJsonElement(body) as? JsonArray
        }.getOrNull() ?: return emptyList()
        return array.take(100).mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val type = (obj["type"] as? JsonPrimitive)?.content.orEmpty()
            if (type.isNotBlank() && type != "video") return@mapNotNull null
            val id = (obj["videoId"] as? JsonPrimitive)?.content.orEmpty()
            if (!id.matches(videoIdRegex)) return@mapNotNull null
            TrailerCandidate(
                videoId = id,
                title = (obj["title"] as? JsonPrimitive)?.content.orEmpty(),
                channel = (obj["author"] as? JsonPrimitive)?.content.orEmpty(),
                durationSecs = (obj["lengthSeconds"] as? JsonPrimitive)
                    ?.content?.toLongOrNull() ?: 0L,
            )
        }
    }

    private val ytVideoRegex = Regex(
        """"videoId":"([A-Za-z0-9_-]{11})".{0,600}?"title":\{"runs":\[\{"text":"((?:[^"\\]|\\.)*)"""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val ytChannelRegex = Regex(
        """"ownerText":\{"runs":\[\{"text":"((?:[^"\\]|\\.)*)""""
    )

    fun parseYouTubeHtml(html: String): List<TrailerCandidate> {
        val out = LinkedHashMap<String, TrailerCandidate>()
        for (match in ytVideoRegex.findAll(html)) {
            val id = match.groupValues[1]
            if (id in out) continue
            val title = unescapeJson(match.groupValues[2])
            val window = html.substring(
                match.range.first,
                minOf(html.length, match.range.last + 1500),
            )
            val channel = ytChannelRegex.find(window)
                ?.groupValues?.getOrNull(1)?.let { unescapeJson(it) }.orEmpty()
            out[id] = TrailerCandidate(id, title, channel)
            if (out.size >= 20) break
        }
        return out.values.toList()
    }

    private fun unescapeJson(text: String): String = runCatching {
        (JsonUtil.json.parseToJsonElement("\"$text\"") as? JsonPrimitive)?.content
    }.getOrNull() ?: text

    private val rejectPhrases = listOf(
        "scene", "clip", "interview", "featurette", "review", "reaction",
        "fan made", "fanmade", "fan-made", "concept", "behind the scenes",
        "bloopers", "gag reel", "explained", "ending explained", "recap",
        "breakdown", "first look", "sneak peek", "promo", "tv spot",
        "deleted", "audition", "press conference", "red carpet",
    )

    private val studioChannels = listOf(
        "marvel", "warner", "universal", "paramount", "sony", "disney",
        "pixar", "netflix", "apple tv", "amazon", "mgm", "lionsgate",
        "a24", "20th century", "searchlight", "focus features", "neon",
        "hbo", "hulu", "peacock", "bbc", "studio", "pictures", "films",
        "entertainment", "official",
    )
    private val trailerChannels = listOf(
        "rapid trailer", "one media", "kinocheck", "filmselect",
        "trailer", "movieclips", "rotten tomatoes",
    )

    /**
     * Rank candidates for [title]/[year]; scenes/interviews/etc. are
     * rejected, teasers sink below any real trailer. Candidates whose
     * title doesn't mention the film at all are dropped (unless they are
     * the server-provided id with unknown metadata).
     */
    fun rankTrailers(
        candidates: List<TrailerCandidate>,
        title: String,
        year: Int?,
    ): List<TrailerCandidate> {
        val titleTokens = CatalogQuery.titleKey(title)
            .split(' ').filter { it.length > 1 }.toSet()
        fun score(candidate: TrailerCandidate): Double? {
            val text = candidate.title.lowercase()
            val channel = candidate.channel.lowercase()
            if (text.isBlank()) {
                // Unknown metadata: only trust the server-provided id.
                return if (candidate.fromServer) 10.0 else null
            }
            if (rejectPhrases.any { it in text }) return null
            // Spoof guards (audit2 #34): "unofficial" anywhere,
            // or a fan/reaction channel, must not collect the
            // official/studio bonuses below.
            if ("unofficial" in text || "unofficial" in channel) {
                return null
            }
            val fanChannel = listOf(
                "fan", "reaction", "review", "explained",
            ).any { it in channel }
            val candidateTokens = CatalogQuery.titleKey(candidate.title)
                .split(' ').toSet()
            val mentioned = titleTokens.count { it in candidateTokens }
            if (titleTokens.isNotEmpty() && mentioned == 0) return null
            var score = 0.0
            if ("official trailer" in text && !fanChannel) {
                score += 100.0
            } else {
                if ("official" in text && !fanChannel) score += 40.0
                if ("trailer" in text) score += 50.0
            }
            if ("teaser" in text) score -= 60.0
            if (titleTokens.isNotEmpty()) {
                score += 30.0 * mentioned / titleTokens.size
            }
            // Year as a standalone token: "12024" or a
            // runtime "2024p" must not claim the year bonus.
            if (year != null &&
                Regex("(?<!\\d)$year(?!\\d)").containsMatchIn(text)
            ) {
                score += 10.0
            }
            if (!fanChannel &&
                studioChannels.any { it in channel }
            ) {
                score += 40.0
            } else if (trailerChannels.any { it in channel }) {
                score += 12.0
            }
            when {
                candidate.durationSecs in 45..240 -> score += 10.0
                candidate.durationSecs in 1..44 -> score -= 15.0
                candidate.durationSecs > 360 -> score -= 20.0
            }
            if (candidate.fromServer) score += 5.0
            return score
        }
        return candidates
            .mapNotNull { candidate -> score(candidate)?.let { candidate to it } }
            .sortedByDescending { it.second }
            .map { it.first }
    }
}
